package com.noteflow.pad.ui.theme

import android.content.Context
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.noteflow.pad.R
import com.noteflow.pad.model.BeautifyFont

val LocalLinenColors = staticCompositionLocalOf { LightLinenPalette }

/**
 * Dynamic theme-aware alias preserving every existing UI call site while applying the
 * Linen: Notebook & Sketch Pad Light (Warm Paper) & Dark (Night Charcoal) palette.
 */
object NoteFlowColors {
    val isDark: Boolean @Composable @ReadOnlyComposable get() = LocalLinenColors.current.isDark
    val CanvasBlack: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.canvasBg
    val CanvasSurround: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.canvasSurround
    val ToolbarDark: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.topBarBg
    val ToolbarPill: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.toolbarDockBg
    val PopoverBg: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.popoverBg
    val PopoverBorder: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.popoverBorder
    val Divider: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.divider
    val CardBg: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.cardBg
    val CardBorder: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.cardBorder
    val ShadowColor: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.shadowColor
    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.textSecondary
    val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.textMuted
    val AccentBlue: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.accentBlue
    val AccentBlueSoft: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.accentBlueSoft
    val AccentGreen: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.accentGreen
    val AccentAmber: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.accentAmber
    val DangerRed: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.dangerRed
    val ToggleTrackOff: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.toggleTrackOff
}

object NoteFlowFonts {
    // Linen Brand Typography (bundled offline in res/font/)
    val Bricolage = FontFamily(
        Font(R.font.bricolage_grotesque_bold, FontWeight.SemiBold),
        Font(R.font.bricolage_grotesque_bold, FontWeight.Bold),
        Font(R.font.bricolage_grotesque_extrabold, FontWeight.ExtraBold),
    )
    val Inter = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
        Font(R.font.inter_bold, FontWeight.Bold),
    )
    val JetBrainsMono = FontFamily(
        Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
        Font(R.font.jetbrains_mono_semibold, FontWeight.SemiBold),
        Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
    )

    // Existing handwriting & beautify fonts preserved untouched
    val DmSans = FontFamily(
        Font(R.font.dm_sans, FontWeight.Normal),
        Font(R.font.dm_sans, FontWeight.Medium),
        Font(R.font.dm_sans, FontWeight.SemiBold),
        Font(R.font.dm_sans, FontWeight.Bold),
    )
    val Caveat = FontFamily(Font(R.font.caveat_medium, FontWeight.Normal))
    val Kalam = FontFamily(
        Font(R.font.kalam_regular, FontWeight.Normal),
        Font(R.font.kalam_bold, FontWeight.Bold),
    )
    val PatrickHand = FontFamily(Font(R.font.patrick_hand, FontWeight.Normal))

    fun composeFamily(font: BeautifyFont): FontFamily = when (font) {
        BeautifyFont.CAVEAT -> Caveat
        BeautifyFont.KALAM -> Kalam
        BeautifyFont.PATRICK_HAND -> PatrickHand
        BeautifyFont.DM_SANS -> DmSans
    }

    private val typefaceCache = mutableMapOf<String, Typeface>()

    fun androidTypeface(context: Context, fontId: String, bold: Boolean = false): Typeface {
        val key = "$fontId:$bold"
        typefaceCache[key]?.let { return it }
        val resId = when (BeautifyFont.fromId(fontId)) {
            BeautifyFont.CAVEAT -> R.font.caveat_medium
            BeautifyFont.KALAM -> if (bold) R.font.kalam_bold else R.font.kalam_regular
            BeautifyFont.PATRICK_HAND -> R.font.patrick_hand
            BeautifyFont.DM_SANS -> R.font.dm_sans
        }
        val base = ResourcesCompat.getFont(context, resId) ?: Typeface.DEFAULT
        val resolved = if (bold && fontId != BeautifyFont.KALAM.id) {
            Typeface.create(base, Typeface.BOLD)
        } else {
            base
        }
        typefaceCache[key] = resolved
        return resolved
    }
}

