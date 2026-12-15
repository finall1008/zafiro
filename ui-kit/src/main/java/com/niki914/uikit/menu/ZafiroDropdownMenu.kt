package com.niki914.uikit.menu

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.aritxonly.teak.common.material.LocalTeakBackdrop
import com.aritxonly.teak.common.modal.TeakAnchoredGlassMenu
import top.yukonga.miuix.kmp.blur.Backdrop

enum class ZafiroMenuAlignment {
    BottomEnd,
    BottomCenter,
    BottomStart,
}

@Composable
fun ZafiroDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    anchorBounds: Rect? = null,
    alignment: ZafiroMenuAlignment = ZafiroMenuAlignment.BottomEnd,
    containerColor: Color? = null,
    scrollable: Boolean = false,
    onProgressChanged: ((Float) -> Unit)? = null,
    backdrop: Backdrop? = LocalTeakBackdrop.current,
    content: @Composable ColumnScope.() -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val latestOnProgressChanged by rememberUpdatedState(onProgressChanged)

    if (onProgressChanged != null) {
        val progress by animateFloatAsState(
            targetValue = if (expanded) 1f else 0f,
            animationSpec = tween(durationMillis = 220),
            label = "ZafiroDropdownMenuProgress",
        )
        LaunchedEffect(progress) {
            latestOnProgressChanged?.invoke(progress)
        }
    }

    val screenLocation = remember(view) { IntArray(2) }
    view.getLocationOnScreen(screenLocation)
    val originX = screenLocation[0].toFloat()
    val originY = screenLocation[1].toFloat()

    val resolvedAnchor = if (anchorBounds != null) {
        anchorBounds.translate(originX, originY)
    } else {
        val widthPx = view.width.takeIf { it > 0 }?.toFloat()
            ?: with(density) { configuration.screenWidthDp.dp.toPx() }
        val topPx = with(density) { 56.dp.toPx() }
        val marginPx = with(density) { 16.dp.toPx() }
        val fallbackSizePx = with(density) { 48.dp.toPx() }
        val localRect = when (alignment) {
            ZafiroMenuAlignment.BottomEnd -> Rect(
                left = (widthPx - marginPx - fallbackSizePx).coerceAtLeast(0f),
                top = topPx,
                right = (widthPx - marginPx).coerceAtLeast(fallbackSizePx),
                bottom = topPx + fallbackSizePx,
            )

            ZafiroMenuAlignment.BottomCenter -> Rect(
                left = (widthPx - fallbackSizePx) / 2f,
                top = topPx,
                right = (widthPx + fallbackSizePx) / 2f,
                bottom = topPx + fallbackSizePx,
            )

            ZafiroMenuAlignment.BottomStart -> Rect(
                left = marginPx,
                top = topPx,
                right = marginPx + fallbackSizePx,
                bottom = topPx + fallbackSizePx,
            )
        }
        localRect.translate(originX, originY)
    }

    CompositionLocalProvider(LocalTeakBackdrop provides backdrop) {
        TeakAnchoredGlassMenu(
            visible = expanded,
            onDismiss = onDismissRequest,
            anchorInWindow = resolvedAnchor,
            modifier = modifier,
        ) {
            if (scrollable) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    content = content,
                )
            } else {
                content()
            }
        }
    }
}
