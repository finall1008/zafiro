package com.niki914.uikit.infra.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor as MaterialLocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aritxonly.teak.common.material.miuixControlFeedback
import com.aritxonly.teak.common.modal.MiuixBottomSheet
import com.aritxonly.teak.common.modal.SheetHeight
import com.niki914.uikit.infra.shape.G2FieldShape
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.LocalContentColor as MiuixLocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixIndication

val LocalOptionSheetContentPadding = compositionLocalOf { PaddingValues(0.dp) }

@Composable
fun OptionSheet(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    dismissible: Boolean = true,
    bodyModifier: Modifier = Modifier,
    applyContentPadding: Boolean = true,
    header: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.(dismissThen: (() -> Unit) -> Unit) -> Unit,
) {
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var dismissedForAction by remember { mutableStateOf(false) }

    LaunchedEffect(visible) {
        if (!visible) {
            dismissedForAction = false
        }
    }

    val effectiveVisible = visible && !dismissedForAction

    val dismissThen: (() -> Unit) -> Unit = { action ->
        pendingAction = action
        dismissedForAction = true
        onDismissRequest()
    }

    MiuixBottomSheet(
        show = effectiveVisible,
        title = title,
        onDismissRequest = onDismissRequest,
        onDismissFinished = {
            val action = pendingAction
            pendingAction = null
            action?.invoke()
        },
        modifier = modifier,
        allowDismiss = dismissible,
        sheetHeight = SheetHeight.MEDIUM,
        contentFadeHeight = 12.dp,
        headerContent = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = header,
            )
        },
    ) { innerPadding ->
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val resolvedContentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = innerPadding.calculateTopPadding(),
            bottom = maxOf(innerPadding.calculateBottomPadding(), navBarBottom) + 16.dp,
        )
        CompositionLocalProvider(LocalOptionSheetContentPadding provides resolvedContentPadding) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (applyContentPadding) Modifier.padding(resolvedContentPadding) else Modifier)
                    .then(bodyModifier),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                content(dismissThen)
            }
        }
    }
}

@Composable
fun OptionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    checked: Boolean = false,
    leadingContent: (@Composable () -> Unit)? = null,
) {
    val shape = G2FieldShape(20.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val indication = remember { MiuixIndication() }
    val backgroundColor = if (checked) {
        MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
    } else {
        MiuixTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (checked) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.onSurface
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .miuixControlFeedback(enabled = true, shape = shape)
            .clip(shape)
            .background(color = backgroundColor, shape = shape)
            .clickable(
                interactionSource = interactionSource,
                indication = indication,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingContent != null) {
            CompositionLocalProvider(
                MaterialLocalContentColor provides contentColor,
                MiuixLocalContentColor provides contentColor,
            ) {
                Box(
                    modifier = Modifier.size(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    leadingContent()
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
        }
        MiuixText(
            text = title,
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.body1,
            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (checked) {
            Spacer(modifier = Modifier.width(12.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Selected",
                tint = MiuixTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
