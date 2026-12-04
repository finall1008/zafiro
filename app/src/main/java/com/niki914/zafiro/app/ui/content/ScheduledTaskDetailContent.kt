package com.niki914.zafiro.app.ui.content

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.niki914.uikit.dialog.ZafiroConfirmationDialog
import com.niki914.uikit.infra.component.SettingNavigationItem
import com.niki914.uikit.infra.component.SettingToggleItem
import com.niki914.uikit.infra.component.SettingsConnectedGroup
import com.niki914.uikit.infra.component.SettingsSegmentedSelector
import com.niki914.uikit.infra.nav.pageViewModel
import com.niki914.zafiro.app.R
import com.niki914.zafiro.app.ui.model.ScheduleRepeat
import com.niki914.zafiro.app.ui.model.ScheduledTaskSettingsEffect
import com.niki914.zafiro.app.ui.model.ScheduledTaskSettingsIntent
import com.niki914.zafiro.app.ui.model.ScheduledTaskSettingsUiState
import com.niki914.zafiro.app.ui.model.ScheduledTaskSettingsViewModel
import com.niki914.zafiro.app.ui.model.hasUnsavedChanges
import com.niki914.zafiro.app.ui.model.unsavedFieldLabelRes
import com.niki914.zafiro.app.ui.nav.ScheduledTaskDetailPage
import com.niki914.zafiro.app.ui.settings.form.EditableSettingsDetailChrome
import com.niki914.zafiro.app.ui.settings.form.EditableSettingsDetailFormScaffold
import com.niki914.zafiro.app.ui.settings.form.SettingControlledExpandableTextItem

private enum class ScheduledTaskField { Name, Time, CustomDays, Prompt }

