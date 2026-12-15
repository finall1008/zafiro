package com.niki914.zafiro.app.ui.model

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.niki914.logging.Logger
import com.niki914.uikit.base.HyperBlue
import com.niki914.uikit.base.resolveThemeColorScheme
import com.niki914.zafiro.api.util.runCatchingCancellable
import com.niki914.zafiro.repo.XRepo

enum class ThemeMode(val storageKey: String) {
    System("system"),
    Light("light"),
    Dark("dark");

    companion object {
        fun fromStorageKey(value: String?): ThemeMode =
            entries.firstOrNull { it.storageKey == value } ?: Light
    }
}

data class ThemePrefs(
    val mode: ThemeMode = ThemeMode.Light,
    val seedColor: Int? = HyperBlue.toArgb(),
) {
    fun resolveDarkTheme(systemDark: Boolean): Boolean = when (mode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
}

object ThemeController {
    var prefs by mutableStateOf(ThemePrefs())
        private set

    suspend fun load() {
        runCatchingCancellable {
            prefs = ThemePrefs(
                mode = ThemeMode.fromStorageKey(XRepo.themeMode()),
                seedColor = XRepo.themeSeedColor().takeIf { it.isNotBlank() }?.toLongOrNull(16)
                    ?.toInt(),
            )
        }.onFailure {
            Logger.w("niki914_zafiro_ThemeController", "load failed ${it.message}")
        }
    }

    suspend fun setMode(mode: ThemeMode) {
        prefs = prefs.copy(mode = mode)
        runCatchingCancellable { XRepo.setThemeMode(mode.storageKey) }
            .onFailure {
                Logger.w(
                    "niki914_zafiro_ThemeController",
                    "persist mode failed ${it.message}"
                )
            }
    }

    suspend fun setSeedColor(argb: Int?) {
        prefs = prefs.copy(seedColor = argb)
        val hex = argb?.let { "%08X".format(it) } ?: ""
        runCatchingCancellable { XRepo.setThemeSeedColor(hex) }
            .onFailure {
                Logger.w(
                    "niki914_zafiro_ThemeController",
                    "persist seed failed ${it.message}"
                )
            }
    }

    // WHY: resolves primaryContainer using the same dark/seed rules as BaseTheme so the floating ball matches.
    fun resolvePrimaryContainer(context: Context): Int {
        val isSystemDark =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val isDark = prefs.resolveDarkTheme(isSystemDark)
        val seed = prefs.seedColor?.let { Color(it) }
        val scheme = resolveThemeColorScheme(
            context = context,
            darkTheme = isDark,
            dynamicColor = prefs.seedColor == null,
            seedColor = seed,
        )
        return scheme.primaryContainer.toArgb()
    }
}
