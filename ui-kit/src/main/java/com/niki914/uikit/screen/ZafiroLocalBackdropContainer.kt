package com.niki914.uikit.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.aritxonly.teak.common.material.LocalTeakBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

@Composable
fun ZafiroLocalBackdropContainer(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(contentBackdropModifier: Modifier) -> Unit,
) {
    val backgroundColor = MaterialTheme.colorScheme.background
    val localBackdrop = rememberLayerBackdrop {
        drawRect(backgroundColor)
        drawContent()
    }
    val contentBackdropModifier = remember(localBackdrop) {
        Modifier.layerBackdrop(localBackdrop)
    }
    CompositionLocalProvider(
        LocalTeakBackdrop provides localBackdrop,
    ) {
        Box(modifier = modifier) {
            content(contentBackdropModifier)
        }
    }
}
