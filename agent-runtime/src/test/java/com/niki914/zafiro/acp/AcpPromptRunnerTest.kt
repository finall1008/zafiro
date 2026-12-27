// WHY: 保护：ACP 回合中插话调度（并发发送 session/prompt、首轮被取代后继续等待最新插话完成、多次连续插话不互锁，以及因等待审批被拒时 cancel 后重试），防止插话卡在队列或提前结束流。
package com.niki914.zafiro.acp

import com.niki914.logging.Backend
import com.niki914.logging.Level
import com.niki914.logging.Logger
import com.niki914.zafiro.api.model.SteeringMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

class AcpPromptRunnerTest {

    @Before
    fun silenceLogger() {
        Logger.install(object : Backend {
            override fun emit(level: Level, tag: String, msg: String, throwable: Throwable?) = Unit
        })
    }

    @Test
    fun midTurnSteer_commitsAndWaitsForSteeredPromptAfterInitialSuperseded() = runBlocking {
        val initialDone = CompletableDeferred<Result<AcpPromptResult>>()
        val steerDone = CompletableDeferred<Result<AcpPromptResult>>()
        val queued = ConcurrentLinkedQueue<SteeringMessage>()
        val committed = mutableListOf<String>()
        val sentQueries = mutableListOf<String>()
        val callCount = AtomicInteger(0)

        val result = AcpPromptRunner.runWithSteering(
            initialQuery = "first",
            initialImages = emptyList(),
            initialFiles = emptyList(),
            sendPrompt = { text, _, _ ->
                sentQueries += text
                if (callCount.incrementAndGet() == 1) {
                    queued.add(SteeringMessage(text = "steer now"))
                    initialDone.await()
                } else {
                    initialDone.complete(Result.success(AcpPromptResult(stopReason = "cancelled")))
                    steerDone.complete(Result.success(AcpPromptResult(stopReason = "end_turn", totalTokens = 420L)))
                    steerDone.await()
                }
            },
            cancelPrompt = {},
            drainSteering = { queued.poll() },
            onSteeringCommitted = { committed += it.text },
            pollIntervalMs = 10L,
        )

        assertEquals(listOf("first", "steer now"), sentQueries)
        assertEquals(listOf("steer now"), committed)
        assertEquals(420L, result.getOrThrow().totalTokens)
    }

    @Test
    fun midTurnSteer_rejectedWhileWaitingPermission_cancelsAndRetries() = runBlocking {
        val initialDone = CompletableDeferred<Result<AcpPromptResult>>()
        val queued = ConcurrentLinkedQueue<SteeringMessage>()
        val cancelCalls = AtomicInteger(0)
        val steerAttempts = AtomicInteger(0)

        val result = AcpPromptRunner.runWithSteering(
            initialQuery = "first",
            initialImages = emptyList(),
            initialFiles = emptyList(),
            sendPrompt = { text, _, _ ->
                if (text == "first") {
                    queued.add(SteeringMessage(text = "interrupt"))
                    initialDone.await()
                } else {
                    if (steerAttempts.incrementAndGet() == 1) {
                        Result.failure(
                            AcpRpcException(
                                -32000,
                                "the running prompt is waiting for a permission or question answer; answer it or send session/cancel, then send this prompt again",
                            ),
                        )
                    } else {
                        Result.success(AcpPromptResult(stopReason = "end_turn", totalTokens = 99L))
                    }
                }
            },
            cancelPrompt = {
                cancelCalls.incrementAndGet()
                initialDone.complete(Result.success(AcpPromptResult(stopReason = "cancelled")))
            },
            drainSteering = { queued.poll() },
            onSteeringCommitted = {},
            pollIntervalMs = 10L,
        )

        assertEquals(1, cancelCalls.get())
        assertEquals(2, steerAttempts.get())
        assertTrue(result.isSuccess)
        assertEquals(99L, result.getOrThrow().totalTokens)
    }

    @Test
    fun chainedMidTurnSteers_doNotBlockSecondSteerWhileFirstSteerIsInFlight() = runBlocking {
        val p1 = CompletableDeferred<Result<AcpPromptResult>>()
        val p2 = CompletableDeferred<Result<AcpPromptResult>>()
        val queued = ConcurrentLinkedQueue<SteeringMessage>()
        val committed = mutableListOf<String>()

        val result = AcpPromptRunner.runWithSteering(
            initialQuery = "q1",
            initialImages = emptyList(),
            initialFiles = emptyList(),
            sendPrompt = { text, _, _ ->
                when (text) {
                    "q1" -> {
                        queued.add(SteeringMessage(text = "q2"))
                        p1.await()
                    }
                    "q2" -> {
                        p1.complete(Result.success(AcpPromptResult(stopReason = "cancelled")))
                        queued.add(SteeringMessage(text = "q3"))
                        p2.await()
                    }
                    else -> {
                        p2.complete(Result.success(AcpPromptResult(stopReason = "cancelled")))
                        Result.success(AcpPromptResult(stopReason = "end_turn", totalTokens = 777L))
                    }
                }
            },
            cancelPrompt = {},
            drainSteering = { queued.poll() },
            onSteeringCommitted = { committed += it.text },
            pollIntervalMs = 10L,
        )

        assertEquals(listOf("q2", "q3"), committed)
        assertEquals(777L, result.getOrThrow().totalTokens)
    }
}
