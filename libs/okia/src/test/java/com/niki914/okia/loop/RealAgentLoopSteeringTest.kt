// 保护：回合内插话只在安全边界注入（工具结果之后、下一次请求之前 / 模型本要结束时），
// 收尾轮询为空时关闭来源，Length 截断不注入。注入点挪错会让请求历史出现未配对的 ToolCall，
// 漏掉收尾轮询会让排队的插话无声丢失。
package com.niki914.okia.loop

import com.niki914.okia.error.RetryPolicy
import com.niki914.okia.event.TurnEvent
import com.niki914.okia.fake.FakeHttpEngine
import com.niki914.okia.fake.FakeProtocolMapper
import com.niki914.okia.fake.RecordingToolExecutor
import com.niki914.okia.fake.localTool
import com.niki914.okia.message.ContentBlock
import com.niki914.okia.message.Message
import com.niki914.okia.message.StopReason
import com.niki914.okia.protocol.ProtocolEvent
import com.niki914.okia.protocol.RequestSnapshot
import com.niki914.okia.tooling.DefaultToolRegistry
import com.niki914.okia.tooling.ToolRegistry
import com.niki914.okia.transport.HttpTimeouts
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RealAgentLoopSteeringTest {

    /** 与下游同语义的队列来源：closing 且无可交时关闭，之后不再交出。 */
    private class QueueSteering : SteeringSource {
        val queue = mutableListOf<Message.User>()
        var closed = false

        override suspend fun poll(closing: Boolean): List<Message.User> {
            if (closed) return emptyList()
            val taken = queue.toList()
            queue.clear()
            if (closing && taken.isEmpty()) closed = true
            return taken
        }
    }

    private fun user(text: String) = Message.User(listOf(ContentBlock.Text(text)))

    private fun text(value: String, stopReason: StopReason = StopReason.Stop) = listOf(
        ProtocolEvent.TextDelta(value),
        ProtocolEvent.Completed(stopReason = stopReason),
    )

    private fun request(
        mapper: FakeProtocolMapper,
        steering: SteeringSource,
        toolRegistry: ToolRegistry = DefaultToolRegistry(),
    ) = LoopRequest(
        snapshot = RequestSnapshot(
            endpoint = "https://api.test/v1",
            apiKey = "test-key",
            model = "test-model",
            systemPrompt = null,
            temperature = 0.7f,
            maxTokens = 100,
            headers = emptyMap(),
            timeouts = HttpTimeouts(1_000, 1_000, 1_000),
            tools = emptyList()
        ),
        history = listOf(user("hi")),
        input = "hi",
        options = LoopOptions(),
        idleTimeoutSeconds = null,
        toolRegistry = toolRegistry,
        protocolMapper = mapper,
        hooks = emptyList(),
        httpEngine = FakeHttpEngine(),
        retryPolicy = RetryPolicy(),
        steering = steering,
        onCommit = {}
    )

    @Test
    fun steeringQueuedDuringToolIsInjectedAfterToolResultBeforeNextRequest() = runTest {
        val steering = QueueSteering()
        val steer = user("use the other file")
        val executor = RecordingToolExecutor().apply { onExecute = { steering.queue += steer } }
        val registry = DefaultToolRegistry().apply { register(localTool("tool"), executor) }
        val mapper = FakeProtocolMapper(
            listOf(
                listOf(
                    ProtocolEvent.ToolCallReady("call1", "tool", "{}"),
                    ProtocolEvent.Completed(stopReason = StopReason.ToolUse)
                ),
                text("ok"),
            )
        )
        val emitted = mutableListOf<TurnEvent>()

        RealAgentLoop().run(request(mapper, steering, registry)) { emitted += it }

        // 第二次请求：[User, Assistant(ToolCall), ToolResult, 插话]——插话在配对的工具结果之后
        val second = mapper.builtHistories[1]
        assertTrue(second[2] is Message.ToolResult)
        assertEquals(steer, second.last())
        assertEquals(TurnEvent.SteeringInjected(steer), emitted.single { it is TurnEvent.SteeringInjected })
    }

    @Test
    fun steeringQueuedWhenModelWouldFinishContinuesTheTurn() = runTest {
        val steering = QueueSteering()
        val steer = user("and also check logs")
        val mapper = FakeProtocolMapper(listOf(text("first"), text("second")))
        // 首段请求构建前（首个插话边界已过）排队：只能在模型本要结束时被注入
        mapper.beforeBuild = { if (mapper.builtHistories.isEmpty()) steering.queue += steer }
        val emitted = mutableListOf<TurnEvent>()

        val result = RealAgentLoop().run(request(mapper, steering)) { emitted += it }

        assertEquals(TurnResult.Completed(CompletionReason.Stop), result)
        assertEquals(steer, mapper.builtHistories[1].last())
        assertEquals(1, emitted.count { it is TurnEvent.TurnCompleted })
    }

    @Test
    fun finishingWithNothingQueuedClosesTheSource() = runTest {
        val steering = QueueSteering()

        val result = RealAgentLoop().run(request(FakeProtocolMapper(text("done")), steering)) {}

        assertEquals(TurnResult.Completed(CompletionReason.Stop), result)
        assertTrue(steering.closed)
    }

    @Test
    fun truncatedOutputEndsTheTurnWithoutInjecting() = runTest {
        val steering = QueueSteering()
        val mapper = FakeProtocolMapper(listOf(text("cut", StopReason.Length), text("never")))
        mapper.beforeBuild = { if (mapper.builtHistories.isEmpty()) steering.queue += user("later") }

        val result = RealAgentLoop().run(request(mapper, steering)) {}

        assertEquals(TurnResult.Completed(CompletionReason.Length), result)
        assertEquals(1, mapper.builtHistories.size)
        assertEquals(1, steering.queue.size)
    }
}
