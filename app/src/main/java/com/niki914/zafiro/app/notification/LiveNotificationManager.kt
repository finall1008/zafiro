package com.niki914.zafiro.app.notification

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import com.niki914.logging.Logger
import com.niki914.zafiro.api.AgentControl
import com.niki914.zafiro.api.Approver
import com.niki914.zafiro.api.model.ApprovalDecision
import com.niki914.zafiro.api.model.ApprovalRequest
import com.niki914.zafiro.api.model.isRunning
import com.niki914.zafiro.business.notification.NotificationChannelManager
import com.niki914.zafiro.service.requireService
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 运行中通知的生命周期与授权决议。
 *
 * - 主对话进入运行态时拉起 [AgentLiveService]（前台服务 + Live Update），回到待命由服务自行撤下；
 * - 常驻注册为 [Approver]：通知上的允许 / 拒绝按钮与 Compose 对话框、悬浮球并发竞争，先到先得。
 */
object LiveNotificationManager {

    private const val TAG = "niki914_zafiro_LiveNotificationManager"

    private var activeApprovalCont: CancellableContinuation<ApprovalDecision>? = null
    var activeApprovalRequest: ApprovalRequest? = null
        private set

    internal val liveApprover = object : Approver {
        override suspend fun decide(request: ApprovalRequest): ApprovalDecision {
            return suspendCancellableCoroutine { cont ->
                activeApprovalCont = cont
                activeApprovalRequest = request
                cont.invokeOnCancellation {
                    if (activeApprovalCont === cont) {
                        activeApprovalCont = null
                    }
                    if (activeApprovalRequest == request) {
                        activeApprovalRequest = null
                    }
                }
            }
        }
    }

    fun start(application: Application, scope: CoroutineScope) {
        val agentControl = requireService<AgentControl>()
        agentControl.addApprover(liveApprover)
        scope.launch {
            agentControl.status
                .map { it.isRunning }
                .distinctUntilChanged()
                .filter { it }
                .collect { startService(application) }
        }
    }

    fun resolveApproval(decision: ApprovalDecision) {
        val cont = activeApprovalCont
        activeApprovalCont = null
        activeApprovalRequest = null
        cont?.resume(decision)
    }

    private fun startService(application: Application) {
        if (!requireService<NotificationChannelManager>().isNotificationPermissionGranted()) return
        try {
            ContextCompat.startForegroundService(
                application,
                Intent(application, AgentLiveService::class.java),
            )
        } catch (e: Exception) {
            Logger.w(TAG, "start live notification service failed: ${e.message}")
        }
    }

    internal fun resetForTest() {
        activeApprovalCont?.cancel()
        activeApprovalCont = null
        activeApprovalRequest = null
    }
}
