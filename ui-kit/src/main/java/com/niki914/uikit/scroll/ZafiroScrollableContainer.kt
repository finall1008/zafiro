package com.niki914.uikit.scroll

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.niki914.uikit.infra.shape.G2CapsuleShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Stable
interface ZafiroScrollbarState {
    val viewportHeightPx: Float
    val contentHeightPx: Float
    val scrollOffsetPx: Float
    val maxScrollPx: Float
    val isScrollInProgress: Boolean
    val overscrollOffsetPx: Float
    suspend fun scrollBy(deltaPx: Float)
}

@Composable
fun rememberZafiroScrollStateAdapter(
    scrollState: ScrollState,
    overscrollController: ZafiroOverscrollController,
): ZafiroScrollbarState = remember(scrollState, overscrollController) {
    object : ZafiroScrollbarState {
        override val viewportHeightPx: Float
            get() = scrollState.viewportSize.toFloat().let {
                if (it > 0f) it else overscrollController.viewportHeightPx
            }

        override val contentHeightPx: Float
            get() = scrollState.maxValue.toFloat() + viewportHeightPx

        override val scrollOffsetPx: Float
            get() = scrollState.value.toFloat()

        override val maxScrollPx: Float
            get() = scrollState.maxValue.toFloat()

        override val isScrollInProgress: Boolean
            get() = scrollState.isScrollInProgress

        override val overscrollOffsetPx: Float
            get() = overscrollController.overscrollOffset.value

        override suspend fun scrollBy(deltaPx: Float) {
            scrollState.scrollBy(deltaPx)
        }
    }
}

@Composable
fun rememberZafiroLazyListStateAdapter(
    lazyListState: LazyListState,
    overscrollController: ZafiroOverscrollController,
): ZafiroScrollbarState = remember(lazyListState, overscrollController) {
    object : ZafiroScrollbarState {
        private val metrics by derivedStateOf {
            val layoutInfo = lazyListState.layoutInfo
            val visibleItems = layoutInfo.visibleItemsInfo
            val totalCount = layoutInfo.totalItemsCount
            val viewport = layoutInfo.viewportSize.height.toFloat().let {
                if (it > 0f) it else overscrollController.viewportHeightPx
            }
            if (visibleItems.isEmpty() || totalCount == 0 || viewport <= 0f) {
                Triple(viewport, viewport, 0f)
            } else {
                val avgItemHeight = visibleItems.sumOf { it.size }.toFloat() / visibleItems.size
                val estimatedContent = (avgItemHeight * totalCount).coerceAtLeast(viewport)
                val firstVisible = visibleItems.first()
                val offset = (firstVisible.index * avgItemHeight - firstVisible.offset)
                    .coerceIn(0f, max(0f, estimatedContent - viewport))
                Triple(viewport, estimatedContent, offset)
            }
        }

        override val viewportHeightPx: Float
            get() = metrics.first

        override val contentHeightPx: Float
            get() = metrics.second

        override val scrollOffsetPx: Float
            get() = metrics.third

        override val maxScrollPx: Float
            get() = max(0f, metrics.second - metrics.first)

        override val isScrollInProgress: Boolean
            get() = lazyListState.isScrollInProgress

        override val overscrollOffsetPx: Float
            get() = overscrollController.overscrollOffset.value

        override suspend fun scrollBy(deltaPx: Float) {
            lazyListState.scrollBy(deltaPx)
        }
    }
}

