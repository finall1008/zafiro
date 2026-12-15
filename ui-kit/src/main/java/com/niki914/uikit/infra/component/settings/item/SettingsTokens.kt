package com.niki914.uikit.infra.component.settings.item

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object SettingsTokens {
    val CardCornerRadius: Dp = 22.dp
    val CardPaddingHorizontal: Dp = 16.dp
    val CardPaddingVertical: Dp = 8.dp
    val SectionSpacing: Dp = 12.dp

    val ContentPaddingStart: Dp = 18.dp
    val ContentPaddingEnd: Dp = 18.dp
    val ContentPaddingTop: Dp = 14.dp
    val ContentPaddingBottom: Dp = 14.dp

    val ContentPadding: PaddingValues = PaddingValues(
        start = ContentPaddingStart,
        top = ContentPaddingTop,
        end = ContentPaddingEnd,
        bottom = ContentPaddingBottom,
    )

    val ItemMinHeight: Dp = 0.dp
    val SlotGutter: Dp = 12.dp
    val TextSpacing: Dp = 3.dp
    val SummaryStartIndent: Dp = 0.dp

    const val MaxPreviewWidthRatio: Float = 0.24f
    const val MaxTitleLines: Int = 2
    const val MaxSummaryLines: Int = 2
    const val MaxTotalLines: Int = 4

    val ChevronSize: Dp = 18.dp
    val PlainIconSize: Dp = 22.dp
    val CircularIconContainerSize: Dp = 36.dp
    val CircularIconCornerRadius: Dp = 10.dp
    val CircularIconInnerSize: Dp = 20.dp
    val SelectorSize: Dp = 20.dp
    val ToggleWidth: Dp = 51.dp
    val ToggleHeight: Dp = 31.dp

    val SectionTitleFontSize = 13.sp
    val TitleFontSize = 16.sp
    val SummaryFontSize = 13.sp
    val SummaryLineHeight = 18.sp
    val PreviewFontSize = 14.sp

    const val ArrowAnimationDurationMs: Int = 260
    const val ExpandAnimationDurationMs: Int = 280
    const val PressAnimationDurationMs: Int = 200
}
