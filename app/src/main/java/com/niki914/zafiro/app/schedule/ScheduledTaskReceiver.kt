package com.niki914.zafiro.app.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.niki914.logging.Logger
import com.niki914.zafiro.schedule.ScheduledTaskService
import com.niki914.zafiro.service.findService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 定时任务闹钟的接收器（不导出，只接本应用 PendingIntent）。 */
class ScheduledTaskReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val scheduledAt = intent.getLongExtra(EXTRA_SCHEDULED_AT, -1L).takeIf { it > 0L }
        val manager = findService<ScheduledTaskService>() as? ScheduledTaskManager
        if (manager == null) {
            Logger.w(LOG_TAG, "fire id=$id but scheduled task service is not installed")
            return
        }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                manager.fire(id, scheduledAt)
            } catch (t: Throwable) {
                Logger.e(LOG_TAG, "fire id=$id failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "com.niki914.zafiro.schedule.FIRE"
        const val EXTRA_ID = "id"
        const val EXTRA_SCHEDULED_AT = "scheduled_at"
        private const val LOG_TAG = "niki914_zafiro_ScheduledTaskReceiver"
    }
}

/** 开机、应用升级、时间或时区变化后重挂全部定时任务。 */
class ScheduledTaskBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (findService<ScheduledTaskService>() as? ScheduledTaskManager)?.rearmAllAsync()
    }
}
