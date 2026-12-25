package com.tools3000.android.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

val LocalToolsColors = staticCompositionLocalOf {
    buildToolsColors(
        dark = false,
        material = SurfaceMaterial.SOLID,
        accentPreset = AccentPreset.BLUE,
    )
}

object ToolsTheme {
    val colors: ToolsColors
        @Composable
        @ReadOnlyComposable
        get() = LocalToolsColors.current
}

@Composable
fun Tools3000Theme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    material: SurfaceMaterial = SurfaceMaterial.SOLID,
    accentPreset: AccentPreset = AccentPreset.BLUE,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colors = buildToolsColors(isDark, material, accentPreset)
    val materialScheme = if (isDark) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = colors.accentContainer,
            onPrimaryContainer = colors.accent,
            background = colors.windowBg,
            onBackground = colors.textPrimary,
            surface = colors.cardBg,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.secondaryBg,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.borderStrong,
            outlineVariant = colors.borderHairline,
            error = colors.danger,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = colors.accentContainer,
            onPrimaryContainer = colors.accent,
            background = colors.windowBg,
            onBackground = colors.textPrimary,
            surface = colors.cardBg,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.secondaryBg,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.borderStrong,
            outlineVariant = colors.borderHairline,
            error = colors.danger,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    CompositionLocalProvider(LocalToolsColors provides colors) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = ToolsTypography,
            content = content,
        )
    }
}
