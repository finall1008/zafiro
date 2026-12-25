package com.niki914.zafiro.app.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.niki914.logging.Logger
import com.niki914.zafiro.api.AgentManager
import com.niki914.zafiro.api.TurnStart
import com.niki914.zafiro.api.model.AgentState
import com.niki914.zafiro.api.model.ConversationId
import com.niki914.zafiro.app.R
import com.niki914.zafiro.app.conversation.ConversationRepo
import com.niki914.zafiro.app.notification.LiveNotificationBuilder
import com.niki914.zafiro.app.notification.LiveNotificationManager
import com.niki914.zafiro.app.notification.TurnNotificationManager
import com.niki914.zafiro.business.notification.AppNotificationChannel
import com.niki914.zafiro.business.notification.NotificationChannelManager
import com.niki914.zafiro.schedule.ScheduledTask
import com.niki914.zafiro.schedule.ScheduledTaskService
import com.niki914.zafiro.service.findService
import com.niki914.zafiro.service.requireService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

/**
 * 定时任务：JSON 文件存储 + AlarmManager 调度 + 到点后新建后台会话执行。
 *
 * 每个启用的任务只挂一个「下一次」闹钟；触发后先算并挂上再下一次，再派发本次，
 * 所以派发失败不会断掉后续调度。开机、升级、改时区后由 [ScheduledTaskBootReceiver] 全部重挂，
 * 进程启动时 [App] 也会重挂一次（闹钟在应用被强行停止后会被系统清掉）。
 */
class ScheduledTaskManager(private val context: Context) : ScheduledTaskService {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val file = File(context.filesDir, FILE_NAME)
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val serializer = ListSerializer(ScheduledTask.serializer())
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    override suspend fun list(): List<ScheduledTask> = lock.withLock { read() }

    override suspend fun create(name: String, prompt: String, time: String, days: List<Int>): ScheduledTask =
        lock.withLock {
            val now = System.currentTimeMillis()
            val task = ScheduledTask(
                id = UUID.randomUUID().toString().take(8),
                name = name,
                prompt = prompt,
                time = time,
                days = days.distinct().sorted(),
                createdAt = now,
            ).withNextRun(now)
            write(read() + task)
            arm(task)
            Logger.i(LOG_TAG, "created id=${task.id} time=${task.time} days=${task.days} next=${task.nextRunAt}")
            task
        }

    override suspend fun update(
        id: String,
        name: String?,
        prompt: String?,
        time: String?,
        days: List<Int>?,
        enabled: Boolean?,
    ): ScheduledTask? = lock.withLock {
        val tasks = read()
        val current = tasks.firstOrNull { it.id == id } ?: return@withLock null
        val newTime = time ?: current.time
        val newDays = days?.distinct()?.sorted() ?: current.days
        val scheduleChanged = newTime != current.time || newDays != current.days
        val updated = current.copy(
            name = name ?: current.name,
            prompt = prompt ?: current.prompt,
            time = newTime,
            days = newDays,
            enabled = enabled ?: current.enabled,
            lastFiredSlotAt = if (scheduleChanged) null else current.lastFiredSlotAt,
        ).withNextRun(System.currentTimeMillis())
        write(tasks.map { if (it.id == id) updated else it })
        cancel(id)
        arm(updated)
        updated
    }

    override suspend fun delete(id: String): Boolean = lock.withLock {
        val tasks = read()
        if (tasks.none { it.id == id }) return@withLock false
        write(tasks.filterNot { it.id == id })
        cancel(id)
        true
    }

    override suspend fun runNow(id: String): String? {
        val task = lock.withLock { read().firstOrNull { it.id == id } } ?: return null
        return dispatch(task)
    }

