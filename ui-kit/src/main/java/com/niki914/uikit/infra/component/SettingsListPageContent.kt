package com.niki914.uikit.infra.component

import android.content.res.Configuration
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aritxonly.teak.common.chrome.TeakChromeDefaults
import com.niki914.uikit.infra.component.settings.item.SettingsTokens
import com.niki914.uikit.infra.nav.LocalPageTitle
import com.niki914.uikit.screen.LocalZafiroScreenContentContext
import com.niki914.uikit.screen.ReportTitleBarCollapsed
import com.niki914.uikit.screen.zafiroScreenBottomPadding
import com.niki914.uikit.screen.zafiroScreenTopPadding
import com.niki914.uikit.scroll.ZafiroScrollableContainer
import com.niki914.uikit.scroll.rememberZafiroOverscrollController
import com.niki914.uikit.scroll.rememberZafiroScrollStateAdapter

private val SettingsTitleCollapseThreshold = 55.dp
private const val OverscrollCollapseDamping = 0.52f

@Composable
fun SettingsListPageContent(
    description: String? = null,
    modifier: Modifier = Modifier,
    contentBottomPadding: Dp? = null,
    onBackgroundTap: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollState =
        rememberSaveable(saver = ScrollState.Saver, init = { ScrollState(initial = 0) })
    val collapseRangePx = with(LocalDensity.current) { SettingsTitleCollapseThreshold.toPx() }
    val fadeRangePx = collapseRangePx * TeakChromeDefaults.CollapseFadeFraction
    val isTitleCollapsible = LocalZafiroScreenContentContext.current.isTitleCollapsible

    val resolvedTopPadding = zafiroScreenTopPadding(TeakChromeDefaults.ContentTopPadding)
    val resolvedBottomPadding = contentBottomPadding ?: zafiroScreenBottomPadding()
    val overscrollController = rememberZafiroOverscrollController()
    val scrollbarState = rememberZafiroScrollStateAdapter(scrollState, overscrollController)

    ReportTitleBarCollapsed {
        if (isTitleCollapsible) {
            val upwardOverscrollPx = (-overscrollController.overscrollOffset.value).coerceAtLeast(0f)
            val effectiveScrollPx = scrollState.value + upwardOverscrollPx / OverscrollCollapseDamping
            effectiveScrollPx > fadeRangePx
        } else {
            scrollState.value > 0 || overscrollController.overscrollOffset.value < 0f
        }
    }

    val contentModifier = if (onBackgroundTap != null) {
        Modifier.pointerInput(onBackgroundTap) {
            detectTapGestures(onTap = { onBackgroundTap() })
        }
    } else {
        Modifier
    }

    val configuration = LocalConfiguration.current
    val isCompactPortrait = configuration.smallestScreenWidthDp < 600 &&
        configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    val largeTitleFontSize = if (isCompactPortrait) {
        TeakChromeDefaults.CompactLargeTitleFontSize
    } else {
        TeakChromeDefaults.LargeTitleFontSize
    }

    ZafiroScrollableContainer(
        state = scrollbarState,
        overscrollController = overscrollController,
        topClearance = resolvedTopPadding,
        bottomClearance = resolvedBottomPadding,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(contentModifier)
                .verticalScroll(scrollState)
                .padding(
                    start = TeakChromeDefaults.ContentHorizontalPadding,
                    end = TeakChromeDefaults.ContentHorizontalPadding,
                    top = resolvedTopPadding,
                    bottom = resolvedBottomPadding,
                ),
            verticalArrangement = Arrangement.spacedBy(SettingsTokens.SectionSpacing),
        ) {
            val pageTitle = LocalPageTitle.current
            if (isTitleCollapsible && pageTitle.isNotBlank()) {
                Text(
                    text = pageTitle,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = largeTitleFontSize,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = TeakChromeDefaults.LargeTitleStartPadding,
                            bottom = 4.dp,
                        )
                        .graphicsLayer {
                            val upwardOverscrollPx =
                                (-overscrollController.overscrollOffset.value).coerceAtLeast(0f)
                            val effectiveScrollPx =
                                scrollState.value + upwardOverscrollPx / OverscrollCollapseDamping
                            val fadeProgress = (effectiveScrollPx / fadeRangePx).coerceIn(0f, 1f)
                            alpha = 1f - fadeProgress
                            renderEffect = if (fadeProgress > 0.001f) {
                                val radius = TeakChromeDefaults.CollapseBlurRadius.toPx() * fadeProgress
                                BlurEffect(radius, radius, TileMode.Clamp)
                            } else {
                                null
                            }
                        },
                )
            }
            if (!description.isNullOrBlank()) {
                PageDescriptionText(text = description)
            }
            content()
        }
    }
}
