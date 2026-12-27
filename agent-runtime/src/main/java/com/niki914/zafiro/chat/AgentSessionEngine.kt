// githooks:ignore-file file-token-limit
package com.niki914.zafiro.chat

import com.niki914.logging.Logger
import com.niki914.okia.Okia
import com.niki914.okia.conversation.Conversation
import com.niki914.okia.conversation.SessionSnapshot
import com.niki914.okia.error.RetryPolicy
import com.niki914.okia.message.ContentBlock
import com.niki914.okia.message.Message
import com.niki914.okia.message.ThinkingLevel
import com.niki914.okia.message.contextTokens
import com.niki914.okia.tooling.ToolExposure
import com.niki914.okia.tooling.ToolRegistry
import com.niki914.zafiro.acp.AcpSessionBackend
import com.niki914.zafiro.acp.AcpSessionSupport
import com.niki914.zafiro.api.AgentControl
import com.niki914.zafiro.api.model.FileRef
import com.niki914.zafiro.api.model.SteeringMessage
import com.niki914.zafiro.api.telemetry.Metrics
import com.niki914.zafiro.chat.compaction.Compactor
import com.niki914.zafiro.chat.agentic.IngestedImage
import com.niki914.zafiro.chat.agentic.PromptComposer
import com.niki914.zafiro.chat.agentic.PromptComposerInput
import com.niki914.zafiro.chat.agentic.ToolManager
import com.niki914.zafiro.chat.agentic.buildin.impl.CodeModeBuiltin
import com.niki914.zafiro.chat.agentic.shell.TerminalSessionPool
import com.niki914.zafiro.settings.RuntimeEnvironment
import com.niki914.zafiro.settings.model.DEFAULT_CONTEXT_WINDOW_TOKENS
import com.niki914.zafiro.settings.model.LlmProtocol
import com.niki914.zafiro.settings.model.RuntimeLlmConfig
import com.niki914.zafiro.settings.model.RuntimeSkillMetadata
import com.niki914.zafiro.api.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

open class AgentSessionEngine {
    companion object {
        const val LOG_TAG = "niki914_zafiro_AgentSessionEngine"
        const val NO_IDLE_TIMEOUT_SECONDS = Long.MAX_VALUE / 1000

        // WHY: disable OkHttp readTimeout (0) so stalled streams are judged solely by the user-configured idleTimeoutSeconds.
        const val NO_READ_TIMEOUT_SECONDS = 0L
    }

    fun interface OkiaFactory {
        suspend fun create(
            protocol: LlmProtocol,
            restore: SessionSnapshot?,
            config: ResolvedLlmConfig,
        ): Okia
    }

    val tenantId: String = UUID.randomUUID().toString()

    var conversationIdProvider: (() -> String?)? = null
    var agentControlProvider: (() -> AgentControl?)? = null
    var steeringDrainProvider: (() -> SteeringMessage?)? = null

    private var runtimeState: RuntimeState? = null
    private var acpState: AcpRuntimeState? = null

    private val imageManager = ImageIngestionManager()
    private val toolSynchronizer = ToolRegistrySynchronizer(
        tenantId = tenantId,
        conversationIdProvider = { conversationIdProvider?.invoke() },
        agentControlProvider = { agentControlProvider?.invoke() },
    ) { runtimeState?.snapshot?.tools }
    private val prefixComposer = TurnPrefixComposer()
    internal val streamPipeline = LlmStreamPipeline()
    private val acpBackend = AcpSessionBackend(
        tenantId = tenantId,
        conversationIdProvider = { conversationIdProvider?.invoke() },
        agentControlProvider = { agentControlProvider?.invoke() },
        steeringDrainProvider = { steeringDrainProvider?.invoke() },
    )
    private val forwardScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var conversationForwardJob: Job? = null
    private var acpModeActive: Boolean = false
    private val conversationFlow = MutableStateFlow<Conversation?>(null)
    private val keepScreenOnFlow = MutableStateFlow(false)
    internal val steeringInjectionHook = SteeringInjectionHook(
        drainSteering = { steeringDrainProvider?.invoke() },
        currentChannel = { streamPipeline.currentChannel },
    )
    internal val sessionAssembler = OkiaSessionAssembler(
        toolRegistry = toolSynchronizer.toolRegistry,
        imageLoader = imageManager.imageLoader,
        ensureImageSaver = imageManager::ensureImageSaver,
        conversationIdProvider = { conversationIdProvider?.invoke() },
        onBeforeStop = { toolSynchronizer.codeModeRuntime.abortActive() },
        extraHooksProvider = { listOf(steeringInjectionHook) },
    )

