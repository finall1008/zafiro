package com.niki914.uikit.infra.component

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor as MaterialLocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.aritxonly.teak.common.material.GlassTintStyle
import com.aritxonly.teak.common.material.LocalTeakMaterialSpec
import com.aritxonly.teak.common.material.TeakGlassIconButton
import com.aritxonly.teak.common.material.TeakGlassRecipes
import top.yukonga.miuix.kmp.theme.LocalContentColor as MiuixLocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun SheetIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    content: @Composable () -> Unit,
) {
    val fineTuning = LocalTeakMaterialSpec.current.fineTuning
    val baseTint = if (highlighted) {
        MiuixTheme.colorScheme.primaryContainer
    } else {
        MiuixTheme.colorScheme.secondaryContainer
    }
    val resolvedTint = if (enabled) baseTint else baseTint.copy(alpha = 0.48f)
    val contentColor = if (highlighted) {
        MiuixTheme.colorScheme.onPrimaryContainer
    } else {
        MiuixTheme.colorScheme.onSurface
    }.let { color -> if (enabled) color else color.copy(alpha = 0.38f) }

    TeakGlassIconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = 40.dp,
        recipe = TeakGlassRecipes.floatingNavigation(fineTuning),
        tint = resolvedTint,
        tintStyle = if (highlighted && enabled) GlassTintStyle.SeedChromatic else GlassTintStyle.Neutral,
        backdrop = null,
    ) {
        CompositionLocalProvider(
            MaterialLocalContentColor provides contentColor,
            MiuixLocalContentColor provides contentColor,
            content = content,
        )
    }
}

@Composable
fun SheetIconButton(
    imageVector: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    tint: Color = if (highlighted) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    },
) {
    val resolvedTint = if (enabled) tint else tint.copy(alpha = 0.38f)
    SheetIconButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        highlighted = highlighted,
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = resolvedTint,
            modifier = Modifier.size(20.dp),
        )
    }
}