    override fun exactAlarmsAllowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    /** 闹钟触发：先按计划槽位去重并挂下一次，再派发本次。 */
    suspend fun fire(id: String, scheduledAt: Long? = null) {
        val task = lock.withLock {
            val tasks = read()
            val current = tasks.firstOrNull { it.id == id }
            if (current == null || !current.enabled) {
                Logger.i(LOG_TAG, "fire skipped id=$id exists=${current != null}")
                return@withLock null
            }
            val now = System.currentTimeMillis()
            val next = advanceOnFire(current, now, scheduledAt)
            if (next == null) {
                Logger.i(
                    LOG_TAG,
                    "fire skipped duplicate id=$id scheduledAt=$scheduledAt lastFired=${current.lastFiredSlotAt}",
                )
                return@withLock null
            }
            write(tasks.map { if (it.id == id) next else it })
            arm(next)
            Logger.i(LOG_TAG, "fired id=$id slot=${next.lastFiredSlotAt} next=${next.nextRunAt}")
            next
        } ?: return
        val conversationId = dispatch(task)
        lock.withLock {
            val tasks = read()
            write(tasks.map {
                if (it.id == id) it.copy(lastRunAt = System.currentTimeMillis(), lastConversationId = conversationId) else it
            })
        }
    }

    /** 重挂全部启用任务（开机、升级、时区变化、进程启动）。 */
    fun rearmAllAsync() {
        scope.launch {
            lock.withLock {
                val now = System.currentTimeMillis()
                val tasks = read().map { it.withNextRun(now) }
                write(tasks)
                tasks.forEach { cancel(it.id); arm(it) }
                Logger.i(LOG_TAG, "rearmed count=${tasks.count { it.enabled }} exact=${exactAlarmsAllowed()}")
            }
        }
    }

    /**
     * 新建会话并在后台启动一轮，返回会话 id；失败返回 null。
     *
     * 无人值守：运行期间登记到运行中通知（前台服务保活），结束时的结果提醒不看提醒开关；
     * 没能启动的失败另发一条提醒，不只落日志。
     */
    private suspend fun dispatch(task: ScheduledTask): String? {
        val conversationId = UUID.randomUUID().toString()
        try {
            ConversationRepo.createConversation(id = conversationId, firstUserInput = task.prompt, title = task.name)
            val agent = requireService<AgentManager>().createTaskAgent(isPersistent = true)
            agent.load(ConversationId(conversationId))
            agent.updateDraft { it.copy(text = task.prompt, images = emptyList(), files = emptyList()) }
            val start = agent.stream()
            Logger.i(LOG_TAG, "dispatched id=${task.id} conversation=$conversationId result=$start")
            if (start != TurnStart.Started) {
                notifyDispatchFailed(task, start.name)
                return null
            }
            TurnNotificationManager.notifyRegardlessOfSetting(conversationId)
            LiveNotificationManager.addBackgroundRun(agent)
            scope.launch {
                try {
                    agent.status.first { it is AgentState.Idle && it.lastOutcome != null }
                } finally {
                    LiveNotificationManager.removeBackgroundRun(agent)
                }
            }
            return conversationId
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // githooks:ignore bare-catch
            // 建档、装配、启动任一步失败都要让用户知道，否则定时任务就静默丢了
            Logger.w(LOG_TAG, "dispatch failed id=${task.id} errorType=${e::class.simpleName} message=${e.message}")
            notifyDispatchFailed(task, e.message ?: e::class.simpleName.orEmpty())
            return null
        }
    }

    private suspend fun notifyDispatchFailed(task: ScheduledTask, reason: String) {
        val channelManager = findService<NotificationChannelManager>() ?: return
        val title = context.getString(R.string.schedule_dispatch_failed_title, task.name)
        val body = context.getString(R.string.schedule_dispatch_failed_body, reason)
        channelManager.post(AppNotificationChannel.Alerts, "schedule:${task.id}".hashCode()) {
            setSmallIcon(context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info)
            setContentTitle(title)
            setContentText(body)
            setStyle(NotificationCompat.BigTextStyle().bigText(body))
            setContentIntent(LiveNotificationBuilder.createContentIntent(context))
            setAutoCancel(true)
        }
    }