    private val promptComposer = PromptComposer()
    private val toolManager = ToolManager()
    private val mcpRefreshScheduler =
        McpRefreshScheduler(CoroutineScope(SupervisorJob() + Dispatchers.IO))

    internal val toolRegistry: ToolRegistry get() = toolSynchronizer.toolRegistry

    var compactor: Compactor = Compactor(
        summaryGenerator = { systemPrompt, userPrompt ->
            generateSummary(systemPrompt, userPrompt)
        }
    )

    internal var okia: Okia?
        get() = sessionAssembler.activeSession
        set(value) {
            sessionAssembler.activeSession = value
        }

    internal var okiaFactory: OkiaFactory
        get() = sessionAssembler.okiaFactory
        set(value) {
            sessionAssembler.okiaFactory = value
        }

    val currentConversation: StateFlow<Conversation?> get() = conversationFlow.asStateFlow()
    val keepScreenOn: StateFlow<Boolean> get() = keepScreenOnFlow.asStateFlow()

    private val contextWindowFlow = MutableStateFlow(DEFAULT_CONTEXT_WINDOW_TOKENS)
    val contextWindowTokens: StateFlow<Long> = contextWindowFlow.asStateFlow()

    private val activeModelFlow = MutableStateFlow<String?>(null)
    val activeModel: StateFlow<String?> = activeModelFlow.asStateFlow()

    init {
        attachBackendForwarding(useAcp = false)
    }

    private fun attachBackendForwarding(useAcp: Boolean) {
        if (conversationForwardJob != null && acpModeActive == useAcp) return
        acpModeActive = useAcp
        conversationForwardJob?.cancel()
        conversationFlow.value = if (useAcp) {
            acpBackend.currentConversation.value
        } else {
            sessionAssembler.currentConversation.value
        }
        keepScreenOnFlow.value = if (useAcp) {
            acpBackend.turnActive.value
        } else {
            streamPipeline.turnActive.value
        }
        conversationForwardJob = forwardScope.launch {
            launch {
                val source = if (useAcp) {
                    acpBackend.currentConversation
                } else {
                    sessionAssembler.currentConversation
                }
                source.collect { conversationFlow.value = it }
            }
            launch {
                val source = if (useAcp) {
                    acpBackend.turnActive
                } else {
                    streamPipeline.turnActive
                }
                source.collect { keepScreenOnFlow.value = it }
            }
            if (useAcp) {
                launch {
                    acpBackend.contextWindowTokens.collect { contextWindowFlow.value = it }
                }
                launch {
                    acpBackend.activeModel.collect { activeModelFlow.value = it }
                }
            }
        }
    }

    @Volatile
    var boundConfigId: String = ""
        private set

    fun bindConfig(configId: String) {
        boundConfigId = configId
    }

    internal fun resetForTest() {
        sessionAssembler.resetForTest()
        runBlocking { acpBackend.close() }
        runtimeState = null
        acpState = null
        conversationFlow.value = null
        keepScreenOnFlow.value = false
        attachBackendForwarding(useAcp = false)
        toolSynchronizer.reset()
        mcpRefreshScheduler.reset()
        prefixComposer.reset()
        contextWindowFlow.value = DEFAULT_CONTEXT_WINDOW_TOKENS
        activeModelFlow.value = null
        boundConfigId = ""
        compactor = Compactor(
            summaryGenerator = { systemPrompt, userPrompt ->
                generateSummary(systemPrompt, userPrompt)
            }
        )
    }

