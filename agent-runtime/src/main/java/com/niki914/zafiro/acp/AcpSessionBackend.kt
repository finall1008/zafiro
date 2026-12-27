package com.niki914.zafiro.acp

import com.niki914.logging.Logger
import com.niki914.okia.conversation.Conversation
import com.niki914.okia.conversation.MessageEntry
import com.niki914.okia.conversation.SessionSnapshot
import com.niki914.okia.message.AssistantMessage
import com.niki914.okia.message.ContentBlock
import com.niki914.okia.message.ToolCallOutcome
import com.niki914.okia.message.Usage
import com.niki914.zafiro.api.AgentControl
import com.niki914.zafiro.api.model.FileRef
import com.niki914.zafiro.api.util.runCatchingCancellable
import com.niki914.zafiro.chat.LlmStreamEvent
import com.niki914.zafiro.settings.model.DEFAULT_CONTEXT_WINDOW_TOKENS
import com.niki914.zafiro.settings.model.RuntimeLlmConfig
import com.niki914.zafiro.settings.model.RuntimeSkillMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class AcpSessionBackend(
    private val tenantId: String,
    private val conversationIdProvider: () -> String?,
    private val agentControlProvider: () -> AgentControl?,
) {
    private companion object {
        const val LOG_TAG = "niki914_zafiro_AcpSessionBackend"
    }

    private val sessionMutex = Mutex()
    private val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _currentConversation = MutableStateFlow<Conversation?>(null)
    val currentConversation: StateFlow<Conversation?> = _currentConversation.asStateFlow()

    private val _contextWindowTokens = MutableStateFlow(DEFAULT_CONTEXT_WINDOW_TOKENS)
    val contextWindowTokens: StateFlow<Long> = _contextWindowTokens.asStateFlow()

    private val _activeModel = MutableStateFlow<String?>(null)
    val activeModel: StateFlow<String?> = _activeModel.asStateFlow()

    private val _turnActive = MutableStateFlow(false)
    val turnActive: StateFlow<Boolean> = _turnActive.asStateFlow()

    @Volatile
    private var acpSessionId: String? = null

    @Volatile
    private var sessionLoadedInDaemon: Boolean = false

    private var historyEntries: MutableList<MessageEntry> = mutableListOf()
    private var configOptions: List<AcpConfigOption> = emptyList()
    private var activeClient: AcpProcessClient? = null

    fun openSnapshot(restore: SessionSnapshot) {
        val projected = AcpSessionSupport.projectSnapshotEntries(restore)
        historyEntries = projected.toMutableList()
        acpSessionId = restore.id
        sessionLoadedInDaemon = false
        _currentConversation.value = Conversation(
            id = restore.id,
            leafId = projected.lastOrNull()?.id ?: restore.leafId,
            history = projected,
        )
    }

    suspend fun ensureSession(
        config: RuntimeLlmConfig,
        enabledSkills: List<RuntimeSkillMetadata>,
    ): String = sessionMutex.withLock {
        val ctx = AcpRuntimeManager.context()
        val bridge = AcpRuntimeManager.internalMcpBridge
        bridge.registerSession(
            AcpMcpSessionBinding(
                tenantId = tenantId,
                conversationIdProvider = { conversationIdProvider() ?: acpSessionId },
                agentControlProvider = agentControlProvider,
            ),
        )
        AcpKernelManager.syncAgentsGuide(
            context = ctx,
            customPrompt = config.prompt,
            memories = config.memories,
            enabledSkills = enabledSkills,
            exposedToolNames = bridge.resolveExposedToolNames(),
        )
        val client = AcpRuntimeManager.ensureClientReady(config.proxy, config.apiKey).getOrThrow()
        if (activeClient !== client) {
            sessionLoadedInDaemon = false
            activeClient = client
        }
        val cwd = AcpKernelManager.workspaceDir(ctx).apply { mkdirs() }.absolutePath
        val mcpServers = bridge.buildMcpServersJson(tenantId)

        val existingId = acpSessionId
        if (existingId != null && sessionLoadedInDaemon) {
            applyConfigSelection(client, existingId, config)
            return@withLock existingId
        }
        if (existingId != null) {
            val loaded = client.loadSession(existingId, cwd, mcpServers)
            loaded.onSuccess { opts ->
                configOptions = opts
                AcpRuntimeManager.updateConfigOptions(opts)
                sessionLoadedInDaemon = true
                applyConfigSelection(client, existingId, config)
                return@withLock existingId
            }.onFailure { err ->
                if (AcpSessionSupport.isAuthRequiredError(err)) throw err
                Logger.w(LOG_TAG, "loadSession failed id=$existingId, opening fresh session: ${err.message}")
            }
        }
        val opened = client.newSession(cwd, mcpServers).getOrThrow()
        val sid = opened.sessionId
        acpSessionId = sid
        sessionLoadedInDaemon = true
        configOptions = opened.configOptions
        AcpRuntimeManager.updateConfigOptions(opened.configOptions)
        applyConfigSelection(client, sid, config)
        if (_currentConversation.value == null) {
            _currentConversation.value = Conversation(
                id = sid,
                leafId = historyEntries.lastOrNull()?.id,
                history = historyEntries.toList(),
            )
        }
        sid
    }

    suspend fun stream(
        query: String,
        images: List<ContentBlock.Image>,
        files: List<FileRef>,
        config: RuntimeLlmConfig,
        enabledSkills: List<RuntimeSkillMetadata>,
        channel: SendChannel<LlmStreamEvent>,
    ) {
        _turnActive.value = true
        var eventJob: Job? = null
        val turnBlocks = mutableListOf<ContentBlock>()
        val toolOutcomes = linkedMapOf<String, Pair<String, ToolCallOutcome>>()
        val recordedToolIndex = HashMap<String, Int>()
        val toolStates = linkedMapOf<String, AcpToolCallInfo>()
        var openThinkingId: Int? = null
        var thinkingCounter = 0
        val thoughtBuffer = StringBuilder()
        val textBuffer = StringBuilder()
        var textSegmentStarted = false
        var latestUsage: Usage? = null
        var completedOk = false

        suspend fun flushThinking() {
            val id = openThinkingId
            val full = thoughtBuffer.toString().trim()
            if (id != null && full.isNotEmpty()) {
                channel.send(LlmStreamEvent.ThinkingEnded(id = id, text = full))
                turnBlocks += ContentBlock.Thinking(text = full)
            }
            thoughtBuffer.clear()
            openThinkingId = null
        }

        suspend fun flushText() {
            val full = textBuffer.toString()
            if (full.isNotEmpty()) {
                turnBlocks += ContentBlock.Text(text = full)
            }
            textBuffer.clear()
            textSegmentStarted = false
        }

        try {
            val sid = ensureSession(config, enabledSkills)
            val client = activeClient ?: error("ACP client unavailable")
            channel.send(LlmStreamEvent.RoundStarted)

            val eventMutex = Mutex()
            eventJob = collectorScope.launch {
                client.events.collect { event ->
                    when (event) {
                        is AcpEvent.AgentThoughtChunk -> {
                            if (event.sessionId != sid) return@collect
                            eventMutex.withLock {
                                flushText()
                                thoughtBuffer.append(event.text)
                                val trimmed = thoughtBuffer.toString().trimStart()
                                if (trimmed.isNotEmpty()) {
                                    val id = openThinkingId ?: (++thinkingCounter).also { openThinkingId = it }
                                    channel.send(LlmStreamEvent.ThinkingStarted(id, trimmed))
                                }
                            }
                        }

                        is AcpEvent.AgentTextChunk -> {
                            if (event.sessionId != sid) return@collect
                            eventMutex.withLock {
                                flushThinking()
                                val isStart = !textSegmentStarted
                                textSegmentStarted = true
                                textBuffer.append(event.text)
                                channel.send(LlmStreamEvent.TextDelta(event.text, textBuffer.toString(), isSegmentStart = isStart))
                            }
                        }

                        is AcpEvent.ToolCallUpdate -> {
                            if (event.sessionId != sid) return@collect
                            eventMutex.withLock {
                                flushThinking()
                                flushText()
                                val merged = AcpSessionSupport.mergeToolCall(toolStates[event.call.toolCallId], event.call)
                                val callId = merged.toolCallId.ifBlank { "acp_tool_${toolStates.size + 1}" }
                                toolStates[callId] = merged
                                val statusObj = AcpSessionSupport.toToolCallStatus(callId, merged)
                                val block = ContentBlock.ToolCall(
                                    id = callId,
                                    name = statusObj.name,
                                    argumentsJson = statusObj.argumentsJson.orEmpty().ifBlank { "{}" },
                                )
                                val existingIdx = recordedToolIndex[callId]
                                if (existingIdx == null) {
                                    recordedToolIndex[callId] = turnBlocks.size
                                    turnBlocks += block
                                } else {
                                    turnBlocks[existingIdx] = block
                                }
                                when (merged.status.lowercase()) {
                                    "completed", "succeeded", "success" -> {
                                        val out = merged.outputText.ifBlank { null }
                                        toolOutcomes[callId] = statusObj.name to ToolCallOutcome.Success(out.orEmpty())
                                        channel.send(LlmStreamEvent.ToolSucceeded(statusObj, outputText = out))
                                    }

                                    "failed", "error", "cancelled", "canceled" -> {
                                        val out = merged.outputText.ifBlank { null }
                                        val msg = out?.lineSequence()?.firstOrNull()?.take(160)
                                            ?: merged.status.ifBlank { "Tool failed" }
                                        toolOutcomes[callId] = statusObj.name to ToolCallOutcome.Failure(msg, out)
                                        channel.send(LlmStreamEvent.ToolFailed(statusObj, msg, resultText = out))
                                    }

                                    else -> channel.send(LlmStreamEvent.ToolRunning(statusObj))
                                }
                            }
                        }

                        is AcpEvent.UsageUpdated -> {
                            if (event.sessionId != sid) return@collect
                            if (event.maxTokens > 0L) _contextWindowTokens.value = event.maxTokens
                            latestUsage = Usage(inputTokens = event.usedTokens)
                            emitLiveUsage(sid, latestUsage)
                        }

                        is AcpEvent.ConfigOptionsUpdated -> {
                            if (event.sessionId != sid) return@collect
                            configOptions = event.options
                            AcpRuntimeManager.updateConfigOptions(event.options)
                        }

                        is AcpEvent.PermissionRequested -> {
                            if (event.request.sessionId != sid) return@collect
                            handlePermissionRequest(client, event.request)
                        }

                        is AcpEvent.AuthUrlDetected,
                        is AcpEvent.ProcessExited,
                        -> Unit
                    }
                }
            }

            val promptResult = client.sendPrompt(sid, query, images, files)
            // WHY: give stdout collector a brief window to drain trailing session/update chunks emitted right before the prompt response.
            delay(80L)
            eventJob.cancel()
            eventMutex.withLock {
                flushThinking()
                flushText()
            }

            promptResult.fold(
                onSuccess = { res ->
                    if (res.totalTokens > 0L || res.inputTokens > 0L) {
                        latestUsage = Usage(
                            inputTokens = res.inputTokens,
                            outputTokens = res.outputTokens,
                            cacheReadTokens = res.cachedReadTokens,
                        )
                    }
                    commitTurnToHistory(
                        conversationId = conversationIdProvider() ?: sid,
                        query = query,
                        images = images,
                        files = files,
                        assistantBlocks = turnBlocks,
                        toolOutcomes = toolOutcomes,
                        usage = latestUsage,
                    )
                    completedOk = true
                    channel.send(LlmStreamEvent.Completed)
                },
                onFailure = { throwable ->
                    if (throwable is CancellationException) throw throwable
                    if (turnBlocks.isNotEmpty()) {
                        commitTurnToHistory(
                            conversationId = conversationIdProvider() ?: sid,
                            query = query,
                            images = images,
                            files = files,
                            assistantBlocks = turnBlocks,
                            toolOutcomes = toolOutcomes,
                            usage = latestUsage,
                        )
                    }
                    emitOuterFailure(throwable, channel)
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (throwable: IllegalStateException) {
            emitOuterFailure(throwable, channel)
        } catch (throwable: AcpRpcException) {
            emitOuterFailure(throwable, channel)
        } finally {
            eventJob?.cancel()
            if (!completedOk) emitLiveUsage(conversationIdProvider() ?: acpSessionId, null)
            _turnActive.value = false
        }
    }

    suspend fun stopCurrentRound() {
        val sid = acpSessionId ?: return
        val client = activeClient ?: return
        runCatchingCancellable { client.cancelPrompt(sid) }
    }

    suspend fun compact(
        config: RuntimeLlmConfig,
        enabledSkills: List<RuntimeSkillMetadata>,
    ): Boolean {
        val sid = acpSessionId ?: return false
        val client = activeClient ?: return false
        return runCatchingCancellable {
            ensureSession(config, enabledSkills)
            client.sendPrompt(sid, "/compact", emptyList(), emptyList()).isSuccess
        }.getOrDefault(false)
    }

    suspend fun close() {
        AcpRuntimeManager.internalMcpBridge.unregisterSession(tenantId)
        val sid = acpSessionId
        val client = activeClient
        if (sid != null && sessionLoadedInDaemon && client != null && client.isAlive) {
            runCatchingCancellable { client.closeSession(sid) }
        }
        acpSessionId = null
        sessionLoadedInDaemon = false
        activeClient = null
        historyEntries.clear()
        _currentConversation.value = null
        _activeModel.value = null
    }

    private suspend fun applyConfigSelection(
        client: AcpProcessClient,
        sessionId: String,
        config: RuntimeLlmConfig,
    ) {
        val (updated, activeModel) = AcpSessionSupport.applyConfigSelection(
            client = client,
            sessionId = sessionId,
            currentOptions = configOptions,
            config = config,
            onOptionsUpdated = { AcpRuntimeManager.updateConfigOptions(it) },
        )
        configOptions = updated
        _activeModel.value = activeModel
    }

    private suspend fun handlePermissionRequest(client: AcpProcessClient, request: AcpPermissionRequest) {
        val selectedId = AcpSessionSupport.resolvePermissionOptionId(agentControlProvider(), request)
        client.respondPermission(request.rpcId, selectedId)
    }

    private suspend fun emitOuterFailure(throwable: Throwable, channel: SendChannel<LlmStreamEvent>) {
        val code = AcpSessionSupport.classifyError(throwable)
        Logger.e(LOG_TAG, "ACP stream error code=$code message=${throwable.message}")
        channel.send(
            LlmStreamEvent.Error(
                message = throwable.message?.trim()?.ifEmpty { null },
                throwable = throwable,
                code = code,
            ),
        )
    }

    private fun emitLiveUsage(conversationId: String?, usage: Usage?) {
        val id = conversationId ?: return
        val current = _currentConversation.value ?: Conversation(
            id = id,
            leafId = historyEntries.lastOrNull()?.id,
            history = historyEntries.toList(),
        )
        _currentConversation.value = current.copy(
            live = usage?.let { AssistantMessage(content = emptyList(), usage = it) },
        )
    }

    private fun commitTurnToHistory(
        conversationId: String,
        query: String,
        images: List<ContentBlock.Image>,
        files: List<FileRef>,
        assistantBlocks: List<ContentBlock>,
        toolOutcomes: Map<String, Pair<String, ToolCallOutcome>>,
        usage: Usage?,
    ) {
        historyEntries += AcpSessionSupport.buildTurnHistoryEntries(
            query = query,
            images = images,
            files = files,
            assistantBlocks = assistantBlocks,
            toolOutcomes = toolOutcomes,
            usage = usage,
            responseModel = _activeModel.value,
        )
        _currentConversation.value = Conversation(
            id = conversationId,
            leafId = historyEntries.lastOrNull()?.id,
            history = historyEntries.toList(),
            live = null,
        )
    }
}
