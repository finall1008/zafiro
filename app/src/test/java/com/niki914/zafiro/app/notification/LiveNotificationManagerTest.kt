// 保护：通知审批者挂起到按钮结算才返回，被其他来源抢先结算（取消）时清掉挂起请求，避免残留按钮误结算下一次审批。
package com.niki914.zafiro.app.notification

import com.niki914.zafiro.api.model.ApprovalDecision
import com.niki914.zafiro.api.model.ApprovalRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class LiveNotificationManagerTest {

    private val request = ApprovalRequest.ToolExecution(
        toolName = "bash",
        command = "rm -rf /tmp/x",
        ruleName = "dangerous_rule",
        matchedPattern = "rm -rf",
    )

    @Before
    @After
    fun cleanUp() {
        LiveNotificationManager.resetForTest()
    }

    @Test
    fun decideSuspendsUntilButtonResolves() = runTest {
        val deferred = async { LiveNotificationManager.liveApprover.decide(request) }
        testScheduler.runCurrent()
        assertSame(request, LiveNotificationManager.activeApprovalRequest)

        LiveNotificationManager.resolveApproval(ApprovalDecision.Deny)

        assertEquals(ApprovalDecision.Deny, deferred.await())
        assertNull(LiveNotificationManager.activeApprovalRequest)
    }

    @Test
    fun cancellationClearsPendingRequest() = runTest {
        val job = async { LiveNotificationManager.liveApprover.decide(request) }
        testScheduler.runCurrent()

        job.cancelAndJoin()

        assertNull(LiveNotificationManager.activeApprovalRequest)
    }
}
