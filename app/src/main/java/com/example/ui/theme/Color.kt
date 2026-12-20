package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

val CosmicDarkScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF031926),
    primaryContainer = Color(0xFF13334C),
    onPrimaryContainer = Color(0xFFC9ECFF),
    secondary = Color(0xFFA855F7),
    onSecondary = Color(0xFF1E0836),
    secondaryContainer = Color(0xFF2D1B4E),
    onSecondaryContainer = Color(0xFFEBD6FF),
    tertiary = Color(0xFF2DD4BF),
    onTertiary = Color(0xFF042420),
    background = Color(0xFF090C18),
    onBackground = Color(0xFFEEF2FF),
    surface = Color(0xFF111629),
    onSurface = Color(0xFFEEF2FF),
    surfaceVariant = Color(0xFF1B233D),
    onSurfaceVariant = Color(0xFF9EA9C8),
    surfaceContainerLow = Color(0xFF0E1322),
    surfaceContainer = Color(0xFF141B31),
    surfaceContainerHigh = Color(0xFF1D2642),
    outline = Color(0xFF2D395C),
    outlineVariant = Color(0xFF202A47),
    error = Color(0xFFFF6B81),
    onError = Color(0xFF33060E),
    errorContainer = Color(0xFF471520),
    onErrorContainer = Color(0xFFFFD9DF)
)

val EmberDarkScheme = darkColorScheme(
    primary = Color(0xFFF59E0B),
    onPrimary = Color(0xFF2B1700),
    primaryContainer = Color(0xFF4A2B06),
    onPrimaryContainer = Color(0xFFFFDFB0),
    secondary = Color(0xFFFB7185),
    onSecondary = Color(0xFF330510),
    secondaryContainer = Color(0xFF4C1826),
    onSecondaryContainer = Color(0xFFFFD8DE),
    tertiary = Color(0xFFF97316),
    onTertiary = Color(0xFF2E1200),
    background = Color(0xFF140D11),
    onBackground = Color(0xFFFDF2F4),
    surface = Color(0xFF1E1419),
    onSurface = Color(0xFFFDF2F4),
    surfaceVariant = Color(0xFF2F1F26),
    onSurfaceVariant = Color(0xFFC7A8B2),
    surfaceContainerLow = Color(0xFF191115),
    surfaceContainer = Color(0xFF23171D),
    surfaceContainerHigh = Color(0xFF322029),
    outline = Color(0xFF4A313C),
    outlineVariant = Color(0xFF35222B),
    error = Color(0xFFFF6B81),
    onError = Color(0xFF33060E),
    errorContainer = Color(0xFF471520),
    onErrorContainer = Color(0xFFFFD9DF)
)

val AuroraDarkScheme = darkColorScheme(
    primary = Color(0xFF34D399),
    onPrimary = Color(0xFF02261A),
    primaryContainer = Color(0xFF0D3D2D),
    onPrimaryContainer = Color(0xFFBDFCE0),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF032320),
    secondaryContainer = Color(0xFF113C38),
    onSecondaryContainer = Color(0xFFC2FCF5),
    tertiary = Color(0xFF38BDF8),
    onTertiary = Color(0xFF031926),
    background = Color(0xFF071413),
    onBackground = Color(0xFFECFDF7),
    surface = Color(0xFF0D1E1C),
    onSurface = Color(0xFFECFDF7),
    surfaceVariant = Color(0xFF162E2B),
    onSurfaceVariant = Color(0xFF93B8B2),
    surfaceContainerLow = Color(0xFF0B1917),
    surfaceContainer = Color(0xFF112422),
    surfaceContainerHigh = Color(0xFF193330),
    outline = Color(0xFF254743),
    outlineVariant = Color(0xFF1B3633),
    error = Color(0xFFFF6B81),
    onError = Color(0xFF33060E),
    errorContainer = Color(0xFF471520),
    onErrorContainer = Color(0xFFFFD9DF)
)

val DaylightLightScheme = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF0EA5E9),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF082F49),
    tertiary = Color(0xFF8B5CF6),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEBF0F7),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLow = Color(0xFFF1F5F9),
    surfaceContainer = Color(0xFFEAEFF6),
    surfaceContainerHigh = Color(0xFFE2E8F0),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

fun colorSchemeFor(option: AuraThemeOption): ColorScheme = when (option) {
    AuraThemeOption.COSMIC_OBSIDIAN -> CosmicDarkScheme
    AuraThemeOption.SUNSET_EMBER -> EmberDarkScheme
    AuraThemeOption.AURORA_EMERALD -> AuroraDarkScheme
    AuraThemeOption.DAYLIGHT_PEARL -> DaylightLightScheme
}
