package com.niki914.uikit.infra.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.niki914.uikit.base.LocalAppDarkTheme
import com.niki914.uikit.infra.component.settings.item.SettingsTokens
import com.niki914.uikit.infra.shape.G2CapsuleShape
import kotlin.math.roundToInt

@Composable
fun <T> SettingsSegmentedSelector(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val isDark = LocalAppDarkTheme.current
    val haptics = LocalHapticFeedback.current
    val capsuleShape = remember { G2CapsuleShape() }
    val trackColor = if (isDark) {
        Color.Black.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val pillColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = SettingsTokens.ContentPaddingStart,
                end = SettingsTokens.ContentPaddingEnd,
                top = SettingsTokens.ContentPaddingTop,
                bottom = SettingsTokens.ContentPaddingBottom,
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = SettingsTokens.TitleFontSize,
                fontWeight = FontWeight.Medium,
            ),
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            },
        )
        if (options.isNotEmpty()) {
            val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
            val animatedIndex by animateFloatAsState(
                targetValue = selectedIndex.toFloat(),
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
                label = "settingsSegmentedSelectorIndex",
            )
            val pillHeight = 32.dp
            val trackPadding = 4.dp

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(capsuleShape)
                    .background(trackColor, capsuleShape)
                    .padding(trackPadding),
            ) {
                val segmentWidth = maxWidth / options.size

                Box(
                    modifier = Modifier
                        .offset { IntOffset((segmentWidth.toPx() * animatedIndex).roundToInt(), 0) }
                        .width(segmentWidth)
                        .height(pillHeight)
                        .then(
                            if (!isDark) {
                                Modifier.shadow(elevation = 1.dp, shape = capsuleShape, clip = false)
                            } else {
                                Modifier
                            },
                        )
                        .clip(capsuleShape)
                        .background(
                            color = if (enabled) pillColor else pillColor.copy(alpha = 0.6f),
                            shape = capsuleShape,
                        ),
                )

                Row(modifier = Modifier.fillMaxWidth()) {
                    options.forEach { option ->
                        val isSelected = option == selected
                        val targetTextColor = when {
                            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            isSelected -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val textColor by animateColorAsState(
                            targetValue = targetTextColor,
                            animationSpec = tween(durationMillis = 150),
                            label = "settingsSegmentedOptionColor",
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(pillHeight)
                                .clip(capsuleShape)
                                .semantics {
                                    role = Role.Tab
                                    this.selected = isSelected
                                }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    enabled = enabled,
                                    onClick = {
                                        if (!isSelected) {
                                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                        }
                                        onSelected(option)
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label(option),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = textColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
