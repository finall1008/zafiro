package com.niki914.zafiro.app.ui.model

import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import com.niki914.logging.Logger
import com.niki914.uikit.base.ComposeMVIViewModel
import com.niki914.zafiro.api.util.runCatchingCancellable
import com.niki914.zafiro.app.R
import com.niki914.zafiro.app.ui.settings.form.buildFormSpec
import com.niki914.zafiro.schedule.ScheduledTask
import com.niki914.zafiro.schedule.ScheduledTaskService
import com.niki914.zafiro.service.findService
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** 「重复」的几种预设；[Custom] 时用表单里的自定义星期。 */
enum class ScheduleRepeat(val days: List<Int>?) {
    Daily(emptyList()),
    Weekdays(listOf(1, 2, 3, 4, 5)),
    Weekends(listOf(6, 7)),
    Custom(null);

    companion object {
        fun of(days: List<Int>): ScheduleRepeat =
            entries.firstOrNull { it.days == days.distinct().sorted() } ?: Custom
    }
}

data class ScheduledTaskFormState(
    val editingId: String? = null,
    val name: String = "",
    val prompt: String = "",
    val time: String = "08:00",
    val repeat: ScheduleRepeat = ScheduleRepeat.Daily,
    /** [ScheduleRepeat.Custom] 时的星期，形如 `1,3,5`。 */
    val customDays: String = "",
    val enabled: Boolean = true,
    val initialSnapshot: ScheduledTaskFormSnapshot? = null,
    @param:StringRes val nameErrorResId: Int? = null,
    @param:StringRes val promptErrorResId: Int? = null,
    @param:StringRes val timeErrorResId: Int? = null,
    @param:StringRes val daysErrorResId: Int? = null,
)

data class ScheduledTaskFormSnapshot(
    val name: String,
    val prompt: String,
    val time: String,
    val repeat: ScheduleRepeat,
    val customDays: String,
    val enabled: Boolean,
)

val ScheduledTaskFormSpec = buildFormSpec<ScheduledTaskFormSnapshot, String> {
    field("name", R.string.schedule_field_name) { it.name }
    field("prompt", R.string.schedule_field_prompt) { it.prompt }
    field("time", R.string.schedule_field_time) { it.time }
    field("repeat", R.string.schedule_field_repeat) { it.repeat }
    field("customDays", R.string.schedule_field_custom_days) { it.customDays }
    field("enabled", R.string.schedule_field_enabled) { it.enabled }
}

fun ScheduledTaskFormState.toSnapshot() = ScheduledTaskFormSnapshot(name, prompt, time, repeat, customDays, enabled)

private fun ScheduledTaskFormState.withCurrentSnapshotAsInitial() = copy(initialSnapshot = toSnapshot())

val ScheduledTaskFormState.hasUnsavedChanges: Boolean
    get() = ScheduledTaskFormSpec.hasChanges(initialSnapshot, toSnapshot())

fun ScheduledTaskFormState.unsavedFieldLabelRes(): List<Int> =
    ScheduledTaskFormSpec.dirtyFieldLabelRes(initialSnapshot, toSnapshot())

data class ScheduledTaskSettingsUiState(
    val items: List<ScheduledTask> = emptyList(),
    val formState: ScheduledTaskFormState = ScheduledTaskFormState(),
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val available: Boolean = true,
    val exactAlarmsAllowed: Boolean = true,
    val inlineError: String? = null,
    val deleteConfirmation: String? = null,
    /** 「立即执行」刚派发的任务名，界面提示一次后清掉。 */
    val lastRunNowName: String? = null,
)

sealed interface ScheduledTaskSettingsIntent {
    data object Load : ScheduledTaskSettingsIntent
    data object StartCreate : ScheduledTaskSettingsIntent
    data class StartEdit(val id: String) : ScheduledTaskSettingsIntent
    data class ItemEnabledChanged(val id: String, val value: Boolean) : ScheduledTaskSettingsIntent
    data class NameChanged(val value: String) : ScheduledTaskSettingsIntent
    data class PromptChanged(val value: String) : ScheduledTaskSettingsIntent
    data class TimeChanged(val value: String) : ScheduledTaskSettingsIntent
    data class RepeatChanged(val value: ScheduleRepeat) : ScheduledTaskSettingsIntent
    data class CustomDaysChanged(val value: String) : ScheduledTaskSettingsIntent
    data class EnabledChanged(val value: Boolean) : ScheduledTaskSettingsIntent
    data object Save : ScheduledTaskSettingsIntent
    data object RunNow : ScheduledTaskSettingsIntent
    data object RunNowNoticeShown : ScheduledTaskSettingsIntent
    data object RequestDelete : ScheduledTaskSettingsIntent
    data object DismissDeleteConfirmation : ScheduledTaskSettingsIntent
    data object ConfirmDelete : ScheduledTaskSettingsIntent
}

