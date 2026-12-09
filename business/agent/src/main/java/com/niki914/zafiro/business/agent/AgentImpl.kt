// githooks:ignore-file file-token-limit
package com.niki914.zafiro.business.agent

import com.niki914.logging.Logger
import com.niki914.okia.message.ContentBlock
import com.niki914.okia.message.Message
import com.niki914.okia.message.contextTokens
import com.niki914.zafiro.api.Agent
import com.niki914.zafiro.api.Approver
import com.niki914.zafiro.api.TurnStart
import com.niki914.zafiro.api.model.AgentState
import com.niki914.zafiro.api.model.ApprovalDecision
import com.niki914.zafiro.api.model.ApprovalRequest
import com.niki914.zafiro.api.model.Attachment
import com.niki914.zafiro.api.model.ContextUsage
import com.niki914.zafiro.api.model.Conversation
import com.niki914.zafiro.api.model.ConversationId
import com.niki914.zafiro.api.model.Draft
import com.niki914.zafiro.api.model.DraftImage
import com.niki914.zafiro.api.model.QueuedInput
import com.niki914.zafiro.api.model.isRunning
import com.niki914.zafiro.api.telemetry.Metrics
import com.niki914.zafiro.business.agent.AgentImpl.Companion.STATUS_TEXT_THROTTLE_MS
import com.niki914.zafiro.chat.AgentSessionEngine
import com.niki914.zafiro.chat.LlmErrorCode
import com.niki914.zafiro.chat.LlmStreamEvent
import com.niki914.xsettings.XSettings
import com.niki914.zafiro.service.findService
import com.niki914.zafiro.service.requireService
import com.niki914.zafiro.api.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import com.niki914.okia.conversation.Conversation as OkiaConversation

/**
 * `Agent` 的实现类。
 *
 * 每个实例持有一个独立的底层会话引擎 [engine]，具备完全独立的草稿、会话树、执行状态。
 * - [isPersistent] 为 true 时（主前台对话）：首轮自动建档并写入 Room，支持加载历史会话；
 * - [isPersistent] 为 false 时（瞬态任务对话）：纯内存运行，不写 Room 历史，不污染本地数据。
 */
