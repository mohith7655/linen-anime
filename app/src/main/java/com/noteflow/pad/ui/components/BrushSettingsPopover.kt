package com.noteflow.pad.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.engine.RainbowInk
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.EraserMode
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.SuminekoBrand
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** What makes a tool different from the others. */
private fun hintFor(tool: EditorTool): String? = when (tool) {
    EditorTool.BALLPOINT -> "An even line, however hard you press"
    EditorTool.PENCIL -> "Tilt the pen to shade"
    EditorTool.FOUNTAIN -> "Press harder for a wider line"
    EditorTool.HIGHLIGHTER -> "Goes behind your writing"
    EditorTool.BRUSH -> "A watery stroke that follows your pressure"
    EditorTool.AI_PEN -> "Runs through the rainbow as you write"
    else -> null
}

/** Settings of the pen, marker or eraser in use. Opens when its button is tapped a second time. */
@Composable
fun BrushSettingsPopover(
    tool: EditorTool,
    strokeWidth: Float,
    opacity: Float,
    colorArgb: Long,
    onStrokeWidthChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    eraserMode: EraserMode = EraserMode.PIXEL,
    onEraserModeChange: (EraserMode) -> Unit = {},
    sensitivity: Float = 0.65f,
    onSensitivityChange: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) = PanelSheet(310.dp, modifier) {
    val isEraser = tool == EditorTool.ERASER
    val rainbow = tool == EditorTool.AI_PEN || tool == EditorTool.RAINBOW
    val minW = if (isEraser) 6f else 1f
    val maxW = if (tool == EditorTool.HIGHLIGHTER || isEraser) 48f else 24f
    val ink = Color(colorArgb.toInt())

    ScrollingPanel(horizontal = 18.dp, vertical = 14.dp) {
        Text(
            tool.label,
            color = NoteFlowColors.TextPrimary,
            fontFamily = NoteFlowFonts.Title,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            lineHeight = 24.sp,
        )
        hintFor(tool)?.let {
            Text(it, color = NoteFlowColors.TextSecondary, fontFamily = NoteFlowFonts.Body, fontSize = 12.sp, lineHeight = 16.sp)
        }

        Spacer(Modifier.height(4.dp))
        StrokePreview(tool, strokeWidth, opacity, ink, rainbow)
        Spacer(Modifier.height(8.dp))

        if (isEraser) {
            Segments(Modifier.fillMaxWidth()) {
                EraserMode.entries.forEach { mode ->
                    Segment(mode.label, selected = mode == eraserMode, height = 38.dp) { onEraserModeChange(mode) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        if (isEraser && eraserMode == EraserMode.STROKE) {
            Text(
                "Stroke eraser doesn't require size adjustment",
                color = NoteFlowColors.TextSecondary,
                fontFamily = NoteFlowFonts.Body,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                // As high as the slider that takes this place, so that the panel does not jump.
                modifier = Modifier.padding(vertical = 18.dp),
            )
        } else {
            SettingSlider(
                name = if (isEraser) "Size" else if (tool == EditorTool.FOUNTAIN) "Tip size" else "Stroke width",
                value = (strokeWidth - minW) / (maxW - minW),
                onValueChange = { onStrokeWidthChange(minW + it * (maxW - minW)) },
                reading = strokeWidth.roundToInt().toString(),
            )
        }

        if (!isEraser) {
            // The rainbow is not one color, so grey stands for it.
            val shown = if (rainbow) NoteFlowColors.TextSecondary else ink
            Spacer(Modifier.height(14.dp))
            SettingSlider(
                name = "Opacity",
                value = opacity.coerceIn(0.08f, 1f),
                onValueChange = { onOpacityChange(it.coerceIn(0.08f, 1f)) },
                reading = "${(opacity * 100f).roundToInt()}%",
                track = sliderTrack(listOf(shown.copy(alpha = 0f), shown.copy(alpha = 0.96f))),
                seeThrough = true,
            )

            // The other pens draw an even line, so there is nothing to adjust.
            if (tool == EditorTool.PENCIL || tool == EditorTool.FOUNTAIN || tool == EditorTool.BRUSH) {
                Spacer(Modifier.height(14.dp))
                SettingSlider(
                    name = if (tool == EditorTool.PENCIL) "Tilt sensitivity" else "Pressure sensitivity",
                    value = sensitivity,
                    onValueChange = onSensitivityChange,
                    reading = "${(sensitivity * 100f).roundToInt()}%",
                )
            }
        }
    }
}

/** A stroke of the tool on the white paper of the panel, where very light ink could not be seen and is shown in black. */
@Composable
private fun StrokePreview(tool: EditorTool, strokeWidth: Float, opacity: Float, ink: Color, rainbow: Boolean) {
    val isEraser = tool == EditorTool.ERASER
    val color = if (isEraser || ink.luminance() > 0.85f) SuminekoBrand.Ink else ink
    Canvas(modifier = Modifier.fillMaxWidth().height(60.dp)) {
        val padX = size.width * 0.08f
        val span = size.width - padX * 2f
        val midY = size.height * 0.5f
        val amp = size.height * 0.22f
        val path = Path()
        val steps = 48
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val x = padX + span * t
            val y = midY + sin(t * 2.0 * PI).toFloat() * amp
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            brush = if (rainbow) Brush.horizontalGradient(RainbowInk.colors(darkPaper = false).map { Color(it) }, padX, padX + span)
                else SolidColor(color),
            alpha = if (isEraser) 0.55f else opacity.coerceIn(0.1f, 1f),
            style = Stroke(
                // Much thicker than on the page. The square root makes small steps between thin lines show too.
                width = (4.2f * sqrt(strokeWidth)).coerceIn(3f, 30f).dp.toPx(),
                cap = if (tool == EditorTool.HIGHLIGHTER) StrokeCap.Square else StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}
