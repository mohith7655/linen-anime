package com.noteflow.pad.ui.theme

import android.content.Context
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.noteflow.pad.R
import com.noteflow.pad.model.BeautifyFont
import java.util.concurrent.ConcurrentHashMap

val LocalLinenColors = staticCompositionLocalOf { LightSuminekoPalette }

/**
 * The colors of the theme in use. Some names are older than the colors: CanvasBlack is the background behind lists and
 * inside wells, ToolbarDark is the biscuit of bars and side sheets (cacao at night), AccentBlue is cocoa (caramel at night)
 * and DangerRed is berry.
 */
object NoteFlowColors {
    val isDark: Boolean @Composable @ReadOnlyComposable get() = LocalLinenColors.current.isDark
    val CanvasBlack: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.canvasBg
    val CanvasSurround: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.canvasSurround
    val ToolbarDark: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.topBarBg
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

    /** Text and icons on a surface filled with [AccentBlue]. */
    val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.onAccent
    val AccentGreen: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.accentGreen
    val AccentAmber: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.accentAmber
    val DangerRed: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.dangerRed
    val ToggleTrackOff: Color @Composable @ReadOnlyComposable get() = LocalLinenColors.current.toggleTrackOff
}

object NoteFlowFonts {
    // The interface. All of these are bundled, and none of them changes how text on a page looks.

    /** Names and titles, in a book face. */
    val Title = FontFamily(
        Font(R.font.noto_serif_regular, FontWeight.Normal),
        Font(R.font.noto_serif_bold, FontWeight.Bold),
    )

    /** Everything that is read or tapped. The file holds all weights, so each one has to be asked for. */
    @OptIn(ExperimentalTextApi::class)
    val Body = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
            Font(
                R.font.dm_sans,
                weight,
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(weight.weight),
                    FontVariation.Setting("opsz", 14f),
                ),
            )
        },
    )

    /** Numbers, dates and tags. They do not jump while they change. */
    val Label = FontFamily(
        Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
        Font(R.font.jetbrains_mono_semibold, FontWeight.SemiBold),
        Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
    )

    // Fonts for converted handwriting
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
    val DancingScript = FontFamily(Font(R.font.dancing_script, FontWeight.Normal))
    val NotoSerif = FontFamily(
        Font(R.font.noto_serif_regular, FontWeight.Normal),
        Font(R.font.noto_serif_bold, FontWeight.Bold),
    )

    fun composeFamily(font: BeautifyFont): FontFamily = when (font) {
        BeautifyFont.CAVEAT -> Caveat
        BeautifyFont.KALAM -> Kalam
        BeautifyFont.PATRICK_HAND -> PatrickHand
        BeautifyFont.DANCING_SCRIPT -> DancingScript
        BeautifyFont.DM_SANS -> DmSans
        BeautifyFont.INTER -> Inter
        BeautifyFont.BRICOLAGE -> Bricolage
        BeautifyFont.NOTO_SERIF -> NotoSerif
        BeautifyFont.JETBRAINS_MONO -> JetBrainsMono
    }

    /** Pages are drawn, and handwriting is read, on several threads. */
    private val typefaceCache = ConcurrentHashMap<String, Typeface>()

    fun androidTypeface(context: Context, fontId: String, bold: Boolean = false): Typeface {
        val key = "$fontId:$bold"
        typefaceCache[key]?.let { return it }
        // Regular and bold files. Fonts without a bold file get a synthetic bold.
        val (regular, heavy) = when (BeautifyFont.fromId(fontId)) {
            BeautifyFont.CAVEAT -> R.font.caveat_medium to null
            BeautifyFont.KALAM -> R.font.kalam_regular to R.font.kalam_bold
            BeautifyFont.PATRICK_HAND -> R.font.patrick_hand to null
            BeautifyFont.DANCING_SCRIPT -> R.font.dancing_script to null
            BeautifyFont.DM_SANS -> R.font.dm_sans to null
            BeautifyFont.INTER -> R.font.inter_medium to R.font.inter_bold
            BeautifyFont.BRICOLAGE -> R.font.bricolage_grotesque_bold to R.font.bricolage_grotesque_extrabold
            BeautifyFont.NOTO_SERIF -> R.font.noto_serif_regular to R.font.noto_serif_bold
            BeautifyFont.JETBRAINS_MONO -> R.font.jetbrains_mono_medium to R.font.jetbrains_mono_bold
        }
        val base = ResourcesCompat.getFont(context, if (bold && heavy != null) heavy else regular) ?: Typeface.DEFAULT
        val resolved = if (bold && heavy == null) Typeface.create(base, Typeface.BOLD) else base
        typefaceCache[key] = resolved
        return resolved
    }
}

