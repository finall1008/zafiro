package com.niki914.uikit.button

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.aritxonly.teak.common.chrome.teakTopBarActionSize
import com.aritxonly.teak.common.material.LocalTeakBackdrop
import com.aritxonly.teak.common.material.LocalTeakMaterialSpec
import com.aritxonly.teak.common.material.TeakGlassIconButton
import com.aritxonly.teak.common.material.TeakGlassRecipes
import top.yukonga.miuix.kmp.blur.Backdrop

@Composable
fun ZafiroTopBarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backdrop: Backdrop? = LocalTeakBackdrop.current,
    onButtonBoundsChanged: ((Rect) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val fineTuning = LocalTeakMaterialSpec.current.fineTuning
    val buttonSize = teakTopBarActionSize()
    val boundsModifier = if (onButtonBoundsChanged != null) {
        Modifier.onGloballyPositioned { coordinates ->
            if (coordinates.isAttached) {
                onButtonBoundsChanged(coordinates.boundsInWindow())
            }
        }
    } else {
        Modifier
    }

    Box(modifier = modifier.then(boundsModifier)) {
        TeakGlassIconButton(
            onClick = onClick,
            enabled = enabled,
            size = buttonSize,
            recipe = TeakGlassRecipes.floatingNavigation(fineTuning),
            backdrop = backdrop,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                content = content,
            )
        }
    }
}
