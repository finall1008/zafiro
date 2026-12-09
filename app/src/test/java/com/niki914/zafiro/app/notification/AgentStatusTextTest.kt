// 保护：通知正文的取材与裁剪（标记剥离、单行化、120 字截断、审批命令回落与命中条目、失败时优先给原因），改坏会让通知显示空白、乱码、截断错位或失败说不出原因。
package com.niki914.zafiro.app.notification

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.niki914.zafiro.api.model.AgentState
import com.niki914.zafiro.api.model.ApprovalRequest
import com.niki914.zafiro.api.model.TurnFailure
import com.niki914.zafiro.api.model.TurnFailureCode
import com.niki914.zafiro.api.model.TurnOutcome
import com.niki914.zafiro.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import com.niki914.zafiro.remoteview.R as RemoteViewR

@RunWith(RobolectricTestRunner::class)
class AgentStatusTextTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun freshIdleHasNoBody() {
        assertNull(AgentStatusText.resolveBody(AgentState.Idle(lastOutcome = null), context))
    }

    @Test
    fun idleUsesLastText() {
        assertEquals(
            "说到一半",
            AgentStatusText.resolveBody(
                AgentState.Idle(lastOutcome = TurnOutcome.Interrupted, lastText = "说到一半"),
                context,
            ),
        )
    }

    @Test
    fun failedIdleShowsFailureReasonOverLastText() {
        val body = AgentStatusText.resolveBody(
            AgentState.Idle(
                lastOutcome = TurnOutcome.Failed,
                lastText = "说到一半",
                lastFailure = TurnFailure(TurnFailureCode.IdleTimeout, "stream interrupted"),
            ),
            context,
        )
        assertEquals("${context.getString(R.string.ui_home_error_idle_timeout_title)} · stream interrupted", body)
    }

    @Test
    fun dropsMarkersThenFillsTheSameLimit() {
        val body = AgentStatusText.resolveBody(
            AgentState.Generating(text = "**核心**" + "字".repeat(200)),
            context,
        )
        assertEquals("核心" + "字".repeat(117) + "…", body)
    }

    @Test
    fun keepsAsteriskInApprovalCommand() {
        val body = AgentStatusText.resolveBody(
            AgentState.WaitingApproval(
                ApprovalRequest.ToolExecution(
                    toolName = "shell",
                    command = "ls *.kt",
                    ruleName = "RULE",
                    matchedPattern = "",
                )
            ),
            context,
        )
        assertEquals("ls *.kt", body)
    }

    @Test
    fun truncatesLongTextWithEllipsis() {
        val body = AgentStatusText.resolveBody(
            AgentState.Idle(lastOutcome = TurnOutcome.Completed, lastText = "字".repeat(200)),
            context,
        )
        assertEquals("字".repeat(119) + "…", body)
    }

    @Test
    fun blankApprovalCommandFallsBackToToolNameAndKeepsMatchedPattern() {
        assertEquals(
            "terminal · " + context.getString(R.string.agent_resident_body_matched_pattern, "su"),
            AgentStatusText.resolveBody(
                AgentState.WaitingApproval(
                    ApprovalRequest.ToolExecution("terminal", "  ", "RULE", "su")
                ),
                context,
            ),
        )
    }

    @Test
    fun screenControlConsentUsesTitle() {
        assertEquals(
            context.getString(R.string.screen_control_consent_title),
            AgentStatusText.resolveBody(
                AgentState.WaitingApproval(ApprovalRequest.ScreenControlConsent),
                context,
            ),
        )
    }

    @Test
    fun toolRunningUsesRunningTextFromFloatingBall() {
        assertEquals(
            context.getString(
                RemoteViewR.string.floating_ball_tool_running,
                context.getString(R.string.ui_tool_display_shell),
            ),
            AgentStatusText.resolveBody(
                AgentState.ToolRunning(toolName = "shell", label = "shell", argumentsJson = null),
                context,
            ),
        )
    }
}