private val LinenLightColorScheme = lightColorScheme(
    primary = LinenBrand.Vermilion,
    onPrimary = LinenBrand.PureWhite,
    primaryContainer = LinenBrand.Marigold,
    onPrimaryContainer = LinenBrand.JetInk,
    secondary = LinenBrand.Marigold,
    onSecondary = LinenBrand.JetInk,
    tertiary = LinenBrand.Cobalt,
    background = LinenBrand.WarmPaper,
    onBackground = LinenBrand.JetInk,
    surface = LinenBrand.PureWhite,
    onSurface = LinenBrand.JetInk,
    surfaceVariant = LinenBrand.SoftCream,
    onSurfaceVariant = LinenBrand.WarmSlate,
    outline = LinenBrand.JetInk,
    error = LinenBrand.DangerRed,
)

private val LinenDarkColorScheme = darkColorScheme(
    primary = LinenBrand.Marigold,
    onPrimary = LinenBrand.JetInk,
    primaryContainer = LinenBrand.Vermilion,
    onPrimaryContainer = LinenBrand.PureWhite,
    secondary = LinenBrand.Vermilion,
    onSecondary = LinenBrand.PureWhite,
    tertiary = LinenBrand.Cobalt,
    background = LinenBrand.NightCharcoal,
    onBackground = LinenBrand.WarmPaper,
    surface = LinenBrand.NightSurface,
    onSurface = LinenBrand.WarmPaper,
    surfaceVariant = LinenBrand.NightSurfaceVariant,
    onSurfaceVariant = LinenBrand.NightMutedText,
    outline = LinenBrand.WarmPaper,
    error = Color(0xFFFF6B57),
)

private val LinenTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = NoteFlowFonts.Bricolage,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 28.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.8).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = NoteFlowFonts.Bricolage,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.4).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = NoteFlowFonts.Bricolage,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.2).sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = NoteFlowFonts.Inter,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = NoteFlowFonts.Inter,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = NoteFlowFonts.JetBrainsMono,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = NoteFlowFonts.JetBrainsMono,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = NoteFlowFonts.JetBrainsMono,
        fontWeight = FontWeight.SemiBold,
        fontSize = 10.5.sp,
        lineHeight = 13.sp,
    ),
)

/** Crisp hard neo-brutalist offset shadow (zero blur, tactile sticker-book feel). */
fun Modifier.brutalistShadow(
    color: Color,
    offsetX: Dp = 3.dp,
    offsetY: Dp = 3.dp,
    cornerRadius: Dp = 14.dp,
): Modifier = drawBehind {
    val rad = cornerRadius.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(offsetX.toPx(), offsetY.toPx()),
        size = size,
        cornerRadius = CornerRadius(rad, rad),
    )
}

/** Compact bordered neo-brutalist category pill (`CANVAS`, `BOOK`, `NOTEPAD`). */
@Composable
fun LinenCategoryPill(
    label: String,
    backgroundColor: Color,
    contentColor: Color,
    borderColor: Color = LinenBrand.JetInk,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(backgroundColor)
            .border(1.5.dp, borderColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = contentColor,
            fontFamily = NoteFlowFonts.JetBrainsMono,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            letterSpacing = 0.6.sp,
            maxLines = 1,
        )
    }
}

/** Linen spiral-sketchbook mascot badge used in headers & account dialog. */
@Composable
fun LinenLogoBadge(
    size: Dp = 38.dp,
    borderColor: Color = LinenBrand.JetInk,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(LinenBrand.Marigold)
            .border(2.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(0.dp)
            .requiredSize(size),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_launcher_foreground),
            contentDescription = "Linen",
            contentScale = ContentScale.Crop,
            modifier = Modifier.requiredSize(size * 1.48f),
        )
    }
}

@Composable
fun NoteFlowTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkLinenPalette else LightLinenPalette
    val colorScheme = if (darkTheme) LinenDarkColorScheme else LinenLightColorScheme
    CompositionLocalProvider(LocalLinenColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = LinenTypography,
            content = content,
        )
    }
}
