package com.niki914.uikit.screen.internal

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.aritxonly.teak.common.chrome.TeakChromeDefaults
import com.aritxonly.teak.common.chrome.isCompactPortraitTopBar
import com.niki914.uikit.button.ZafiroTopBarButton
import com.niki914.uikit.screen.TitleDirection
import com.niki914.uikit.screen.ZafiroScreenTitle
import com.niki914.uikit.screen.ZafiroTopBarDefaults
import top.yukonga.miuix.kmp.blur.Backdrop

@Composable
internal fun ZafiroTopBarLayout(
    title: ZafiroScreenTitle,
    titleDirection: TitleDirection,
    baseTitleAlpha: Float,
    topInset: Dp,
    modifier: Modifier = Modifier,
    isOccluded: Boolean = false,
    leftButtonAlpha: Float = 1f,
    rightButtonAlpha: Float = 1f,
    showLeftButton: Boolean = true,
    showRightButton: Boolean = true,
    actionsEnabled: Boolean = true,
    backdrop: Backdrop? = null,
    titleHorizontalPadding: Dp = ZafiroTopBarDefaults.TitleHorizontalPadding,
    onLeftClick: (() -> Unit)? = null,
    onRightClick: (() -> Unit)? = null,
    onLeftButtonBoundsChanged: ((Rect) -> Unit)? = null,
    onRightButtonBoundsChanged: ((Rect) -> Unit)? = null,
    leftButton: (@Composable () -> Unit)? = null,
    rightButton: (@Composable () -> Unit)? = null,
    overlayContent: (@Composable () -> Unit)? = null,
) {
    val titleDuration = 320
    val occludedAlpha by animateFloatAsState(
        targetValue = if (isOccluded) 0f else 1f,
        animationSpec = tween(durationMillis = 200, easing = LinearOutSlowInEasing),
        label = "zafiroTopBarOccludedAlpha",
    )
    val effectiveTitleAlpha = baseTitleAlpha * occludedAlpha

    // WHY: cache the last non-null button content so exit animations render instead of flashing blank.
    var lastNonNullLeftButton by remember { mutableStateOf(leftButton) }
    if (leftButton != null) {
        lastNonNullLeftButton = leftButton
    }
    val displayedLeftButton = leftButton ?: lastNonNullLeftButton
    val isLeftButtonVisible = showLeftButton && leftButton != null

    var lastNonNullRightButton by remember { mutableStateOf(rightButton) }
    if (rightButton != null) {
        lastNonNullRightButton = rightButton
    }
    val displayedRightButton = rightButton ?: lastNonNullRightButton
    val isRightButtonVisible = showRightButton && rightButton != null
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val dirSign = if (isLtr) 1 else -1

    val buttonEnter = remember {
        fadeIn(tween(260, easing = LinearOutSlowInEasing)) +
            scaleIn(initialScale = 0.7f, animationSpec = tween(260, easing = LinearOutSlowInEasing))
    }
    val buttonExit = remember {
        fadeOut(tween(220, easing = LinearOutSlowInEasing)) +
            scaleOut(targetScale = 0.7f, animationSpec = tween(220, easing = LinearOutSlowInEasing))
    }

    val smallTitleSize = if (isCompactPortraitTopBar()) {
        TeakChromeDefaults.CompactSmallTitleFontSize
    } else {
        TeakChromeDefaults.SmallTitleFontSize
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(topInset + ZafiroTopBarDefaults.ButtonSlotHeight)
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(horizontal = ZafiroTopBarDefaults.HorizontalPadding),
    ) {
        val effectiveHorizontalPadding by animateDpAsState(
            targetValue = if (!isLeftButtonVisible && !isRightButtonVisible) {
                ZafiroTopBarDefaults.ExpandedContentPadding - ZafiroTopBarDefaults.HorizontalPadding
            } else {
                titleHorizontalPadding
            },
            animationSpec = tween(durationMillis = titleDuration, easing = FastOutSlowInEasing),
            label = "zafiroTopBarHorizontalPadding",
        )

        AnimatedContent(
            targetState = title,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = topInset)
                .fillMaxHeight()
                .padding(horizontal = effectiveHorizontalPadding),
            contentKey = { it.key ?: it },
            transitionSpec = {
                val titleEasing = FastOutSlowInEasing
                val enterForward = slideInHorizontally(
                    animationSpec = tween(titleDuration, easing = titleEasing),
                    initialOffsetX = { fullWidth -> fullWidth * dirSign },
                ) + fadeIn(tween(titleDuration, easing = titleEasing))
                val exitForward = slideOutHorizontally(
                    animationSpec = tween(titleDuration, easing = titleEasing),
                    targetOffsetX = { fullWidth -> -fullWidth * dirSign },
                ) + fadeOut(tween(titleDuration, easing = titleEasing))
                val enterBack = slideInHorizontally(
                    animationSpec = tween(titleDuration, easing = titleEasing),
                    initialOffsetX = { fullWidth -> -fullWidth * dirSign },
                ) + fadeIn(tween(titleDuration, easing = titleEasing))
                val exitBack = slideOutHorizontally(
                    animationSpec = tween(titleDuration, easing = titleEasing),
                    targetOffsetX = { fullWidth -> fullWidth * dirSign },
                ) + fadeOut(tween(titleDuration, easing = titleEasing))

                when (titleDirection) {
                    TitleDirection.Forward -> enterForward togetherWith exitForward
                    TitleDirection.Back -> enterBack togetherWith exitBack
                    TitleDirection.None -> {
                        ContentTransform(
                            targetContentEnter = EnterTransition.None,
                            initialContentExit = ExitTransition.None,
                            sizeTransform = SizeTransform(clip = false),
                        )
                    }
                }.using(SizeTransform(clip = false))
            },
            label = "zafiroTitle",
        ) { targetTitle ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = effectiveTitleAlpha },
                contentAlignment = Alignment.Center,
            ) {
                when (targetTitle) {
                    is ZafiroScreenTitle.Text -> Text(
                        text = targetTitle.value,
                        modifier = Modifier.fillMaxWidth(),
                        style = TextStyle(
                            fontSize = smallTitleSize,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    is ZafiroScreenTitle.Content -> targetTitle.content()
                }
            }
        }

        displayedLeftButton?.let { buttonContent ->
            AnimatedVisibility(
                visible = isLeftButtonVisible,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(top = topInset),
                enter = buttonEnter,
                exit = buttonExit,
            ) {
                Box(modifier = Modifier.graphicsLayer { alpha = leftButtonAlpha }) {
                    ZafiroTopBarButton(
                        onClick = { onLeftClick?.invoke() },
                        enabled = actionsEnabled && isLeftButtonVisible,
                        backdrop = backdrop,
                        onButtonBoundsChanged = onLeftButtonBoundsChanged,
                        content = buttonContent,
                    )
                }
            }
        }

        displayedRightButton?.let { buttonContent ->
            AnimatedVisibility(
                visible = isRightButtonVisible,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(top = topInset),
                enter = buttonEnter,
                exit = buttonExit,
            ) {
                Box(modifier = Modifier.graphicsLayer { alpha = rightButtonAlpha }) {
                    ZafiroTopBarButton(
                        onClick = { onRightClick?.invoke() },
                        enabled = actionsEnabled && isRightButtonVisible,
                        backdrop = backdrop,
                        onButtonBoundsChanged = onRightButtonBoundsChanged,
                        content = buttonContent,
                    )
                }
            }
        }

        overlayContent?.let { overlay ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topInset),
                contentAlignment = Alignment.Center,
            ) {
                overlay()
            }
        }
    }
}
