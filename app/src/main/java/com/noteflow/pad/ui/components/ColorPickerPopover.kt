package com.noteflow.pad.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.noteflow.pad.engine.LinenInks
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.paperSheet
import kotlin.math.roundToInt

/**
 * Color & Opacity picker panel opened when tapping an active color circle. It follows the theme, like the bar it hangs from:
 *  - Grid tab: 12x10 Hue + Grayscale swatch matrix
 *  - Sliders tab: Hue, Saturation, and Lightness pill sliders
 *  - Default tab: the ready-made palettes for the [paper] of the page
 *  - Shared Opacity checkerboard slider, bottom-left Eyedropper, and bottom-right live preview swatch
 */
@Composable
fun ColorPickerPopover(
    colorArgb: Long,
    opacity: Float,
    strokeWidth: Float = 3.2f,
    onColorChange: (Long) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onStrokeWidthChange: (Float) -> Unit = {},
    onPickEyedropper: () -> Unit,
    paper: PaperColor,
    modifier: Modifier = Modifier,
) {
    var activeTab by remember { mutableStateOf(0) } // 0 = Grid, 1 = Sliders, 2 = Default
    // Sliders keep their own HSL state so greyscale/white/black do not jump hue unexpectedly.
    var hsl by remember { mutableStateOf(hslOf(colorArgb)) }
    var emitted by remember { mutableLongStateOf(colorArgb) }
    LaunchedEffect(colorArgb) {
        if (colorArgb != emitted) {
            emitted = colorArgb
            hsl = hslOf(colorArgb)
        }
    }
    val (hue, sat, light) = hsl

    fun emitHsl(h: Float, s: Float, l: Float) {
        hsl = Triple(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
        emitted = ColorUtils.HSLToColor(floatArrayOf(hsl.first, hsl.second, hsl.third)).toLong() and 0xFFFFFFFFL
        onColorChange(emitted)
    }

    val currentColor = Color(colorArgb.toInt())
    val checkerLight = NoteFlowColors.CardBg
    val checkerDark = NoteFlowColors.Divider

    Surface(
        modifier = modifier
            .width(312.dp)
            .overPage()
            .paperSheet(22.dp),
        color = Color.Transparent,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            // Top Grid / Sliders / Default segmented control
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(NoteFlowColors.CanvasBlack)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                listOf("Grid", "Sliders", "Default").forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    val tab = RoundedCornerShape(8.5.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(tab)
                            .background(if (selected) NoteFlowColors.AccentBlueSoft else Color.Transparent)
                            .border(1.5.dp, if (selected) NoteFlowColors.AccentBlue else Color.Transparent, tab)
                            .selectable(selected = selected, role = Role.RadioButton) { activeTab = idx },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (selected) NoteFlowColors.TextPrimary else NoteFlowColors.TextSecondary,
                            fontFamily = NoteFlowFonts.Body,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            if (activeTab == 0) {
                PickerLabel("Hue")
                Spacer(Modifier.height(8.dp))
                HueSwatchGrid(
                    selectedColor = currentColor,
                    onSelect = { onColorChange(it.toArgb().toLong() and 0xFFFFFFFFL) },
                )
            } else if (activeTab == 2) {
                DefaultPalettes(paper, colorArgb, onColorChange)
            } else {
                val pureHueColor = Color(ColorUtils.HSLToColor(floatArrayOf(hue, 1f, 0.5f)))
                PickerSlider(
                    name = "Hue",
                    value = hue / 360f,
                    thumbCenterColor = pureHueColor,
                    onValueChange = {
                        // White, grey and black have no hue to change, so they become a vivid color first.
                        if (sat < 0.15f || light !in 0.12f..0.92f) emitHsl(it * 360f, maxOf(sat, 0.85f), light.coerceIn(0.35f, 0.65f))
                        else emitHsl(it * 360f, sat, light)
                    },
                    track = sliderTrack(
                        listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red),
                    ),
                )
                Spacer(Modifier.height(14.dp))
                val satStart = Color(ColorUtils.HSLToColor(floatArrayOf(hue, 0f, light.coerceIn(0.22f, 0.82f))))
                val satEnd = Color(ColorUtils.HSLToColor(floatArrayOf(hue, 1f, 0.5f)))
                PickerSlider(
                    name = "Saturation",
                    value = sat,
                    thumbCenterColor = Color(ColorUtils.HSLToColor(floatArrayOf(hue, sat, light.coerceIn(0.25f, 0.78f)))),
                    onValueChange = { emitHsl(hue, it, light) },
                    track = sliderTrack(listOf(satStart, satEnd)),
                )
                Spacer(Modifier.height(14.dp))
                PickerSlider(
                    name = "Lightness",
                    value = light,
                    thumbCenterColor = currentColor,
                    onValueChange = { emitHsl(hue, sat, it) },
                    track = sliderTrack(
                        listOf(
                            Color.Black,
                            Color(ColorUtils.HSLToColor(floatArrayOf(hue, sat.coerceAtLeast(0.15f), 0.5f))),
                            Color.White,
                        ),
                    ),
                )
            }

            Spacer(Modifier.height(16.dp))
            PickerSlider(
                name = "Opacity",
                value = opacity,
                reading = "${(opacity * 100f).roundToInt()}%",
                thumbCenterColor = currentColor.copy(alpha = opacity.coerceIn(0.25f, 1f)),
                onValueChange = { onOpacityChange(it.coerceIn(0.08f, 1f)) },
                track = sliderTrack(listOf(currentColor.copy(alpha = 0f), currentColor.copy(alpha = 1f))),
                seeThrough = true,
            )

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .clickable(role = Role.Button, onClick = onPickEyedropper),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        LinenIcons.Eyedropper,
                        contentDescription = "Eyedropper",
                        tint = NoteFlowColors.TextPrimary,
                        modifier = Modifier.size(23.dp),
                    )
                }
                val previewShape = RoundedCornerShape(11.dp)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(previewShape)
                        .border(1.dp, NoteFlowColors.CardBorder, previewShape),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        if (opacity < 0.995f) {
                            val tile = size.width / 6f
                            for (row in 0..6) {
                                for (col in 0..6) {
                                    drawRect(
                                        color = if ((row + col) % 2 == 0) checkerLight else checkerDark,
                                        topLeft = Offset(col * tile, row * tile),
                                        size = Size(tile + 0.5f, tile + 0.5f),
                                    )
                                }
                            }
                        }
                        drawRect(currentColor.copy(alpha = opacity))
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerLabel(name: String, reading: String? = null) {
    if (reading == null) {
        Text(
            text = name,
            color = NoteFlowColors.TextPrimary,
            fontFamily = NoteFlowFonts.Body,
            fontWeight = FontWeight.Normal,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
        )
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = name,
                color = NoteFlowColors.TextPrimary,
                fontFamily = NoteFlowFonts.Body,
                fontWeight = FontWeight.Normal,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
            )
            Text(
                text = reading,
                color = NoteFlowColors.TextPrimary,
                fontFamily = NoteFlowFonts.Body,
                fontWeight = FontWeight.Medium,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun PickerSlider(
    name: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    track: Brush,
    thumbCenterColor: Color,
    reading: String? = null,
    seeThrough: Boolean = false,
) {
    val at = value.coerceIn(0f, 1f)
    val checkerLight = NoteFlowColors.CardBg
    val checkerDark = NoteFlowColors.Divider
    val changed by rememberUpdatedState(onValueChange)
    Column {
        PickerLabel(name, reading)
        Spacer(Modifier.height(8.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(CircleShape)
                .semantics {
                    contentDescription = "$name slider"
                    progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
                    setProgress { changed(it.coerceIn(0f, 1f)); true }
                }
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        val frac = ((pos.x - size.height * 0.5f) / (size.width - size.height).coerceAtLeast(1)).coerceIn(0f, 1f)
                        changed(frac)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        val frac = ((change.position.x - size.height * 0.5f) / (size.width - size.height).coerceAtLeast(1)).coerceIn(0f, 1f)
                        changed(frac)
                    }
                },
        ) {
            val r = size.height * 0.5f
            val thumb = Offset(r + at * (size.width - 2f * r), r)
            if (seeThrough) {
                val tile = size.height * 0.25f
                for (row in 0 until 4) {
                    for (col in 0..(size.width / tile).toInt()) {
                        drawRect(
                            color = if ((row + col) % 2 == 0) checkerLight else checkerDark,
                            topLeft = Offset(col * tile, row * tile),
                            size = Size(tile + 0.5f, tile + 0.5f),
                        )
                    }
                }
            }
            drawRect(track)

            // Crisp white donut thumb matching the reference UI
            val thumbR = r - 2.dp.toPx()
            drawCircle(Color.Black.copy(alpha = 0.28f), radius = thumbR + 1.dp.toPx(), center = thumb)
            drawCircle(Color.White, radius = thumbR, center = thumb)
            val dotColor = if (thumbCenterColor.luminance() > 0.88f) Color(0xFFD4D6DC) else thumbCenterColor
            drawCircle(dotColor, radius = thumbR * 0.34f, center = thumb)
        }
    }
}

/** All palettes for [paper], each on a piece of that paper, so that an ink looks here as it will on the page. */
@Composable
private fun DefaultPalettes(paper: PaperColor, colorArgb: Long, onSelect: (Long) -> Unit) {
    val onPaper = Color(paper.defaultInkArgb)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            LinenInks.quick.forEach { role ->
                Text(
                    text = role.label,
                    color = NoteFlowColors.TextSecondary,
                    fontFamily = NoteFlowFonts.Body,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                )
            }
        }
        LinenInks.palettesFor(paper).forEach { palette ->
            val card = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(card)
                    .background(Color(paper.bgArgb))
                    .border(1.dp, NoteFlowColors.Divider, card)
                    .padding(start = 6.dp, end = 6.dp, top = 7.dp, bottom = 3.dp),
            ) {
                Text(
                    text = palette.name,
                    color = onPaper,
                    fontFamily = NoteFlowFonts.Body,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    palette.inks.forEach { ink ->
                        val selected = ink.argb == colorArgb
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .selectable(selected = selected, role = Role.RadioButton) { onSelect(ink.argb) }
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .border(2.dp, if (selected) onPaper else Color.Transparent, CircleShape)
                                    .padding(4.dp)
                                    .clip(CircleShape)
                                    .background(Color(ink.argb)),
                            )
                            Text(
                                text = ink.label,
                                color = onPaper,
                                fontFamily = NoteFlowFonts.Body,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun hslOf(argb: Long): Triple<Float, Float, Float> {
    val out = FloatArray(3)
    ColorUtils.colorToHSL(argb.toInt(), out)
    return Triple(out[0], out[1], out[2])
}

@Composable
private fun HueSwatchGrid(
    selectedColor: Color,
    onSelect: (Color) -> Unit,
) {
    val picked by rememberUpdatedState(onSelect)
    val cols = 12
    val rows = 10
    val palette = remember {
        val hueColumns = floatArrayOf(0f, 18f, 34f, 48f, 64f, 102f, 148f, 194f, 224f, 266f, 314f)
        Array(rows) { r ->
            Array(cols) { c ->
                if (c == cols - 1) {
                    val g = 1f - (r.toFloat() / (rows - 1))
                    Color(g, g, g)
                } else {
                    val h = hueColumns[c]
                    val t = r.toFloat() / (rows - 1)
                    val l = 0.90f - t * 0.72f
                    val s = if (r == 0) 0.72f else if (r >= rows - 2) 0.78f else 0.92f
                    Color(ColorUtils.HSLToColor(floatArrayOf(h, s, l)))
                }
            }
        }
    }

    val selectedArgb = selectedColor.toArgb()
    var bestRow = 0
    var bestCol = cols - 1
    var bestDist = Int.MAX_VALUE
    for (r in 0 until rows) {
        for (c in 0 until cols) {
            val p = palette[r][c].toArgb()
            val dr = android.graphics.Color.red(p) - android.graphics.Color.red(selectedArgb)
            val dg = android.graphics.Color.green(p) - android.graphics.Color.green(selectedArgb)
            val db = android.graphics.Color.blue(p) - android.graphics.Color.blue(selectedArgb)
            val d = dr * dr + dg * dg + db * db
            if (d < bestDist) {
                bestDist = d
                bestRow = r
                bestCol = c
            }
        }
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(186.dp)
            .clip(RoundedCornerShape(11.dp))
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val c = (pos.x / (size.width / cols.toFloat())).toInt().coerceIn(0, cols - 1)
                    val r = (pos.y / (size.height / rows.toFloat())).toInt().coerceIn(0, rows - 1)
                    picked(palette[r][c])
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    val c = (change.position.x / (size.width / cols.toFloat())).toInt().coerceIn(0, cols - 1)
                    val r = (change.position.y / (size.height / rows.toFloat())).toInt().coerceIn(0, rows - 1)
                    picked(palette[r][c])
                }
            },
    ) {
        val cw = size.width / cols
        val ch = size.height / rows
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                drawRect(
                    color = palette[r][c],
                    topLeft = Offset(c * cw, r * ch),
                    size = Size(cw + 0.6f, ch + 0.6f),
                )
            }
        }
        val cellLum = palette[bestRow][bestCol].luminance()
        val markerCenter = Offset((bestCol + 0.5f) * cw, (bestRow + 0.5f) * ch)
        val cellRadius = minOf(cw, ch)
        if (cellLum > 0.78f) {
            drawCircle(
                color = Color(0xFFD0D3DA),
                radius = cellRadius * 0.42f,
                center = markerCenter,
            )
            drawCircle(
                color = Color.White,
                radius = cellRadius * 0.16f,
                center = markerCenter,
            )
        } else {
            drawCircle(
                color = Color.Black.copy(alpha = 0.35f),
                radius = cellRadius * 0.44f,
                center = markerCenter,
                style = Stroke(width = 2.6.dp.toPx()),
            )
            drawCircle(
                color = Color.White,
                radius = cellRadius * 0.38f,
                center = markerCenter,
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
                color = Color.White,
                radius = cellRadius * 0.14f,
                center = markerCenter,
            )
        }
    }
}
