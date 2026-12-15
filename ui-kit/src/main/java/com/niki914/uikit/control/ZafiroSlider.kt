package com.niki914.uikit.control

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.SliderDefaults as MiuixSliderDefaults

@Composable
fun ZafiroSlider(
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    visibilityThreshold: Float = (valueRange.endInclusive - valueRange.start) / 1000f,
    onValueCommit: ((Float) -> Unit)? = null,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val currentValue = value().coerceIn(valueRange.start, valueRange.endInclusive)
    var latestValue by remember { mutableFloatStateOf(currentValue) }
    LaunchedEffect(currentValue) {
        latestValue = currentValue
    }

    val defaultMaterialColors = SliderDefaults.colors()
    val miuixColors = if (colors == defaultMaterialColors) {
        MiuixSliderDefaults.sliderColors()
    } else {
        MiuixSliderDefaults.sliderColors(
            foregroundColor = colors.activeTrackColor,
            disabledForegroundColor = colors.disabledActiveTrackColor,
            backgroundColor = colors.inactiveTrackColor,
            disabledBackgroundColor = colors.disabledInactiveTrackColor,
            thumbColor = colors.thumbColor,
            disabledThumbColor = colors.disabledThumbColor,
            keyPointColor = colors.inactiveTickColor,
            keyPointForegroundColor = colors.activeTickColor,
        )
    }

    MiuixSlider(
        value = currentValue,
        onValueChange = { next ->
            latestValue = next
            onValueChange(next)
        },
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = {
            onValueCommit?.invoke(latestValue)
            onValueChangeFinished?.invoke()
        },
        colors = miuixColors,
        showKeyPoints = steps > 0,
    )
}

@Composable
fun ZafiroSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    visibilityThreshold: Float = (valueRange.endInclusive - valueRange.start) / 1000f,
    onValueCommit: ((Float) -> Unit)? = null,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(),
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    ZafiroSlider(
        value = { value },
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        visibilityThreshold = visibilityThreshold,
        onValueCommit = onValueCommit,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
        interactionSource = interactionSource,
    )
}
