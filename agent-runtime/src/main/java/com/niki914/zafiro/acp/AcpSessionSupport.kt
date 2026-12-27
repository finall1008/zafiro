package com.niki914.zafiro.acp

import com.niki914.logging.Logger
import com.niki914.okia.conversation.MessageEntry
import com.niki914.okia.conversation.SessionSnapshot
import com.niki914.okia.message.AssistantMessage
import com.niki914.okia.message.ContentBlock
import com.niki914.okia.message.Message
import com.niki914.okia.message.StopReason
import com.niki914.okia.message.ThinkingLevel
import com.niki914.okia.message.ToolCallOutcome
import com.niki914.okia.message.Usage
import com.niki914.zafiro.acp.AcpJsonCodec.asObj
import com.niki914.zafiro.acp.AcpJsonCodec.asStr
import com.niki914.zafiro.api.AgentControl
import com.niki914.zafiro.api.model.ApprovalDecision
import com.niki914.zafiro.api.model.ApprovalRequest
import com.niki914.zafiro.api.model.FileRef
import com.niki914.zafiro.api.text.FilesBlock
import com.niki914.zafiro.api.util.runCatchingCancellable
import com.niki914.zafiro.chat.LlmErrorCode
import com.niki914.zafiro.chat.LlmRuntimeSnapshot
import com.niki914.zafiro.chat.ResolvedLlmConfig
import com.niki914.zafiro.chat.ResolvedTools
import com.niki914.zafiro.chat.ToolCallKind
import com.niki914.zafiro.chat.ToolCallStatus
import com.niki914.zafiro.chat.agentic.PromptComposeResult
import com.niki914.zafiro.settings.model.RuntimeLlmConfig
import kotlinx.serialization.json.Json
import java.util.UUID

internal object AcpSessionSupport {
    private const val LOG_TAG = "niki914_zafiro_AcpSessionSupport"

    fun buildRuntimeSnapshot(llmConfig: RuntimeLlmConfig): LlmRuntimeSnapshot {
        val resolvedConfig = ResolvedLlmConfig(
            endpoint = llmConfig.endpoint,
            apiKey = llmConfig.apiKey,
            model = llmConfig.model,
            baseSystemPrompt = llmConfig.prompt,
            finalSystemPrompt = llmConfig.prompt,
            proxy = llmConfig.proxy,
            supportsImages = true,
            idleTimeoutSeconds = llmConfig.idleTimeoutSeconds,
            retryMaxAttempts = llmConfig.retryMaxAttempts,
            maxTokens = llmConfig.maxTokens,
            thinkingLevel = llmConfig.thinkingLevel.takeIf(String::isNotBlank)
                ?.let(ThinkingLevel::fromWire),
            repetitionSensitivity = llmConfig.repetitionSensitivity,
            headers = llmConfig.headers,
        )
        return LlmRuntimeSnapshot(
            config = resolvedConfig,
            tools = ResolvedTools(),
            prompt = PromptComposeResult(llmConfig.prompt),
        )
    }

    fun resolveModelOptionTarget(
        options: List<AcpConfigOption>,
        desiredModel: String,
    ): Pair<AcpConfigOption, String?>? {
        val modelOpt = options.firstOrNull {
            it.category.equals("model", ignoreCase = true) || it.id.equals("model", ignoreCase = true)
        } ?: return null
        val trimmed = desiredModel.trim()
        val matched = trimmed.takeIf { it.isNotEmpty() }?.let { desired ->
            modelOpt.choices.firstOrNull {
                it.value.equals(desired, ignoreCase = true) || it.name.equals(desired, ignoreCase = true)
            }
        }
        return modelOpt to (matched?.value ?: trimmed.takeIf { it.isNotEmpty() })
    }

    fun resolveThinkingOptionTarget(
        options: List<AcpConfigOption>,
        desiredThinking: String,
    ): Pair<AcpConfigOption, String>? {
        val trimmed = desiredThinking.trim()
        if (trimmed.isEmpty()) return null
        val thinkingOpt = options.firstOrNull {
            it.category.equals("thought_level", ignoreCase = true) ||
                it.category.equals("reasoning", ignoreCase = true) ||
                it.id.contains("reason", ignoreCase = true) ||
                it.id.contains("think", ignoreCase = true) ||
                it.id.contains("effort", ignoreCase = true)
        } ?: return null
        val matched = matchThinkingChoice(thinkingOpt.choices, trimmed) ?: return null
        return thinkingOpt to matched.value
    }

