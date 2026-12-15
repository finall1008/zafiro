package com.niki914.uikit.scroll

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.asFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

@Stable
class ZafiroOverscrollController internal constructor(
    private val scope: CoroutineScope,
) {
    private val _overscrollOffset: MutableFloatState = mutableFloatStateOf(0f)
    val overscrollOffset: State<Float> = _overscrollOffset.asFloatState()

    var viewportHeightPx: Float by mutableFloatStateOf(0f)
        internal set

    var isRebounding: Boolean by mutableStateOf(false)
        private set

    private var returnJob: Job? = null

    private fun maxOverscrollPx(): Float =
        if (viewportHeightPx > 0f) (viewportHeightPx * 0.25f).coerceIn(120f, 320f) else 220f

    private fun computeResistance(currentOffset: Float): Float {
        val maxOffset = maxOverscrollPx()
        val ratio = (abs(currentOffset) / maxOffset).coerceIn(0f, 1f)
        return (1f - ratio) * 0.55f
    }

    internal fun cancelRebound() {
        returnJob?.cancel()
        returnJob = null
        isRebounding = false
    }

    internal fun triggerReturn(initialVelocity: Float = 0f) {
        val current = _overscrollOffset.floatValue
        if (abs(current) < 0.5f) {
            _overscrollOffset.floatValue = 0f
            isRebounding = false
            return
        }
        returnJob?.cancel()
        isRebounding = true
        returnJob = scope.launch {
            try {
                val animatable = Animatable(current)
                animatable.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                    initialVelocity = initialVelocity,
                ) {
                    _overscrollOffset.floatValue = value
                }
                _overscrollOffset.floatValue = 0f
            } finally {
                isRebounding = false
            }
        }
    }

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            val current = _overscrollOffset.floatValue
            if (abs(current) < 0.01f) return Offset.Zero
            if ((current > 0f && available.y < 0f) || (current < 0f && available.y > 0f)) {
                cancelRebound()
                val next = current + available.y
                val clamped = if ((current > 0f && next < 0f) || (current < 0f && next > 0f)) {
                    0f
                } else {
                    next
                }
                val consumed = clamped - current
                _overscrollOffset.floatValue = clamped
                return Offset(0f, consumed)
            }
            return Offset.Zero
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            if (abs(available.y) < 0.01f) return Offset.Zero
            cancelRebound()
            val current = _overscrollOffset.floatValue
            val delta = available.y * computeResistance(current)
            val maxOffset = maxOverscrollPx()
            _overscrollOffset.floatValue = (current + delta).coerceIn(-maxOffset, maxOffset)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            val current = _overscrollOffset.floatValue
            if (abs(current) >= 0.5f) {
                triggerReturn(initialVelocity = 0f)
                return available
            }
            return Velocity.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            val current = _overscrollOffset.floatValue
            if (abs(current) >= 0.5f) {
                triggerReturn(initialVelocity = 0f)
                return available
            }
            return Velocity.Zero
        }
    }
}

@Composable
fun rememberZafiroOverscrollController(): ZafiroOverscrollController {
    val scope = rememberCoroutineScope()
    return remember(scope) { ZafiroOverscrollController(scope) }
}

@Composable
fun ZafiroOverscrollContainer(
    overscrollController: ZafiroOverscrollController,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .onSizeChanged { size ->
                overscrollController.viewportHeightPx = size.height.toFloat()
            }
            .nestedScroll(overscrollController.nestedScrollConnection)
            .pointerInput(overscrollController) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        val allReleased = event.changes.all { !it.pressed }
                        if (
                            allReleased &&
                            !overscrollController.isRebounding &&
                            abs(overscrollController.overscrollOffset.value) >= 0.5f
                        ) {
                            overscrollController.triggerReturn()
                        }
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier.graphicsLayer {
                translationY = overscrollController.overscrollOffset.value
            },
            content = content,
        )
    }
}
