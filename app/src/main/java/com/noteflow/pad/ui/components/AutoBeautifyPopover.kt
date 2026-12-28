package com.noteflow.pad.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.noteflow.pad.engine.ModelStatus
import com.noteflow.pad.model.BeautifyFont
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.TextSizeChoice
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.SuminekoBrand
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Everything about turning handwriting into text: convert the page now, convert while writing,
 * and how the text looks. The font cards are slips of the paper in use, so what you see is what you get.
 */
@Composable
fun AutoBeautifyPopover(
    autoConvert: Boolean,
    font: BeautifyFont,
    textSize: TextSizeChoice,
    pauseMs: Int,
    detectShapes: Boolean,
    readerStatus: ModelStatus,
    paper: PaperColor,
    pageHasText: Boolean,
    /** How tall the capitals of the text on this page are. */
    pageCapHeight: Float,
    /** The same for the text that is selected, or null when none is. The size bar is only for that text then. */
    selectedCapHeight: Float?,
    /** Number of raw handwriting strokes currently selected on this page. */
    selectedStrokeCount: Int = 0,
    onConvertPage: () -> Unit,
    onConvertSelected: () -> Unit = {},
    onSelectTextToConvert: () -> Unit = {},
    onDrawBoxToConvert: () -> Unit = {},
    onAutoConvertChange: (Boolean) -> Unit,
    onPauseChange: (Int) -> Unit,
    onFontChange: (BeautifyFont) -> Unit,
    onMatchWriting: () -> Unit,
    onTextSizeDrag: (capHeight: Float) -> Unit,
    onTextSizeDone: () -> Unit,
    onRestylePage: () -> Unit,
    onDetectShapesChange: (Boolean) -> Unit,
    onDownloadReader: () -> Unit,
    modifier: Modifier = Modifier,
) = PanelSheet(344.dp, modifier) {
    ScrollingPanel(horizontal = 18.dp, vertical = 14.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Beautify",
                color = NoteFlowColors.TextPrimary,
                fontFamily = NoteFlowFonts.Title,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                lineHeight = 24.sp,
            )
            ReaderStatus(readerStatus, onDownloadReader)
        }
        if (readerStatus == ModelStatus.ERROR) {
            Detail("Linen Anime needs the internet once, to get the part that reads handwriting.", Modifier.padding(top = 4.dp))
        }

        Spacer(Modifier.height(10.dp))
        if (selectedStrokeCount > 0) {
            InkButton("Beautify selected text", onConvertSelected, Modifier.fillMaxWidth(), icon = LinenIcons.Wand)
            Spacer(Modifier.height(7.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                InkButton(
                    "Whole page",
                    onConvertPage,
                    Modifier.weight(1f),
                    style = InkButtonStyle.OUTLINED,
                )
                InkButton(
                    "Draw box",
                    onDrawBoxToConvert,
                    Modifier.weight(1f),
                    style = InkButtonStyle.OUTLINED,
                    icon = LinenIcons.BeautifyBox,
                )
            }
        } else {
            InkButton("Beautify this page", onConvertPage, Modifier.fillMaxWidth(), icon = LinenIcons.Wand)
            Spacer(Modifier.height(7.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                InkButton(
                    "Select text",
                    onSelectTextToConvert,
                    Modifier.weight(1f),
                    style = InkButtonStyle.OUTLINED,
                    icon = LinenIcons.SelectLoop,
                )
                InkButton(
                    "Draw box",
                    onDrawBoxToConvert,
                    Modifier.weight(1f),
                    style = InkButtonStyle.OUTLINED,
                    icon = LinenIcons.BeautifyBox,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        SwitchRow(
            title = "Convert as I write",
            detail = if (autoConvert) "Ink becomes text when you pause" else "Off in all notes. Ink stays ink.",
            checked = autoConvert,
            onCheckedChange = onAutoConvertChange,
        )
        AnimatedVisibility(visible = autoConvert) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Pause",
                    color = NoteFlowColors.TextSecondary,
                    fontFamily = NoteFlowFonts.Body,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                    modifier = Modifier.widthIn(min = 52.dp).padding(end = 8.dp),
                )
                Segments(Modifier.weight(1f)) {
                    PAUSES.forEach { (ms, label) ->
                        Segment(label, selected = pauseMs == ms, number = true) { onPauseChange(ms) }
                    }
                }
            }
        }

        HorizontalDivider(color = NoteFlowColors.Divider, modifier = Modifier.padding(vertical = 10.dp))

        SettingName("Font")
        Spacer(Modifier.height(7.dp))
        BeautifyFont.choices.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                pair.forEach { choice ->
                    FontSlip(choice, paper, selected = choice == font, modifier = Modifier.weight(1f)) { onFontChange(choice) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(5.dp))
        val fixed = textSize.capHeight
        val chosen = selectedCapHeight ?: fixed
        SettingLabel(if (selectedCapHeight != null) "Size of the selected text" else "Size", reading = if (chosen == null) "as you write" else "${points(chosen)} pt")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Segments(Modifier.width(78.dp)) { Segment("Match", selected = chosen == null, onClick = onMatchWriting) }
            Spacer(Modifier.width(10.dp))
            SizeBar(chosen ?: pageCapHeight, isSet = chosen != null, onTextSizeDrag, onTextSizeDone, Modifier.weight(1f))
        }
        Detail(
            when {
                selectedCapHeight != null -> "Only the text you selected. Tap an empty spot on the page first to change all of it."
                fixed == null -> "Text comes out as big as you wrote it. Drag the bar to choose a size."
                else -> "The text on this page and what you write next. Titles stay larger."
            },
            Modifier.padding(top = 6.dp),
        )

        Spacer(Modifier.height(10.dp))
        InkButton(
            "Use for text already on this page",
            onRestylePage,
            Modifier.fillMaxWidth(),
            style = InkButtonStyle.OUTLINED,
            enabled = pageHasText,
            height = 40.dp,
        )

        HorizontalDivider(color = NoteFlowColors.Divider, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
        SwitchRow(
            title = "Detect shapes",
            detail = "Boxes and arrows around text become clean shapes",
            checked = detectShapes,
            onCheckedChange = onDetectShapesChange,
        )
    }
}

/** Longer pauses help writers who cross their t's and dot their i's at the end of a word. */
private val PAUSES = listOf(1000 to "1 s", 1500 to "1.5 s", 2000 to "2 s", 2500 to "2.5 s")

/** A few words of explanation. */
@Composable
private fun Detail(text: String, modifier: Modifier) =
    Text(text, color = NoteFlowColors.TextSecondary, fontFamily = NoteFlowFonts.Body, fontSize = 11.5.sp, lineHeight = 15.sp, modifier = modifier)

/** Whether handwriting can be read right now. The reader is downloaded once and then works without a connection. */
@Composable
private fun ReaderStatus(status: ModelStatus, onDownload: () -> Unit) {
    val missing = status == ModelStatus.ERROR || status == ModelStatus.UNKNOWN
    Row(
        modifier = if (missing) {
            Modifier
                .heightIn(min = 36.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(1.5.dp, NoteFlowColors.AccentAmber, RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = onDownload)
                .padding(horizontal = 10.dp)
        } else Modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        when (status) {
            ModelStatus.READY -> Icon(LinenIcons.Done, null, tint = NoteFlowColors.AccentGreen, modifier = Modifier.size(16.dp))
            ModelStatus.DOWNLOADING -> CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = NoteFlowColors.AccentBlue)
            else -> Icon(LinenIcons.CloudDownload, null, tint = NoteFlowColors.AccentAmber, modifier = Modifier.size(16.dp))
        }
        Text(
            when (status) {
                ModelStatus.READY -> "Works offline"
                ModelStatus.DOWNLOADING -> "Getting ready…"
                else -> "Download reader"
            },
            color = if (missing) NoteFlowColors.TextPrimary else NoteFlowColors.TextSecondary,
            fontFamily = NoteFlowFonts.Body,
            fontWeight = FontWeight.Medium,
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
        )
    }
}

/** The size in points that word processors use, for a page as large as the paper it is named after. */
internal fun points(capHeight: Float) = (capHeight * 0.66f).roundToInt()

/** Equal steps on the bar make the text larger by the same factor. */
private const val SIZE_RANGE = TextSizeChoice.LARGEST / TextSizeChoice.SMALLEST

/**
 * A wedge that gets thicker to the right, like the text, on a track like that of a [PillSlider]. The thumb has no dot
 * while the text follows the handwriting.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SizeBar(capHeight: Float, isSet: Boolean, onDrag: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier, name: String = "Text size") {
    val outline = NoteFlowColors.CardBorder
    val empty = NoteFlowColors.ToggleTrackOff
    val rest = NoteFlowColors.TextMuted.copy(alpha = 0.35f)
    val accent = NoteFlowColors.AccentBlue
    Slider(
        value = (ln(capHeight / TextSizeChoice.SMALLEST) / ln(SIZE_RANGE)).coerceIn(0f, 1f),
        onValueChange = { onDrag(TextSizeChoice.SMALLEST * SIZE_RANGE.pow(it)) },
        onValueChangeFinished = onDone,
        modifier = modifier.height(38.dp).semantics { contentDescription = name },
        thumb = {
            Canvas(Modifier.size(28.dp)) {
                val ring = 2.dp.toPx()
                val r = size.minDimension / 2f
                drawCircle(SuminekoBrand.Biscuit, radius = r - ring / 2f)
                if (isSet) drawCircle(accent, radius = r * 0.28f)
                drawCircle(SuminekoBrand.Ink, radius = r - ring / 2f, style = Stroke(ring))
            }
        },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(28.dp)) {
                // This is only as wide as the way of the thumb. The round ends of the track lie outside.
                val r = size.height / 2f
                val line = 1.5.dp.toPx()
                drawRoundRect(empty, Offset(-r, 0f), Size(size.width + 2f * r, size.height), CornerRadius(r, r))
                val thin = 1.5.dp.toPx()
                val thick = 6.dp.toPx()
                val from = thin - r + 8.dp.toPx()
                val wedge = Path().apply {
                    moveTo(from, r - thin)
                    lineTo(size.width, r - thick)
                    arcTo(Rect(Offset(size.width, r), thick), -90f, 180f, forceMoveTo = false)
                    lineTo(from, r + thin)
                    arcTo(Rect(Offset(from, r), thin), 90f, 180f, forceMoveTo = false)
                    close()
                }
                drawPath(wedge, rest)
                if (isSet) clipRect(left = -r, right = size.width * state.value) { drawPath(wedge, accent) }
                drawRoundRect(
                    outline,
                    Offset(line / 2f - r, line / 2f),
                    Size(size.width + 2f * r - line, size.height - line),
                    CornerRadius(r, r),
                    Stroke(line),
                )
            }
        },
    )
}

/** A slip of the current paper with the name of a font written on its line, in that font. */
@Composable
private fun FontSlip(font: BeautifyFont, paper: PaperColor, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val rule = Color(paper.lineArgb)
    val shape = RoundedCornerShape(9.dp)
    val slip = if (selected) RoundedCornerShape(5.dp) else shape
    // The ring stands off the paper, so that it is clear on black paper too. The name stays where it is.
    val ring = if (selected) 4.dp else 0.dp
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .then(if (selected) Modifier.border(2.dp, NoteFlowColors.AccentBlue, shape).padding(ring) else Modifier)
            .clip(slip)
            .background(Color(paper.bgArgb))
            .drawBehind {
                val y = size.height - (13.dp - ring).toPx()
                drawLine(rule, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            .border(1.2.dp, NoteFlowColors.CardBorder.copy(alpha = 0.45f), slip)
            .padding(horizontal = 11.dp - ring),
        contentAlignment = Alignment.BottomStart,
    ) {
        FittedText(
            font.label,
            color = Color(paper.defaultInkArgb),
            fontSize = sampleSize(font),
            modifier = Modifier.paddingFromBaseline(bottom = 15.dp - ring),
            fontFamily = NoteFlowFonts.composeFamily(font),
            lineHeight = 1.em,
        )
    }
}

/** Faces differ in how large they look, so each name is set to the same apparent height. */
private fun sampleSize(font: BeautifyFont): TextUnit = when (font) {
    BeautifyFont.CAVEAT -> 23.sp
    BeautifyFont.DANCING_SCRIPT -> 20.sp
    BeautifyFont.PATRICK_HAND -> 19.sp
    BeautifyFont.KALAM -> 18.sp
    BeautifyFont.DM_SANS, BeautifyFont.BRICOLAGE -> 17.sp
    BeautifyFont.INTER, BeautifyFont.NOTO_SERIF -> 16.sp
    BeautifyFont.JETBRAINS_MONO -> 14.sp
}
