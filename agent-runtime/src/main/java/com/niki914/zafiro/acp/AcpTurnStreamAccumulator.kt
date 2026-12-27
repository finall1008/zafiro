package com.niki914.zafiro.acp

import com.niki914.okia.message.ContentBlock
import com.niki914.okia.message.ToolCallOutcome
import com.niki914.zafiro.chat.LlmStreamEvent
import kotlinx.coroutines.channels.SendChannel

internal class AcpTurnStreamAccumulator(
    private val channel: SendChannel<LlmStreamEvent>,
) {
    private val _turnBlocks = mutableListOf<ContentBlock>()
    val turnBlocks: List<ContentBlock> get() = _turnBlocks

    private val _toolOutcomes = linkedMapOf<String, Pair<String, ToolCallOutcome>>()
    val toolOutcomes: Map<String, Pair<String, ToolCallOutcome>> get() = _toolOutcomes

    private val recordedToolIndex = HashMap<String, Int>()
    private val toolStates = linkedMapOf<String, AcpToolCallInfo>()
    private var openThinkingId: Int? = null
    private var thinkingCounter = 0
    private val thoughtBuffer = StringBuilder()
    private val textBuffer = StringBuilder()
    private var textSegmentStarted = false

    suspend fun onThoughtChunk(text: String) {
        flushText()
        thoughtBuffer.append(text)
        val trimmed = thoughtBuffer.toString().trimStart()
        if (trimmed.isNotEmpty()) {
            val id = openThinkingId ?: (++thinkingCounter).also { openThinkingId = it }
            channel.send(LlmStreamEvent.ThinkingStarted(id, trimmed))
        }
    }

    suspend fun onTextChunk(text: String) {
        flushThinking()
        val isStart = !textSegmentStarted
        textSegmentStarted = true
        textBuffer.append(text)
        channel.send(LlmStreamEvent.TextDelta(text, textBuffer.toString(), isSegmentStart = isStart))
    }

    suspend fun onToolCallUpdate(call: AcpToolCallInfo) {
        flushThinking()
        flushText()
        val merged = AcpSessionSupport.mergeToolCall(toolStates[call.toolCallId], call)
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
            recordedToolIndex[callId] = _turnBlocks.size
            _turnBlocks += block
        } else {
            _turnBlocks[existingIdx] = block
        }
        when (merged.status.lowercase()) {
            "completed", "succeeded", "success" -> {
                val out = merged.outputText.ifBlank { null }
                _toolOutcomes[callId] = statusObj.name to ToolCallOutcome.Success(out.orEmpty())
                channel.send(LlmStreamEvent.ToolSucceeded(statusObj, outputText = out))
            }

            "failed", "error", "cancelled", "canceled" -> {
                val out = merged.outputText.ifBlank { null }
                val msg = out?.lineSequence()?.firstOrNull()?.take(160)
                    ?: merged.status.ifBlank { "Tool failed" }
                _toolOutcomes[callId] = statusObj.name to ToolCallOutcome.Failure(msg, out)
                channel.send(LlmStreamEvent.ToolFailed(statusObj, msg, resultText = out))
            }

            else -> channel.send(LlmStreamEvent.ToolRunning(statusObj))
        }
    }

    suspend fun flushAll() {
        flushThinking()
        flushText()
    }

    fun clearTurn() {
        _turnBlocks.clear()
        _toolOutcomes.clear()
        recordedToolIndex.clear()
        toolStates.clear()
        thoughtBuffer.clear()
        textBuffer.clear()
        openThinkingId = null
        textSegmentStarted = false
    }

    private suspend fun flushThinking() {
        val id = openThinkingId
        val full = thoughtBuffer.toString().trim()
        if (id != null && full.isNotEmpty()) {
            channel.send(LlmStreamEvent.ThinkingEnded(id = id, text = full))
            _turnBlocks += ContentBlock.Thinking(text = full)
        }
        thoughtBuffer.clear()
        openThinkingId = null
    }

    private fun flushText() {
        val full = textBuffer.toString()
        if (full.isNotEmpty()) {
            _turnBlocks += ContentBlock.Text(text = full)
        }
        textBuffer.clear()
        textSegmentStarted = false
    }
}
