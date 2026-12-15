package com.niki914.uikit.button

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.aritxonly.teak.common.material.LocalTeakMaterialSpec
import com.aritxonly.teak.common.material.TeakGlassIconButton
import com.aritxonly.teak.common.material.TeakGlassRecipes
import top.yukonga.miuix.kmp.blur.Backdrop

@Composable
fun ZafiroActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backdrop: Backdrop? = null,
    onButtonBoundsChanged: ((Rect) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val fineTuning = LocalTeakMaterialSpec.current.fineTuning
    val boundsModifier = if (onButtonBoundsChanged != null) {
        Modifier.onGloballyPositioned { coordinates ->
            if (coordinates.isAttached) {
                onButtonBoundsChanged(coordinates.boundsInWindow())
            }
        }
    } else {
        Modifier
    }

    Box(modifier = modifier.padding(12.dp)) {
        TeakGlassIconButton(
            onClick = onClick,
            modifier = Modifier
                .requiredSize(48.dp)
                .then(boundsModifier),
            enabled = enabled,
            size = 48.dp,
            recipe = TeakGlassRecipes.floatingNavigation(fineTuning),
            tint = if (backdrop == null) MaterialTheme.colorScheme.surfaceContainerHigh else null,
            backdrop = backdrop,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                content = content,
            )
        }
    }
}