    private val refreshMutex = Mutex()

    suspend fun warmup() {
        if (runtimeState == null) {
            runCatchingCancellable {
                refresh()
            }.onFailure { throwable ->
                Logger.d(LOG_TAG, "warmup skipped or failed: ${throwable.message}")
            }
        }
    }

    suspend fun refresh(restore: SessionSnapshot? = null): LlmRuntimeSnapshot = refreshMutex.withLock {
        val refreshStartedAtMs = System.currentTimeMillis()
        val gateway = RuntimeEnvironment.awaitSettingsGateway()
        val llmConfig = gateway.readLlmConfig(configId = boundConfigId.takeIf { it.isNotBlank() })
        if (restore == null) {
            sessionAssembler.validateLlmConfig(llmConfig)
        }
        contextWindowFlow.value = llmConfig.contextWindowTokens
        activeModelFlow.value = llmConfig.model.trim().takeIf { it.isNotEmpty() }
        compactor.thresholdRatio = llmConfig.compactionThresholdPercent / 100f
        Logger.i(
            LOG_TAG,
            "config read provider=${llmConfig.provider} model=${llmConfig.model} " +
                    "maxTokens=${llmConfig.maxTokens} contextWindow=${llmConfig.contextWindowTokens} " +
                    "hasApiKey=${llmConfig.apiKey.isNotBlank()} hasProxy=${llmConfig.proxy.isNotBlank()}"
        )
        val protocol = LlmProtocol.fromWire(llmConfig.protocol)
        if (protocol.isAcp) {
            val enabledSkills = gateway.listEnabledSkills()
            sessionAssembler.closeSession()
            runtimeState = null
            if (restore != null) {
                acpBackend.openSnapshot(restore)
            }
            attachBackendForwarding(useAcp = true)
            conversationFlow.value = acpBackend.currentConversation.value
            val snapshot = AcpSessionSupport.buildRuntimeSnapshot(llmConfig)
            acpState = AcpRuntimeState(
                snapshot = snapshot,
                llmConfig = llmConfig,
                enabledSkills = enabledSkills,
            )
            Logger.i(
                LOG_TAG,
                "refresh done protocol=antigravity-acp elapsedMs=${System.currentTimeMillis() - refreshStartedAtMs} " +
                        "model=${llmConfig.model}"
            )
            return@withLock snapshot
        }
        if (acpState != null) {
            acpBackend.close()
            acpState = null
        }
        attachBackendForwarding(useAcp = false)
        val runtimeMcpServers = runCatchingCancellable {
            gateway.listMcpServers()
        }.onFailure {
            Logger.w(LOG_TAG, "listMcpServers failed: ${it.message}", it)
        }.getOrDefault(emptyList())
        val customPyTools = runCatchingCancellable {
            gateway.listCustomPyTools()
        }.onFailure {
            Logger.w(LOG_TAG, "listCustomPyTools failed: ${it.message}", it)
        }.getOrDefault(emptyList())
        val builtinSettings = runCatchingCancellable {
            gateway.listBuiltinToolSettings()
        }.onFailure {
            Logger.w(LOG_TAG, "listBuiltinToolSettings failed: ${it.message}", it)
        }.getOrDefault(emptyList())
        val enabledSkills = gateway.listEnabledSkills()
        val resolvedTools = toolManager.resolve(
            customPyTools = customPyTools,
            mcpServers = runtimeMcpServers,
            builtinSettings = builtinSettings,
        )
        Logger.i(
            LOG_TAG,
            "tools resolved builtin=${resolvedTools.builtinTools.size} " +
                    "py=${resolvedTools.customPyTools.size} " +
                    "mcpServers=${resolvedTools.mcpServers.size}"
        )
        val configWithoutRuntimePrompt = ResolvedLlmConfig(
            endpoint = llmConfig.endpoint,
            apiKey = llmConfig.apiKey,
            model = llmConfig.model,
            baseSystemPrompt = llmConfig.prompt,
            finalSystemPrompt = llmConfig.prompt,
            proxy = llmConfig.proxy,
            supportsImages = llmConfig.supportsImages,
            idleTimeoutSeconds = llmConfig.idleTimeoutSeconds,
            retryMaxAttempts = llmConfig.retryMaxAttempts,
            maxTokens = llmConfig.maxTokens,
            thinkingLevel = llmConfig.thinkingLevel.takeIf(String::isNotBlank)
                ?.let(ThinkingLevel::fromWire),
            repetitionSensitivity = llmConfig.repetitionSensitivity,
            headers = llmConfig.headers,
        )

        val codeModeEnabled = resolvedTools.builtinTools.any { it.name == CodeModeBuiltin.NAME }
        val mcpExposure = if (codeModeEnabled) ToolExposure.Collapsed else ToolExposure.Direct

        val previousSession = runtimeState?.okia
        val activeSession = sessionAssembler.obtainSession(
            protocol = protocol,
            config = configWithoutRuntimePrompt,
            restore = restore,
            forceNew = restore != null,
        )
        val resolvedEndpoint = configWithoutRuntimePrompt.endpoint.ifBlank {
            sessionAssembler.protocolDefaultEndpointFallback(protocol)
        }
        activeSession.update {
            endpoint = resolvedEndpoint
            apiKey = configWithoutRuntimePrompt.apiKey
            model = configWithoutRuntimePrompt.model
            idleTimeoutSeconds = configWithoutRuntimePrompt.idleTimeoutSeconds
                ?: NO_IDLE_TIMEOUT_SECONDS
            readTimeoutSeconds = NO_READ_TIMEOUT_SECONDS
            retryPolicy = RetryPolicy(maxAttempts = configWithoutRuntimePrompt.retryMaxAttempts)
            maxTokens = configWithoutRuntimePrompt.maxTokens
            thinkingLevel = configWithoutRuntimePrompt.thinkingLevel
            repetitionConfig = configWithoutRuntimePrompt.repetitionSensitivity.toRepetitionConfig()
            proxy = configWithoutRuntimePrompt.proxy
            headers = sessionAssembler.effectiveHeaders(resolvedEndpoint, configWithoutRuntimePrompt.headers)
            supportsImages =
                sessionAssembler.isImageSupported(configWithoutRuntimePrompt.supportsImages)
            mcpServers = toolSynchronizer.toOkiaMcpServers(resolvedTools.mcpServers)
            mcpToolExposure = mcpExposure
        }
        toolSynchronizer.syncLocalTools(resolvedTools)
        toolSynchronizer.syncMcpToolExposure(mcpExposure)
        val mcpSignature = toolSynchronizer.mcpServersSignature(resolvedTools.mcpServers)
        mcpRefreshScheduler.schedule(
            activeSession,
            mcpSignature,
            force = activeSession !== previousSession || restore != null,
        )
        val prompt = promptComposer.compose(
            PromptComposerInput(
                additionalInstructions = llmConfig.prompt,
                memoryItems = PromptComposer.buildMemoryItems(llmConfig),
                tools = resolvedTools,
                enabledSkills = enabledSkills,
                sandboxPaths = imageManager.sandboxPaths(),
            )
        )
        val finalConfig =
            configWithoutRuntimePrompt.copy(finalSystemPrompt = prompt.finalSystemPrompt)

        return@withLock LlmRuntimeSnapshot(finalConfig, resolvedTools, prompt).also { snapshot ->
            runtimeState = RuntimeState(
                snapshot = snapshot,
                okia = activeSession,
                sessionProtocol = protocol,
            )
            Logger.i(
                LOG_TAG,
                "refresh done elapsedMs=${System.currentTimeMillis() - refreshStartedAtMs} " +
                        "model=${snapshot.config.model}"
            )
        }
    }

