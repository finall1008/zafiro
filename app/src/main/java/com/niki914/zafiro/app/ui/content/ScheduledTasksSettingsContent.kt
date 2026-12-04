package com.niki914.zafiro.app.ui.content

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import com.niki914.uikit.infra.component.settings.SettingsPageSpec
import com.niki914.uikit.infra.component.settings.SettingsRowAction
import com.niki914.uikit.infra.component.settings.SettingsRowSpec
import com.niki914.uikit.infra.component.settings.SettingsSectionLayout
import com.niki914.uikit.infra.component.settings.SettingsSectionSpec
import com.niki914.uikit.infra.component.settings.SettingsSpecPageContent
import com.niki914.uikit.infra.nav.pageViewModel
import com.niki914.zafiro.app.R
import com.niki914.zafiro.app.ui.PageChromeContribution
import com.niki914.zafiro.app.ui.RegisterPageChrome
import com.niki914.zafiro.app.ui.model.ScheduleRepeat
import com.niki914.zafiro.app.ui.model.ScheduledTaskSettingsIntent
import com.niki914.zafiro.app.ui.model.ScheduledTaskSettingsViewModel
import com.niki914.zafiro.app.ui.nav.TopBarActionSpec
import com.niki914.zafiro.schedule.ScheduledTask
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private const val SCHEDULE_ROW_ID_PREFIX = "schedule.task."

@Composable
fun ScheduledTasksSettingsContent(
    onOpenTaskDetail: (title: String, id: String?, isCreating: Boolean) -> Unit,
) {
    val viewModel = pageViewModel<ScheduledTaskSettingsViewModel>()
    val uiState by viewModel.uiStateFlow.collectAsState()
    val createTitle = stringResource(R.string.schedule_editor_title_create)
    val latestOnOpen by rememberUpdatedState(onOpenTaskDetail)
    val chrome = remember(createTitle) {
        PageChromeContribution(
            rightAction = TopBarActionSpec(
                icon = Icons.Default.Add,
                onClick = { latestOnOpen(createTitle, null, true) },
                contentDescription = "Add Button",
            ),
        )
    }
    RegisterPageChrome(chrome)

    LaunchedEffect(Unit) {
        viewModel.sendIntent(ScheduledTaskSettingsIntent.Load)
    }

    val description = buildString {
        append(
            when {
                !uiState.available -> stringResource(R.string.schedule_unavailable)
                uiState.isLoading || uiState.items.isNotEmpty() -> stringResource(R.string.schedule_page_description)
                else -> stringResource(R.string.schedule_page_empty_description)
            }
        )
        if (uiState.available && !uiState.exactAlarmsAllowed) {
            append("\n\n")
            append(stringResource(R.string.schedule_exact_alarm_warning))
        }
    }
    val loadingText = stringResource(R.string.schedule_loading)
    val summaries = uiState.items.map { scheduleSummary(it) }

    val sections = when {
        uiState.isLoading -> listOf(
            SettingsSectionSpec(
                layout = SettingsSectionLayout.GroupedCard,
                rows = listOf(SettingsRowSpec.Message(title = loadingText)),
            )
        )

        uiState.items.isNotEmpty() -> listOf(
            SettingsSectionSpec(
                layout = SettingsSectionLayout.CardList,
                rows = uiState.items.mapIndexed { index, task ->
                    SettingsRowSpec.ToggleNavigation(
                        id = SCHEDULE_ROW_ID_PREFIX + task.id,
                        title = task.name,
                        summary = summaries[index],
                        checked = task.enabled,
                        enabled = !uiState.isSaving,
                    )
                },
            )
        )

        else -> emptyList()
    }

    SettingsSpecPageContent(spec = SettingsPageSpec(description = description, sections = sections)) { action ->
        when (action) {
            is SettingsRowAction.Navigate -> {
                val id = action.id.removePrefix(SCHEDULE_ROW_ID_PREFIX)
                val task = uiState.items.firstOrNull { it.id == id } ?: return@SettingsSpecPageContent
                onOpenTaskDetail(task.name, task.id, false)
            }

            is SettingsRowAction.ToggleChanged -> {
                val id = action.id.removePrefix(SCHEDULE_ROW_ID_PREFIX)
                viewModel.sendIntent(ScheduledTaskSettingsIntent.ItemEnabledChanged(id, action.checked))
            }

            else -> Unit
        }
    }
}

/** 「工作日 08:30 · 下次 12-07 08:30」；暂停时显示「已暂停」。 */
@Composable
internal fun scheduleSummary(task: ScheduledTask): String {
    val repeat = repeatLabel(task.days)
    val head = "$repeat ${task.time}"
    val nextRunAt = task.nextRunAt
    val tail = when {
        !task.enabled -> stringResource(R.string.schedule_disabled)
        nextRunAt != null -> stringResource(R.string.schedule_next_run, formatScheduleTime(nextRunAt))
        else -> null
    }
    return if (tail == null) head else "$head · $tail"
}

@Composable
internal fun repeatLabel(days: List<Int>): String = when (ScheduleRepeat.of(days)) {
    ScheduleRepeat.Daily -> stringResource(R.string.schedule_repeat_daily)
    ScheduleRepeat.Weekdays -> stringResource(R.string.schedule_repeat_weekdays)
    ScheduleRepeat.Weekends -> stringResource(R.string.schedule_repeat_weekends)
    ScheduleRepeat.Custom -> days.joinToString("、") {
        DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.getDefault())
    }
}

private val SCHEDULE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

internal fun formatScheduleTime(ms: Long): String =
    SCHEDULE_TIME_FORMAT.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
