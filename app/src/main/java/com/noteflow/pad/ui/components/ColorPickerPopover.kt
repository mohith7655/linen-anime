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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.noteflow.pad.ui.theme.LinenBrand
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.brutalistShadow
import kotlin.math.roundToInt

/**
 * Exact replica of the Color Picker popover in Images 3 & 4:
 * - Segmented tabs: `Grid` | `Sliders`
 * - Grid tab: `Hue` 12×10 swatch matrix with white ring indicator
 * - Sliders tab: `Hue`, `Saturation`, `Lightness` gradient sliders
 * - Shared: `Opacity` checkerboard slider + percentage readout
 * - Bottom row: Eyedropper tool button + rounded square current-color preview
 */
@Composable
fun ColorPickerPopover(
    colorArgb: Long,
    opacity: Float,
    strokeWidth: Float,
    onColorChange: (Long) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onStrokeWidthChange: (Float) -> Unit,
    onPickEyedropper: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeTab by remember { mutableStateOf(0) } // 0 = Grid, 1 = Sliders
    val hsl = remember(colorArgb) {
        FloatArray(3).also { ColorUtils.colorToHSL(colorArgb.toInt(), it) }
    }
    var hue by remember(colorArgb) { mutableFloatStateOf(hsl[0]) }
    var sat by remember(colorArgb) { mutableFloatStateOf(hsl[1]) }
    var light by remember(colorArgb) { mutableFloatStateOf(hsl[2]) }

    fun emitHsl(h: Float, s: Float, l: Float) {
        hue = h
        sat = s
        light = l
        val rgb = ColorUtils.HSLToColor(floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), l.coerceIn(0f, 1f)))
        onColorChange(rgb.toLong() and 0xFFFFFFFFL)
    }

    val currentColor = Color(colorArgb.toInt())

    Surface(
        modifier = modifier
            .width(308.dp)
            .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 4.dp, offsetY = 4.dp, cornerRadius = 16.dp)
            .border(2.dp, NoteFlowColors.PopoverBorder, RoundedCornerShape(16.dp)),
        color = NoteFlowColors.PopoverBg,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Segmented Tabs: Grid | Sliders
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NoteFlowColors.CanvasBlack)
                    .border(1.5.dp, NoteFlowColors.CardBorder, RoundedCornerShape(10.dp))
                    .padding(3.dp),
            ) {
                listOf("Grid", "Sliders").forEachIndexed { idx, label ->
                    val isSelected = activeTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isSelected) LinenBrand.Vermilion else Color.Transparent)
                            .clickable { activeTab = idx },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) LinenBrand.PureWhite else NoteFlowColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (activeTab == 0) {
                Text("Hue", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                HueSwatchGrid(
                    selectedColor = currentColor,
                    onSelect = { onColorChange(it.toArgb().toLong() and 0xFFFFFFFFL) },
                )
            } else {
                // Sliders tab (Image 4)
                Text("Hue", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                GradientTrackSlider(
                    value = hue / 360f,
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red,
                        )
                    ),
                    onValueChange = { emitHsl(it * 360f, sat.coerceAtLeast(0.02f), light) },
                )
                Spacer(Modifier.height(12.dp))

                Text("Saturation", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                GradientTrackSlider(
                    value = sat,
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color(ColorUtils.HSLToColor(floatArrayOf(hue, 0f, light.coerceIn(0.2f, 0.85f)))),
                            Color(ColorUtils.HSLToColor(floatArrayOf(hue, 1f, 0.5f))),
                        )
                    ),
                    onValueChange = { emitHsl(hue, it, light) },
                )
                Spacer(Modifier.height(12.dp))

                Text("Lightness", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                GradientTrackSlider(
                    value = light,
                    brush = Brush.horizontalGradient(
                        listOf(
                            Color.Black,
                            Color(ColorUtils.HSLToColor(floatArrayOf(hue, sat.coerceAtLeast(0.15f), 0.5f))),
                            Color.White,
                        )
                    ),
                    onValueChange = { emitHsl(hue, sat, it) },
                )
            }

            Spacer(Modifier.height(14.dp))

            // Opacity slider row (shared on both Grid and Sliders tabs!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Opacity", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Text(
                    "${(opacity * 100f).roundToInt()}%",
                    color = NoteFlowColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(6.dp))
            OpacityTrackSlider(
                opacity = opacity,
                baseColor = currentColor,
                onOpacityChange = onOpacityChange,
            )

            Spacer(Modifier.height(12.dp))

            // Bonus compact Thickness slider right below Opacity for stylus precision
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Thickness", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Text(
                    "${String.format("%.1f", strokeWidth)} px",
                    color = NoteFlowColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(6.dp))
            GradientTrackSlider(
                value = ((strokeWidth - 1f) / 29f).coerceIn(0f, 1f),
                brush = Brush.horizontalGradient(
                    listOf(Color(0xFF3F3F46), NoteFlowColors.AccentBlue),
                ),
                onValueChange = { onStrokeWidthChange(1f + it * 29f) },
            )

            Spacer(Modifier.height(14.dp))

            // Bottom row: Eyedropper + preview swatch (Images 3 & 4)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onPickEyedropper,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Colorize,
                        contentDescription = "Eyedropper",
                        tint = NoteFlowColors.TextPrimary,
                        modifier = Modifier.size(21.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(currentColor.copy(alpha = opacity))
                        .border(1.dp, Color(0xFF3F3F46), RoundedCornerShape(10.dp)),
                )
            }
        }
    }
}

