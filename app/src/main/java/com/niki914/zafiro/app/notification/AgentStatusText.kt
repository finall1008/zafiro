package com.niki914.zafiro.app.notification

import android.content.Context
import androidx.annotation.StringRes
import com.niki914.zafiro.api.model.AgentState
import com.niki914.zafiro.api.model.ApprovalRequest
import com.niki914.zafiro.api.model.TurnFailure
import com.niki914.zafiro.api.model.TurnOutcome
import com.niki914.zafiro.api.text.PreviewMarkers
import com.niki914.zafiro.app.R
import com.niki914.zafiro.app.ui.chat.mapper.toAssistantErrorUi
import com.niki914.zafiro.app.ui.model.home.toLlmErrorCode
import com.niki914.zafiro.app.ui.model.ToolPresentation

object AgentStatusText {

    private const val BODY_MAX_CHARS = 120

    private val WHITESPACE = Regex("\\s+")

    @StringRes
    fun resolveTitleResId(state: AgentState): Int = when (state) {
        is AgentState.Idle -> when (state.lastOutcome) {
            null, TurnOutcome.Completed -> R.string.agent_resident_title_idle
            TurnOutcome.Failed -> R.string.agent_resident_title_failed
            TurnOutcome.Interrupted -> R.string.agent_resident_title_interrupted
        }

        is AgentState.Thinking -> R.string.agent_resident_title_thinking
        is AgentState.Generating -> R.string.agent_resident_title_generating
        is AgentState.ToolRunning -> R.string.agent_resident_title_tool_running
        is AgentState.WaitingApproval -> R.string.agent_resident_title_waiting_approval
        AgentState.Stopping -> R.string.agent_resident_title_stopping
    }

    @StringRes
    fun resolveChipResId(state: AgentState): Int? = when (state) {
        is AgentState.Idle -> null
        is AgentState.Thinking -> R.string.agent_live_chip_thinking
        is AgentState.Generating -> R.string.agent_live_chip_generating
        is AgentState.ToolRunning -> R.string.agent_live_chip_tool_running
        is AgentState.WaitingApproval -> R.string.agent_live_chip_waiting_approval
        AgentState.Stopping -> R.string.agent_live_chip_stopping
    }

    fun resolveBody(state: AgentState, context: Context): String? {
        val raw = when (state) {
            is AgentState.Generating -> state.text?.let(PreviewMarkers::strip)
            is AgentState.Thinking -> state.text?.let(PreviewMarkers::strip)
            is AgentState.ToolRunning ->
                ToolPresentation.runningText(context, state.toolName, state.label)

            is AgentState.WaitingApproval -> when (val req = state.request) {
                is ApprovalRequest.ToolExecution -> listOfNotNull(
                    req.command.takeIf { it.isNotBlank() } ?: req.toolName,
                    req.matchedPattern.takeIf { it.isNotBlank() }
                        ?.let { context.getString(R.string.agent_resident_body_matched_pattern, it) },
                ).joinToString(" · ")

                is ApprovalRequest.ScreenControlConsent ->
                    context.getString(R.string.screen_control_consent_title)

                is ApprovalRequest.AppPatchConsent ->
                    context.getString(R.string.app_patch_consent_title)
            }

            is AgentState.Idle -> state.lastFailure?.let { failureText(it, context) }
                ?: state.lastText?.let(PreviewMarkers::strip)
            AgentState.Stopping -> null
        }
        val singleLine =
            raw?.replace(WHITESPACE, " ")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (singleLine.length <= BODY_MAX_CHARS) return singleLine
        val end = BODY_MAX_CHARS - 1
        val cut = if (Character.isHighSurrogate(singleLine[end - 1])) end - 1 else end
        return singleLine.substring(0, cut) + "…"
    }

    private fun failureText(failure: TurnFailure, context: Context): String {
        val ui = toAssistantErrorUi(message = failure.message, code = failure.code.toLlmErrorCode())
        val title = context.getString(ui.titleRes)
        val detail = ui.body ?: ui.bodyRes?.let(context::getString)
        return if (detail == null) title else "$title · $detail"
    }
}
