package com.niki914.zafiro.app.notification

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.niki914.logging.Logger
import com.niki914.zafiro.api.AgentControl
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
 * 运行中前台服务：只在主对话运行期间存在，承载 [LiveNotificationBuilder] 的通知。
 * 回到 [AgentState.Idle] 即撤下通知并结束自身。
 */
class AgentLiveService : Service() {

    private val agentControl: AgentControl get() = requireService()
    private val channelManager: NotificationChannelManager get() = requireService()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        ServiceCompat.startForeground(
            this,
            LiveNotificationBuilder.NOTIFICATION_ID,
            LiveNotificationBuilder.build(this, channelManager, agentControl.status.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        scope.launch {
            agentControl.status.collect { status ->
                if (status is AgentState.Idle) {
                    ServiceCompat.stopForeground(this@AgentLiveService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    getSystemService(NotificationManager::class.java).notify(
                        LiveNotificationBuilder.NOTIFICATION_ID,
                        LiveNotificationBuilder.build(this@AgentLiveService, channelManager, status),
                    )
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            LiveNotificationBuilder.ACTION_STOP -> {
                Logger.i(TAG, "stop clicked")
                agentControl.stop()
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

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "niki914_zafiro_AgentLiveService"
    }
}
