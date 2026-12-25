package com.noteflow.pad.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Linen Anime: quiet ink, crisp manga lines, no loud colors.
 *
 * Nine tenths of a screen are paper and charcoal, most of the rest is matte stone, and slate marks only what is in use.
 * No color here has more than 22% saturation. These are fixed; what follows light and dark is in [LinenColorPalette].
 */
object LinenBrand {
    // Ink
    val Sumi = Color(0xFF1C1C1E)
    val Charcoal = Color(0xFF4A4A4E)
    val Graphite = Color(0xFF636366)

    // Paper and stone
    val Paper = Color(0xFFFCFCFA)
    val Washi = Color(0xFFF5F4F0)
    val Stone = Color(0xFFECEAE4)
    val Pebble = Color(0xFFEAE8E2)
    val GridLine = Color(0xFFE2DFD7)

    // Slate for what is in use, and the muted inks for "fine", "careful" and "gone"
    val Slate = Color(0xFF4A5866)
    val SlateSoft = Color(0xFFE4E8EC)
    val Sage = Color(0xFF5D6B5E)
    val Taupe = Color(0xFF8E8579)
    val Clay = Color(0xFF8C685D)

    /** Cheeks inside the little faces, nowhere else. */
    val Sakura = Color(0xFFD9C3C0)

    // Night
    val Night = Color(0xFF161617)
    val NightBar = Color(0xFF1F1F22)
    val NightCard = Color(0xFF252629)
    val NightLine = Color(0xFF38383C)
    val Chalk = Color(0xFFECEAE4)
    val ChalkMuted = Color(0xFFA5A39C)
    val ChalkFaint = Color(0xFF8E8D87)
    val SlateNight = Color(0xFF8A99A8)
    val SlateNightSoft = Color(0xFF2C3238)
    val SageNight = Color(0xFF94A695)
    val TaupeNight = Color(0xFFB8AFA3)
    val ClayNight = Color(0xFFC29E93)
}

@Immutable
data class LinenColorPalette(
    val isDark: Boolean,
    val canvasBg: Color,
    val canvasSurround: Color,
    val topBarBg: Color,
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
    val onAccent: Color,
    val accentGreen: Color,
    val accentAmber: Color,
    val dangerRed: Color,
    val toggleTrackOff: Color,
)

val LightLinenPalette = LinenColorPalette(
    isDark = false,
    canvasBg = LinenBrand.Washi,
    canvasSurround = LinenBrand.Washi,
    topBarBg = LinenBrand.Stone,
    popoverBg = LinenBrand.Paper,
    popoverBorder = LinenBrand.Sumi,
    divider = LinenBrand.GridLine,
    cardBg = LinenBrand.Paper,
    cardBorder = LinenBrand.Sumi,
    shadowColor = LinenBrand.Sumi.copy(alpha = 0.14f),
    textPrimary = LinenBrand.Sumi,
    textSecondary = LinenBrand.Charcoal,
    textMuted = LinenBrand.Graphite,
    accentBlue = LinenBrand.Slate,
    accentBlueSoft = LinenBrand.SlateSoft,
    onAccent = LinenBrand.Paper,
    accentGreen = LinenBrand.Sage,
    accentAmber = LinenBrand.Taupe,
    dangerRed = LinenBrand.Clay,
    toggleTrackOff = LinenBrand.Pebble,
)

/** Pills, panels, menus and dialogs stay paper in the dark, see [PaperTheme]. These are the colors around them. */
val DarkLinenPalette = LinenColorPalette(
    isDark = true,
    canvasBg = LinenBrand.Night,
    canvasSurround = LinenBrand.Night,
    topBarBg = LinenBrand.NightBar,
    popoverBg = LinenBrand.NightCard,
    popoverBorder = LinenBrand.Chalk,
    divider = LinenBrand.NightLine,
    cardBg = LinenBrand.NightCard,
    cardBorder = LinenBrand.Chalk,
    shadowColor = Color.Black.copy(alpha = 0.45f),
    textPrimary = LinenBrand.Chalk,
    textSecondary = LinenBrand.ChalkMuted,
    textMuted = LinenBrand.ChalkFaint,
    accentBlue = LinenBrand.SlateNight,
    accentBlueSoft = LinenBrand.SlateNightSoft,
    onAccent = LinenBrand.Night,
    accentGreen = LinenBrand.SageNight,
    accentAmber = LinenBrand.TaupeNight,
    dangerRed = LinenBrand.ClayNight,
    toggleTrackOff = LinenBrand.NightLine,
)
