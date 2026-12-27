package com.niki914.zafiro.acp

import com.niki914.logging.Logger
import com.niki914.zafiro.api.AgentControl
import com.niki914.zafiro.api.util.runCatchingCancellable
import com.niki914.zafiro.chat.agentic.AgentTenantContext
import com.niki914.zafiro.chat.agentic.buildin.BuiltinToolRegistry
import com.niki914.zafiro.chat.agentic.buildin.impl.CodeModeBuiltin
import com.niki914.zafiro.mcp.service.McpToolAdapter
import com.niki914.zafiro.settings.RuntimeEnvironment
import com.niki914.zafiro.settings.model.RuntimeCustomPyTool
import com.niki914.zafiro.settings.model.RuntimeMcpServiceConfig
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.response.respondText
import io.ktor.util.AttributeKey
import io.modelcontextprotocol.kotlin.sdk.server.mcpStatelessStreamableHttp
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

internal data class AcpMcpSessionBinding(
    val tenantId: String,
    val conversationIdProvider: () -> String?,
    val agentControlProvider: () -> AgentControl?,
)

internal class AcpInternalMcpBridge(
    private val toolAdapter: McpToolAdapter = McpToolAdapter(),
) {
    private companion object {
        const val LOG_TAG = "niki914_zafiro_AcpInternalMcpBridge"
        const val TENANT_HEADER = "X-Zafiro-Tenant-Id"
        val CUSTOM_PY_TOOLS_KEY = AttributeKey<List<RuntimeCustomPyTool>>("acp_mcp_custom_py_tools")
        val EXPOSED_TOOLS_KEY = AttributeKey<Set<String>>("acp_mcp_exposed_tools")
        val TENANT_CONTEXT_KEY = AttributeKey<AgentTenantContext>("acp_mcp_tenant_context")
    }

    private val lifecycleMutex = Mutex()
    private val bindings = ConcurrentHashMap<String, AcpMcpSessionBinding>()
    private var serverEngine: EmbeddedServer<*, *>? = null
    private var boundPort: Int = 0
    private val bearerToken: String = generateToken()

    fun registerSession(binding: AcpMcpSessionBinding) {
        bindings[binding.tenantId] = binding
    }

    fun unregisterSession(tenantId: String) {
        bindings.remove(tenantId)
    }

    suspend fun ensureStarted(): Int = lifecycleMutex.withLock {
        if (serverEngine != null && boundPort > 0) {
            return@withLock boundPort
        }
        val engineScope = CoroutineScope(
            CoroutineExceptionHandler { _, throwable ->
                Logger.e(LOG_TAG, "internal MCP bridge failed: ${throwable.message}", throwable)
            },
        )
        val engine = engineScope.embeddedServer(CIO, port = 0, host = "127.0.0.1") {
            intercept(ApplicationCallPipeline.Plugins) {
                val authHeader = call.request.header(HttpHeaders.Authorization)?.trim()
                if (authHeader != "Bearer $bearerToken") {
                    call.respondText("Unauthorized", status = HttpStatusCode.Unauthorized)
                    finish()
                    return@intercept
                }
                val tenantId = call.request.header(TENANT_HEADER)?.trim().orEmpty()
                val binding = bindings[tenantId]
                val tenantContext = AgentTenantContext(
                    tenantId = binding?.tenantId ?: tenantId.ifBlank { "acp-mcp-host" },
                    conversationId = binding?.conversationIdProvider?.invoke(),
                    agentControl = binding?.agentControlProvider?.invoke(),
                )
                val (exposedTools, customPyTools) = loadActiveTools()
                call.attributes.put(TENANT_CONTEXT_KEY, tenantContext)
                call.attributes.put(EXPOSED_TOOLS_KEY, exposedTools)
                call.attributes.put(CUSTOM_PY_TOOLS_KEY, customPyTools)
            }

            mcpStatelessStreamableHttp(
                path = "/mcp",
                enableDnsRebindingProtection = false,
            ) {
                val tenantContext = call.attributes.getOrNull(TENANT_CONTEXT_KEY)
                    ?: AgentTenantContext("acp-mcp-host")
                val exposedTools = call.attributes.getOrNull(EXPOSED_TOOLS_KEY).orEmpty()
                val customPyTools = call.attributes.getOrNull(CUSTOM_PY_TOOLS_KEY).orEmpty()
                val config = RuntimeMcpServiceConfig(
                    enabled = true,
                    host = "127.0.0.1",
                    port = boundPort,
                    bearerToken = bearerToken,
                    exposedTools = exposedTools,
                )
                toolAdapter.buildServer(
                    config = config,
                    customPyTools = customPyTools,
                    tenantContext = tenantContext,
                )
            }
        }
        engine.start(wait = false)
        val resolvedPort = engine.engine.resolvedConnectors().first().port
        serverEngine = engine
        boundPort = resolvedPort
        Logger.i(LOG_TAG, "internal MCP bridge started on http://127.0.0.1:$resolvedPort/mcp")
        resolvedPort
    }

    suspend fun stop() = lifecycleMutex.withLock {
        val engine = serverEngine ?: return@withLock
        runCatchingCancellable {
            engine.stop(gracePeriodMillis = 250, timeoutMillis = 1000)
        }.onFailure { error ->
            Logger.w(LOG_TAG, "internal MCP bridge stop error: ${error.message}")
        }
        serverEngine = null
        boundPort = 0
        bindings.clear()
        Logger.i(LOG_TAG, "internal MCP bridge stopped")
    }

    suspend fun buildMcpServersJson(tenantId: String?): JsonArray {
        val port = ensureStarted()
        val headers = buildList {
            add(
                JsonObject(
                    mapOf(
                        "name" to JsonPrimitive("Authorization"),
                        "value" to JsonPrimitive("Bearer $bearerToken"),
                    ),
                ),
            )
            if (!tenantId.isNullOrBlank()) {
                add(
                    JsonObject(
                        mapOf(
                            "name" to JsonPrimitive(TENANT_HEADER),
                            "value" to JsonPrimitive(tenantId),
                        ),
                    ),
                )
            }
        }
        val zafiroServer = JsonObject(
            mapOf(
                "type" to JsonPrimitive("http"),
                "name" to JsonPrimitive("zafiro"),
                "url" to JsonPrimitive("http://127.0.0.1:$port/mcp"),
                "headers" to JsonArray(headers),
            ),
        )
        return JsonArray(listOf(zafiroServer))
    }

    suspend fun resolveExposedToolNames(): List<String> {
        val (exposed, _) = loadActiveTools()
        return exposed.sorted()
    }

    private suspend fun loadActiveTools(): Pair<Set<String>, List<RuntimeCustomPyTool>> {
        val gateway = runCatchingCancellable { RuntimeEnvironment.awaitSettingsGateway() }
            .getOrNull()
        val builtinSettings = runCatchingCancellable { gateway?.listBuiltinToolSettings().orEmpty() }
            .getOrDefault(emptyList())
        val disabledBuiltins = builtinSettings.filter { !it.enabled }.mapTo(HashSet()) { it.name }
        val enabledBuiltins = BuiltinToolRegistry.default().all()
            .asSequence()
            .map { it.name }
            .filter { it != CodeModeBuiltin.NAME && it !in disabledBuiltins }
            .toSet()
        val customPyTools = runCatchingCancellable { gateway?.listCustomPyTools().orEmpty() }
            .getOrDefault(emptyList())
            .filter { it.enabled && it.name.isNotBlank() }
        val exposed = enabledBuiltins + customPyTools.map { it.name }
        return exposed to customPyTools
    }

    private fun generateToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
