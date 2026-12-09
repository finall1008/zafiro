package com.niki914.zafiro.app.notification

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.niki914.zafiro.api.model.AgentState
import com.niki914.zafiro.app.MainActivity
import com.niki914.zafiro.app.R
import com.niki914.zafiro.business.notification.AppNotificationChannel
import com.niki914.zafiro.business.notification.NotificationChannelManager

/**
 * 运行中通知构建器。
 *
 * 申请提升为 Android 16 Live Update（状态栏胶囊 + 置顶卡片）。系统只提升合规的通知：
 * 常驻、有标题、系统模板（这里用 BigTextStyle）、不整卡着色、无自定义视图。
 * 低于 Android 16 时提升标记被忽略，退化为普通常驻通知。
 */
object LiveNotificationBuilder {

    const val NOTIFICATION_ID: Int = 1002

    const val ACTION_STOP = "com.niki914.zafiro.action.LIVE_STOP"
    const val ACTION_APPROVE = "com.niki914.zafiro.action.LIVE_APPROVE"
    const val ACTION_DECLINE = "com.niki914.zafiro.action.LIVE_DECLINE"

    private const val REQUEST_CODE_CONTENT = 201
    private const val REQUEST_CODE_STOP = 202
    private const val REQUEST_CODE_APPROVE = 203
    private const val REQUEST_CODE_DECLINE = 204

    /** 点击通知主体切回前台，不干预导航栈。 */
    fun createContentIntent(context: Context, requestCode: Int = REQUEST_CODE_CONTENT): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, requestCode, intent, flags)
    }

    private fun serviceIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, AgentLiveService::class.java).setAction(action)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(context, requestCode, intent, flags)
    }

    /** [approvable] 为 false 时（后台运行没有授权来源）等待审批态不放允许 / 拒绝按钮。 */
    fun build(
        context: Context,
        channelManager: NotificationChannelManager,
        status: AgentState,
        approvable: Boolean = true,
    ): Notification = channelManager.buildNotification(AppNotificationChannel.Live) {
        val icon = context.applicationInfo.icon.takeIf { it != 0 }
            ?: android.R.drawable.ic_dialog_info
        setSmallIcon(icon)
        setContentTitle(context.getString(AgentStatusText.resolveTitleResId(status)))
        AgentStatusText.resolveBody(status, context)?.let { body ->
            setContentText(body)
            setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }
        setContentIntent(createContentIntent(context))
        setOngoing(true)
        setOnlyAlertOnce(true)
        setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        AgentStatusText.resolveChipResId(status)?.let { chip ->
            setRequestPromotedOngoing(true)
            setShortCriticalText(context.getString(chip))
        }

        when (status) {
            is AgentState.Generating,
            is AgentState.Thinking,
            is AgentState.ToolRunning -> addAction(
                0,
                context.getString(R.string.agent_resident_action_stop),
                serviceIntent(context, ACTION_STOP, REQUEST_CODE_STOP),
            )

            is AgentState.WaitingApproval -> if (approvable) {
                addAction(
                    0,
                    context.getString(R.string.agent_resident_action_approve),
                    serviceIntent(context, ACTION_APPROVE, REQUEST_CODE_APPROVE),
                )
                addAction(
                    0,
                    context.getString(R.string.agent_resident_action_decline),
                    serviceIntent(context, ACTION_DECLINE, REQUEST_CODE_DECLINE),
                )
            }

            is AgentState.Idle,
            AgentState.Stopping -> Unit
        }
    }
}