// Every role is set here. Material fills in lavender for those that are not.
private val LinenLightColorScheme = lightColorScheme(
    primary = SuminekoBrand.Cocoa,
    onPrimary = SuminekoBrand.Milk,
    primaryContainer = SuminekoBrand.Latte,
    onPrimaryContainer = SuminekoBrand.Ink,
    inversePrimary = SuminekoBrand.Caramel,
    secondary = SuminekoBrand.Mocha,
    onSecondary = SuminekoBrand.Milk,
    secondaryContainer = SuminekoBrand.Biscuit,
    onSecondaryContainer = SuminekoBrand.Ink,
    tertiary = SuminekoBrand.Honey,
    onTertiary = SuminekoBrand.Milk,
    tertiaryContainer = SuminekoBrand.Biscuit,
    onTertiaryContainer = SuminekoBrand.Ink,
    background = SuminekoBrand.Cream,
    onBackground = SuminekoBrand.Ink,
    surface = SuminekoBrand.Milk,
    onSurface = SuminekoBrand.Ink,
    surfaceVariant = SuminekoBrand.Cream,
    onSurfaceVariant = SuminekoBrand.Bark,
    surfaceTint = SuminekoBrand.Milk,
    inverseSurface = SuminekoBrand.Ink,
    inverseOnSurface = SuminekoBrand.Foam,
    error = SuminekoBrand.Berry,
    onError = SuminekoBrand.Milk,
    errorContainer = SuminekoBrand.Biscuit,
    onErrorContainer = SuminekoBrand.Berry,
    outline = SuminekoBrand.Ink,
    outlineVariant = SuminekoBrand.Crumb,
    scrim = SuminekoBrand.Ink,
    surfaceBright = SuminekoBrand.Milk,
    surfaceDim = SuminekoBrand.Biscuit,
    surfaceContainerLowest = SuminekoBrand.Milk,
    surfaceContainerLow = SuminekoBrand.Milk,
    surfaceContainer = SuminekoBrand.Milk,
    surfaceContainerHigh = SuminekoBrand.Milk,
    surfaceContainerHighest = SuminekoBrand.Biscuit,
)

private val LinenDarkColorScheme = darkColorScheme(
    primary = SuminekoBrand.Caramel,
    onPrimary = SuminekoBrand.Roast,
    primaryContainer = SuminekoBrand.Ember,
    onPrimaryContainer = SuminekoBrand.Foam,
    inversePrimary = SuminekoBrand.Cocoa,
    secondary = SuminekoBrand.Oat,
    onSecondary = SuminekoBrand.Roast,
    secondaryContainer = SuminekoBrand.Husk,
    onSecondaryContainer = SuminekoBrand.Foam,
    tertiary = SuminekoBrand.NightHoney,
    onTertiary = SuminekoBrand.Roast,
    tertiaryContainer = SuminekoBrand.Husk,
    onTertiaryContainer = SuminekoBrand.Foam,
    background = SuminekoBrand.Roast,
    onBackground = SuminekoBrand.Foam,
    surface = SuminekoBrand.Cacao,
    onSurface = SuminekoBrand.Foam,
    surfaceVariant = SuminekoBrand.Cacao,
    onSurfaceVariant = SuminekoBrand.Oat,
    surfaceTint = SuminekoBrand.Cacao,
    inverseSurface = SuminekoBrand.Foam,
    inverseOnSurface = SuminekoBrand.Ink,
    error = SuminekoBrand.NightBerry,
    onError = SuminekoBrand.Roast,
    errorContainer = SuminekoBrand.Husk,
    onErrorContainer = SuminekoBrand.NightBerry,
    outline = SuminekoBrand.Foam,
    outlineVariant = SuminekoBrand.Husk,
    scrim = Color.Black,
    surfaceBright = SuminekoBrand.Husk,
    surfaceDim = SuminekoBrand.Roast,
    surfaceContainerLowest = SuminekoBrand.Roast,
    surfaceContainerLow = SuminekoBrand.Cacao,
    surfaceContainer = SuminekoBrand.Cacao,
    surfaceContainerHigh = SuminekoBrand.Cacao,
    surfaceContainerHighest = SuminekoBrand.Husk,
)

