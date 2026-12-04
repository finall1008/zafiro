package com.niki914.zafiro.app.notification

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat
import com.niki914.zafiro.app.R
import com.niki914.zafiro.business.notification.AppNotificationChannel
import com.niki914.zafiro.business.notification.NotificationChannelManager

/**
 * 常驻保活通知：固定内容，只负责让 [com.niki914.zafiro.runtime.service.AgentRuntimeService] 留在前台。
 * 运行状态与操作按钮由 [LiveNotificationBuilder] 的运行中通知承载。
 */
object ResidentNotificationBuilder {

    const val NOTIFICATION_ID: Int = 1001

    private const val REQUEST_CODE_CONTENT = 101

    fun build(context: Context, channelManager: NotificationChannelManager): Notification =
        channelManager.buildNotification(AppNotificationChannel.Resident) {
            val icon = context.applicationInfo.icon.takeIf { it != 0 }
                ?: android.R.drawable.ic_dialog_info
            setSmallIcon(icon)
            setContentTitle(context.getString(R.string.app_name))
            setContentText(context.getString(R.string.agent_resident_keepalive_body))
            setContentIntent(LiveNotificationBuilder.createContentIntent(context, REQUEST_CODE_CONTENT))
            setOngoing(true)
            setOnlyAlertOnce(true)
            setCategory(NotificationCompat.CATEGORY_SERVICE)
        }
}
