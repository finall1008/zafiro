package com.niki914.uikit.button

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aritxonly.teak.common.material.LocalTeakBackdrop
import com.aritxonly.teak.common.material.LocalTeakMaterialSpec
import com.aritxonly.teak.common.material.TeakGlassIconButton
import com.aritxonly.teak.common.material.TeakGlassRecipes
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ZafiroScrollToBottomButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    bottomClearance: Dp = 0.dp,
    backdrop: Backdrop? = LocalTeakBackdrop.current,
    icon: (@Composable () -> Unit)? = null,
) {
    val fineTuning = LocalTeakMaterialSpec.current.fineTuning

    AnimatedVisibility(
        visible = visible,
        modifier = modifier.padding(bottom = bottomClearance),
        enter = fadeIn(animationSpec = tween(durationMillis = 180)) + scaleIn(
            initialScale = 0.84f,
            animationSpec = tween(durationMillis = 180),
        ),
        exit = fadeOut(animationSpec = tween(durationMillis = 150)) + scaleOut(
            targetScale = 0.84f,
            animationSpec = tween(durationMillis = 150),
        ),
    ) {
        Box {
            TeakGlassIconButton(
                onClick = onClick,
                size = 40.dp,
                recipe = TeakGlassRecipes.floatingNavigation(fineTuning),
                tint = if (backdrop == null) MaterialTheme.colorScheme.surfaceContainerHigh else null,
                backdrop = backdrop,
            ) {
                CompositionLocalProvider(LocalContentColor provides MiuixTheme.colorScheme.onSurface) {
                    if (icon != null) {
                        icon()
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Scroll to bottom",
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}
