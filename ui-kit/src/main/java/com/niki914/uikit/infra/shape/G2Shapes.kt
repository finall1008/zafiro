package com.niki914.uikit.infra.shape

import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle
import com.kyant.shapes.UnevenRoundedRectangle

fun G2FieldShape(cornerRadius: Dp = 28.dp): Shape =
    RoundedRectangle(
        cornerRadius = cornerRadius,
        style = RoundedCornerStyle.Continuous,
    )

fun G2FieldShape(
    topStart: Dp,
    topEnd: Dp,
    bottomEnd: Dp,
    bottomStart: Dp,
): Shape = UnevenRoundedRectangle(
    topStart = topStart,
    topEnd = topEnd,
    bottomEnd = bottomEnd,
    bottomStart = bottomStart,
    style = RoundedCornerStyle.Continuous,
)

fun G2CardShape(cornerRadius: Dp = 28.dp): Shape =
    RoundedRectangle(
        cornerRadius = cornerRadius,
        style = RoundedCornerStyle.Continuous,
    )

fun G2BubbleShape(cornerRadius: Dp = 24.dp): Shape =
    RoundedRectangle(
        cornerRadius = cornerRadius,
        style = RoundedCornerStyle.Continuous,
    )

fun G2CapsuleShape(): Shape =
    Capsule(style = RoundedCornerStyle.Continuous)
