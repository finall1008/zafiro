package com.niki914.zafiro.app.notification

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat
import com.niki914.zafiro.app.R
import com.niki914.zafiro.business.notification.AppNotificationChannel
import com.niki914.zafiro.business.notification.NotificationChannelManager

// WHY: static foreground keepalive notice only; live run status and approval actions belong to LiveNotificationBuilder.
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
