package com.niki914.uikit.infra.component.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun resolveSettingIconColors(
    @Suppress("UNUSED_PARAMETER") key: String,
    @Suppress("UNUSED_PARAMETER") index: Int = 0,
): Pair<Color, Color> {
    val primary = MaterialTheme.colorScheme.primary
    return primary.copy(alpha = 0.12f) to primary
}

@Composable
fun resolveSettingIconColors(
    row: SettingsRowSpec,
    index: Int = 0,
    groupKey: String? = null,
): Pair<Color, Color> {
    val effectiveKey = groupKey ?: row.id ?: row.title
    return resolveSettingIconColors(key = effectiveKey, index = index)
}