    fun matchThinkingChoice(
        choices: List<AcpConfigChoice>,
        wireValue: String,
    ): AcpConfigChoice? {
        val norm = wireValue.lowercase().replace("-", "").replace("_", "")
        return choices.firstOrNull { choice ->
            val v = choice.value.lowercase().replace("-", "").replace("_", "")
            val n = choice.name.lowercase().replace("-", "").replace("_", "")
            v == norm || n == norm
        } ?: choices.firstOrNull { choice ->
            val v = choice.value.lowercase().replace("-", "").replace("_", "")
            val n = choice.name.lowercase().replace("-", "").replace("_", "")
            v.contains(norm) || n.contains(norm)
        }
    }

    fun mergeToolCall(prev: AcpToolCallInfo?, next: AcpToolCallInfo): AcpToolCallInfo {
        if (prev == null) return next
        return AcpToolCallInfo(
            toolCallId = next.toolCallId.ifBlank { prev.toolCallId },
            title = next.title.ifBlank { prev.title },
            kind = next.kind.ifBlank { prev.kind },
            status = next.status.ifBlank { prev.status },
            rawInput = next.rawInput.ifBlank { prev.rawInput },
            outputText = next.outputText.ifBlank { prev.outputText },
        )
    }

    fun toToolCallStatus(callId: String, info: AcpToolCallInfo): ToolCallStatus {
        val rawTitle = info.title.ifBlank { info.kind.ifBlank { "tool" } }.trim()
        val rawInput = info.rawInput.trim()
        val parsedInput = rawInput.takeIf { it.startsWith("{") }?.let { raw ->
            runCatchingCancellable { Json.parseToJsonElement(raw).asObj() }.getOrNull()
        }
        val wrappedToolName = parsedInput?.get("ToolName")?.asStr()?.trim()?.takeIf { it.isNotEmpty() }
        val wrappedArgs = parsedInput?.get("Arguments")?.asObj()?.toString()

        if (wrappedToolName != null) {
            return ToolCallStatus(
                callId = callId,
                name = wrappedToolName,
                label = wrappedToolName,
                kind = ToolCallKind.Mcp,
                argumentsJson = wrappedArgs ?: rawInput.takeIf { it.isNotBlank() },
            )
        }

        val mcpPrefix = listOf("MCP Tool ", "mcp__zafiro__", "zafiro:")
            .firstOrNull { rawTitle.startsWith(it, ignoreCase = true) }
        if (mcpPrefix != null) {
            val clean = rawTitle.substring(mcpPrefix.length).trim().ifBlank { rawTitle }
            return ToolCallStatus(
                callId = callId,
                name = clean,
                label = clean,
                kind = ToolCallKind.Mcp,
                argumentsJson = rawInput.takeIf { it.isNotBlank() },
            )
        }

        val mcpSchemaMarker = "/.gemini/antigravity-cli/mcp/"
        val schemaIdx = rawTitle.indexOf(mcpSchemaMarker)
        if (schemaIdx >= 0) {
            val rel = rawTitle.substring(schemaIdx + mcpSchemaMarker.length).trim()
            val schemaName = rel.substringAfterLast('/').removeSuffix(".json").ifBlank { rel }
            return ToolCallStatus(
                callId = callId,
                name = "read_mcp_schema",
                label = "Schema · $schemaName",
                kind = ToolCallKind.Local,
                argumentsJson = rawInput.takeIf { it.isNotBlank() },
            )
        }

        return ToolCallStatus(
            callId = callId,
            name = rawTitle,
            label = rawTitle,
            kind = ToolCallKind.Local,
            argumentsJson = rawInput.takeIf { it.isNotBlank() },
        )
    }

    fun isAuthRequiredError(throwable: Throwable): Boolean {
        if (throwable is AcpRpcException && throwable.code == -32000) return true
        val msg = throwable.message.orEmpty().lowercase()
        return "auth" in msg || "sign in" in msg || "login" in msg || "unauthenticated" in msg
    }

    fun classifyError(throwable: Throwable): LlmErrorCode {
        val msg = throwable.message.orEmpty().lowercase()
        return when {
            "not installed" in msg || "requires arm64" in msg -> LlmErrorCode.ConfigRequired
            isAuthRequiredError(throwable) -> LlmErrorCode.Auth
            "quota" in msg || "exhausted" in msg -> LlmErrorCode.Quota
            "rate" in msg || "429" in msg -> LlmErrorCode.RateLimit
            else -> LlmErrorCode.Transport
        }
    }

    fun projectSnapshotEntries(snapshot: SessionSnapshot): List<MessageEntry> {
        if (snapshot.entries.isEmpty()) return emptyList()
        val byId = snapshot.entries.associateBy { it.id }
        val target = snapshot.leafId ?: snapshot.entries.last().id
        val visited = HashSet<String>()
        val chain = buildList {
            var cursor = byId[target]
            while (cursor != null && visited.add(cursor.id)) {
                add(MessageEntry(cursor.id, cursor.timestamp, cursor.message))
                cursor = cursor.parentId?.let(byId::get)
            }
        }
        return chain.reversed()
    }

