package com.niki914.uikit.base

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme as materialDarkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme as materialLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.graphics.toArgb
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDarkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLightColorScheme

val HyperBlue = Color(0xFF3482FF)
val HyperBlueDeep = Color(0xFF1D63D8)

fun resolveAccentColor(
    context: Context,
    darkTheme: Boolean,
    dynamicColor: Boolean,
    seedColor: Color?,
): Color {
    return when {
        seedColor != null -> seedColor
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val dynamicScheme =
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            dynamicScheme.primary
        }
        else -> HyperBlue
    }
}

private fun normalizeAccentForTheme(accent: Color, dark: Boolean): Color {
    if (accent == HyperBlue) return HyperBlue
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(accent.toArgb(), hsl)
    if (dark) {
        if (hsl[2] < 0.56f) {
            hsl[2] = 0.60f
        }
    } else {
        if (hsl[2] > 0.52f) {
            hsl[2] = 0.48f
        }
        if (hsl[1] < 0.45f) {
            hsl[1] = 0.55f
        }
    }
    return Color(ColorUtils.HSLToColor(hsl))
}

private fun deepAccentVariant(primary: Color): Color {
    if (primary == HyperBlue) return HyperBlueDeep
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(primary.toArgb(), hsl)
    hsl[2] = (hsl[2] * 0.78f).coerceIn(0.22f, 0.55f)
    return Color(ColorUtils.HSLToColor(hsl))
}

fun hyperMiuixColors(
    dark: Boolean,
    accent: Color = HyperBlue,
): Colors {
    val primary = normalizeAccentForTheme(accent, dark)
    val onPrimary = if (primary.luminance() > 0.55f) Color(0xFF191919) else Color.White
    val primaryDeep = deepAccentVariant(primary)
    val surfaceContainer = if (dark) Color(0xFF242424) else Color(0xFFFFFFFF)
    val primaryContainer = lerp(surfaceContainer, primary, if (dark) 0.24f else 0.14f)
    val onPrimaryContainer = if (dark) {
        lerp(primary, Color.White, 0.58f)
    } else {
        lerp(primary, Color(0xFF102040), 0.35f)
    }

    return if (dark) {
        miuixDarkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryVariant = primaryDeep,
            onPrimaryVariant = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondaryVariant = primaryDeep,
            onSecondaryVariant = onPrimary,
            secondaryContainer = Color(0xFF2D2D2D),
            onSecondaryContainer = Color(0xFFF2F2F2),
            background = Color(0xFF000000),
            onBackground = Color(0xFFF2F2F2),
            onBackgroundVariant = Color(0xFFA6A6A6),
            surface = Color(0xFF000000),
            onSurface = Color(0xFFF2F2F2),
            surfaceVariant = Color(0xFF333333),
            onSurfaceSecondary = Color(0xFFF2F2F2).copy(alpha = 0.8f),
            onSurfaceVariantSummary = Color(0xFFA6A6A6),
            disabledOnSurface = Color(0xFFA6A6A6).copy(alpha = 0.5f),
            surfaceContainer = Color(0xFF242424),
            onSurfaceContainer = Color(0xFFF2F2F2),
            onSurfaceContainerVariant = Color(0xFFA6A6A6),
            surfaceContainerHigh = Color(0xFF2A2A2A),
            onSurfaceContainerHigh = Color(0xFFF2F2F2),
            surfaceContainerHighest = Color(0xFF333333),
            onSurfaceContainerHighest = Color(0xFFF2F2F2),
            outline = Color(0xFF404040),
            dividerLine = Color(0xFF393939),
        )
    } else {
        miuixLightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryVariant = primary,
            onPrimaryVariant = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondaryVariant = primary,
            onSecondaryVariant = onPrimary,
            secondaryContainer = Color(0xFFE8E8E8),
            onSecondaryContainer = Color(0xFF191919),
            background = Color(0xFFF3F3F3),
            onBackground = Color(0xFF191919),
            onBackgroundVariant = Color(0xFF6F6F6F),
            surface = Color(0xFFF3F3F3),
            onSurface = Color(0xFF191919),
            surfaceVariant = Color(0xFFECECEC),
            onSurfaceSecondary = Color(0xFF191919).copy(alpha = 0.8f),
            onSurfaceVariantSummary = Color(0xFF6F6F6F),
            disabledOnSurface = Color(0xFF6F6F6F).copy(alpha = 0.5f),
            surfaceContainer = Color(0xFFFFFFFF),
            onSurfaceContainer = Color(0xFF191919),
            onSurfaceContainerVariant = Color(0xFF6F6F6F),
            surfaceContainerHigh = Color(0xFFECECEC),
            onSurfaceContainerHigh = Color(0xFF191919),
            surfaceContainerHighest = Color(0xFFE5E5E5),
            onSurfaceContainerHighest = Color(0xFF191919),
            outline = Color(0xFFD9D9D9),
            dividerLine = Color(0xFFE0E0E0),
        )
    }
}

