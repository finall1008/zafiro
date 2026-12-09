package com.niki914.okia.loop

import com.niki914.okia.message.Message

/**
 * 回合内插话（steering）的来源：回合进行中由下游排队的用户消息，loop 在安全边界取走注入。
 *
 * 安全边界只有两处，都不打断正在流式的模型输出：
 * - 每次模型请求之前（含回合首段；工具结果已全部提交）；
 * - 模型本要正常结束回合时（closing = true；输出被截断的 Length 不算）。
 *
 * closing = true 时返回空 = 回合就此结束：实现必须在同一个原子步骤里关闭入口，之后的插话
 * 一律拒收——否则会落进一个不再有人取的队列。返回非空 = 注入后继续回合。
 * 失败、取消、超时、截断不会走 closing 轮询，剩余插话由实现在回合收尾时自行处置。
 * 取走的消息由 loop 提交进会话树并逐条发 [com.niki914.okia.event.TurnEvent.SteeringInjected]。
 * 不得抛异常（与工具执行器同一契约）。
 */
fun interface SteeringSource {
    suspend fun poll(closing: Boolean): List<Message.User>
}