    private fun arm(task: ScheduledTask) {
        if (!task.enabled) return
        val at = task.nextRunAt ?: return
        val pending = pendingIntent(task.id, create = true, scheduledAt = at) ?: return
        if (exactAlarmsAllowed()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    private fun cancel(id: String) {
        pendingIntent(id, create = false)?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
    }

    private fun pendingIntent(id: String, create: Boolean, scheduledAt: Long? = null): PendingIntent? {
        val intent = Intent(context, ScheduledTaskReceiver::class.java)
            .setAction(ScheduledTaskReceiver.ACTION_FIRE)
            .setData(Uri.parse("zafiro-schedule://$id"))
            .putExtra(ScheduledTaskReceiver.EXTRA_ID, id)
        if (scheduledAt != null) {
            intent.putExtra(ScheduledTaskReceiver.EXTRA_SCHEDULED_AT, scheduledAt)
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or
                if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE
        return PendingIntent.getBroadcast(context, 0, intent, flags)
    }

    private fun read(): List<ScheduledTask> =
        if (!file.exists()) emptyList() else runCatching { json.decodeFromString(serializer, file.readText()) }
            .onFailure { Logger.w(LOG_TAG, "read failed reason=${it.message}") }
            .getOrDefault(emptyList())

    private fun write(tasks: List<ScheduledTask>) {
        val tmp = File(file.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(json.encodeToString(serializer, tasks))
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }

    private fun ScheduledTask.withNextRun(afterMs: Long): ScheduledTask = rearmTask(this, afterMs)

    companion object {
        private const val LOG_TAG = "niki914_zafiro_ScheduledTasks"
        private const val FILE_NAME = "scheduled_tasks.json"

        /** 触发后计算下一次时跳过的最小间隔，避免闹钟略早触发时把同一时刻又排一遍。 */
        private const val MIN_GAP_MS = 60_000L

        /**
         * 闹钟触发时的状态推进：同一计划槽位只消费一次，且下次触发严格晚于已消费槽位，
         * 防止厂商对齐唤醒大幅提前（超过 [MIN_GAP_MS]）时把同一时刻重新入队。
         */
        internal fun advanceOnFire(
            task: ScheduledTask,
            nowMs: Long,
            scheduledAt: Long?,
            zone: ZoneId = ZoneId.systemDefault(),
        ): ScheduledTask? {
            if (!task.enabled) return null
            val slot = scheduledAt ?: task.nextRunAt
            val lastFired = task.lastFiredSlotAt
            if (slot != null && lastFired != null && slot <= lastFired) return null
            val firedSlot = slot ?: nowMs
            val floor = maxOf(nowMs + MIN_GAP_MS, firedSlot)
            return task.copy(
                lastFiredSlotAt = firedSlot,
                nextRunAt = nextRun(task.time, task.days, floor, zone),
            )
        }

        /** 重挂或更新任务时计算下一次触发，跳过已消费的计划槽位。 */
        internal fun rearmTask(
            task: ScheduledTask,
            nowMs: Long,
            zone: ZoneId = ZoneId.systemDefault(),
        ): ScheduledTask {
            if (!task.enabled) return task.copy(nextRunAt = null)
            val floor = maxOf(nowMs, task.lastFiredSlotAt ?: 0L)
            return task.copy(nextRunAt = nextRun(task.time, task.days, floor, zone))
        }

        /** 严格晚于 [afterMs] 的下一个匹配时刻。[days] 为空表示每天。 */
        fun nextRun(time: String, days: List<Int>, afterMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
            val target = LocalTime.parse(time)
            val after = ZonedDateTime.ofInstant(Instant.ofEpochMilli(afterMs), zone)
            var candidate = after.with(target).withSecond(0).withNano(0)
            repeat(8) {
                val matchesDay = days.isEmpty() || candidate.dayOfWeek.value in days
                if (matchesDay && candidate.isAfter(after)) return candidate.toInstant().toEpochMilli()
                candidate = candidate.plusDays(1).with(target)
            }
            error("no matching day for days=$days")
        }
    }
}