    suspend fun snapshot(): LlmRuntimeSnapshot? = runtimeState?.snapshot ?: acpState?.snapshot

    open suspend fun ensureSession(): String {
        if (okia == null && acpState == null) {
            refresh()
        }
        val activeAcp = acpState
        if (activeAcp != null) {
            val sid = acpBackend.ensureSession(activeAcp.llmConfig, activeAcp.enabledSkills)
            conversationFlow.value = acpBackend.currentConversation.value
            return sid
        }
        return okia?.conversation?.value?.id
            ?: error("session not available")
    }

    suspend fun openSession(restore: SessionSnapshot) {
        val startedAtMs = System.currentTimeMillis()
        prefixComposer.reset()
        Logger.i(
            LOG_TAG,
            "open session id=${restore.id} entries=${restore.entries.size} started"
        )
        refresh(restore = restore)
        Logger.i(
            LOG_TAG,
            "open session done id=${restore.id} " +
                    "elapsedMs=${System.currentTimeMillis() - startedAtMs}"
        )
    }

    open fun stream(
        query: String,
        images: List<ContentBlock.Image> = emptyList(),
        files: List<FileRef> = emptyList(),
    ): Flow<LlmStreamEvent> = channelFlow {
        try {
            val refreshFailure = try {
                refresh()
                null
            } catch (throwable: Throwable) {
                if (throwable is CancellationException) {
                    throw throwable
                }
                throwable
            }
            val activeAcp = acpState
            if (activeAcp != null) {
                acpBackend.stream(
                    query = query,
                    images = images,
                    files = files,
                    config = activeAcp.llmConfig,
                    enabledSkills = activeAcp.enabledSkills,
                    channel = this,
                )
                return@channelFlow
            }
            val state = runtimeState ?: run {
                val throwable = refreshFailure
                val code = throwable?.toUserErrorCode()
                val message = throwable?.message?.trim()?.ifEmpty { null }
                if (throwable != null) {
                    Logger.e(
                        LOG_TAG,
                        "refresh failed errorType=${throwable.eventTypeName()} message=$message"
                    )
                }
                send(
                    LlmStreamEvent.Error(
                        message = message,
                        throwable = throwable,
                        code = code,
                    )
                )
                return@channelFlow
            }
            Logger.i(
                LOG_TAG,
                "refresh ok model=${state.snapshot.config.model} " +
                        "builtin=${state.snapshot.tools.builtinTools.size} " +
                        "py=${state.snapshot.tools.customPyTools.size} " +
                        "mcp=${state.snapshot.tools.mcpServers.size}"
            )

            val notifications = TerminalSessionPool.drainPendingNotifications()
            val mcpNotice = prefixComposer.mcpNotice(state.okia)
            val codemodeNotice = prefixComposer.codemodeNamespaceNotice(
                codeModeEnabled = toolSynchronizer.isCodeModeEnabled(state.snapshot.tools),
                tools = state.snapshot.tools,
            )
            val injection = prefixComposer.buildInjectionPrefixes(
                files = files,
                mcpNotice = mcpNotice,
                notifications = notifications,
                codemodeNotice = codemodeNotice,
            )
            if (injection != null) {
                Logger.i(
                    LOG_TAG,
                    "prefixes injected files=${files.size} mcp=${mcpNotice != null} " +
                            "notifications=${notifications.size} " +
                            "chars=${injection.length}"
                )
            }
            val effectiveQuery = if (injection != null) {
                injection + "\n\n" + query
            } else {
                query
            }

            val currentSession = state.okia
            val contextTokens = contextTokensOf(currentSession.conversation.value) ?: 0L
            val contextWindow = contextWindowTokens.value
            val autoCompacted = compactor.compact(
                session = currentSession,
                force = false,
                contextTokens = contextTokens,
                contextWindow = contextWindow,
            )
            if (autoCompacted) {
                Metrics.chatCompact("auto")
            }

            streamPipeline.execute(
                session = state.okia,
                query = effectiveQuery,
                images = images,
                systemPrompt = state.snapshot.config.finalSystemPrompt,
                channel = this,
            )
        } catch (throwable: Throwable) {
            if (throwable is CancellationException) {
                throw throwable
            }
            Logger.e(
                LOG_TAG,
                "stream error stage=outer code=${throwable.toUserErrorCode()} " +
                        "errorType=${throwable.eventTypeName()} " +
                        "message=${throwable.message}"
            )
            send(
                LlmStreamEvent.Error(
                    message = throwable.message?.trim()?.ifEmpty { null },
                    throwable = throwable,
                    code = throwable.toUserErrorCode(),
                )
            )
        }
    }.flowOn(Dispatchers.IO)