class AgentImpl(
    val engine: AgentSessionEngine = AgentSessionEngine(),
    val isPersistent: Boolean = true,
) : Agent {

    init {
        engine.conversationIdProvider = { conversationFlow.value.id?.value }
    }

    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Logger.e(LOG_TAG, "Uncaught exception in Agent scope: ${throwable.message}", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + coroutineExceptionHandler)

    /** 持久化端口：仅当 isPersistent == true 时由 app 侧提供并在组合根 install。 */
    private fun store(): ConversationStore_Tmp = requireService()

    private companion object {
        const val LOG_TAG = "niki914_zafiro_AgentImpl"
        const val STATUS_TEXT_THROTTLE_MS = 250L
        const val USER_IMAGE_MIME = "image/jpeg"
    }

    private val draftFlow = MutableStateFlow(Draft())
    private val conversationFlow = MutableStateFlow(Conversation())
    private val statusFlow = MutableStateFlow<AgentState>(AgentState.Idle())
    private val approvalFlow = MutableStateFlow<ApprovalRequest?>(null)

    private val roundActive = MutableStateFlow(false)
    internal val isRoundActive: Boolean get() = roundActive.value
    private var streamJob: Job? = null
    private var roundToken = 0
    private var roundEndedReportedToken = 0
    private var lastStatusEmitMs = 0L

    private var reduced = Reduced(Conversation())
    private var reducedStatus = AgentStateReducer.reset()

    /**
     * 插话队列。open = 当前回合仍接受插话；pending = 等引擎取走；injecting = 引擎已取走、
     * 注入事件尚未归约进会话（按 FIFO 与 `SteeringInjected` 事件一一对应）。
     * 引擎在 loop 协程里取，[steer] 在调用方线程里放，全部经 CAS 更新。
     */
    private data class SteerQueue(
        val open: Boolean = false,
        val pending: List<QueuedInput> = emptyList(),
        val injecting: List<QueuedInput> = emptyList(),
    )

    private val steerQueue = MutableStateFlow(SteerQueue())

    override val conversation: StateFlow<Conversation> = conversationFlow.asStateFlow()
    override val draft: StateFlow<Draft> = draftFlow.asStateFlow()

    /**
     * 分子取 [conversation]（回合结束/载入/重置都会改它），分母取引擎当前生效配置的窗口。
     * 两者任一变化即重算，不需要在 [stream]/[load]/[bindConfig]/[discard] 里各自记账，
     * 也不会漏掉 [clearForTest]。
     */
    override val contextUsage: StateFlow<ContextUsage?> =
        combine(conversationFlow, engine.contextWindowTokens) { conversation, windowTokens ->
            conversation.contextTokens?.let { usedTokens ->
                ContextUsage(usedTokens = usedTokens, windowTokens = windowTokens)
            }
        }.stateIn(scope, SharingStarted.Eagerly, null)

    override val queuedInputs: StateFlow<List<QueuedInput>> =
        steerQueue.map { it.injecting + it.pending }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val status: StateFlow<AgentState> =
        combine(statusFlow, approvalFlow) { engineState, pending ->
            pending?.let { AgentState.WaitingApproval(it) } ?: engineState
        }.stateIn(scope, SharingStarted.Eagerly, AgentState.Idle())

    private val approvalMutex = Mutex()

    init {
        engine.agentControlProvider = { this }
        scope.launch {
            draftFlow.collect { draft ->
                for (pending in draft.images.filterIsInstance<DraftImage.Pending>()) ingest(pending)
            }
        }
        if (isPersistent) {
            findService<ConversationStore_Tmp>()?.track(
                agentScope = scope,
                source = engine.currentConversation,
                status = status,
                conversationId = { conversation.value.id?.value },
            )
        }
    }

    override fun updateDraft(transform: (Draft) -> Draft) {
        draftFlow.value = transform(draftFlow.value)
    }

    override fun clearDraft() {
        draftFlow.value = Draft()
    }

    override fun warmup() {
        scope.launch {
            runCatchingCancellable {
                engine.warmup()
            }.onFailure { throwable ->
                Logger.d(LOG_TAG, "agent warmup skipped: ${throwable.message}")
            }
        }
    }

    override fun stream(): TurnStart {
        val draft = draftFlow.value
        if (draft.text.isBlank() && draft.images.isEmpty() && draft.files.isEmpty()) {
            return TurnStart.DraftEmpty
        }
        if (!roundActive.compareAndSet(expect = false, update = true)) return TurnStart.Busy

        val query = draft.text
        val isCompactCommand = draft.images.isEmpty() &&
                draft.files.isEmpty() &&
                query.trim().equals("/compact", ignoreCase = true)

        if (isCompactCommand) {
            draftFlow.value = Draft()
            val token = ++roundToken
            reducedStatus = AgentStateReducer.startRound()
            emitStatus(reducedStatus.status)
            val previousConversation = conversationFlow.value
            foldWith(ConversationReducer.addCompactingDivider(previousConversation))
            streamJob = scope.launch {
                try {
                    runCatchingCancellable {
                        ensureConversation(query)
                        val compacted = engine.compact(force = true)
                        if (compacted) {
                            foldWith(ConversationReducer.markCompacted(conversationFlow.value))
                        } else {
                            foldWith(Reduced(previousConversation))
                        }
                    }.onFailure { throwable ->
                        foldWith(Reduced(previousConversation))
                        Logger.e(LOG_TAG, "compact round failed", throwable)
                    }
                } catch (e: CancellationException) {
                    foldWith(Reduced(previousConversation))
                    throw e
                } finally {
                    if (roundToken == token && statusFlow.value !is AgentState.Stopping) {
                        reducedStatus = AgentStateReducer.reset()
                        emitStatus(reducedStatus.status)
                        streamJob = null
                        roundActive.value = false
                    }
                }
            }
            return TurnStart.Started
        }

        val images = draft.images.mapNotNull { image ->
            when (image) {
                is DraftImage.Pending -> null
                is DraftImage.Ready -> image.attachment
            }
        }
        val files = draft.files
        val contentImages = images.map {
            ContentBlock.Image(it.path, it.mimeType ?: USER_IMAGE_MIME)
        }
        draftFlow.value = Draft()
        steerQueue.value = SteerQueue(open = true)
        reducedStatus = AgentStateReducer.startRound()
        emitStatus(reducedStatus.status)
        foldWith(ConversationReducer.startTurn(conversationFlow.value, query, images, files))
        Metrics.chatTurnStart(hasAttachment = images.isNotEmpty() || files.isNotEmpty())

        val token = ++roundToken
        streamJob = scope.launch {
            try {
                runCatchingCancellable {
                    val conversationId = ensureConversation(query)
                    Logger.i(
                        LOG_TAG,
                        "round started conversationId=${conversationId.value} queryLength=${query.length}"
                    )
                    engine.stream(
                        query = query,
                        images = contentImages,
                        files = files,
                        steering = { closing -> takeSteering(closing) },
                    ).collect { event ->
                            fold(event)
                        }
                }.onFailure { throwable ->
                    Logger.e(
                        LOG_TAG,
                        "round failed errorType=${throwable::class.simpleName} message=${throwable.message}"
                    )
                    val message = throwable.message?.trim()?.takeIf(String::isNotEmpty)
                    if (message != null) fold(LlmStreamEvent.Error(message = message))
                    else {
                        reducedStatus = AgentStateReducer.interrupt(reducedStatus)
                        emitStatus(reducedStatus.status)
                        notifyTurnEnd(token, "error_model")
                    }
                }
            } finally {
                if (roundToken == token && statusFlow.value !is AgentState.Stopping) {
                    if (statusFlow.value.isRunning) {
                        reducedStatus = AgentStateReducer.interrupt(reducedStatus)
                        emitStatus(reducedStatus.status)
                    }
                    streamJob = null
                    roundActive.value = false
                }
            }
        }
        return TurnStart.Started
    }

    override fun steer(): TurnStart {
        val draft = draftFlow.value
        val images = draft.images.filterIsInstance<DraftImage.Ready>().map { it.attachment }
        if (draft.text.isBlank() && images.isEmpty() && draft.files.isEmpty()) {
            return TurnStart.DraftEmpty
        }
        val input = QueuedInput(text = draft.text, images = images, files = draft.files)
        var accepted = false
        steerQueue.update { queue ->
            accepted = queue.open
            if (queue.open) queue.copy(pending = queue.pending + input) else queue
        }
        if (!accepted) return TurnStart.Busy
        draftFlow.value = Draft()
        Logger.i(
            LOG_TAG,
            "steer queued textLength=${input.text.length} images=${images.size} files=${input.files.size}"
        )
        return TurnStart.Started
    }

    override fun stop() {
        if (!roundActive.value || statusFlow.value is AgentState.Stopping) return
        notifyTurnEnd(roundToken, "stopped")
        // 停止即关入口：停止中再插话会被拒（草稿留在输入框），已排队的在回合收尾时退回草稿
        steerQueue.update { it.copy(open = false) }

        activeApproval?.result?.complete(ApprovalDecision.Deny)

        // 写回唯一真源 reduced（不是只改派生流）：只写 conversationFlow 的话，之后
        // 任何一条 fold（如流终态守卫那条 Error）都会按旧快照重算整棵树，把刚标记为
        // 打断的工具块复活成转圈。
        foldWith(reduced.copy(conversation = ConversationReducer.interrupt(reduced.conversation)))
        reducedStatus = AgentStateReducer.stopping(reducedStatus)
        emitStatus(reducedStatus.status)

        val currentJob = streamJob
        val token = roundToken
        scope.launch {
            try {
                engine.stopCurrentRound()
                currentJob?.cancelAndJoin()
            } finally {
                if (roundToken == token) {
                    reducedStatus = AgentStateReducer.interrupt(reducedStatus)
                    emitStatus(reducedStatus.status)
                    streamJob = null
                    roundActive.value = false
                }
            }
        }
    }

    override fun discard() {
        releaseRound()
        engine.bindConfig("")
        reduced = Reduced(Conversation())
        conversationFlow.value = Conversation()
        draftFlow.value = Draft()
        reducedStatus = AgentStateReducer.reset()
        emitStatus(reducedStatus.status)
        scope.launch {
            runCatchingCancellable {
                engine.stopCurrentRound()
                engine.resetConversation()
            }.onFailure { t ->
                Logger.w(LOG_TAG, "discard cleanup failed: ${t.message}", t)
            }
        }
    }

    override fun release() {
        releaseRound()
        engine.bindConfig("")
        reduced = Reduced(Conversation())
        conversationFlow.value = Conversation()
        draftFlow.value = Draft()
        reducedStatus = AgentStateReducer.reset()
        emitStatus(reducedStatus.status)
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        cleanupScope.launch {
            runCatchingCancellable {
                engine.stopCurrentRound()
                engine.closeSession()
            }.onFailure { t ->
                Logger.w(LOG_TAG, "release session cleanup failed", t)
            }
        }
        scope.cancel()
    }

    override fun bindConfig(configId: String) {
        engine.bindConfig(configId)
    }

    override suspend fun load(id: ConversationId) {
        releaseRound()
        reducedStatus = AgentStateReducer.reset()
        emitStatus(reducedStatus.status)
        engine.stopCurrentRound()
        if (!isPersistent) return
        val stored = store().load(id)
        if (stored == null) {
            Logger.w(LOG_TAG, "load skipped notFound id=${id.value}")
            return
        }
        engine.bindConfig(stored.configId)
        engine.openSession(stored.snapshot)
        store().setLastOpened(id)
        reduced = Reduced(stored.conversation.copy(id = id))
        conversationFlow.value = stored.conversation.copy(id = id)
        Logger.i(LOG_TAG, "loaded id=${id.value} turns=${stored.conversation.turns.size}")
    }

    private val approvers = CopyOnWriteArrayList<Approver>()

    private class ActiveApproval(
        val request: ApprovalRequest,
        val result: CompletableDeferred<ApprovalDecision>,
        val scope: CoroutineScope,
        private val onSettled: (ApprovalDecision) -> Unit,
    ) {
        val jobs = ConcurrentHashMap<Approver, Job>()
        val decisions = ConcurrentHashMap<Approver, ApprovalDecision>()

        fun attach(approver: Approver) {
            jobs.computeIfAbsent(approver) { app ->
                scope.launch {
                    runCatchingCancellable {
                        val decision = app.decide(request)
                        decisions[app] = decision
                        if (decision != ApprovalDecision.Abstain) {
                            result.complete(decision)
                            onSettled(decision)
                        } else {
                            checkAllAbstained()
                        }
                    }.onFailure {
                        decisions[app] = ApprovalDecision.Abstain
                        checkAllAbstained()
                    }
                }
            }
        }

        fun detach(approver: Approver) {
            jobs.remove(approver)?.cancel()
            decisions.remove(approver)
        }

        private fun checkAllAbstained() {
            if (jobs.isNotEmpty() && jobs.keys.all { decisions[it] == ApprovalDecision.Abstain } && !result.isCompleted) {
                result.complete(ApprovalDecision.Deny)
            }
        }
    }

    @Volatile
    private var activeApproval: ActiveApproval? = null

    override fun addApprover(approver: Approver) {
        if (!approvers.contains(approver)) {
            approvers.add(approver)
        }
        activeApproval?.attach(approver)
    }

    override fun removeApprover(approver: Approver) {
        approvers.remove(approver)
        activeApproval?.detach(approver)
    }

    /**
     * 只认命令确认框上的点拒绝。弃权凑成的拒绝、屏幕授权拒绝都不停回合。
     * 没装配置时按关闭，模型看到拒绝后继续。
     */
    private fun stopRoundAfterDeniedCommand(
        decision: ApprovalDecision,
        request: ApprovalRequest,
    ) {
        if (decision != ApprovalDecision.Deny) return
        if (request !is ApprovalRequest.ToolExecution) return
        if (findService<XSettings>()?.stopRoundOnCommandDeny?.value != true) return
        stop()
    }

    /**
     * 并发询问所有已注册的 Approver，首个非 Abstain 决策胜出。
     * 若当前在后台运行（无 Approver 接入），则挂起等待，直到前台换绑或外部接入裁决。
     */
    override suspend fun decideApproval(request: ApprovalRequest): ApprovalDecision =
        approvalMutex.withLock {
            coroutineScope {
                val deferred = CompletableDeferred<ApprovalDecision>()
                val approval = ActiveApproval(request, deferred, this) { decision ->
                    stopRoundAfterDeniedCommand(decision, request)
                }
                activeApproval = approval
                approvalFlow.value = request

                approvers.forEach { approval.attach(it) }

                try {
                    deferred.await()
                } finally {
                    approvalFlow.value = null
                    activeApproval = null
                    approval.jobs.values.forEach { it.cancel() }
                }
            }
        }

    /** 单测复位：进程内单例状态跨用例保留（同 `LLMController.resetForTest`）。 */
    internal fun clearForTest() {
        releaseRound()
        approvers.clear()
        activeApproval = null
        approvalFlow.value = null
        reduced = Reduced(Conversation())
        conversationFlow.value = Conversation()
        draftFlow.value = Draft()
        reducedStatus = AgentStateReducer.reset()
        statusFlow.value = reducedStatus.status
        lastStatusEmitMs = 0L
        engine.bindConfig("")
    }

    // ── 内部 ────────────────────────────────────────────────────────────────

    /** 退役当前回合的门禁：旧回合的 finally 不再改它（token 已推进）。 */
    private fun releaseRound() {
        if (roundActive.value) {
            notifyTurnEnd(roundToken, "stopped")
        }
        roundToken++
        roundActive.value = false
        // 会话被换走 / 丢弃：排队的插话属于旧会话，直接作废，不退回草稿
        steerQueue.value = SteerQueue()
        activeApproval?.result?.complete(ApprovalDecision.Deny)
        streamJob?.cancel()
        streamJob = null
    }

    /** 会话树 id 即 Room 会话 id（okia 惰性建实例，首轮发起时建档）。 */
    private suspend fun ensureConversation(firstUserInput: String): ConversationId {
        conversationFlow.value.id?.let { return it }
        val sessionId = ConversationId(engine.ensureSession())
        if (isPersistent) {
            if (store().exists(sessionId)) {
                Logger.i(LOG_TAG, "conversation reused id=${sessionId.value}")
            } else {
                store().create(sessionId, firstUserInput, engine.boundConfigId)
                Logger.i(LOG_TAG, "conversation created id=${sessionId.value}")
            }
            store().setLastOpened(sessionId)
        }
        applySessionId(sessionId)
        return sessionId
    }

    internal fun applySessionId(sessionId: ConversationId) {
        reduced = reduced.copy(conversation = reduced.conversation.copy(id = sessionId))
        conversationFlow.value = reduced.conversation
    }

    private fun fold(event: LlmStreamEvent) {
        var next = if (event is LlmStreamEvent.SteeringInjected) {
            startSteeredTurn()
        } else {
            ConversationReducer.reduce(reduced, event)
        }
        if (event is LlmStreamEvent.Completed || event is LlmStreamEvent.Error) {
            // 回合结束：换成引擎里的最新占用。引擎快照在发事件前已更新，
            // 此刻取到的一定包含本回合刚提交的 usage。
            next = next.copy(
                conversation = next.conversation.copy(
                    contextTokens = contextTokensOf(engine.currentConversation.value)
                        ?: next.conversation.contextTokens,
                ),
            )
        }
        foldWith(next)
        reducedStatus = AgentStateReducer.reduce(reducedStatus, event)
        publishStatus(reducedStatus.status, event)

        when (event) {
            LlmStreamEvent.Completed -> {
                if (statusFlow.value !is AgentState.Stopping) {
                    notifyTurnEnd(roundToken, "success")
                }
            }
            is LlmStreamEvent.Error -> {
                if (statusFlow.value !is AgentState.Stopping) {
                    val status = when (event.code) {
                        LlmErrorCode.Auth, LlmErrorCode.Quota -> "error_auth_quota"
                        LlmErrorCode.Transport, LlmErrorCode.IdleTimeout, LlmErrorCode.RetryExhausted -> "error_network"
                        else -> "error_model"
                    }
                    notifyTurnEnd(roundToken, status)
                }
            }
            else -> Unit
        }
    }

    /**
     * 引擎取走插话（[steer] 排队的那份）。只在回合仍开放时交出；closing 且无可交 = 回合
     * 就此结束，在同一次 CAS 里关入口，此后的 [steer] 返回 Busy，不会落进无人取的队列。
     */
    private fun takeSteering(closing: Boolean): List<QueuedInput> {
        var taken = emptyList<QueuedInput>()
        steerQueue.update { queue ->
            taken = if (queue.open) queue.pending else emptyList()
            when {
                !queue.open -> queue
                taken.isEmpty() -> queue.copy(open = !closing)
                else -> queue.copy(pending = emptyList(), injecting = queue.injecting + taken)
            }
        }
        return taken
    }

    /** 注入事件到达：按 FIFO 认领最早一条已取走的插话，以它的原文开启新回合。 */
    private fun startSteeredTurn(): Reduced {
        var input: QueuedInput? = null
        steerQueue.update { queue ->
            input = queue.injecting.firstOrNull()
            queue.copy(injecting = queue.injecting.drop(1))
        }
        val injected = input ?: return reduced
        return ConversationReducer.startTurn(
            reduced.conversation,
            injected.text,
            injected.images,
            injected.files,
        )
    }

    /**
     * 回合收尾：关入口，没来得及注入的插话退回草稿（文本排在现有草稿之前，附件同理）。
     * 在进入 Idle 之前做，消费方看到 Idle 时草稿已就位。
     */
    private fun settleSteering() {
        val leftover = steerQueue.getAndUpdate { SteerQueue() }.let { it.injecting + it.pending }
        if (leftover.isEmpty()) return
        updateDraft { draft ->
            draft.copy(
                text = (leftover.map { it.text } + draft.text)
                    .filter { it.isNotBlank() }
                    .joinToString("\n\n"),
                images = (leftover.flatMap { it.images }.map { DraftImage.Ready(it) } + draft.images)
                    .distinct(),
                files = (leftover.flatMap { it.files } + draft.files).distinctBy { it.path },
            )
        }
        Logger.i(LOG_TAG, "steering returned to draft count=${leftover.size}")
    }

    private fun notifyTurnEnd(token: Int, status: String) {
        if (roundEndedReportedToken == token) return
        roundEndedReportedToken = token
        Metrics.chatTurnEnd(status)
    }

    /**
     * 当前上下文占用：live 优先（本轮流式中的 usage 一旦上报即最新），
     * 未上报时回落到历史最后一条带记账的助手响应。
     */
    private fun contextTokensOf(conversation: OkiaConversation?): Long? {
        conversation?.live?.usage?.contextTokens?.let { return it }
        return conversation?.history?.asReversed()?.firstNotNullOfOrNull { entry ->
            (entry.message as? Message.Assistant)?.message?.usage?.contextTokens
        }
    }

    /**
     * 状态发射门：换态/终态/新段直通，同态纯文本增长按 [STATUS_TEXT_THROTTLE_MS] 节流。
     *
     * 节流只是少发射中间值：每次换态/终态都用 reducer 手里的全量值直通，
     * 所以订阅方最终收敛无损（StateFlow 的 conflated 语义）。
     */
    private fun publishStatus(state: AgentState, event: LlmStreamEvent) {
        val direct = when {
            state::class != statusFlow.value::class -> true
            event is LlmStreamEvent.Completed || event is LlmStreamEvent.Error -> true
            event is LlmStreamEvent.TextDelta && event.isSegmentStart -> true
            else -> false
        }
        if (direct) {
            emitStatus(state)
            return
        }
        if (state is AgentState.Generating || state is AgentState.Thinking) {
            if (nowMs() - lastStatusEmitMs >= STATUS_TEXT_THROTTLE_MS) {
                emitStatus(state)
            }
            return
        }
        emitStatus(state)
    }

    /** 节流时钟（JVM 可测；250ms 粒度下 NTP 跳变可忽略），仅供 [publishStatus]/[emitStatus] 用。 */
    private fun nowMs(): Long = System.currentTimeMillis()

    /**
     * 状态机外事件（发起/停止/打断/重置）：换态直通，不走文本节流。
     * 也是唯一的状态写入点（[publishStatus] 经它写）：进入 Idle 前先收尾插话队列（见 [settleSteering]）。
     */
    private fun emitStatus(state: AgentState) {
        if (state is AgentState.Idle) settleSteering()
        statusFlow.value = state
        lastStatusEmitMs = nowMs()
    }

    internal fun foldForTest(event: LlmStreamEvent) {
        fold(event)
    }

    private fun foldWith(reduced: Reduced) {
        this.reduced = reduced
        conversationFlow.value = reduced.conversation
    }

    /** Pending 草稿项 → 落盘 → 归约成 Ready；失败即移除该项（消费方从状态看到它消失）。 */
    private suspend fun ingest(pending: DraftImage.Pending) {
        val ingested = runCatching { engine.ingestUserImage(pending.uri) }.getOrNull()
        updateDraft { current ->
            val rest =
                current.images.filterNot { it is DraftImage.Pending && it.uri == pending.uri }
            val images = if (ingested == null) {
                rest
            } else {
                rest + DraftImage.Ready(
                    Attachment(
                        path = ingested.path,
                        mimeType = USER_IMAGE_MIME
                    )
                )
            }
            current.copy(images = images)
        }
    }
}
