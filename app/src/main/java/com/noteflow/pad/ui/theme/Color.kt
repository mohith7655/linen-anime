package com.noteflow.pad.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Linen: Notebook & Sketch Pad — Neo-Brutalist Brand Palette
object LinenBrand {
    val Marigold = Color(0xFFFFC31F)
    val MarigoldSoft = Color(0xFFFFF2C2)
    val Vermilion = Color(0xFFFF4726)
    val VermilionSoft = Color(0xFFFFE4DE)
    val JetInk = Color(0xFF111111)
    val WarmPaper = Color(0xFFFFFBF0)
    val WarmCanvasLight = Color(0xFFFFFDF8)
    val SoftCream = Color(0xFFF6EFE0)
    val PureWhite = Color(0xFFFFFFFF)
    val WarmSlate = Color(0xFF4A463E)
    val WarmMuted = Color(0xFF7A7366)
    val Cobalt = Color(0xFF1F5BFF)
    val CobaltSoft = Color(0xFFE5EEFF)
    val SuccessGreen = Color(0xFF15803D)
    val SuccessGreenDark = Color(0xFF4ADE80)
    val DangerRed = Color(0xFFDC2626)

    // Night Charcoal Studio (Dark Theme)
    val NightCharcoal = Color(0xFF151412)
    val NightSurface = Color(0xFF211F1C)
    val NightSurfaceVariant = Color(0xFF1A1815)
    val NightDivider = Color(0xFF3A3630)
    val NightMutedText = Color(0xFFB8B0A0)
}

@Immutable
data class LinenColorPalette(
    val isDark: Boolean,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val tertiary: Color,
    val canvasBg: Color,
    val canvasSurround: Color,
    val topBarBg: Color,
    val toolbarDockBg: Color,
    val popoverBg: Color,
    val popoverBorder: Color,
    val divider: Color,
    val cardBg: Color,
    val cardBorder: Color,
    val shadowColor: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accentBlue: Color,
    val accentBlueSoft: Color,
    val accentGreen: Color,
    val accentAmber: Color,
    val dangerRed: Color,
    val toggleTrackOff: Color,
)

val LightLinenPalette = LinenColorPalette(
    isDark = false,
    primary = LinenBrand.Vermilion,
    onPrimary = LinenBrand.PureWhite,
    primaryContainer = LinenBrand.Marigold,
    onPrimaryContainer = LinenBrand.JetInk,
    secondary = LinenBrand.Marigold,
    onSecondary = LinenBrand.JetInk,
    tertiary = LinenBrand.Cobalt,
    canvasBg = LinenBrand.WarmPaper,
    canvasSurround = LinenBrand.SoftCream,
    topBarBg = LinenBrand.Marigold,
    toolbarDockBg = LinenBrand.PureWhite,
    popoverBg = LinenBrand.PureWhite,
    popoverBorder = LinenBrand.JetInk,
    divider = LinenBrand.JetInk.copy(alpha = 0.20f),
    cardBg = LinenBrand.PureWhite,
    cardBorder = LinenBrand.JetInk,
    shadowColor = LinenBrand.JetInk,
    textPrimary = LinenBrand.JetInk,
    textSecondary = LinenBrand.WarmSlate,
    textMuted = LinenBrand.WarmMuted,
    accentBlue = LinenBrand.Vermilion,
    accentBlueSoft = LinenBrand.MarigoldSoft,
    accentGreen = LinenBrand.SuccessGreen,
    accentAmber = LinenBrand.Marigold,
    dangerRed = LinenBrand.DangerRed,
    toggleTrackOff = Color(0xFFD8D0BE),
)

val DarkLinenPalette = LinenColorPalette(
    isDark = true,
    primary = LinenBrand.Marigold,
    onPrimary = LinenBrand.JetInk,
    primaryContainer = LinenBrand.Vermilion,
    onPrimaryContainer = LinenBrand.PureWhite,
    secondary = LinenBrand.Vermilion,
    onSecondary = LinenBrand.PureWhite,
    tertiary = LinenBrand.Cobalt,
    canvasBg = LinenBrand.NightCharcoal,
    canvasSurround = Color(0xFF0E0D0B),
    topBarBg = LinenBrand.NightSurfaceVariant,
    toolbarDockBg = LinenBrand.NightSurface,
    popoverBg = LinenBrand.NightSurface,
    popoverBorder = LinenBrand.WarmPaper,
    divider = LinenBrand.NightDivider,
    cardBg = LinenBrand.NightSurface,
    cardBorder = LinenBrand.WarmPaper,
    shadowColor = LinenBrand.Marigold,
    textPrimary = LinenBrand.WarmPaper,
    textSecondary = LinenBrand.NightMutedText,
    textMuted = Color(0xFF8C8475),
    accentBlue = LinenBrand.Marigold,
    accentBlueSoft = Color(0xFF3A3016),
    accentGreen = LinenBrand.SuccessGreenDark,
    accentAmber = LinenBrand.Marigold,
    dangerRed = Color(0xFFFF6B57),
    toggleTrackOff = Color(0xFF3A3630),
)
