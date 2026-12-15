package com.niki914.uikit.control

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator

@Composable
fun ZafiroLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    size: Dp = 36.dp,
    petalSize: Dp = size,
    strokeWidth: Dp = 3.dp,
) {
    val resolvedSize = minOf(size, petalSize)
    val dotSize = (strokeWidth * 1.4f).coerceAtLeast(3.dp)
    InfiniteProgressIndicator(
        modifier = modifier,
        color = color,
        size = resolvedSize,
        strokeWidth = strokeWidth,
        orbitingDotSize = dotSize,
    )
}
