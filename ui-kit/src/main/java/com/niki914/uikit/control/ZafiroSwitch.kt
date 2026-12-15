package com.niki914.uikit.control

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.basic.SwitchDefaults as MiuixSwitchDefaults

@Composable
fun ZafiroSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    thumbContent: (@Composable () -> Unit)? = null,
    colors: SwitchColors = SwitchDefaults.colors(),
    interactionSource: MutableInteractionSource? = null,
) {
    val defaultMaterialColors = SwitchDefaults.colors()
    val miuixColors = if (colors == defaultMaterialColors) {
        MiuixSwitchDefaults.switchColors()
    } else {
        MiuixSwitchDefaults.switchColors(
            checkedThumbColor = colors.checkedThumbColor,
            uncheckedThumbColor = colors.uncheckedThumbColor,
            disabledCheckedThumbColor = colors.disabledCheckedThumbColor,
            disabledUncheckedThumbColor = colors.disabledUncheckedThumbColor,
            checkedTrackColor = colors.checkedTrackColor,
            uncheckedTrackColor = colors.uncheckedTrackColor,
            disabledCheckedTrackColor = colors.disabledCheckedTrackColor,
            disabledUncheckedTrackColor = colors.disabledUncheckedTrackColor,
        )
    }

    MiuixSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = miuixColors,
        enabled = enabled,
    )
}
