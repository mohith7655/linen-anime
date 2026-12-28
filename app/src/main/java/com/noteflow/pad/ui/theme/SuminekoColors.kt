package com.noteflow.pad.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Sumineko: warm ink on cream paper. The colors are those of `brand-colors.md` in the Sumineko brand folder.
 *
 * Ink, Cream and Cocoa are the core. About 70% of a screen is cream and milk, 20% ink and 10% cocoa. These are fixed; what
 * follows light and dark is in the two palettes below.
 */
object SuminekoBrand {
    // The core three
    val Ink = Color(0xFF2B2420)
    val Cream = Color(0xFFF6EFDF)
    val Cocoa = Color(0xFF8A5A36)

    // Day: cards and paper, the bars, the app icon, what is selected, lines
    val Milk = Color(0xFFFDF9EF)
    val Biscuit = Color(0xFFEDE2CA)
    val Butter = Color(0xFFF3E4C3)
    val Latte = Color(0xFFEBD9BD)
    val Crumb = Color(0xFFDFD1B2)

    // Smaller text
    val Bark = Color(0xFF51463E)
    val Mocha = Color(0xFF6E6153)

    /** Cheeks and ears of the cat and of the little faces, nowhere else. */
    val Blush = Color(0xFFE8B4A6)

    // "Fine", "careful" and "gone"
    val Matcha = Color(0xFF5F6944)
    val Honey = Color(0xFF80601F)
    val Berry = Color(0xFF9A4A3C)

    // Night
    val Roast = Color(0xFF1C1713)
    val Cacao = Color(0xFF28211C)
    val Husk = Color(0xFF3D342B)
    val Foam = Color(0xFFF3EAD7)
    val Oat = Color(0xFFB8AB95)
    val Caramel = Color(0xFFD6A576)
    val Ember = Color(0xFF3A2D21)
    val NightMatcha = Color(0xFFA3AD83)
    val NightHoney = Color(0xFFD2B071)
    val NightBerry = Color(0xFFD8968A)
}

val LightSuminekoPalette = LinenColorPalette(
    isDark = false,
    canvasBg = SuminekoBrand.Cream,
    canvasSurround = SuminekoBrand.Cream,
    topBarBg = SuminekoBrand.Biscuit,
    popoverBg = SuminekoBrand.Milk,
    popoverBorder = SuminekoBrand.Ink,
    divider = SuminekoBrand.Crumb,
    cardBg = SuminekoBrand.Milk,
    cardBorder = SuminekoBrand.Ink,
    textPrimary = SuminekoBrand.Ink,
    textSecondary = SuminekoBrand.Bark,
    textMuted = SuminekoBrand.Mocha,
    accentBlue = SuminekoBrand.Cocoa,
    accentBlueSoft = SuminekoBrand.Latte,
    onAccent = SuminekoBrand.Milk,
    accentGreen = SuminekoBrand.Matcha,
    accentAmber = SuminekoBrand.Honey,
    dangerRed = SuminekoBrand.Berry,
    toggleTrackOff = SuminekoBrand.Crumb,
    shadowColor = SuminekoBrand.Ink.copy(alpha = 0.14f),
)

/** Pills, panels, menus and dialogs stay paper in the dark, see [PaperTheme]. These are the colors around them. */
val DarkSuminekoPalette = LinenColorPalette(
    isDark = true,
    canvasBg = SuminekoBrand.Roast,
    canvasSurround = SuminekoBrand.Roast,
    topBarBg = SuminekoBrand.Cacao,
    popoverBg = SuminekoBrand.Cacao,
    popoverBorder = SuminekoBrand.Foam,
    divider = SuminekoBrand.Husk,
    cardBg = SuminekoBrand.Cacao,
    cardBorder = SuminekoBrand.Foam,
    textPrimary = SuminekoBrand.Foam,
    textSecondary = SuminekoBrand.Oat,
    textMuted = SuminekoBrand.Oat,
    accentBlue = SuminekoBrand.Caramel,
    accentBlueSoft = SuminekoBrand.Ember,
    onAccent = SuminekoBrand.Roast,
    accentGreen = SuminekoBrand.NightMatcha,
    accentAmber = SuminekoBrand.NightHoney,
    dangerRed = SuminekoBrand.NightBerry,
    toggleTrackOff = SuminekoBrand.Husk,
    shadowColor = Color.Black.copy(alpha = 0.45f),
)
