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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.model.EditorTool
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.font.FontWeight
import com.noteflow.pad.model.EraserMode
import com.noteflow.pad.ui.theme.LinenBrand
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.brutalistShadow
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Exact replica of the Brush Width & Opacity popup triggered when tapping an
 * already-selected pen, pencil, fountain pen, highlighter, brush, glow, fineliner, or eraser.
 */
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
) {
    val isEraser = tool == EditorTool.ERASER
    val isStrokeEraser = isEraser && eraserMode == EraserMode.STROKE
    val isPencil = tool == EditorTool.PENCIL
    val minW = if (isEraser) 6f else 1f
    val maxW = if (tool == EditorTool.HIGHLIGHTER || isEraser) 48f else 24f
    val isDark = NoteFlowColors.isDark
    val previewColor = if (isEraser) NoteFlowColors.TextSecondary else Color(colorArgb.toInt())

    // Linen Neo-Brutalist Brush & Eraser Settings Card
    Surface(
        modifier = modifier
            .width(310.dp)
            .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 4.dp, offsetY = 4.dp, cornerRadius = 16.dp)
            .border(2.dp, NoteFlowColors.PopoverBorder, RoundedCornerShape(16.dp)),
        color = NoteFlowColors.PopoverBg,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            // Live sine-wave stroke preview (exact silhouette from the screenshot!)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp),
            ) {
                val padX = size.width * 0.08f
                val span = size.width - padX * 2f
                val midY = size.height * 0.50f
                val amp = size.height * 0.22f
                val path = Path()
                val steps = 48
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val x = padX + span * t
                    // Smooth downward-then-upward sine wave matching uploaded screenshot
                    val y = midY + sin(t * 2.0 * PI).toFloat() * amp
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val lum = androidx.core.graphics.ColorUtils.calculateLuminance(previewColor.toArgb())
                val waveColor = when {
                    isEraser -> if (isDark) Color(0xFFD4D4D8) else LinenBrand.JetInk
                    isDark && lum < 0.18 -> LinenBrand.WarmPaper
                    !isDark && lum > 0.85 -> LinenBrand.JetInk
                    else -> previewColor
                }
                val drawW = (strokeWidth * 1.15f).coerceIn(1.5f, 34f)
                drawPath(
                    path = path,
                    color = waveColor.copy(alpha = if (isEraser) 0.55f else opacity.coerceIn(0.1f, 1f)),
                    style = Stroke(
                        width = drawW,
                        cap = if (tool == EditorTool.HIGHLIGHTER) StrokeCap.Square else StrokeCap.Round,
                    ),
                )
            }

            Spacer(Modifier.height(14.dp))

            if (isEraser) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.5.dp, NoteFlowColors.CardBorder, RoundedCornerShape(12.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    EraserMode.entries.forEach { m ->
                        val active = m == eraserMode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) LinenBrand.Vermilion else Color.Transparent)
                                .clickable { onEraserModeChange(m) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = m.label,
                                color = if (active) LinenBrand.PureWhite else NoteFlowColors.TextPrimary,
                                fontFamily = NoteFlowFonts.Inter,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.5.sp,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }

            if (isStrokeEraser) {
                Text(
                    text = "Stroke eraser doesn't require size adjustment",
                    color = NoteFlowColors.TextSecondary,
                    fontFamily = NoteFlowFonts.Inter,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isEraser) "Size" else if (tool == EditorTool.FOUNTAIN) "Tip size" else "Stroke width",
                        color = NoteFlowColors.TextPrimary,
                        fontFamily = NoteFlowFonts.Inter,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.5.sp,
                    )
                    Text(
                        text = strokeWidth.roundToInt().toString(),
                        color = NoteFlowColors.TextPrimary,
                        fontFamily = NoteFlowFonts.JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                }

                Spacer(Modifier.height(10.dp))

                PillSlider(
                    fraction = ((strokeWidth - minW) / (maxW - minW)).coerceIn(0f, 1f),
                    isOpacity = false,
                    baseColor = previewColor,
                    onFractionChange = { f -> onStrokeWidthChange(minW + f * (maxW - minW)) },
                )
            }

            if (!isEraser) {
                Spacer(Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Opacity",
                        color = NoteFlowColors.TextPrimary,
                        fontFamily = NoteFlowFonts.Inter,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.5.sp,
                    )
                    Text(
                        text = "${(opacity * 100f).roundToInt()}%",
                        color = NoteFlowColors.TextPrimary,
                        fontFamily = NoteFlowFonts.JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                }

                Spacer(Modifier.height(10.dp))

                PillSlider(
                    fraction = opacity.coerceIn(0.08f, 1f),
                    isOpacity = true,
                    baseColor = previewColor,
                    onFractionChange = { f -> onOpacityChange(f.coerceIn(0.08f, 1f)) },
                )

                if (tool == EditorTool.PENCIL || tool == EditorTool.FOUNTAIN || tool == EditorTool.BRUSH || tool == EditorTool.BALLPOINT || tool == EditorTool.AI_PEN) {
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isPencil) "Tilt sensitivity" else "Sensitivity",
                            color = NoteFlowColors.TextPrimary,
                            fontFamily = NoteFlowFonts.Inter,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                        )
                        Text(
                            text = "${(sensitivity * 100f).roundToInt()}%",
                            color = NoteFlowColors.TextPrimary,
                            fontFamily = NoteFlowFonts.JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    PillSlider(
                        fraction = sensitivity.coerceIn(0f, 1f),
                        isOpacity = false,
                        baseColor = previewColor,
                        onFractionChange = { f -> onSensitivityChange(f.coerceIn(0f, 1f)) },
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun PillSlider(
    fraction: Float,
    isOpacity: Boolean,
    baseColor: Color,
    onFractionChange: (Float) -> Unit,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val r = size.height * 0.5f
                    val usable = (size.width - r * 2f).coerceAtLeast(1f)
                    onFractionChange(((pos.x - r) / usable).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    val r = size.height * 0.5f
                    val usable = (size.width - r * 2f).coerceAtLeast(1f)
                    onFractionChange(((change.position.x - r) / usable).coerceIn(0f, 1f))
                }
            },
    ) {
        val h = size.height
        val r = h * 0.5f

        if (isOpacity) {
            // Subtle dark checkerboard fading into solid white-grey (exact match to screenshot!)
            val tile = h * 0.25f
            var x = 0f
            var xi = 0
            while (x < size.width) {
                var y = 0f
                var yi = 0
                while (y < h) {
                    drawRect(
                        color = if ((xi + yi) % 2 == 0) Color(0xFF565652) else Color(0xFF434340),
                        topLeft = Offset(x, y),
                        size = Size(tile + 0.5f, tile + 0.5f),
                    )
                    y += tile
                    yi++
                }
                x += tile
                xi++
            }
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(baseColor.copy(alpha = 0f), baseColor.copy(alpha = 0.96f)),
                ),
                topLeft = Offset.Zero,
                size = size,
            )
        } else {
            drawRoundRect(
                color = Color(0xFF696966),
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = CornerRadius(r, r),
            )
        }

        // Thumb: clean thick white circle with subtle inner dot (matches screenshot exactly!)
        val thumbR = r - 3.5f
        val cx = r + fraction.coerceIn(0f, 1f) * (size.width - r * 2f)
        drawCircle(
            color = Color.White,
            radius = thumbR,
            center = Offset(cx, r),
        )
        drawCircle(
            color = if (isOpacity) Color(0xFFDCDCD8) else Color(0xFF5A5A57),
            radius = thumbR * 0.28f,
            center = Offset(cx, r),
        )
    }
}
