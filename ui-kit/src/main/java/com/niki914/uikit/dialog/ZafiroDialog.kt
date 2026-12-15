package com.niki914.uikit.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor as MaterialLocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aritxonly.teak.common.modal.MiuixDialog
import top.yukonga.miuix.kmp.theme.LocalContentColor as MiuixLocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ZafiroDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissOnBackgroundTap: Boolean = true,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    MiuixDialog(
        show = visible,
        onDismissRequest = {
            if (dismissOnBackgroundTap) {
                onDismissRequest()
            }
        },
        modifier = modifier,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (title != null) {
                CompositionLocalProvider(
                    MaterialLocalContentColor provides MiuixTheme.colorScheme.onSurface,
                    MiuixLocalContentColor provides MiuixTheme.colorScheme.onSurface,
                ) {
                    ProvideTextStyle(
                        value = MiuixTheme.textStyles.title4.copy(
                            color = MiuixTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        ),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            title()
                        }
                    }
                }
            }

            if (text != null || content != null) {
                if (title != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                }
                val bodyScrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(bodyScrollState),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (text != null) {
                        CompositionLocalProvider(
                            MaterialLocalContentColor provides MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            MiuixLocalContentColor provides MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        ) {
                            ProvideTextStyle(
                                value = MiuixTheme.textStyles.body2.copy(
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                ),
                            ) {
                                text()
                            }
                        }
                    }
                    content?.invoke(this)
                }
            }

            if (actions != null) {
                if (title != null || text != null || content != null) {
                    Spacer(modifier = Modifier.height(20.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions,
                )
            }
        }
    }
}