    suspend fun closeSession() {
        Logger.i(LOG_TAG, "close session requested tenantId=$tenantId")
        toolSynchronizer.codeModeRuntime.reset()
        TerminalSessionPool.closeTenantSessions(tenantId)
        sessionAssembler.closeSession()
        acpBackend.close()
        prefixComposer.reset()
        runtimeState = null
        acpState = null
        conversationFlow.value = null
        keepScreenOnFlow.value = false
        boundConfigId = ""
        Logger.i(LOG_TAG, "close session done")
    }

    suspend fun resetConversation() {
        Logger.i(LOG_TAG, "reset conversation requested")
        toolSynchronizer.codeModeRuntime.reset()
        sessionAssembler.resetConversation()
        acpBackend.close()
        prefixComposer.reset()
        runtimeState = null
        acpState = null
        conversationFlow.value = null
        keepScreenOnFlow.value = false
        activeModelFlow.value = null
        boundConfigId = ""
        Logger.i(LOG_TAG, "reset conversation done")
    }

    suspend fun stopCurrentRound() {
        Logger.i(LOG_TAG, "stop round requested")
        if (acpState != null) {
            acpBackend.stopCurrentRound()
        } else {
            sessionAssembler.stopCurrentRound()
        }
        Logger.i(LOG_TAG, "stop round done")
    }

