package com.noteflow.pad.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.noteflow.pad.model.EditorTool

/**
 * Pixel-faithful 3D-shaded vector replicas of the 9 vertical stylus tools
 * rising from the bottom seam of the dark top bar in the reference image:
 *  1. Ballpoint / Gel Pen (tall tapered barrel, bright red ink window)
 *  2. Graphite Pencil (white/silver sharpened wood cone, dark tip)
 *  3. Fountain Pen (metallic flared nib shoulders, slit & breather hole)
 *  4. Chisel Highlighter (wide chunky barrel, angled grey chisel felt tip)
 *  5. Brush Pen (tapered dusty-rose/pink bristles, metallic ferrule)
 *  6. Rainbow Glow Marker (glossy rounded capsule iridescent gradient)
 *  7. Fineliner / Technical Pen (slim knurled dark barrel, needle tip)
 *  8. Eraser (rounded matte charcoal rubber block with two wave squiggles)
 *  9. Selection Ruler / Tape (tall dark slate strip with recessed tracks & ticks)
 */
@Composable
fun VerticalBrushToolButton(
    tool: EditorTool,
    selected: Boolean,
    activeInkColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Active tool smoothly rises upward just like the raised Ballpoint Pen in Image 1
    val lift by animateDpAsState(
        targetValue = if (selected) (-8).dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
        label = "nib_lift",
    )

    // Tight proportional slot widths trim empty side padding around slim pens so all 9 tools
    // stack snugly side-by-side WITHOUT horizontal scrolling while keeping full 64dp height!
    val slotWidth = when (tool) {
        EditorTool.HIGHLIGHTER, EditorTool.ERASER, EditorTool.RULER -> 34.dp
        else -> 28.dp
    }

    Box(
        modifier = modifier
            .width(slotWidth)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(
            modifier = Modifier
                .requiredSize(width = 40.dp, height = 64.dp)
                .offset(y = lift + 8.dp),
        ) {
            // Virtual 32x52 coordinate space scaled by actual dp/px so every pen, eraser & ruler
            // renders big, bold, and razor-sharp at Xiaomi Pad 8's high PPI!
            val w = 32f
            val h = 52f
            val cx = w * 0.5f

            val darkEdge = Color(0xFF1A1A1D)
            val midShade = Color(0xFF3A3A40)
            val softHighlight = Color(0xFF666670)
            val silverHighlight = Color(0xFFE4E4E9)

            withTransform({
                scale(scaleX = size.width / w, scaleY = size.height / h, pivot = Offset.Zero)
            }) {

            when (tool) {
                EditorTool.BALLPOINT -> {
                    // Tall sleek matte gel/ballpoint pen tapering cleanly with red ink window
                    val body = Path().apply {
                        moveTo(cx - 5.2f, h)
                        lineTo(cx - 5.2f, h * 0.44f)
                        quadraticTo(cx - 4.4f, h * 0.22f, cx - 0.9f, 3f)
                        lineTo(cx + 0.9f, 3f)
                        quadraticTo(cx + 4.4f, h * 0.22f, cx + 5.2f, h * 0.44f)
                        lineTo(cx + 5.2f, h)
                        close()
                    }
                    drawPath(
                        body,
                        brush = Brush.horizontalGradient(
                            colors = listOf(darkEdge, midShade, softHighlight, midShade, darkEdge),
                            startX = cx - 5.5f,
                            endX = cx + 5.5f,
                        ),
                    )
                    // Subtle metallic ring separating barrel & tapered cone
                    drawLine(
                        color = Color(0xFF52525B),
                        start = Offset(cx - 5.1f, h * 0.44f),
                        end = Offset(cx + 5.1f, h * 0.44f),
                        strokeWidth = 1.1f,
                    )
                    // Iconic recessed red ink window slot running up lower barrel
                    drawRoundRect(
                        color = Color(0xFF111113),
                        topLeft = Offset(cx - 1.5f, h * 0.50f),
                        size = Size(3f, h * 0.42f),
                        cornerRadius = CornerRadius(2f, 2f),
                    )
                    drawLine(
                        color = if (selected) Color(0xFFE63946) else Color(0xFFB91C1C),
                        start = Offset(cx, h * 0.53f),
                        end = Offset(cx, h * 0.90f),
                        strokeWidth = 2.0f,
                        cap = StrokeCap.Round,
                    )
                    // Fine metallic tip glint
                    drawLine(
                        color = Color(0xFFA1A1AA),
                        start = Offset(cx, 3f),
                        end = Offset(cx, 8.5f),
                        strokeWidth = 1.6f,
                        cap = StrokeCap.Round,
                    )
                }

                EditorTool.PENCIL -> {
                    // Sharpened white/cream wood cone + crisp charcoal body
                    val cone = Path().apply {
                        moveTo(cx - 5.6f, h * 0.50f)
                        lineTo(cx, 12f)
                        lineTo(cx + 5.6f, h * 0.50f)
                        close()
                    }
                    drawPath(
                        cone,
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0xFFB4B4BA), Color(0xFFF3F3F5), Color(0xFFD4D4D8), Color(0xFF8A8A93)),
                            startX = cx - 5.8f,
                            endX = cx + 5.8f,
                        ),
                    )
                    // Sharp graphite lead tip
                    val lead = Path().apply {
                        moveTo(cx - 2.1f, h * 0.34f)
                        lineTo(cx, 12f)
                        lineTo(cx + 2.1f, h * 0.34f)
                        close()
                    }
                    drawPath(lead, color = Color(0xFF3F3F46))
                    // Subtle scalloped wood-to-lacquer collar
                    val barrel = Path().apply {
                        moveTo(cx - 5.8f, h * 0.50f)
                        quadraticTo(cx - 2.9f, h * 0.46f, cx, h * 0.50f)
                        quadraticTo(cx + 2.9f, h * 0.46f, cx + 5.8f, h * 0.50f)
                        lineTo(cx + 5.8f, h)
                        lineTo(cx - 5.8f, h)
                        close()
                    }
                    drawPath(
                        barrel,
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0xFF1F1F23), Color(0xFF45454C), Color(0xFF27272C)),
                            startX = cx - 6f,
                            endX = cx + 6f,
                        ),
                    )
                    // Center hexagonal pencil facet highlight
                    drawLine(
                        color = Color(0xFF5A5A63),
                        start = Offset(cx, h * 0.51f),
                        end = Offset(cx, h),
                        strokeWidth = 1.4f,
                    )
                }

                EditorTool.FOUNTAIN -> {
                    // Authentic flared metallic fountain pen nib with breather hole & slit
                    val nib = Path().apply {
                        moveTo(cx - 3.6f, h * 0.68f)
                        lineTo(cx - 4.4f, h * 0.52f)
                        lineTo(cx - 5.8f, h * 0.44f)
                        quadraticTo(cx - 2.6f, h * 0.25f, cx - 0.6f, 10f)
                        lineTo(cx + 0.6f, 10f)
                        quadraticTo(cx + 2.6f, h * 0.25f, cx + 5.8f, h * 0.44f)
                        lineTo(cx + 4.4f, h * 0.52f)
                        lineTo(cx + 3.6f, h * 0.68f)
                        close()
                    }
                    drawPath(
                        nib,
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0xFF6B7280), silverHighlight, Color(0xFF9CA3AF), Color(0xFF52525B)),
                            startX = cx - 6f,
                            endX = cx + 6f,
                        ),
                    )
                    // Slit & breather hole
                    drawLine(
                        color = Color(0xFF18181B),
                        start = Offset(cx, 10.5f),
                        end = Offset(cx, h * 0.40f),
                        strokeWidth = 1.2f,
                    )
                    drawCircle(color = Color(0xFF18181B), radius = 1.5f, center = Offset(cx, h * 0.42f))
                    // Subtle grip collar & matte dark barrel
                    drawRoundRect(
                        color = Color(0xFF3F3F46),
                        topLeft = Offset(cx - 4.4f, h * 0.67f),
                        size = Size(8.8f, 3.5f),
                        cornerRadius = CornerRadius(1f, 1f),
                    )
                    drawRect(
                        brush = Brush.horizontalGradient(
                            listOf(darkEdge, Color(0xFF323238), darkEdge),
                            cx - 5f, cx + 5f,
                        ),
                        topLeft = Offset(cx - 4.6f, h * 0.72f),
                        size = Size(9.2f, h * 0.28f),
                    )
                }

                EditorTool.HIGHLIGHTER -> {
                    // Wide chunky highlighter with stepped shoulder & angled chisel felt tip
                    val felt = Path().apply {
                        moveTo(cx - 5.4f, h * 0.42f)
                        lineTo(cx - 5.4f, 19.5f)
                        lineTo(cx + 5.4f, 13.5f)
                        lineTo(cx + 5.4f, h * 0.42f)
                        close()
                    }
                    drawPath(
                        felt,
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0xFF6B6B72), Color(0xFFCBCBD1), Color(0xFF8A8A92)),
                            startX = cx - 5.5f,
                            endX = cx + 5.5f,
                        ),
                    )
                    // Stepped matte neck collar
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(darkEdge, Color(0xFF424248), darkEdge),
                            cx - 8f, cx + 8f,
                        ),
                        topLeft = Offset(cx - 7.8f, h * 0.41f),
                        size = Size(15.6f, h * 0.14f),
                        cornerRadius = CornerRadius(2.5f, 2.5f),
                    )
                    // Wide chunky marker barrel
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color(0xFF1A1A1D), Color(0xFF3F3F46), Color(0xFF52525B), Color(0xFF232327)),
                            cx - 10.5f, cx + 10.5f,
                        ),
                        topLeft = Offset(cx - 10.2f, h * 0.54f),
                        size = Size(20.4f, h * 0.46f),
                        cornerRadius = CornerRadius(4.5f, 4.5f),
                    )
                    // Subtle ridge ring around marker collar
                    drawLine(
                        color = Color(0xFF5D5D66),
                        start = Offset(cx - 9.2f, h * 0.58f),
                        end = Offset(cx + 9.2f, h * 0.58f),
                        strokeWidth = 1.1f,
                    )
                }

                EditorTool.BRUSH -> {
                    // Long soft tapered dusty-rose/plum brush pen bristles matching Image 1!
                    val bristles = Path().apply {
                        moveTo(cx - 4.8f, h * 0.62f)
                        quadraticTo(cx - 4.2f, h * 0.30f, cx, 9.5f)
                        quadraticTo(cx + 4.2f, h * 0.30f, cx + 4.8f, h * 0.62f)
                        close()
                    }
                    drawPath(
                        bristles,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFFF3A6B8),
                                Color(0xFFB56E88),
                                Color(0xFF6B3E54),
                                Color(0xFF32252D),
                            ),
                            startY = 9.5f,
                            endY = h * 0.62f,
                        ),
                    )
                    // Subtle sheen along left bristle edge
                    drawLine(
                        color = Color.White.copy(alpha = 0.25f),
                        start = Offset(cx - 1.2f, 15f),
                        end = Offset(cx - 2.6f, h * 0.54f),
                        strokeWidth = 1.2f,
                        cap = StrokeCap.Round,
                    )
                    // Metallic collar ferrule
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color(0xFF232327), Color(0xFF63636D), Color(0xFF2A2A2F)),
                            cx - 5.5f, cx + 5.5f,
                        ),
                        topLeft = Offset(cx - 5.2f, h * 0.61f),
                        size = Size(10.4f, 5.5f),
                        cornerRadius = CornerRadius(1.2f, 1.2f),
                    )
                    // Dark matte handle
                    drawRect(
                        brush = Brush.horizontalGradient(
                            listOf(darkEdge, midShade, darkEdge),
                            cx - 5.8f, cx + 5.8f,
                        ),
                        topLeft = Offset(cx - 5.4f, h * 0.72f),
                        size = Size(10.8f, h * 0.28f),
                    )
                }

                EditorTool.RAINBOW, EditorTool.AI_PEN -> {
                    // Glossy iridescent capsule — Mi Canvas AI / Smart Pen icon!
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFFFFD166),
                                Color(0xFFFF6B6B),
                                Color(0xFFC084FC),
                                Color(0xFF38BDF8),
                                Color(0xFF2563EB),
                            ),
                            startY = 14f,
                            endY = h,
                        ),
                        topLeft = Offset(cx - 5.2f, 14f),
                        size = Size(10.4f, h - 10f),
                        cornerRadius = CornerRadius(14f, 14f),
                    )
                    // Soft horizontal rainbow blend overlay
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color(0x55FFFFFF),
                                Color(0x00FFFFFF),
                                Color(0x44000000),
                            ),
                            startX = cx - 5.2f,
                            endX = cx + 5.2f,
                        ),
                        topLeft = Offset(cx - 5.2f, 14f),
                        size = Size(10.4f, h - 10f),
                        cornerRadius = CornerRadius(14f, 14f),
                    )
                    // Crisp left gloss specular streak
                    drawLine(
                        color = Color.White.copy(alpha = 0.50f),
                        start = Offset(cx - 2.3f, 20f),
                        end = Offset(cx - 2.3f, h - 2f),
                        strokeWidth = 1.3f,
                        cap = StrokeCap.Round,
                    )
                }

                EditorTool.FINELINER, EditorTool.LASSO -> {
                    // Cross-hatched selection pen — Mi Canvas Selection / Lasso Tool icon!
                    val cone = Path().apply {
                        moveTo(cx - 4.4f, h * 0.50f)
                        lineTo(cx - 1.1f, 16f)
                        lineTo(cx + 1.1f, 16f)
                        lineTo(cx + 4.4f, h * 0.50f)
                        close()
                    }
                    drawPath(
                        cone,
                        brush = Brush.horizontalGradient(
                            listOf(darkEdge, Color(0xFF4F4F58), darkEdge),
                            cx - 4.5f, cx + 4.5f,
                        ),
                    )
                    drawLine(
                        color = Color(0xFFD4D4DC),
                        start = Offset(cx, 11f),
                        end = Offset(cx, 16.5f),
                        strokeWidth = 1.4f,
                        cap = StrokeCap.Round,
                    )
                    drawRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color(0xFF19191C), Color(0xFF3A3A40), Color(0xFF19191C)),
                            cx - 4.6f, cx + 4.6f,
                        ),
                        topLeft = Offset(cx - 4.4f, h * 0.50f),
                        size = Size(8.8f, h * 0.50f),
                    )
                    // Subtle diamond knurling lines matching Image 1
                    var y = h * 0.56f
                    while (y < h - 2f) {
                        drawLine(Color(0xFF52525B), Offset(cx - 3.6f, y), Offset(cx + 3.6f, y + 4.5f), strokeWidth = 0.8f)
                        drawLine(Color(0xFF52525B), Offset(cx + 3.6f, y), Offset(cx - 3.6f, y + 4.5f), strokeWidth = 0.8f)
                        y += 6f
                    }
                }

                EditorTool.ERASER -> {
                    // Wide matte charcoal rubber eraser block with embossed wave squiggles (Image 1 tool 8!)
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color(0xFF202024), Color(0xFF393940), Color(0xFF44444D), Color(0xFF242428)),
                            cx - 9.2f, cx + 9.2f,
                        ),
                        topLeft = Offset(cx - 8.8f, 15f),
                        size = Size(17.6f, h - 11f),
                        cornerRadius = CornerRadius(7f, 7f),
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.08f),
                        topLeft = Offset(cx - 8.8f, 15f),
                        size = Size(17.6f, h - 11f),
                        cornerRadius = CornerRadius(7f, 7f),
                        style = Stroke(1f),
                    )
                    // Subtle pixel grid + divider + wave matching Mi Canvas Pixel/Stroke Eraser!
                    val wColor = if (selected) Color(0xFFCBD5E1) else Color(0xFF6B6B76)
                    val pxSize = 2.1f
                    drawRect(wColor, Offset(cx - 4.2f, 26f), Size(pxSize, pxSize))
                    drawRect(wColor, Offset(cx - 2.1f, 24f), Size(pxSize, pxSize))
                    drawRect(wColor, Offset(cx, 26f), Size(pxSize, pxSize))
                    drawRect(wColor, Offset(cx + 2.1f, 24f), Size(pxSize, pxSize))
                    drawLine(wColor.copy(alpha = 0.65f), Offset(cx - 4.2f, 31.5f), Offset(cx + 4.2f, 31.5f), strokeWidth = 0.8f)
                    val wave2 = Path().apply {
                        moveTo(cx - 4.2f, 37.5f)
                        quadraticTo(cx - 1.4f, 33.5f, cx, 37.5f)
                        quadraticTo(cx + 1.4f, 41f, cx + 4.2f, 37f)
                    }
                    drawPath(wave2, color = wColor, style = Stroke(1.4f, cap = StrokeCap.Round))
                }

                EditorTool.RULER -> {
                    // Wide rectangular dark slate Ruler with edge tick marks (Mi Canvas tool 9!)
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color(0xFF232327), Color(0xFF3E3E45), Color(0xFF2C2C32), Color(0xFF3E3E45), Color(0xFF232327)),
                            cx - 9.5f, cx + 9.5f,
                        ),
                        topLeft = Offset(cx - 9.2f, 16f),
                        size = Size(18.4f, h - 12f),
                        cornerRadius = CornerRadius(3f, 3f),
                    )
                    val tickColor = if (selected) Color(0xFFD4D4D8) else Color(0xFF71717A)
                    var y = 21f
                    while (y < h - 1f) {
                        val len = if (((y - 21f).toInt() % 12) == 0) 3.8f else 2.2f
                        drawLine(tickColor, Offset(cx - 9.2f, y), Offset(cx - 9.2f + len, y), strokeWidth = 1f)
                        drawLine(tickColor, Offset(cx + 9.2f - len, y), Offset(cx + 9.2f, y), strokeWidth = 1f)
                        y += 6f
                    }
                }

                else -> Unit
            }

            // Very subtle indicator dot ONLY under active tool when lifted (clean & faithful to Image 1)
            if (selected && tool.isDrawingTool) {
                drawCircle(
                    color = if (tool == EditorTool.RAINBOW || tool == EditorTool.AI_PEN) Color(0xFFC084FC) else activeInkColor.copy(alpha = 0.65f),
                    radius = 1.6f,
                    center = Offset(cx, h - 1.5f),
                )
            }
            }
        }
    }
}
