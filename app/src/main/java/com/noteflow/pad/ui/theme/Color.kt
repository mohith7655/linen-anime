package com.noteflow.pad.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** The colors that follow light and dark. [LightSuminekoPalette] and [DarkSuminekoPalette] fill them in. */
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
