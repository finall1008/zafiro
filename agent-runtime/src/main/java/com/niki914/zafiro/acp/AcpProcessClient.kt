package com.niki914.zafiro.acp

import android.content.Context
import com.niki914.logging.Logger
import com.niki914.okia.message.ContentBlock
import com.niki914.zafiro.acp.AcpJsonCodec.asArr
import com.niki914.zafiro.acp.AcpJsonCodec.asObj
import com.niki914.zafiro.acp.AcpJsonCodec.asStr
import com.niki914.zafiro.api.model.FileRef
import com.niki914.zafiro.api.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal class AcpProcessClient(
    private val context: Context,
) {
    private companion object {
        const val LOG_TAG = "niki914_zafiro_AcpProcessClient"
        const val DEFAULT_TIMEOUT_MS = 30_000L
        const val AUTH_TIMEOUT_MS = 180_000L
        const val PROMPT_TIMEOUT_MS = 1_800_000L
        val AUTH_URL_REGEX = Regex("""https://accounts\.google\.com/[^\s"'<>]+""")
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val nextId = AtomicLong(1L)
    private val processGeneration = AtomicLong(0L)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JsonObject>>()
    private val stderrTail = ArrayDeque<String>()
    private val logMutex = Mutex()

    @Volatile
    private var process: Process? = null

    @Volatile
    private var writer: BufferedWriter? = null

    private var stdoutJob: Job? = null
    private var stderrJob: Job? = null

    @Volatile
    var agentVersion: String = ""
        private set

    @Volatile
    var accountTierName: String = ""
        private set

    val isAlive: Boolean
        get() = process?.isAlive == true

    private val _events = MutableSharedFlow<AcpEvent>(
        replay = 0,
        extraBufferCapacity = 2048,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )
    val events: SharedFlow<AcpEvent> = _events

    suspend fun start(
        proxyUrl: String,
        apiKey: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        stop()
        val myGen = processGeneration.incrementAndGet()
        val cmdPrefix = AcpKernelManager.launchCommandPrefix(context)
            ?: return@withContext Result.failure(
                IllegalStateException("Antigravity ACP kernel is not installed"),
            )
        val homeDir = AcpKernelManager.ensureEnvironment(context)
        val binDir = AcpKernelManager.binDir(context)
        val urlSignalFile = AcpKernelManager.openUrlSignalFile(context)
        val tmpDir = AcpKernelManager.tempDir(context).apply { mkdirs() }
        val certFile = AcpKernelManager.ensureCaCertFile(context)

        val args = cmdPrefix + listOf("acp", "--dangerously-skip-permissions")
        runCatchingCancellable {
            Logger.i(LOG_TAG, "starting ACP process bin=${cmdPrefix.last()}")
            val proc = ProcessBuilder(args).apply {
                val env = environment()
                env["HOME"] = homeDir.absolutePath
                env["TMPDIR"] = tmpDir.absolutePath
                env["SSL_CERT_FILE"] = certFile.absolutePath
                env["ZAFIRO_ACP_URL_FILE"] = urlSignalFile.absolutePath
                env["PATH"] = "${binDir.absolutePath}:/product/bin:/system_ext/bin:/system/bin:/system/xbin:/vendor/bin"
                env["TERM"] = "xterm-256color"
                env["LANG"] = "en_US.UTF-8"
                val trimmedProxy = proxyUrl.trim()
                if (trimmedProxy.isNotEmpty()) {
                    env["HTTP_PROXY"] = trimmedProxy
                    env["HTTPS_PROXY"] = trimmedProxy
                    env["ALL_PROXY"] = trimmedProxy
                }
                val trimmedKey = apiKey.trim()
                if (trimmedKey.isNotEmpty()) {
                    env["GEMINI_API_KEY"] = trimmedKey
                }
            }.start()

            process = proc
            writer = BufferedWriter(OutputStreamWriter(proc.outputStream, Charsets.UTF_8))

            stderrJob = scope.launch {
                runCatchingCancellable {
                    BufferedReader(InputStreamReader(proc.errorStream, Charsets.UTF_8)).use { br ->
                        var line = br.readLine()
                        while (line != null && isActive && processGeneration.get() == myGen) {
                            recordStderrLine(line)
                            line = br.readLine()
                        }
                    }
                }
            }

            stdoutJob = scope.launch {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { br ->
                        var line = br.readLine()
                        while (line != null && isActive && processGeneration.get() == myGen && process === proc) {
                            val trimmed = line.trim()
                            if (trimmed.startsWith("{")) {
                                handleIncomingJson(trimmed)
                            } else if (trimmed.isNotEmpty()) {
                                Logger.d(LOG_TAG, "stdout: $trimmed")
                            }
                            line = br.readLine()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    if (processGeneration.get() == myGen) {
                        Logger.w(LOG_TAG, "stdout reader ended: ${e.message}")
                    }
                } finally {
                    val exitCode = runCatchingCancellable { proc.waitFor() }.getOrDefault(-1)
                    if (processGeneration.get() == myGen && process === proc) {
                        process = null
                        failAllPending("ACP process exited (code=$exitCode)")
                        val tail = readStderrTail()
                        Logger.w(LOG_TAG, "ACP process exited code=$exitCode tail=$tail")
                        _events.emit(AcpEvent.ProcessExited(exitCode, tail))
                    }
                }
            }

            val initRes = request("initialize", AcpJsonCodec.buildInitializeParams(), timeoutMs = 20_000L)
            AcpJsonCodec.checkError(initRes)
            val result = initRes["result"] as? JsonObject
            agentVersion = result?.get("agentInfo")?.jsonObject
                ?.get("version")?.jsonPrimitive?.contentOrNull.orEmpty()
            Logger.i(LOG_TAG, "ACP initialized agentVersion=$agentVersion")
            Unit
        }.onFailure { error ->
            Logger.e(LOG_TAG, "ACP start failed: ${error.message}")
            if (processGeneration.get() == myGen) {
                stop()
            }
        }
    }

    suspend fun stop() {
        processGeneration.incrementAndGet()
        val proc = process
        process = null
        accountTierName = ""
        stdoutJob?.cancel()
        stderrJob?.cancel()
        writeMutex.withLock {
            runCatchingCancellable { writer?.close() }
            writer = null
        }
        runCatchingCancellable { proc?.inputStream?.close() }
        runCatchingCancellable { proc?.errorStream?.close() }
        runCatchingCancellable { proc?.destroy() }
        if (proc != null) {
            scope.launch {
                delay(400L)
                runCatchingCancellable { if (proc.isAlive) proc.destroyForcibly() }
            }
        }
        failAllPending("ACP stopped")
    }

    suspend fun authenticate(methodId: String = "oauth-personal"): Result<Unit> =
        runCatchingCancellable {
            val res = request(
                method = "authenticate",
                params = JsonObject(mapOf("methodId" to JsonPrimitive(methodId))),
                timeoutMs = AUTH_TIMEOUT_MS,
            )
            AcpJsonCodec.checkError(res)
        }

    suspend fun logout(): Result<Unit> = runCatchingCancellable {
        val res = request("logout", JsonObject(emptyMap()), timeoutMs = 15_000L)
        AcpJsonCodec.checkError(res)
        accountTierName = ""
    }

    suspend fun newSession(
        cwd: String,
        mcpServers: JsonArray,
    ): Result<AcpSessionOpenResult> = runCatchingCancellable {
        val params = JsonObject(
            mapOf(
                "cwd" to JsonPrimitive(cwd),
                "mcpServers" to mcpServers,
            ),
        )
        val res = request("session/new", params, timeoutMs = 25_000L)
        AcpJsonCodec.checkError(res)
        val result = res["result"] as? JsonObject ?: error("Empty session/new result")
        val sid = result["sessionId"]?.asStr()?.takeIf { it.isNotBlank() }
            ?: error("Missing sessionId")
        val tier = result["_meta"]?.asObj()
            ?.get("antigravity")?.asObj()
            ?.get("tier")?.asObj()
            ?.get("name")?.asStr()
            .orEmpty()
        if (tier.isNotBlank()) {
            accountTierName = tier
        }
        val options = AcpJsonCodec.parseConfigOptions(
            result["configOptions"]?.asArr(),
            result["modes"]?.asObj(),
        )
        AcpSessionOpenResult(sessionId = sid, configOptions = options, tierName = tier)
    }

    suspend fun loadSession(
        sessionId: String,
        cwd: String,
        mcpServers: JsonArray,
    ): Result<List<AcpConfigOption>> = runCatchingCancellable {
        val params = JsonObject(
            mapOf(
                "sessionId" to JsonPrimitive(sessionId),
                "cwd" to JsonPrimitive(cwd),
                "mcpServers" to mcpServers,
            ),
        )
        val res = request("session/load", params, timeoutMs = 25_000L)
        AcpJsonCodec.checkError(res)
        val result = res["result"] as? JsonObject ?: JsonObject(emptyMap())
        AcpJsonCodec.parseConfigOptions(result["configOptions"]?.asArr(), result["modes"]?.asObj())
    }

    suspend fun closeSession(sessionId: String): Result<Unit> = runCatchingCancellable {
        val res = request(
            "session/close",
            JsonObject(mapOf("sessionId" to JsonPrimitive(sessionId))),
            timeoutMs = 10_000L,
        )
        AcpJsonCodec.checkError(res)
    }

    suspend fun setConfigOption(
        sessionId: String,
        configId: String,
        value: String,
    ): Result<List<AcpConfigOption>> = runCatchingCancellable {
        val res = if (configId == "mode") {
            request(
                "session/set_mode",
                JsonObject(
                    mapOf(
                        "sessionId" to JsonPrimitive(sessionId),
                        "modeId" to JsonPrimitive(value),
                    ),
                ),
            )
        } else {
            request(
                "session/set_config_option",
                JsonObject(
                    mapOf(
                        "sessionId" to JsonPrimitive(sessionId),
                        "configId" to JsonPrimitive(configId),
                        "value" to JsonPrimitive(value),
                    ),
                ),
            )
        }
        AcpJsonCodec.checkError(res)
        val result = res["result"] as? JsonObject ?: JsonObject(emptyMap())
        AcpJsonCodec.parseConfigOptions(result["configOptions"]?.asArr(), result["modes"]?.asObj())
    }

    suspend fun sendPrompt(
        sessionId: String,
        text: String,
        images: List<ContentBlock.Image>,
        files: List<FileRef>,
    ): Result<AcpPromptResult> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val params = JsonObject(
                mapOf(
                    "sessionId" to JsonPrimitive(sessionId),
                    "prompt" to AcpJsonCodec.buildPromptBlocks(text, images, files),
                ),
            )
            val res = request("session/prompt", params, timeoutMs = PROMPT_TIMEOUT_MS)
            AcpJsonCodec.checkError(res)
            AcpJsonCodec.parsePromptResult(res)
        }
    }

    suspend fun cancelPrompt(sessionId: String) {
        sendNotification(
            "session/cancel",
            JsonObject(mapOf("sessionId" to JsonPrimitive(sessionId))),
        )
    }

    suspend fun respondPermission(rpcId: Long, optionId: String?) {
        sendRaw(AcpJsonCodec.buildPermissionResponse(rpcId, optionId))
    }

    private suspend fun request(
        method: String,
        params: JsonObject,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): JsonObject {
        val id = nextId.getAndIncrement()
        val deferred = CompletableDeferred<JsonObject>()
        pending[id] = deferred
        val payload = AcpJsonCodec.buildRpcRequest(id, method, params)
        return try {
            sendRaw(payload)
            withTimeout(timeoutMs) { deferred.await() }
        } finally {
            pending.remove(id)
        }
    }

    private suspend fun sendNotification(method: String, params: JsonObject) {
        runCatchingCancellable {
            sendRaw(AcpJsonCodec.buildRpcNotification(method, params))
        }
    }

    private suspend fun sendRaw(obj: JsonObject) = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            val out = writer ?: throw IllegalStateException("ACP process is not connected")
            out.write(obj.toString())
            out.newLine()
            out.flush()
        }
    }

    private suspend fun handleIncomingJson(raw: String) {
        val obj = runCatchingCancellable { json.parseToJsonElement(raw) as? JsonObject }
            .getOrNull() ?: return
        val idElement = obj["id"]
        val hasId = idElement != null && idElement !is JsonNull
        val method = obj["method"]?.asStr().orEmpty()

        if (hasId && method.isEmpty()) {
            val id = idElement.jsonPrimitive.longOrNull ?: return
            pending.remove(id)?.complete(obj)
            return
        }

        if (hasId && method.isNotEmpty()) {
            val rpcId = idElement.jsonPrimitive.longOrNull ?: return
            val params = obj["params"]?.asObj() ?: JsonObject(emptyMap())
            handleServerRequest(rpcId, method, params)
            return
        }

        if (method == "session/update") {
            val params = obj["params"]?.asObj() ?: return
            handleSessionUpdate(params)
        }
    }

    private suspend fun handleServerRequest(rpcId: Long, method: String, params: JsonObject) {
        when (method) {
            "session/request_permission" -> {
                _events.emit(AcpEvent.PermissionRequested(AcpJsonCodec.parsePermissionRequest(rpcId, params)))
            }

            "elicitation/create" -> sendRaw(AcpJsonCodec.buildDeclineElicitation(rpcId))

            else -> sendRaw(AcpJsonCodec.buildMethodNotFound(rpcId, method))
        }
    }

    private suspend fun handleSessionUpdate(params: JsonObject) {
        val sid = params["sessionId"]?.asStr().orEmpty()
        val update = params["update"]?.asObj() ?: params
        when (val kind = update["sessionUpdate"]?.asStr().orEmpty()) {
            "agent_message_chunk" -> {
                val txt = AcpJsonCodec.extractText(update["content"]?.asObj())
                if (txt.isNotEmpty()) _events.emit(AcpEvent.AgentTextChunk(sid, txt))
            }

            "agent_thought_chunk" -> {
                val txt = AcpJsonCodec.extractText(update["content"]?.asObj())
                if (txt.isNotEmpty()) _events.emit(AcpEvent.AgentThoughtChunk(sid, txt))
            }

            "tool_call", "tool_call_update" -> {
                _events.emit(
                    AcpEvent.ToolCallUpdate(
                        sessionId = sid,
                        isUpdate = kind == "tool_call_update",
                        call = AcpJsonCodec.parseToolCall(update),
                    ),
                )
            }

            "config_option_update" -> {
                val options = AcpJsonCodec.parseConfigOptions(update["configOptions"]?.asArr(), null)
                _events.emit(AcpEvent.ConfigOptionsUpdated(sid, options))
            }

            "usage_update" -> {
                val used = update["used"]?.jsonPrimitive?.longOrNull ?: -1L
                val size = update["size"]?.jsonPrimitive?.longOrNull ?: 0L
                if (used >= 0L) _events.emit(AcpEvent.UsageUpdated(sid, used, size))
            }
        }
    }

    private suspend fun recordStderrLine(line: String) {
        Logger.i(LOG_TAG, "stderr: $line")
        logMutex.withLock {
            if (stderrTail.size >= 30) stderrTail.removeFirst()
            stderrTail.addLast(line)
        }
        AUTH_URL_REGEX.find(line)?.value?.let { url ->
            Logger.i(LOG_TAG, "auth_url_detected=$url")
            _events.emit(AcpEvent.AuthUrlDetected(url))
        }
    }

    private suspend fun readStderrTail(): String = logMutex.withLock {
        stderrTail.takeLast(8).joinToString("\n")
    }

    private fun failAllPending(reason: String) {
        pending.keys.forEach { id ->
            pending.remove(id)?.completeExceptionally(IllegalStateException(reason))
        }
    }
}
