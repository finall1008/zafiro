// 保护：运行中通知各阶段的操作按钮，以及它始终满足 Live Update 的提升条件（加回整卡着色、自定义视图等会让系统静默拒绝提升）。
package com.niki914.zafiro.app.notification

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.niki914.zafiro.api.model.AgentState
import com.niki914.zafiro.api.model.ApprovalRequest
import com.niki914.zafiro.app.R
import com.niki914.zafiro.business.notification.NotificationChannelManagerImpl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LiveNotificationBuilderTest {

    private lateinit var context: Context
    private lateinit var channelManager: NotificationChannelManagerImpl

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        channelManager = NotificationChannelManagerImpl(context = context)
    }

    private fun build(status: AgentState): Notification =
        LiveNotificationBuilder.build(context, channelManager, status)

    private fun actionTitles(n: Notification): List<String> =
        n.actions.orEmpty().map { it.title.toString() }

    @Test
    fun runningStatesArePromotable() {
        listOf(
            AgentState.Thinking(text = "想一想"),
            AgentState.Generating(text = null),
            AgentState.ToolRunning(toolName = "shell", label = "shell", argumentsJson = null),
            AgentState.WaitingApproval(ApprovalRequest.ScreenControlConsent),
            AgentState.Stopping,
        ).forEach { status ->
            val n = build(status)
            assertTrue("$status", NotificationCompat.isRequestPromotedOngoing(n))
            // 系统提升条件的本地子集：常驻、不整卡着色（Robolectric 无 API 36，测不了 hasPromotableCharacteristics）
            assertTrue("$status", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
            assertFalse("$status", n.extras.getBoolean(Notification.EXTRA_COLORIZED))
        }
    }

    @Test
    fun generatingOffersStopOnly() {
        assertEquals(
            listOf(context.getString(R.string.agent_resident_action_stop)),
            actionTitles(build(AgentState.Generating(text = "回答中"))),
        )
    }

    @Test
    fun waitingApprovalOffersApproveAndDecline() {
        val status = AgentState.WaitingApproval(
            ApprovalRequest.ToolExecution("execute_command", "ls /tmp", "RULE", "ls"),
        )
        assertEquals(
            listOf(
                context.getString(R.string.agent_resident_action_approve),
                context.getString(R.string.agent_resident_action_decline),
            ),
            actionTitles(build(status)),
        )
    }

    @Test
    fun stoppingHasNoActions() {
        assertTrue(actionTitles(build(AgentState.Stopping)).isEmpty())
    }
}
