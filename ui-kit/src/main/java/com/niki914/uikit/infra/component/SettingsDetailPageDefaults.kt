package com.niki914.uikit.infra.component

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object SettingsDetailPageDefaults {
    val HorizontalPadding: Dp = 16.dp
    val VerticalPadding: Dp = 16.dp
    val RootVerticalSpacing: Dp = 16.dp
    val ContentVerticalSpacing: Dp = 12.dp
    val InlineErrorHorizontalPadding: Dp = 16.dp
    val ActionButtonReservedHeight: Dp = 56.dp
    val DividerHorizontalPadding: Dp = 18.dp
    val DividerThickness: Dp = 0.5.dp
}

@Composable
fun SettingsItemDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        thickness = SettingsDetailPageDefaults.DividerThickness,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        modifier = modifier.padding(
            horizontal = SettingsDetailPageDefaults.DividerHorizontalPadding,
        ),
    )
}
