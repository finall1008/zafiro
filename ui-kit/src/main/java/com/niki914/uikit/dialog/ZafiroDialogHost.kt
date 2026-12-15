package com.niki914.uikit.dialog

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf

val LocalHasActiveDialog: ProvidableCompositionLocal<Boolean> =
    compositionLocalOf { false }
