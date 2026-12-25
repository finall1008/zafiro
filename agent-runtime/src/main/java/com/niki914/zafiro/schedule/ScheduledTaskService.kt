package com.niki914.zafiro.schedule

import kotlinx.serialization.Serializable

/**
 * 一条定时任务：到点后用 [prompt] 新开一个后台会话执行。
 *
 * - [time]：24 小时制 `HH:mm`，按设备当前时区。
 * - [days]：星期几执行，1 = 周一 … 7 = 周日；空表示每天。
 * - [nextRunAt] / [lastRunAt]：毫秒时间戳，仅供展示，调度以 [time] / [days] 重新计算。
 * - [lastFiredSlotAt]：最近一次已触发的计划槽位时间戳，用于提前唤醒或重复广播去重。
 */
@Serializable
data class ScheduledTask(
    val id: String,
    val name: String,
    val prompt: String,
    val time: String,
    val days: List<Int> = emptyList(),
    val enabled: Boolean = true,
    val createdAt: Long,
    val lastRunAt: Long? = null,
    val lastConversationId: String? = null,
    val nextRunAt: Long? = null,
    val lastFiredSlotAt: Long? = null,
)

/**
 * 定时任务的存储与调度。实现在 app 侧（闹钟、广播、会话建档都在 app），
 * agent 侧的 `schedule_task` 工具经服务注册表取用。
 */
interface ScheduledTaskService {
    suspend fun list(): List<ScheduledTask>

    suspend fun create(name: String, prompt: String, time: String, days: List<Int>): ScheduledTask

    suspend fun update(
        id: String,
        name: String? = null,
        prompt: String? = null,
        time: String? = null,
        days: List<Int>? = null,
        enabled: Boolean? = null,
    ): ScheduledTask?

    suspend fun delete(id: String): Boolean

    /** 立即执行一次（不影响下次定时）；返回新会话 id，任务不存在时返回 null。 */
    suspend fun runNow(id: String): String?

    /** 设备是否允许精确闹钟；不允许时任务仍会执行，但可能被系统推迟数分钟。 */
    fun exactAlarmsAllowed(): Boolean
}