private val LinenTypography = Typography(
    displaySmall = TextStyle(fontFamily = NoteFlowFonts.Title, fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = (-0.8).sp),
    headlineSmall = TextStyle(fontFamily = NoteFlowFonts.Title, fontSize = 21.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = NoteFlowFonts.Title, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.4).sp),
    titleMedium = TextStyle(fontFamily = NoteFlowFonts.Body, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = NoteFlowFonts.Body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = NoteFlowFonts.Body, fontSize = 15.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = NoteFlowFonts.Body, fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontFamily = NoteFlowFonts.Label, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 15.sp),
    labelLarge = TextStyle(fontFamily = NoteFlowFonts.Body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = NoteFlowFonts.Label, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp, lineHeight = 15.sp),
    labelSmall = TextStyle(fontFamily = NoteFlowFonts.Label, fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp, lineHeight = 13.sp),
)

/** A crisp shadow like in a printed manga: no blur, a little down and to the right. */
fun Modifier.inkShadow(color: Color, cornerRadius: Dp = 14.dp, offsetX: Dp = 2.dp, offsetY: Dp = 3.dp): Modifier = drawBehind {
    val rad = cornerRadius.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(offsetX.toPx(), offsetY.toPx()),
        size = size,
        cornerRadius = CornerRadius(rad, rad),
    )
}

/**
 * Paper with an ink outline. The paper ends below the middle of the outline: if it reached the edge, it would shine through
 * there as a thin light line on a dark page. What is inside stays within the corners.
 */
fun Modifier.outlinedPaper(paper: Color, outline: Color, cornerRadius: Dp, line: Dp = 2.dp): Modifier = drawWithContent {
    val pen = line.toPx()
    val topLeft = Offset(pen / 2, pen / 2)
    val area = Size(size.width - pen, size.height - pen)
    val corner = CornerRadius(cornerRadius.toPx() - pen / 2)
    drawRoundRect(paper, topLeft, area, corner)
    drawContent()
    drawRoundRect(outline, topLeft, area, corner, style = Stroke(pen))
}.clip(RoundedCornerShape(cornerRadius))

/** A sheet of paper with an ink outline and its shadow. */
@Composable
fun Modifier.paperSheet(
    cornerRadius: Dp = 16.dp,
    color: Color = NoteFlowColors.PopoverBg,
    outline: Color = NoteFlowColors.PopoverBorder,
): Modifier = this.inkShadow(NoteFlowColors.ShadowColor, cornerRadius).outlinedPaper(color, outline, cornerRadius)

/** A small tag such as `BOOK` or `NOTE`. */
@Composable
fun LinenCategoryPill(
    label: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color = NoteFlowColors.CardBg,
    contentColor: Color = NoteFlowColors.TextPrimary,
    borderColor: Color = NoteFlowColors.CardBorder,
) {
    Box(
        modifier = modifier
            .outlinedPaper(backgroundColor, borderColor, 6.dp, line = 1.5.dp)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = contentColor,
            fontFamily = NoteFlowFonts.Label,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            letterSpacing = 0.6.sp,
            maxLines = 1,
        )
    }
}

/** The app icon: the ink cat on butter, and the cream cat on roast in the dark theme. */
@Composable
fun LinenLogoBadge(size: Dp = 38.dp, modifier: Modifier = Modifier) {
    val night = NoteFlowColors.isDark
    Box(
        modifier = modifier
            .outlinedPaper(if (night) SuminekoBrand.Roast else SuminekoBrand.Butter, NoteFlowColors.CardBorder, 11.dp)
            .requiredSize(size),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = if (night) R.drawable.linen_mascot_night else R.drawable.linen_mascot),
            contentDescription = "Linen Anime",
            contentScale = ContentScale.Fit,
            modifier = Modifier.requiredSize(size),
        )
    }
}

@Composable
fun NoteFlowTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkSuminekoPalette else LightSuminekoPalette
    CompositionLocalProvider(LocalLinenColors provides colors, LocalContentColor provides colors.textPrimary) {
        MaterialTheme(
            colorScheme = if (darkTheme) LinenDarkColorScheme else LinenLightColorScheme,
            typography = LinenTypography,
            content = content,
        )
    }
}

/**
 * Pills, panels, menus and dialogs float over the page as milk-white paper with dark ink, in the dark theme too.
 * Wrap them in this whatever the theme is, so that nothing inside starts over when the theme changes.
 */
@Composable
fun PaperTheme(content: @Composable () -> Unit) = NoteFlowTheme(darkTheme = false, content = content)