@Composable
fun ZafiroScrollableContainer(
    state: ZafiroScrollbarState,
    overscrollController: ZafiroOverscrollController,
    modifier: Modifier = Modifier,
    topClearance: Dp = 0.dp,
    bottomClearance: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }

    val canScroll by remember(state) { derivedStateOf { state.maxScrollPx > 1f } }
    val overscrollActive by remember(state) { derivedStateOf { abs(state.overscrollOffsetPx) > 1f } }

    LaunchedEffect(state.isScrollInProgress, isDragging, overscrollActive, canScroll) {
        if (!canScroll) {
            visible = false
        } else if (state.isScrollInProgress || isDragging || overscrollActive) {
            visible = true
        } else {
            delay(1000L)
            visible = false
        }
    }

    val thumbAlpha by animateFloatAsState(
        targetValue = if (visible && canScroll) 1f else 0f,
        animationSpec = tween(durationMillis = if (visible) 150 else 300),
        label = "ScrollbarAlpha",
    )

    val thumbWidthDp by animateFloatAsState(
        targetValue = if (isDragging) 6f else 4f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "ScrollbarWidth",
    )

    val minThumbHeightPx = with(density) { 36.dp.toPx() }
    val thumbColor = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(
        alpha = if (isDragging) 0.72f else 0.42f,
    )

    ZafiroOverscrollContainer(
        overscrollController = overscrollController,
        modifier = modifier,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()

            if (canScroll) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(
                            top = topClearance + 4.dp,
                            bottom = bottomClearance + 4.dp,
                            end = 4.dp,
                        )
                        .width(16.dp)
                        .graphicsLayer { alpha = thumbAlpha }
                        .onSizeChanged { size ->
                            trackHeightPx = size.height.toFloat()
                        }
                        .pointerInput(state) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    isDragging = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                                onDragEnd = { isDragging = false },
                                onDragCancel = { isDragging = false },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    val availableTrack = computeThumbMetrics(
                                        state = state,
                                        trackHeightPx = trackHeightPx,
                                        minThumbHeightPx = minThumbHeightPx,
                                    ).second
                                    if (availableTrack > 0f && state.maxScrollPx > 0f) {
                                        val scrollDelta = dragAmount * (state.maxScrollPx / availableTrack)
                                        scope.launch {
                                            state.scrollBy(scrollDelta)
                                        }
                                    }
                                },
                            )
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset {
                                val (_, _, offsetY) = computeThumbMetrics(
                                    state = state,
                                    trackHeightPx = trackHeightPx,
                                    minThumbHeightPx = minThumbHeightPx,
                                )
                                IntOffset(x = 0, y = offsetY.roundToInt())
                            }
                            .width(thumbWidthDp.dp)
                            .layout { measurable, constraints ->
                                val thumbHeightPx = computeThumbMetrics(
                                    state = state,
                                    trackHeightPx = trackHeightPx,
                                    minThumbHeightPx = minThumbHeightPx,
                                ).first.roundToInt().coerceAtLeast(0)
                                val placeable = measurable.measure(
                                    constraints.copy(
                                        minHeight = thumbHeightPx,
                                        maxHeight = thumbHeightPx,
                                    ),
                                )
                                layout(placeable.width, placeable.height) {
                                    placeable.placeRelative(0, 0)
                                }
                            }
                            .background(
                                color = thumbColor,
                                shape = G2CapsuleShape(),
                            ),
                    )
                }
            }
        }
    }
}

private fun computeThumbMetrics(
    state: ZafiroScrollbarState,
    trackHeightPx: Float,
    minThumbHeightPx: Float,
): Triple<Float, Float, Float> {
    if (trackHeightPx <= 0f || state.contentHeightPx <= 0f || state.maxScrollPx <= 0f) {
        return Triple(0f, 0f, 0f)
    }
    val viewportRatio = (state.viewportHeightPx / state.contentHeightPx).coerceIn(0.05f, 1f)
    val baseThumb = (trackHeightPx * viewportRatio).coerceIn(minThumbHeightPx, trackHeightPx)
    val overscrollRatio = (abs(state.overscrollOffsetPx) / max(1f, state.viewportHeightPx)).coerceIn(0f, 0.5f)
    val shrunkThumb = (baseThumb * (1f - overscrollRatio * 0.6f)).coerceAtLeast(minThumbHeightPx * 0.6f)
    val availableTrack = max(0f, trackHeightPx - shrunkThumb)
    val scrollFraction = (state.scrollOffsetPx / state.maxScrollPx).coerceIn(0f, 1f)
    val offsetY = if (state.overscrollOffsetPx > 0f) {
        0f
    } else if (state.overscrollOffsetPx < 0f) {
        availableTrack
    } else {
        availableTrack * scrollFraction
    }
    return Triple(shrunkThumb, availableTrack, offsetY)
}