fun hyperMaterialColorScheme(
    dark: Boolean,
    accent: Color = HyperBlue,
): ColorScheme {
    val primary = normalizeAccentForTheme(accent, dark)
    val onPrimary = if (primary.luminance() > 0.55f) Color(0xFF191919) else Color.White
    val surfaceContainer = if (dark) Color(0xFF242424) else Color(0xFFFFFFFF)
    val primaryContainer = lerp(surfaceContainer, primary, if (dark) 0.26f else 0.14f)
    val onPrimaryContainer = if (dark) {
        lerp(primary, Color.White, 0.62f)
    } else {
        lerp(primary, Color(0xFF0E1D36), 0.42f)
    }

    return if (dark) {
        materialDarkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = lerp(primary, Color(0xFFA6A6A6), 0.35f),
            onSecondary = onPrimary,
            secondaryContainer = Color(0xFF2D2D2D),
            onSecondaryContainer = Color(0xFFF2F2F2),
            tertiary = Color(0xFF7BB3FF),
            onTertiary = Color(0xFF002D5C),
            tertiaryContainer = Color(0xFF1F2B3D),
            onTertiaryContainer = Color(0xFFCDE1FF),
            background = Color(0xFF000000),
            onBackground = Color(0xFFF2F2F2),
            surface = Color(0xFF000000),
            onSurface = Color(0xFFF2F2F2),
            surfaceVariant = Color(0xFF2A2A2A),
            onSurfaceVariant = Color(0xFFA6A6A6),
            surfaceTint = primary,
            inverseSurface = Color(0xFFF2F2F2),
            inverseOnSurface = Color(0xFF191919),
            inversePrimary = HyperBlueDeep,
            error = Color(0xFFFF5252),
            onError = Color.White,
            errorContainer = Color(0xFF4A1818),
            onErrorContainer = Color(0xFFFFD6D6),
            outline = Color(0xFF404040),
            outlineVariant = Color(0xFF393939),
            scrim = Color.Black,
            surfaceBright = Color(0xFF2D2D2D),
            surfaceDim = Color(0xFF000000),
            surfaceContainerLowest = Color(0xFF000000),
            surfaceContainerLow = Color(0xFF1C1C1C),
            surfaceContainer = Color(0xFF242424),
            surfaceContainerHigh = Color(0xFF2A2A2A),
            surfaceContainerHighest = Color(0xFF333333),
        )
    } else {
        materialLightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = lerp(primary, Color(0xFF5A6577), 0.35f),
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFE8E8E8),
            onSecondaryContainer = Color(0xFF191919),
            tertiary = Color(0xFF2A6CD9),
            onTertiary = Color.White,
            tertiaryContainer = Color(0xFFEBF2FF),
            onTertiaryContainer = Color(0xFF154596),
            background = Color(0xFFF3F3F3),
            onBackground = Color(0xFF191919),
            surface = Color(0xFFF3F3F3),
            onSurface = Color(0xFF191919),
            surfaceVariant = Color(0xFFECECEC),
            onSurfaceVariant = Color(0xFF6F6F6F),
            surfaceTint = primary,
            inverseSurface = Color(0xFF242424),
            inverseOnSurface = Color(0xFFF2F2F2),
            inversePrimary = Color(0xFF8AB8FF),
            error = Color(0xFFE53935),
            onError = Color.White,
            errorContainer = Color(0xFFFDEAEA),
            onErrorContainer = Color(0xFF8E1A1A),
            outline = Color(0xFFD9D9D9),
            outlineVariant = Color(0xFFE0E0E0),
            scrim = Color.Black,
            surfaceBright = Color(0xFFFFFFFF),
            surfaceDim = Color(0xFFE5E5E5),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFFFFFFF),
            surfaceContainer = Color(0xFFFFFFFF),
            surfaceContainerHigh = Color(0xFFECECEC),
            surfaceContainerHighest = Color(0xFFE5E5E5),
        )
    }
}
