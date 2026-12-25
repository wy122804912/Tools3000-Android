package com.tools3000.android.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class ThemeMode(val id: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun fromId(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

enum class SurfaceMaterial(val id: String, val label: String, val desc: String) {
    SOLID("solid", "纯净瓷纸", "矿石白瓷与曜石炭黑实底，高对比锐利"),
    WARM("warm", "护眼暖纸", "米杏宣纸与暖炭咖啡色调，柔和耐看");

    companion object {
        fun fromId(id: String?): SurfaceMaterial = entries.firstOrNull { it.id == id } ?: SOLID
    }
}

enum class AccentPreset(
    val id: String,
    val label: String,
    val light: Color,
    val dark: Color,
) {
    BLUE("blue", "宝石蓝", Color(0xFF2563EB), Color(0xFF3B82F6)),
    CYAN("cyan", "冰川青", Color(0xFF0891B2), Color(0xFF06B6D4)),
    VIOLET("violet", "紫罗兰", Color(0xFF7C3AED), Color(0xFF8B5CF6)),
    MINT("mint", "翡翠绿", Color(0xFF059669), Color(0xFF10B981)),
    AMBER("amber", "琥珀金", Color(0xFFD97706), Color(0xFFF59E0B)),
    CORAL("coral", "珊瑚红", Color(0xFFE11D48), Color(0xFFF43F5E));

    companion object {
        fun fromId(id: String?): AccentPreset = entries.firstOrNull { it.id == id } ?: BLUE
    }
}

@Immutable
data class ToolsColors(
    val isDark: Boolean,
    val material: SurfaceMaterial,
    val accentPreset: AccentPreset,
    val windowBg: Color,
    val secondaryBg: Color,
    val cardBg: Color,
    val elevatedBg: Color,
    val hoverBg: Color,
    val borderHairline: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentContainer: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val codeBg: Color,
)

fun buildToolsColors(
    dark: Boolean,
    material: SurfaceMaterial,
    accentPreset: AccentPreset,
): ToolsColors {
    val accent = if (dark) accentPreset.dark else accentPreset.light
    val accentContainer = accent.copy(alpha = if (dark) 0.18f else 0.11f)
    val onAccent = Color.White

    return when {
        // 深色 · 护眼暖纸 (Warm Espresso Obsidian)
        dark && material == SurfaceMaterial.WARM -> ToolsColors(
            isDark = true,
            material = material,
            accentPreset = accentPreset,
            windowBg = Color(0xFF171410),
            secondaryBg = Color(0xFF1F1B16),
            cardBg = Color(0xFF28231D),
            elevatedBg = Color(0xFF322C24),
            hoverBg = Color(0xFF342E26),
            borderHairline = Color(0xFF39322A),
            borderStrong = Color(0xFF3F372D),
            textPrimary = Color(0xFFF5F0E8),
            textSecondary = Color(0xFFBDB3A6),
            textMuted = Color(0xFF8F8579),
            accent = accent,
            accentContainer = accentContainer,
            onAccent = onAccent,
            success = Color(0xFF34D399),
            warning = Color(0xFFFBBF24),
            danger = Color(0xFFFB7185),
            codeBg = Color(0xFF1E1A15),
        )
        // 深色 · 纯净瓷纸 (Obsidian Atelier)
        dark -> ToolsColors(
            isDark = true,
            material = material,
            accentPreset = accentPreset,
            windowBg = Color(0xFF0E1014),
            secondaryBg = Color(0xFF13151B),
            cardBg = Color(0xFF1A1D25),
            elevatedBg = Color(0xFF222631),
            hoverBg = Color(0xFF242834),
            borderHairline = Color(0xFF2B303E),
            borderStrong = Color(0xFF363D4E),
            textPrimary = Color(0xFFF4F4F6),
            textSecondary = Color(0xFFA8ACB8),
            textMuted = Color(0xFF787D8C),
            accent = accent,
            accentContainer = accentContainer,
            onAccent = onAccent,
            success = Color(0xFF34D399),
            warning = Color(0xFFFBBF24),
            danger = Color(0xFFFB7185),
            codeBg = Color(0xFF111319),
        )
        // 浅色 · 护眼暖纸 (Warm Editorial)
        material == SurfaceMaterial.WARM -> ToolsColors(
            isDark = false,
            material = material,
            accentPreset = accentPreset,
            windowBg = Color(0xFFEFECE4),
            secondaryBg = Color(0xFFF6F3EC),
            cardBg = Color(0xFFFFFDF9),
            elevatedBg = Color(0xFFFFFFFF),
            hoverBg = Color(0xFFF0EBE1),
            borderHairline = Color(0xFFDDD5C8),
            borderStrong = Color(0xFFC6BCAC),
            textPrimary = Color(0xFF2F281F),
            textSecondary = Color(0xFF5C5347),
            textMuted = Color(0xFF847A6D),
            accent = accent,
            accentContainer = accentContainer,
            onAccent = onAccent,
            success = Color(0xFF059669),
            warning = Color(0xFFD97706),
            danger = Color(0xFFE11D48),
            codeBg = Color(0xFFF4F0E7),
        )
        // 浅色 · 纯净瓷纸 (Studio Alabaster)
        else -> ToolsColors(
            isDark = false,
            material = material,
            accentPreset = accentPreset,
            windowBg = Color(0xFFF2F3F5),
            secondaryBg = Color(0xFFFAFAFA),
            cardBg = Color(0xFFFFFFFF),
            elevatedBg = Color(0xFFFFFFFF),
            hoverBg = Color(0xFFF4F4F5),
            borderHairline = Color(0xFFE2E5EC),
            borderStrong = Color(0xFFD8DCE6),
            textPrimary = Color(0xFF18181B),
            textSecondary = Color(0xFF52525B),
            textMuted = Color(0xFF71717A),
            accent = accent,
            accentContainer = accentContainer,
            onAccent = onAccent,
            success = Color(0xFF059669),
            warning = Color(0xFFD97706),
            danger = Color(0xFFE11D48),
            codeBg = Color(0xFFF4F5F8),
        )
    }
}
