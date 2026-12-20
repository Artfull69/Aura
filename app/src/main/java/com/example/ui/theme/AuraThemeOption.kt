package com.example.ui.theme

import androidx.compose.ui.graphics.Color

enum class AuraThemeOption(
    val displayName: String,
    val subtitle: String,
    val isDark: Boolean,
    val previewPrimary: Color,
    val previewSecondary: Color,
    val previewBackground: Color
) {
    COSMIC_OBSIDIAN(
        displayName = "Midnight",
        subtitle = "Deep cosmos & cyan",
        isDark = true,
        previewPrimary = Color(0xFF38BDF8),
        previewSecondary = Color(0xFFA855F7),
        previewBackground = Color(0xFF0A0D1A)
    ),
    AURORA_EMERALD(
        displayName = "Emerald",
        subtitle = "Forest slate & mint",
        isDark = true,
        previewPrimary = Color(0xFF34D399),
        previewSecondary = Color(0xFF2DD4BF),
        previewBackground = Color(0xFF071514)
    ),
    SUNSET_EMBER(
        displayName = "Sunset",
        subtitle = "Warm dusk & amber",
        isDark = true,
        previewPrimary = Color(0xFFF59E0B),
        previewSecondary = Color(0xFFFB7185),
        previewBackground = Color(0xFF150E12)
    ),
    DAYLIGHT_PEARL(
        displayName = "Daylight",
        subtitle = "Crisp pearl & indigo",
        isDark = false,
        previewPrimary = Color(0xFF4F46E5),
        previewSecondary = Color(0xFF0EA5E9),
        previewBackground = Color(0xFFF6F8FC)
    )
}