sealed interface ScheduledTaskSettingsEffect {
    data object ExitDetail : ScheduledTaskSettingsEffect
    data object FocusName : ScheduledTaskSettingsEffect
    data object FocusTime : ScheduledTaskSettingsEffect
    data object FocusPrompt : ScheduledTaskSettingsEffect
}

class ScheduledTaskSettingsViewModel :
    ComposeMVIViewModel<ScheduledTaskSettingsIntent, ScheduledTaskSettingsUiState, ScheduledTaskSettingsEffect>() {

    private val service: ScheduledTaskService? get() = findService<ScheduledTaskService>()

    init {
        viewModelScope.launch { settingsChanges.collect { load() } }
    }

    override fun initUiState(): ScheduledTaskSettingsUiState = ScheduledTaskSettingsUiState()

    override suspend fun handleIntent(intent: ScheduledTaskSettingsIntent) {
        when (intent) {
            ScheduledTaskSettingsIntent.Load -> load()
            ScheduledTaskSettingsIntent.StartCreate -> updateState {
                copy(formState = ScheduledTaskFormState().withCurrentSnapshotAsInitial(), inlineError = null)
            }

            is ScheduledTaskSettingsIntent.StartEdit -> startEdit(intent.id)
            is ScheduledTaskSettingsIntent.ItemEnabledChanged -> toggleItem(intent.id, intent.value)
            is ScheduledTaskSettingsIntent.NameChanged -> editForm { copy(name = intent.value, nameErrorResId = null) }
            is ScheduledTaskSettingsIntent.PromptChanged -> editForm { copy(prompt = intent.value, promptErrorResId = null) }
            is ScheduledTaskSettingsIntent.TimeChanged -> editForm { copy(time = intent.value, timeErrorResId = null) }
            is ScheduledTaskSettingsIntent.RepeatChanged -> editForm { copy(repeat = intent.value, daysErrorResId = null) }
            is ScheduledTaskSettingsIntent.CustomDaysChanged -> editForm { copy(customDays = intent.value, daysErrorResId = null) }
            is ScheduledTaskSettingsIntent.EnabledChanged -> editForm { copy(enabled = intent.value) }
            ScheduledTaskSettingsIntent.Save -> save()
            ScheduledTaskSettingsIntent.RunNow -> runNow()
            ScheduledTaskSettingsIntent.RunNowNoticeShown -> updateState { copy(lastRunNowName = null) }
            ScheduledTaskSettingsIntent.RequestDelete -> {
                val id = currentState.formState.editingId ?: return
                val name = currentState.items.firstOrNull { it.id == id }?.name ?: return
                updateState { copy(deleteConfirmation = name) }
            }

            ScheduledTaskSettingsIntent.DismissDeleteConfirmation -> updateState { copy(deleteConfirmation = null) }
            ScheduledTaskSettingsIntent.ConfirmDelete -> confirmDelete()
        }
    }

    private fun editForm(block: ScheduledTaskFormState.() -> ScheduledTaskFormState) {
        updateState { copy(formState = formState.block(), inlineError = null) }
    }

    private suspend fun load() {
        val service = service
        if (service == null) {
            updateState { copy(isLoading = false, available = false) }
            return
        }
        runCatchingCancellable { service.list() }
            .onSuccess { tasks ->
                updateState {
                    copy(
                        items = tasks,
                        isLoading = false,
                        available = true,
                        exactAlarmsAllowed = service.exactAlarmsAllowed(),
                        inlineError = null,
                    )
                }
            }
            .onFailure { t ->
                Logger.w(LOG_TAG, "load failed reason=${t.message}")
                updateState { copy(isLoading = false, inlineError = t.message) }
            }
    }

    private fun startEdit(id: String) {
        val task = currentState.items.firstOrNull { it.id == id } ?: return
        val repeat = ScheduleRepeat.of(task.days)
        val form = ScheduledTaskFormState(
            editingId = task.id,
            name = task.name,
            prompt = task.prompt,
            time = task.time,
            repeat = repeat,
            customDays = if (repeat == ScheduleRepeat.Custom) task.days.joinToString(",") else "",
            enabled = task.enabled,
        )
        updateState { copy(formState = form.withCurrentSnapshotAsInitial(), inlineError = null) }
    }

    private suspend fun toggleItem(id: String, enabled: Boolean) {
        val service = service ?: return
        updateState { copy(isSaving = true) }
        runCatchingCancellable { service.update(id = id, enabled = enabled) }
            .onFailure { Logger.w(LOG_TAG, "toggle failed id=$id reason=${it.message}") }
        updateState { copy(isSaving = false) }
        notifySettingsChanged()
    }

    private suspend fun save() {
        val service = service ?: return
        val form = currentState.formState
        val name = form.name.trim()
        val prompt = form.prompt.trim()
        val time = normalizeTime(form.time)
        val days = when (form.repeat) {
            ScheduleRepeat.Custom -> parseDays(form.customDays)
            else -> form.repeat.days
        }
        val nameError = if (name.isEmpty()) R.string.schedule_error_name_required else null
        val promptError = if (prompt.isEmpty()) R.string.schedule_error_prompt_required else null
        val timeError = if (time == null) R.string.schedule_error_time_invalid else null
        val daysError = if (days == null) R.string.schedule_error_days_invalid else null
        if (nameError != null || promptError != null || timeError != null || daysError != null) {
            updateState {
                copy(
                    formState = form.copy(
                        nameErrorResId = nameError,
                        promptErrorResId = promptError,
                        timeErrorResId = timeError,
                        daysErrorResId = daysError,
                    )
                )
            }
            when {
                nameError != null -> sendEffect(ScheduledTaskSettingsEffect.FocusName)
                timeError != null -> sendEffect(ScheduledTaskSettingsEffect.FocusTime)
                promptError != null -> sendEffect(ScheduledTaskSettingsEffect.FocusPrompt)
            }
            return
        }
        updateState { copy(isSaving = true, inlineError = null) }
        runCatchingCancellable {
            if (form.editingId == null) {
                val created = service.create(name, prompt, time!!, days!!)
                if (!form.enabled) service.update(id = created.id, enabled = false)
            } else {
                service.update(
                    id = form.editingId,
                    name = name,
                    prompt = prompt,
                    time = time,
                    days = days,
                    enabled = form.enabled,
                ) ?: error("task not found")
            }
        }.onSuccess {
            updateState {
                copy(isSaving = false, formState = form.copy(name = name, prompt = prompt, time = time!!).withCurrentSnapshotAsInitial())
            }
            notifySettingsChanged()
            sendEffect(ScheduledTaskSettingsEffect.ExitDetail)
        }.onFailure { t ->
            Logger.w(LOG_TAG, "save failed reason=${t.message}")
            updateState { copy(isSaving = false, inlineError = t.message) }
        }
    }

    private suspend fun runNow() {
        val service = service ?: return
        val id = currentState.formState.editingId ?: return
        val name = currentState.items.firstOrNull { it.id == id }?.name ?: return
        updateState { copy(isSaving = true) }
        val conversationId = runCatchingCancellable { service.runNow(id) }.getOrNull()
        updateState {
            copy(
                isSaving = false,
                lastRunNowName = if (conversationId != null) name else null,
                inlineError = if (conversationId == null) "run_now failed" else null,
            )
        }
        notifySettingsChanged()
    }

    private suspend fun confirmDelete() {
        val service = service ?: return
        val id = currentState.formState.editingId ?: return
        updateState { copy(deleteConfirmation = null, isSaving = true) }
        runCatchingCancellable { service.delete(id) }
            .onSuccess {
                updateState { copy(isSaving = false, formState = ScheduledTaskFormState()) }
                notifySettingsChanged()
                sendEffect(ScheduledTaskSettingsEffect.ExitDetail)
            }
            .onFailure { t -> updateState { copy(isSaving = false, inlineError = t.message) } }
    }

    private fun notifySettingsChanged() {
        settingsChanges.tryEmit(Unit)
    }

    companion object {
        private const val LOG_TAG = "niki914_zafiro_ScheduledTaskSettingsViewModel"
        val settingsChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        private val TIME_REGEX = Regex("""^(\d{1,2})[:：](\d{2})$""")

        /** 接受 `8:30` / `08:30` / 全角冒号，返回规范的 `HH:mm`；非法时返回 null。 */
        fun normalizeTime(raw: String): String? {
            val match = TIME_REGEX.matchEntire(raw.trim()) ?: return null
            val hour = match.groupValues[1].toInt()
            val minute = match.groupValues[2].toInt()
            if (hour !in 0..23 || minute !in 0..59) return null
            return "%02d:%02d".format(hour, minute)
        }

        /** `1,3,5` / `1 3 5` / `1-5` → 排序去重的 1..7；空或非法返回 null。 */
        fun parseDays(raw: String): List<Int>? {
            val tokens = raw.split(',', '，', ' ', '、').map(String::trim).filter(String::isNotEmpty)
            if (tokens.isEmpty()) return null
            val days = mutableSetOf<Int>()
            for (token in tokens) {
                val range = token.split('-', '~')
                if (range.size == 2) {
                    val start = range[0].toIntOrNull() ?: return null
                    val end = range[1].toIntOrNull() ?: return null
                    if (start !in 1..7 || end !in 1..7 || start > end) return null
                    days += start..end
                } else {
                    val day = token.toIntOrNull()?.takeIf { it in 1..7 } ?: return null
                    days += day
                }
            }
            return days.sorted()
        }
    }
}
