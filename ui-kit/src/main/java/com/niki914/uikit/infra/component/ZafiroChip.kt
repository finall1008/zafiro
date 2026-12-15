package com.niki914.uikit.infra.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aritxonly.teak.common.material.miuixControlFeedback
import com.niki914.uikit.infra.shape.G2CapsuleShape
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixIndication

@Composable
fun ZafiroChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    minWidth: Dp = 56.dp,
) {
    val shape = G2CapsuleShape()
    val interactionSource = remember { MutableInteractionSource() }
    val indication = remember { MiuixIndication() }

    val targetContainer = when {
        !enabled && selected -> MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
        !enabled -> MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.48f)
        selected -> MiuixTheme.colorScheme.primaryContainer
        else -> MiuixTheme.colorScheme.secondaryContainer
    }
    val targetContent = when {
        !enabled -> MiuixTheme.colorScheme.disabledOnSecondaryVariant
        selected -> MiuixTheme.colorScheme.onPrimaryContainer
        else -> MiuixTheme.colorScheme.onSecondaryContainer
    }
    val targetBorder = when {
        !enabled -> Color.Transparent
        selected -> MiuixTheme.colorScheme.primary.copy(alpha = 0.45f)
        else -> MiuixTheme.colorScheme.outline.copy(alpha = 0.35f)
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = tween(durationMillis = 160),
        label = "ChipContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContent,
        animationSpec = tween(durationMillis = 160),
        label = "ChipContent",
    )
    val borderColor by animateColorAsState(
        targetValue = targetBorder,
        animationSpec = tween(durationMillis = 160),
        label = "ChipBorder",
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = minWidth, minHeight = 36.dp)
            .miuixControlFeedback(enabled = enabled, shape = shape)
            .clip(shape)
            .background(color = containerColor, shape = shape)
            .border(width = 1.dp, color = borderColor, shape = shape)
            .clickable(
                interactionSource = interactionSource,
                indication = indication,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        MiuixText(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