@Composable
fun ScheduledTaskDetailContent(
    page: ScheduledTaskDetailPage,
    onBack: () -> Unit,
) {
    val viewModel = pageViewModel<ScheduledTaskSettingsViewModel>()
    val uiState by viewModel.uiStateFlow.collectAsState()
    var focusField by rememberSaveable { mutableStateOf<ScheduledTaskField?>(null) }
    val context = LocalContext.current

    EditableSettingsDetailChrome(
        isCreating = page.isCreating,
        hasUnsavedChanges = { uiState.formState.hasUnsavedChanges },
        unsavedFieldLabelRes = { uiState.formState.unsavedFieldLabelRes() },
        onDelete = { viewModel.sendIntent(ScheduledTaskSettingsIntent.RequestDelete) },
        onDiscardChanges = onBack,
        hasDeleteConfirmation = { uiState.deleteConfirmation != null },
        onDismissDeleteConfirmation = { viewModel.sendIntent(ScheduledTaskSettingsIntent.DismissDeleteConfirmation) },
    ) {
        ScheduledTaskDetailBody(
            uiState = uiState,
            isCreating = page.isCreating,
            focusField = focusField,
            onFocusHandled = { focusField = null },
            send = viewModel::sendIntent,
        )
        ZafiroConfirmationDialog(
            visible = uiState.deleteConfirmation != null,
            onDismissRequest = { viewModel.sendIntent(ScheduledTaskSettingsIntent.DismissDeleteConfirmation) },
            title = stringResource(R.string.schedule_delete_dialog_title),
            text = stringResource(R.string.schedule_delete_dialog_text, uiState.deleteConfirmation.orEmpty()),
            negativeButtonText = stringResource(R.string.delete_dialog_cancel),
            positiveButtonText = stringResource(R.string.delete_dialog_confirm),
            onNegativeClick = { viewModel.sendIntent(ScheduledTaskSettingsIntent.DismissDeleteConfirmation) },
            onPositiveClick = { viewModel.sendIntent(ScheduledTaskSettingsIntent.ConfirmDelete) },
        )
    }

    LaunchedEffect(page.routeKey) {
        viewModel.sendIntent(
            if (page.isCreating) ScheduledTaskSettingsIntent.StartCreate else ScheduledTaskSettingsIntent.Load
        )
    }
    LaunchedEffect(page.routeKey, uiState.items, page.isCreating) {
        val id = page.taskId
        if (!page.isCreating && id != null && uiState.formState.editingId != id && uiState.items.any { it.id == id }) {
            viewModel.sendIntent(ScheduledTaskSettingsIntent.StartEdit(id))
        }
    }
    val runNowName = uiState.lastRunNowName
    val runNowText = runNowName?.let { stringResource(R.string.schedule_run_now_started, it) }
    LaunchedEffect(runNowText) {
        if (runNowText != null) {
            Toast.makeText(context, runNowText, Toast.LENGTH_SHORT).show()
            viewModel.sendIntent(ScheduledTaskSettingsIntent.RunNowNoticeShown)
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.uiEffect.collect { effect ->
            when (effect) {
                ScheduledTaskSettingsEffect.ExitDetail -> onBack()
                ScheduledTaskSettingsEffect.FocusName -> focusField = ScheduledTaskField.Name
                ScheduledTaskSettingsEffect.FocusTime -> focusField = ScheduledTaskField.Time
                ScheduledTaskSettingsEffect.FocusPrompt -> focusField = ScheduledTaskField.Prompt
            }
        }
    }
}

@Composable
private fun ScheduledTaskDetailBody(
    uiState: ScheduledTaskSettingsUiState,
    isCreating: Boolean,
    focusField: ScheduledTaskField?,
    onFocusHandled: () -> Unit,
    send: (ScheduledTaskSettingsIntent) -> Unit,
) {
    val form = uiState.formState
    val editing = uiState.items.firstOrNull { it.id == form.editingId }
    val editable = !uiState.isSaving

    EditableSettingsDetailFormScaffold(
        actionText = stringResource(R.string.schedule_save_action),
        requestedFocusField = focusField,
        onRequestedFocusHandled = onFocusHandled,
        onActionClick = { send(ScheduledTaskSettingsIntent.Save) },
        description = stringResource(R.string.schedule_page_description),
        inlineErrorText = uiState.inlineError,
        actionEnabled = editable,
    ) { controller ->
        SettingsConnectedGroup {
            item { shape, isStandalone, _ ->
                SettingControlledExpandableTextItem(
                    field = ScheduledTaskField.Name,
                    controller = controller,
                    title = stringResource(R.string.schedule_field_name),
                    value = form.name,
                    onValueChange = { send(ScheduledTaskSettingsIntent.NameChanged(it)) },
                    placeholder = stringResource(R.string.schedule_field_name_hint),
                    description = form.nameErrorResId?.let { stringResource(it) },
                    enabled = editable,
                    shape = shape,
                    isStandaloneCard = isStandalone,
                )
            }
            item { shape, isStandalone, _ ->
                SettingToggleItem(
                    title = stringResource(R.string.schedule_field_enabled),
                    checked = form.enabled,
                    enabled = editable,
                    shape = shape,
                    isStandaloneCard = isStandalone,
                    onCheckedChange = { send(ScheduledTaskSettingsIntent.EnabledChanged(it)) },
                )
            }
        }

        SettingsConnectedGroup {
            item { shape, isStandalone, _ ->
                SettingControlledExpandableTextItem(
                    field = ScheduledTaskField.Time,
                    controller = controller,
                    title = stringResource(R.string.schedule_field_time),
                    value = form.time,
                    onValueChange = { send(ScheduledTaskSettingsIntent.TimeChanged(it)) },
                    placeholder = stringResource(R.string.schedule_field_time_hint),
                    description = form.timeErrorResId?.let { stringResource(it) },
                    enabled = editable,
                    shape = shape,
                    isStandaloneCard = isStandalone,
                )
            }
            item { _, _, _ ->
                SettingsSegmentedSelector(
                    title = stringResource(R.string.schedule_field_repeat),
                    options = ScheduleRepeat.entries,
                    selected = form.repeat,
                    label = { repeat ->
                        when (repeat) {
                            ScheduleRepeat.Daily -> stringResource(R.string.schedule_repeat_daily)
                            ScheduleRepeat.Weekdays -> stringResource(R.string.schedule_repeat_weekdays)
                            ScheduleRepeat.Weekends -> stringResource(R.string.schedule_repeat_weekends)
                            ScheduleRepeat.Custom -> stringResource(R.string.schedule_repeat_custom)
                        }
                    },
                    onSelected = { send(ScheduledTaskSettingsIntent.RepeatChanged(it)) },
                    enabled = editable,
                )
            }
            if (form.repeat == ScheduleRepeat.Custom) {
                item { shape, isStandalone, _ ->
                    SettingControlledExpandableTextItem(
                        field = ScheduledTaskField.CustomDays,
                        controller = controller,
                        title = stringResource(R.string.schedule_field_custom_days),
                        value = form.customDays,
                        onValueChange = { send(ScheduledTaskSettingsIntent.CustomDaysChanged(it)) },
                        placeholder = stringResource(R.string.schedule_field_custom_days_hint),
                        description = form.daysErrorResId?.let { stringResource(it) },
                        enabled = editable,
                        shape = shape,
                        isStandaloneCard = isStandalone,
                    )
                }
            }
        }

        SettingsConnectedGroup {
            item { shape, isStandalone, _ ->
                SettingControlledExpandableTextItem(
                    field = ScheduledTaskField.Prompt,
                    controller = controller,
                    title = stringResource(R.string.schedule_field_prompt),
                    value = form.prompt,
                    onValueChange = { send(ScheduledTaskSettingsIntent.PromptChanged(it)) },
                    placeholder = stringResource(R.string.schedule_field_prompt_hint),
                    description = form.promptErrorResId?.let { stringResource(it) },
                    enabled = editable,
                    shape = shape,
                    isStandaloneCard = isStandalone,
                    minLines = 4,
                    maxLines = 12,
                )
            }
        }

        if (!isCreating && editing != null) {
            val parts = listOfNotNull(
                editing.nextRunAt?.takeIf { editing.enabled }
                    ?.let { stringResource(R.string.schedule_next_run, formatScheduleTime(it)) },
                editing.lastRunAt?.let { stringResource(R.string.schedule_last_run, formatScheduleTime(it)) },
            )
            SettingsConnectedGroup {
                item { shape, isStandalone, _ ->
                    SettingNavigationItem(
                        title = stringResource(R.string.schedule_run_now),
                        summary = (listOf(stringResource(R.string.schedule_run_now_summary)) + parts).joinToString("\n"),
                        enabled = editable,
                        shape = shape,
                        isStandaloneCard = isStandalone,
                        onClick = { send(ScheduledTaskSettingsIntent.RunNow) },
                    )
                }
            }
        }
    }
}
