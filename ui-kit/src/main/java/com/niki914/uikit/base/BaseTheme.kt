package com.niki914.uikit.base

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.aritxonly.teak.common.material.LocalTeakMaterialSpec
import com.aritxonly.teak.common.material.TeakMaterialFineTuning
import com.aritxonly.teak.common.material.TeakMaterialSpec
import com.aritxonly.teak.common.modal.LocalAdvancedMaterialDialogBlurHostState
import com.aritxonly.teak.common.modal.TeakModalHost
import com.aritxonly.teak.common.theme.LocalHapticsEnabled
import com.aritxonly.teak.common.theme.LocalTeakContentColors
import com.aritxonly.teak.common.theme.teakContentColors
import com.niki914.uikit.base.theme.Typography
import com.niki914.uikit.dialog.LocalHasActiveDialog
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

fun resolveThemeColorScheme(
    context: Context,
    darkTheme: Boolean,
    dynamicColor: Boolean = true,
    seedColor: Color? = null,
): ColorScheme {
    val accent = resolveAccentColor(
        context = context,
        darkTheme = darkTheme,
        dynamicColor = dynamicColor,
        seedColor = seedColor,
    )
    return hyperMaterialColorScheme(dark = darkTheme, accent = accent)
}

// WHY: single source of truth for app dark mode; read this instead of isSystemInDarkTheme.
val LocalAppDarkTheme = staticCompositionLocalOf { false }

@Composable
fun BaseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    seedColor: Color? = null,
    paintWindowBackground: Boolean = true,
    isLowEndDevice: Boolean = rememberIsLowEndDevice(),
    hostModals: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val accent = remember(context, darkTheme, dynamicColor, seedColor) {
        resolveAccentColor(
            context = context,
            darkTheme = darkTheme,
            dynamicColor = dynamicColor,
            seedColor = seedColor,
        )
    }
    val colorScheme = remember(darkTheme, accent) {
        hyperMaterialColorScheme(dark = darkTheme, accent = accent)
    }
    val lightMiuixColors = remember(accent) {
        hyperMiuixColors(dark = false, accent = accent)
    }
    val darkMiuixColors = remember(accent) {
        hyperMiuixColors(dark = true, accent = accent)
    }
    val miuixMode = if (darkTheme) ColorSchemeMode.Dark else ColorSchemeMode.Light
    val miuixController = remember(miuixMode, lightMiuixColors, darkMiuixColors) {
        ThemeController(
            colorSchemeMode = miuixMode,
            lightColors = lightMiuixColors,
            darkColors = darkMiuixColors,
        )
    }

    val blurCapable = !isLowEndDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val materialSpec = remember(isLowEndDevice, blurCapable) {
        TeakMaterialSpec(
            enabled = !isLowEndDevice,
            blurEnabled = blurCapable,
            navigationTintAlpha = 0.72f,
            fineTuning = TeakMaterialFineTuning.Default,
        )
    }

    // WHY: enableEdgeToEdge follows system DayNight instead of app theme, causing mismatched nav bar contrast; force transparent bars and app-theme icon tint.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
            // WHY: pages are transparent over the window, so decorView background must match app theme rather than system DayNight.
            if (paintWindowBackground) {
                window.decorView.setBackgroundColor(colorScheme.background.toArgb())
            }
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                window.isNavigationBarContrastEnforced = false
            } else {
                @Suppress("DEPRECATION")
                window.navigationBarColor =
                    if (darkTheme) DarkSystemBarScrim else LightSystemBarScrim
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            }
        }
    }

    val shouldHostModals = hostModals ?: (view.isInEditMode || view.context.findActivity() != null)

    CompositionLocalProvider(
        LocalAppDarkTheme provides darkTheme,
        LocalLowEndDevice provides isLowEndDevice,
        LocalTeakContentColors provides teakContentColors(darkTheme),
        LocalHapticsEnabled provides true,
    ) {
        MiuixTheme(controller = miuixController) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = Typography,
            ) {
                CompositionLocalProvider(
                    LocalTeakMaterialSpec provides materialSpec,
                ) {
                    if (shouldHostModals) {
                        TeakModalHost {
                            val blurHostState = LocalAdvancedMaterialDialogBlurHostState.current
                            CompositionLocalProvider(
                                LocalHasActiveDialog provides (blurHostState?.hasActiveDialog == true),
                                content = content,
                            )
                        }
                    } else {
                        content()
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

// WHY: API 26-28 lacks isNavigationBarContrastEnforced, so fall back to semi-transparent scrims matching EdgeToEdge defaults.
private const val LightSystemBarScrim = 0xE6FFFFFF.toInt()
private const val DarkSystemBarScrim = 0x801B1B1B.toInt()