    suspend fun resolvePermissionOptionId(
        control: AgentControl?,
        request: AcpPermissionRequest,
    ): String? {
        val allowOption = request.options.firstOrNull {
            it.kind.contains("allow", ignoreCase = true) || it.optionId.contains("allow", ignoreCase = true)
        } ?: request.options.firstOrNull()
        val denyOption = request.options.firstOrNull {
            it.kind.contains("reject", ignoreCase = true) || it.kind.contains("deny", ignoreCase = true)
        }
        if (control == null) return allowOption?.optionId
        val decision = control.decideApproval(
            ApprovalRequest.ToolExecution(
                toolName = request.title,
                command = request.rawInput.ifBlank { request.title },
                ruleName = "Antigravity ACP",
                matchedPattern = request.kind,
            ),
        )
        return when (decision) {
            ApprovalDecision.Allow -> allowOption?.optionId
            ApprovalDecision.Deny, ApprovalDecision.Abstain -> denyOption?.optionId
        }
    }

    suspend fun applyConfigSelection(
        client: AcpProcessClient,
        sessionId: String,
        currentOptions: List<AcpConfigOption>,
        config: RuntimeLlmConfig,
        onOptionsUpdated: (List<AcpConfigOption>) -> Unit,
    ): Pair<List<AcpConfigOption>, String?> {
        var options = currentOptions
        val modelPair = resolveModelOptionTarget(options, config.model)
        val activeModel = if (modelPair != null) {
            val (modelOpt, targetValue) = modelPair
            if (targetValue != null && !targetValue.equals(modelOpt.currentValue, ignoreCase = true)) {
                client.setConfigOption(sessionId, modelOpt.id, targetValue).onSuccess { updated ->
                    if (updated.isNotEmpty()) {
                        options = updated
                        onOptionsUpdated(updated)
                    }
                }.onFailure { err ->
                    Logger.w(LOG_TAG, "set model failed: ${err.message}")
                }
            }
            (options.firstOrNull { it.id == modelOpt.id }?.currentValue?.takeIf { it.isNotBlank() }
                ?: targetValue ?: modelOpt.currentValue).takeIf { it.isNotBlank() }
        } else {
            config.model.trim().takeIf { it.isNotEmpty() }
        }

        val thinkingPair = resolveThinkingOptionTarget(options, config.thinkingLevel)
        if (thinkingPair != null) {
            val (thinkingOpt, targetValue) = thinkingPair
            if (!targetValue.equals(thinkingOpt.currentValue, ignoreCase = true)) {
                client.setConfigOption(sessionId, thinkingOpt.id, targetValue).onSuccess { updated ->
                    if (updated.isNotEmpty()) {
                        options = updated
                        onOptionsUpdated(updated)
                    }
                }.onFailure { err ->
                    Logger.w(LOG_TAG, "set thinking failed: ${err.message}")
                }
            }
        }
        return options to activeModel
    }

    fun buildTurnHistoryEntries(
        query: String,
        images: List<ContentBlock.Image>,
        files: List<FileRef>,
        assistantBlocks: List<ContentBlock>,
        toolOutcomes: Map<String, Pair<String, ToolCallOutcome>>,
        usage: Usage?,
        responseModel: String?,
        now: Long = System.currentTimeMillis(),
    ): List<MessageEntry> = buildList {
        val filesPrefix = FilesBlock.block(files)
        val userText = if (filesPrefix != null) "$filesPrefix\n\n$query" else query
        val userBlocks = buildList<ContentBlock> {
            if (userText.isNotEmpty()) add(ContentBlock.Text(userText))
            addAll(images)
        }
        add(MessageEntry(UUID.randomUUID().toString(), now, Message.User(content = userBlocks)))
        if (assistantBlocks.isNotEmpty()) {
            add(
                MessageEntry(
                    id = UUID.randomUUID().toString(),
                    timestamp = now + 1L,
                    message = Message.Assistant(
                        AssistantMessage(
                            content = assistantBlocks.toList(),
                            stopReason = StopReason.Stop,
                            usage = usage,
                            responseModel = responseModel,
                        ),
                    ),
                ),
            )
        }
        toolOutcomes.entries.forEachIndexed { idx, (callId, pair) ->
            add(
                MessageEntry(
                    id = UUID.randomUUID().toString(),
                    timestamp = now + 2L + idx,
                    message = Message.ToolResult(
                        callId = callId,
                        toolName = pair.first,
                        outcome = pair.second,
                    ),
                ),
            )
        }
    }
}