    suspend fun ingestUserImage(uriString: String): IngestedImage? =
        imageManager.ingestUserImage(uriString)

    suspend fun compact(force: Boolean = false): Boolean {
        val activeAcp = acpState
        if (activeAcp != null) {
            return acpBackend.compact(activeAcp.llmConfig, activeAcp.enabledSkills)
        }
        val session = okia ?: run {
            refresh()
            okia
        } ?: return false
        val state = runtimeState ?: run {
            refresh()
            runtimeState
        } ?: return false
        val contextTokens = contextTokensOf(session.conversation.value) ?: 0L
        val contextWindow = contextWindowTokens.value
        return compactor.compact(
            session = session,
            force = force,
            contextTokens = contextTokens,
            contextWindow = contextWindow,
        )
    }

    private suspend fun generateSummary(systemPrompt: String, userPrompt: String): String {
        val state = runtimeState ?: run {
            refresh()
            runtimeState
        } ?: return ""
        val protocol = state.sessionProtocol ?: LlmProtocol.Default
        return sessionAssembler.generateSummary(
            protocol = protocol,
            config = state.snapshot.config,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
        )
    }

    private fun contextTokensOf(conversation: Conversation?): Long? {
        conversation?.live?.usage?.contextTokens?.let { return it }
        return conversation?.history?.asReversed()?.firstNotNullOfOrNull { entry ->
            (entry.message as? Message.Assistant)?.message?.usage?.contextTokens
        }
    }

    fun classifyToolForTelemetry(toolName: String): String =
        toolSynchronizer.classifyToolForTelemetry(toolName)

    internal fun validateLlmConfig(config: RuntimeLlmConfig) =
        sessionAssembler.validateLlmConfig(config)

    private data class RuntimeState(
        val snapshot: LlmRuntimeSnapshot,
        val okia: Okia,
        val sessionProtocol: LlmProtocol?,
    )

    private data class AcpRuntimeState(
        val snapshot: LlmRuntimeSnapshot,
        val llmConfig: RuntimeLlmConfig,
        val enabledSkills: List<RuntimeSkillMetadata>,
    )
}
