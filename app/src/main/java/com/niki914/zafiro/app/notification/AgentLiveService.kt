package com.niki914.zafiro.app.notification

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.niki914.logging.Logger
import com.niki914.zafiro.api.model.AgentState
import com.niki914.zafiro.api.model.ApprovalDecision
import com.niki914.zafiro.business.notification.NotificationChannelManager
import com.niki914.zafiro.service.requireService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 运行中前台服务：只在 [LiveNotificationManager.target] 非空期间存在（主对话或后台定时任务在跑），
 * 承载 [LiveNotificationBuilder] 的通知。全部回到待命即撤下通知并结束自身。
 */
class AgentLiveService : Service() {

    private val channelManager: NotificationChannelManager get() = requireService()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        ServiceCompat.startForeground(
            this,
            LiveNotificationBuilder.NOTIFICATION_ID,
            buildNotification(LiveNotificationManager.target.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        scope.launch {
            LiveNotificationManager.target.collect { target ->
                if (target == null) {
                    ServiceCompat.stopForeground(this@AgentLiveService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    getSystemService(NotificationManager::class.java).notify(
                        LiveNotificationBuilder.NOTIFICATION_ID,
                        buildNotification(target),
                    )
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            LiveNotificationBuilder.ACTION_STOP -> {
                Logger.i(TAG, "stop clicked")
                LiveNotificationManager.target.value?.control?.stop()
            }

            LiveNotificationBuilder.ACTION_APPROVE -> {
                Logger.i(TAG, "approve clicked")
                LiveNotificationManager.resolveApproval(ApprovalDecision.Allow)
            }

            LiveNotificationBuilder.ACTION_DECLINE -> {
                Logger.i(TAG, "decline clicked")
                LiveNotificationManager.resolveApproval(ApprovalDecision.Deny)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(target: LiveTarget?) = LiveNotificationBuilder.build(
        this,
        channelManager,
        target?.status ?: AgentState.Idle(),
        approvable = target?.isMain ?: true,
    )

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "niki914_zafiro_AgentLiveService"
    }
}
