package com.niki914.zafiro.app.notification

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import com.niki914.logging.Logger
import com.niki914.zafiro.api.AgentControl
import com.niki914.zafiro.api.Approver
import com.niki914.zafiro.api.model.AgentState
import com.niki914.zafiro.api.model.ApprovalDecision
import com.niki914.zafiro.api.model.ApprovalRequest
import com.niki914.zafiro.api.model.isRunning
import com.niki914.zafiro.business.notification.NotificationChannelManager
import com.niki914.zafiro.service.requireService
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 运行中通知跟随的对象。
 *
 * [isMain] 为 false 时是后台运行（定时任务）：它没有注册授权来源，通知上不放允许 / 拒绝按钮。
 */
data class LiveTarget(
    val control: AgentControl,
    val status: AgentState,
    val isMain: Boolean,
)

/**
 * 运行中通知的生命周期与授权决议。
 *
 * - 主对话或登记过的后台运行进入运行态时拉起 [AgentLiveService]（前台服务 + Live Update），
 *   全部回到待命由服务自行撤下；主对话在跑时优先展示主对话；
 * - 常驻注册为 [Approver]：通知上的允许 / 拒绝按钮与 Compose 对话框、悬浮球并发竞争，先到先得。
 */
object LiveNotificationManager {

    private const val TAG = "niki914_zafiro_LiveNotificationManager"

    private var activeApprovalCont: CancellableContinuation<ApprovalDecision>? = null
    var activeApprovalRequest: ApprovalRequest? = null
        private set

    private val backgroundRuns = MutableStateFlow<List<AgentControl>>(emptyList())

    private val _target = MutableStateFlow<LiveTarget?>(null)

    /** 当前应展示的运行对象；null 表示没有任何运行，服务应撤下。 */
    val target: StateFlow<LiveTarget?> = _target.asStateFlow()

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
            combine(agentControl.status, backgroundStatuses()) { mainStatus, background ->
                resolveTarget(agentControl, mainStatus, background)
            }.collect { _target.value = it }
        }
        scope.launch {
            _target
                .map { it != null }
                .distinctUntilChanged()
                .filter { it }
                .collect { startService(application) }
        }
    }

    /** 登记一个不绑定主界面的后台运行（定时任务），运行期间由运行中通知承载并保活进程。 */
    fun addBackgroundRun(control: AgentControl) {
        backgroundRuns.update { it + control }
    }

    fun removeBackgroundRun(control: AgentControl) {
        backgroundRuns.update { it - control }
    }

    fun resolveApproval(decision: ApprovalDecision) {
        val cont = activeApprovalCont
        activeApprovalCont = null
        activeApprovalRequest = null
        cont?.resume(decision)
    }

    internal fun resolveTarget(
        main: AgentControl,
        mainStatus: AgentState,
        background: List<Pair<AgentControl, AgentState>>,
    ): LiveTarget? {
        if (mainStatus.isRunning) return LiveTarget(main, mainStatus, isMain = true)
        val (control, status) = background.firstOrNull { it.second.isRunning } ?: return null
        return LiveTarget(control, status, isMain = false)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun backgroundStatuses(): Flow<List<Pair<AgentControl, AgentState>>> =
        backgroundRuns.flatMapLatest { runs ->
            if (runs.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(runs.map { run -> run.status.map { run to it } }) { it.toList() }
            }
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
        backgroundRuns.value = emptyList()
        _target.value = null
    }
}