@Composable
private fun HueSwatchGrid(
    selectedColor: Color,
    onSelect: (Color) -> Unit,
) {
    val cols = 12
    val rows = 10
    val palette = remember {
        val hueColumns = floatArrayOf(0f, 18f, 34f, 48f, 64f, 102f, 148f, 194f, 224f, 266f, 304f)
        Array(rows) { r ->
            Array(cols) { c ->
                if (c == cols - 1) {
                    // Rightmost grayscale ramp (White -> Black) matching Image 3!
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
            .height(176.dp)
            .clip(RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val c = (pos.x / (size.width / cols.toFloat())).toInt().coerceIn(0, cols - 1)
                    val r = (pos.y / (size.height / rows.toFloat())).toInt().coerceIn(0, rows - 1)
                    onSelect(palette[r][c])
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    val c = (change.position.x / (size.width / cols.toFloat())).toInt().coerceIn(0, cols - 1)
                    val r = (change.position.y / (size.height / rows.toFloat())).toInt().coerceIn(0, rows - 1)
                    onSelect(palette[r][c])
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
        val markerCenter = Offset((bestCol + 0.5f) * cw, (bestRow + 0.5f) * ch)
        drawCircle(
            color = Color.Black.copy(alpha = 0.45f),
            radius = minOf(cw, ch) * 0.48f,
            center = markerCenter,
            style = Stroke(width = 4f),
        )
        drawCircle(
            color = Color.White,
            radius = minOf(cw, ch) * 0.42f,
            center = markerCenter,
            style = Stroke(width = 3f),
        )
    }
}

@Composable
private fun GradientTrackSlider(
    value: Float,
    brush: Brush,
    onValueChange: (Float) -> Unit,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    onValueChange((pos.x / size.width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    onValueChange((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        val trackH = size.height * 0.86f
        val topY = (size.height - trackH) * 0.5f
        drawRoundRect(
            brush = brush,
            topLeft = Offset(0f, topY),
            size = Size(size.width, trackH),
            cornerRadius = CornerRadius(trackH * 0.5f, trackH * 0.5f),
        )
        val r = size.height * 0.44f
        val cx = (value.coerceIn(0f, 1f) * (size.width - r * 2f)) + r
        drawCircle(color = Color.White, radius = r, center = Offset(cx, size.height * 0.5f))
        drawCircle(color = Color.Black.copy(alpha = 0.25f), radius = r, center = Offset(cx, size.height * 0.5f), style = Stroke(1.5f))
        drawCircle(color = Color.Black.copy(alpha = 0.55f), radius = 3.2f, center = Offset(cx, size.height * 0.5f))
    }
}

@Composable
private fun OpacityTrackSlider(
    opacity: Float,
    baseColor: Color,
    onOpacityChange: (Float) -> Unit,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .clip(RoundedCornerShape(11.dp))
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    onOpacityChange((pos.x / size.width).coerceIn(0.08f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    onOpacityChange((change.position.x / size.width).coerceIn(0.08f, 1f))
                }
            },
    ) {
        // Subtle dark checkerboard behind gradient matching Images 3 & 4
        val tile = size.height * 0.5f
        var x = 0f
        var xi = 0
        while (x < size.width) {
            drawRect(if (xi % 2 == 0) Color(0xFF343438) else Color(0xFF232327), Offset(x, 0f), Size(tile, tile))
            drawRect(if (xi % 2 == 1) Color(0xFF343438) else Color(0xFF232327), Offset(x, tile), Size(tile, tile))
            x += tile
            xi++
        }
        drawRect(
            brush = Brush.horizontalGradient(listOf(baseColor.copy(alpha = 0f), baseColor.copy(alpha = 1f))),
            topLeft = Offset.Zero,
            size = size,
        )
        val r = size.height * 0.44f
        val cx = (opacity.coerceIn(0f, 1f) * (size.width - r * 2f)) + r
        drawCircle(color = Color.White, radius = r, center = Offset(cx, size.height * 0.5f))
        drawCircle(color = Color.Black.copy(alpha = 0.25f), radius = r, center = Offset(cx, size.height * 0.5f), style = Stroke(1.5f))
        drawCircle(color = Color.Black.copy(alpha = 0.55f), radius = 3.2f, center = Offset(cx, size.height * 0.5f))
    }
}

@Composable
fun RainbowRingColorDot(
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        listOf(
                            Color(0xFFFF5F6D),
                            Color(0xFFFFC371),
                            Color(0xFF34D399),
                            Color(0xFF38BDF8),
                            Color(0xFFA78BFA),
                            Color(0xFFFF5F6D),
                        )
                    ),
                    radius = size.minDimension * 0.5f,
                )
                drawCircle(color = Color(0xFF0F0F0F), radius = size.minDimension * 0.40f)
            }
        }
        Box(
            modifier = Modifier
                .size(if (selected) 23.dp else 24.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
        )
    }
}
