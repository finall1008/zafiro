package com.niki914.uikit.screen

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.aritxonly.teak.common.chrome.LocalTopBarScrollProgress
import com.aritxonly.teak.common.chrome.ProgressiveTopBarMaterial
import com.aritxonly.teak.common.material.LocalTeakBackdrop
import com.aritxonly.teak.common.modal.RegisterAdvancedMaterialModalBackdrop
import com.niki914.uikit.infra.nav.LocalNavigationEntry
import com.niki914.uikit.infra.nav.TitleBarScrollState
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

private val BottomInsetSpacing = 50.dp
private val ActionButtonBottomSpacing = 24.dp

@Composable
fun ZafiroScreen(
    state: ZafiroScreenState,
    modifier: Modifier = Modifier,
    titleBarScroll: TitleBarScrollState = LocalNavigationEntry.current.titleBarScroll,
    actionsEnabled: Boolean = true,
    isOccluded: Boolean = false,
    leftButtonAlpha: Float = 1f,
    rightButtonAlpha: Float = 1f,
    showLeftButton: Boolean? = null,
    showRightButton: Boolean? = null,
    onLeftClick: (() -> Unit)? = null,
    onRightClick: (() -> Unit)? = null,
    onLeftButtonBoundsChanged: ((Rect) -> Unit)? = null,
    onRightButtonBoundsChanged: ((Rect) -> Unit)? = null,
    leftButton: (@Composable () -> Unit)? = null,
    rightButton: (@Composable () -> Unit)? = null,
    overlayContent: (@Composable () -> Unit)? = null,
    recordContentBackdrop: Boolean = true,
    topBarLoad: TopBarLoad = TopBarLoad.None,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val backgroundColor = MaterialTheme.colorScheme.background
    val contentBackdrop = rememberLayerBackdrop {
        drawRect(backgroundColor)
        drawContent()
    }
    val titleHorizontalPadding = with(density) { 12.dp * 2 + 44.sp.toDp() }
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val buttonSlotHeight = ZafiroTopBarDefaults.ButtonSlotHeight
    val actionBarHeight = topInset + buttonSlotHeight
    val navigationBottomPx = WindowInsets.navigationBars.getBottom(density)
    val navigationBottom = with(density) { navigationBottomPx.toDp() }

    val collapseThreshold = if (state.isTitleCollapsible) TitleBarCollapseThreshold else 0.dp
    val collapseThresholdPx = with(density) { collapseThreshold.toPx() }
    val latestCollapseThresholdPx by rememberUpdatedState(collapseThresholdPx)

    val titleBarScrollConnection = remember(titleBarScroll) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                val scrolledDownPx = -consumed.y
                if (scrolledDownPx != 0f) {
                    titleBarScroll.addScroll(scrolledDownPx, latestCollapseThresholdPx)
                }
                return Offset.Zero
            }
        }
    }

    val collapsed = titleBarScroll.collapsed
    val barTargetProgress = if (state.showBlurLayer && collapsed) 1f else 0f
    val titleTarget = if (state.isTitleCollapsible) collapsed else true
    val baseTitleAlpha by animateFloatAsState(
        targetValue = if (titleTarget) 1f else 0f,
        animationSpec = tween(durationMillis = 260, easing = LinearOutSlowInEasing),
        label = "topBarBaseTitleAlpha",
    )

    SideEffect {
        state.setActionBarHeight(actionBarHeight)
    }

    val activeBackdrop = if (recordContentBackdrop) contentBackdrop else null
    RegisterAdvancedMaterialModalBackdrop(activeBackdrop)

    CompositionLocalProvider(
        LocalTeakBackdrop provides activeBackdrop,
        LocalZafiroScreenContentContext provides ZafiroScreenContentContext(
            topPadding = actionBarHeight,
            bottomPadding = navigationBottom + BottomInsetSpacing,
            actionButtonBottomPadding = navigationBottom + ActionButtonBottomSpacing,
            isTitleCollapsible = state.isTitleCollapsible,
        ),
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(titleBarScrollConnection)
                    .then(if (recordContentBackdrop) Modifier.layerBackdrop(contentBackdrop) else Modifier)
                    .background(backgroundColor),
            ) {
                content()
            }

            CompositionLocalProvider(LocalTopBarScrollProgress provides barTargetProgress) {
                Box(
                    modifier = Modifier
                        .zIndex(2f)
                        .align(Alignment.TopCenter)
                        .fillMaxWidth(),
                ) {
                    ProgressiveTopBarMaterial(
                        enabled = state.showBlurLayer,
                        includeStatusBar = true,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val resolvedShowLeftButton = showLeftButton ?: state.showLeftButton
                        val resolvedShowRightButton = showRightButton ?: state.showRightButton
                        val resolvedOnLeftClick = onLeftClick ?: state.onLeftClick
                        val resolvedOnRightClick = onRightClick ?: state.onRightClick

                        ZafiroTopBar(
                            title = state.title,
                            titleDirection = state.titleDirection,
                            baseTitleAlpha = baseTitleAlpha,
                            topInset = topInset,
                            isOccluded = isOccluded,
                            leftButtonAlpha = leftButtonAlpha,
                            rightButtonAlpha = rightButtonAlpha,
                            showLeftButton = resolvedShowLeftButton,
                            showRightButton = resolvedShowRightButton,
                            actionsEnabled = actionsEnabled,
                            backdrop = activeBackdrop,
                            titleHorizontalPadding = titleHorizontalPadding,
                            onLeftClick = resolvedOnLeftClick,
                            onRightClick = resolvedOnRightClick,
                            onLeftButtonBoundsChanged = onLeftButtonBoundsChanged,
                            onRightButtonBoundsChanged = onRightButtonBoundsChanged,
                            leftButton = leftButton,
                            rightButton = rightButton,
                            overlayContent = overlayContent,
                        )
                        if (topBarLoad != TopBarLoad.None) {
                            val progressLineModifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                            when (topBarLoad) {
                                TopBarLoad.None -> Unit
                                TopBarLoad.Indeterminate -> LinearProgressIndicator(
                                    modifier = progressLineModifier,
                                )
                                is TopBarLoad.Determinate -> LinearProgressIndicator(
                                    progress = { topBarLoad.fraction },
                                    modifier = progressLineModifier,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
