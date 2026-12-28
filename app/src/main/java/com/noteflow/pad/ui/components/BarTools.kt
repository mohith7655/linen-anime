package com.noteflow.pad.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.EraserMode
import com.noteflow.pad.ui.theme.SuminekoBrand

/**
 * The tools of the bar across the top: dark and lifelike, unlike the figures on the tool ring. A tool stands on the lower edge
 * of the bar. All of it is measured in dp from its tip: x to both sides of its middle, y downwards.
 *
 * The bodies are written down in greys. A tone makes warm ink of them, one for the light bar and one for the dark bar.
 */
internal object BarTools {
    /** How much of a tool is in sight while it rests, and while it is in use. */
    const val REST = 35.5f
    const val RAISED = 55.5f

    fun widthOf(tool: EditorTool): Float = when (tool) {
        EditorTool.HIGHLIGHTER -> 22.5f
        EditorTool.ERASER, EditorTool.RULER -> 23f
        else -> 10f
    }
}

/** No tool ends within the bar, not even while it springs up. */
private const val END = 68f

/** Greys become warm ink. The [lift], out of 255, makes them lighter. */
private fun warm(red: Float, green: Float, blue: Float, lift: Float): ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            red, 0f, 0f, 0f, lift,
            0f, green, 0f, 0f, lift * 0.88f,
            0f, 0f, blue, 0f, lift * 0.76f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

private val OnLightBar = warm(1.08f, 0.95f, 0.86f, lift = 0f)

/** The bar is nearly as dark as the tools are, so they are lighter there. */
private val OnDarkBar = warm(1.04f, 0.94f, 0.84f, lift = 30f)

private fun shape(build: Path.() -> Unit) = Path().apply(build)

/** Shades from the left edge of a part to its right edge. */
private fun shades(half: Float, vararg stops: Pair<Float, Long>): Brush =
    Brush.horizontalGradient(*stops.map { (at, argb) -> at to Color(argb) }.toTypedArray(), startX = -half, endX = half)

/** A dark round barrel. The light comes from the left, and a little of it comes back on the right. */
private fun barrel(half: Float): Brush = shades(
    half,
    0f to 0xFF242424, 0.10f to 0xFF2D2D2D, 0.32f to 0xFF424242, 0.68f to 0xFF2A2A2A, 0.86f to 0xFF333333, 1f to 0xFF232323,
)

/** A part with round upper corners that goes on below the bar. */
private fun DrawScope.shaft(half: Float, top: Float, corner: Float, fill: Brush, tone: ColorFilter) =
    drawRoundRect(fill, Offset(-half, top), Size(half * 2f, END + 10f - top), CornerRadius(corner), colorFilter = tone)

private fun DrawScope.ring(half: Float, top: Float, height: Float, corner: Float, fill: Brush, tone: ColorFilter) =
    drawRoundRect(fill, Offset(-half, top), Size(half * 2f, height), CornerRadius(corner), colorFilter = tone)

private fun DrawScope.edgeOfLight(half: Float, y: Float, alpha: Float = 0.2f) =
    drawLine(Color.White.copy(alpha = alpha), Offset(-half, y), Offset(half, y), strokeWidth = 0.4f, cap = StrokeCap.Round)

/** A tip shows the ink as it is. On the light bar a light ink is only seen by its [edge]. */
private fun DrawScope.edgeOfTip(tip: Path, edge: Color) = drawPath(tip, edge, style = Stroke(0.55f, join = StrokeJoin.Round))

/** This ink as it can still be seen on the dark bar and on a dark barrel: black becomes a grey. */
private fun Color.seenOnBar(least: Float): Color {
    var seen = copy(alpha = 1f)
    repeat(16) { if (seen.luminance() < least) seen = lerp(seen, Color.White, 0.1f) }
    return seen
}

// Ballpoint
private val PenNib = shape {
    moveTo(-0.4f, 0.6f)
    quadraticTo(0f, -0.4f, 0.4f, 0.6f)
    lineTo(1.4f, 5f)
    lineTo(-1.4f, 5f)
    close()
}
private val PenNibFill = shades(1.4f, 0f to 0xFF4A4A4A, 0.3f to 0xFF929292, 0.55f to 0xFF5C5C5C, 0.8f to 0xFF2C2C2C, 1f to 0xFF3E3E3E)
private val PenFront = shape {
    moveTo(-1.35f, 4.8f)
    lineTo(1.35f, 4.8f)
    cubicTo(3.3f, 10.5f, 4.85f, 21f, 4.9f, 32f)
    quadraticTo(0f, 30.9f, -4.9f, 32f)
    cubicTo(-4.85f, 21f, -3.3f, 10.5f, -1.35f, 4.8f)
    close()
}
private val PenFrontFill = shades(
    4.9f,
    0f to 0xFF282828, 0.15f to 0xFF323232, 0.33f to 0xFF545454, 0.43f to 0xFF5B5B5B, 0.6f to 0xFF434343, 0.75f to 0xFF373737, 0.9f to 0xFF414141, 1f to 0xFF303030,
)
private val PenJoint = shape {
    moveTo(-4.85f, 32f)
    quadraticTo(0f, 30.9f, 4.85f, 32f)
}
private val PenBarrel = barrel(4.9f)

private fun DrawScope.ballpoint(tone: ColorFilter) {
    drawRect(PenBarrel, Offset(-4.9f, 31f), Size(9.8f, END - 31f), colorFilter = tone)
    drawPath(PenFront, PenFrontFill, colorFilter = tone)
    drawPath(PenJoint, Color(0xFF6A6A6A), style = Stroke(0.45f), colorFilter = tone)
    drawPath(PenNib, PenNibFill, colorFilter = tone)
}

// Pencil
private val PencilWood = shape {
    moveTo(-2.2f, 9.4f)
    lineTo(2.2f, 9.4f)
    lineTo(4.65f, 23f)
    lineTo(4.65f, 25.4f)
    lineTo(-4.65f, 25.4f)
    lineTo(-4.65f, 23f)
    close()
}
private val PencilWoodFill = shades(
    4.65f,
    0f to 0xFF585858, 0.2f to 0xFF686868, 0.32f to 0xFF777777, 0.68f to 0xFF747474, 0.84f to 0xFF616161, 1f to 0xFF545454,
)
private val PencilLead = shape {
    moveTo(-0.3f, 0.6f)
    quadraticTo(0f, -0.35f, 0.3f, 0.6f)
    lineTo(2.25f, 9.75f)
    quadraticTo(1.3f, 9.1f, 0.8f, 10.1f)
    quadraticTo(0f, 11.3f, -0.8f, 10.1f)
    quadraticTo(-1.3f, 9.1f, -2.25f, 9.75f)
    close()
}
private val PencilPaint = shape {
    moveTo(-4.75f, 23f)
    quadraticTo(-3.6f, 22.6f, -2.7f, 25.1f)
    quadraticTo(0f, 19.1f, 2.7f, 25.1f)
    quadraticTo(3.6f, 22.6f, 4.75f, 23f)
    lineTo(4.75f, END)
    lineTo(-4.75f, END)
    close()
}
private val PencilPaintFill = shades(
    4.75f,
    0f to 0xFF2F2F2F, 0.23f to 0xFF353535, 0.28f to 0xFF3E3E3E, 0.72f to 0xFF3A3A3A, 0.78f to 0xFF313131, 1f to 0xFF2B2B2B,
)

private fun DrawScope.pencil(lead: Color, edge: Color, tone: ColorFilter) {
    drawPath(PencilWood, PencilWoodFill, colorFilter = tone)
    val facet = Color(0x40303030)
    drawLine(facet, Offset(-0.85f, 9.6f), Offset(-2.7f, 25f), strokeWidth = 0.35f)
    drawLine(facet, Offset(0.85f, 9.6f), Offset(2.7f, 25f), strokeWidth = 0.35f)
    drawPath(
        PencilLead,
        Brush.horizontalGradient(0f to lerp(lead, Color.Black, 0.08f), 0.4f to lead, 1f to lerp(lead, Color.Black, 0.16f), startX = -2.2f, endX = 2.2f),
    )
    edgeOfTip(PencilLead, edge)
    drawPath(PencilPaint, PencilPaintFill, colorFilter = tone)
}

// Fountain pen
private val FountainNib = shape {
    moveTo(-0.32f, 0.4f)
    quadraticTo(0f, -0.35f, 0.32f, 0.4f)
    lineTo(0.5f, 4.7f)
    cubicTo(0.95f, 9.4f, 2f, 12.4f, 3.45f, 14.6f)
    quadraticTo(3.75f, 15.2f, 3.6f, 16.1f)
    lineTo(2.8f, 28.4f)
    lineTo(-2.8f, 28.4f)
    lineTo(-3.6f, 16.1f)
    quadraticTo(-3.75f, 15.2f, -3.45f, 14.6f)
    cubicTo(-2f, 12.4f, -0.95f, 9.4f, -0.5f, 4.7f)
    close()
}
private val FountainNibFill = shades(
    3.6f,
    0f to 0xFF8A8A8A, 0.18f to 0xFF9C9C9C, 0.38f to 0xFF7C7C7C, 0.495f to 0xFF6A6A6A, 0.505f to 0xFF808080, 0.75f to 0xFF7C7C7C, 1f to 0xFF5C5C5C,
)
private val FountainCollar = shades(3.2f, 0f to 0xFF606060, 0.12f to 0xFF727272, 0.45f to 0xFF6A6A6A, 0.7f to 0xFF4B4B4B, 1f to 0xFF3C3C3C)
private val FountainBarrel = barrel(5f)

private fun DrawScope.fountain(tone: ColorFilter) {
    drawPath(FountainNib, FountainNibFill, colorFilter = tone)
    drawLine(Color(0xFF454545), Offset(0f, 2.2f), Offset(0f, 14.4f), strokeWidth = 0.35f, colorFilter = tone)
    drawLine(Color(0xFF191919), Offset(0f, 14.7f), Offset(0f, 21.6f), strokeWidth = 1f, cap = StrokeCap.Round, colorFilter = tone)
    ring(3.2f, top = 27.7f, height = 4.6f, corner = 0.9f, FountainCollar, tone)
    edgeOfLight(2.6f, 28f)
    shaft(5f, top = 30.9f, corner = 1.8f, FountainBarrel, tone)
    edgeOfLight(3.7f, 31.2f, alpha = 0.16f)
}

// Highlighter
private val MarkerTip = shape {
    moveTo(-4.95f, 5f)
    quadraticTo(-4.95f, 4.2f, -4.2f, 3.85f)
    lineTo(4.2f, 0.15f)
    quadraticTo(5.35f, -0.25f, 5.35f, 1f)
    lineTo(5.35f, 10f)
    lineTo(-4.95f, 10f)
    close()
}
private val MarkerNeck = shape {
    moveTo(-6f, 9.4f)
    lineTo(6f, 9.4f)
    quadraticTo(6.65f, 9.4f, 6.7f, 10.1f)
    lineTo(6.95f, 15f)
    cubicTo(7.2f, 20f, 8.3f, 23.6f, 9.9f, 28.8f)
    lineTo(-9.9f, 28.8f)
    cubicTo(-8.3f, 23.6f, -7.2f, 20f, -6.95f, 15f)
    lineTo(-6.7f, 10.1f)
    quadraticTo(-6.65f, 9.4f, -6f, 9.4f)
    close()
}
private val MarkerNeckFill = shades(8.6f, 0f to 0xFF2B2B2B, 0.3f to 0xFF404040, 0.6f to 0xFF353535, 1f to 0xFF2D2D2D)
private val MarkerCollar = shades(10.85f, 0f to 0xFF5A5A5A, 0.08f to 0xFF747474, 0.36f to 0xFF757575, 0.55f to 0xFF5C5C5C, 0.75f to 0xFF464646, 1f to 0xFF404040)
private val MarkerBarrel = shades(
    11.25f,
    0f to 0xFF242424, 0.08f to 0xFF2F2F2F, 0.28f to 0xFF404040, 0.6f to 0xFF303030, 0.76f to 0xFF2B2B2B, 0.9f to 0xFF313131, 1f to 0xFF232323,
)

private fun DrawScope.highlighter(felt: Color, edge: Color, tone: ColorFilter) {
    drawPath(
        MarkerTip,
        Brush.horizontalGradient(0f to lerp(felt, Color.White, 0.08f), 1f to lerp(felt, Color.Black, 0.08f), startX = -4.95f, endX = 5.35f),
    )
    drawPath(MarkerTip, Color.White.copy(alpha = 0.16f), style = Stroke(0.55f, join = StrokeJoin.Round))
    edgeOfTip(MarkerTip, edge)
    drawPath(MarkerNeck, MarkerNeckFill, colorFilter = tone)
    ring(10.85f, top = 28.2f, height = 4.4f, corner = 1.2f, MarkerCollar, tone)
    edgeOfLight(9.7f, 28.5f, alpha = 0.14f)
    shaft(11.25f, top = 31f, corner = 1.6f, MarkerBarrel, tone)
}

// Brush
private val BrushHair = shape {
    moveTo(0f, -0.2f)
    cubicTo(0.9f, 3.2f, 3.35f, 12.5f, 3.4f, 23f)
    lineTo(3.35f, 29f)
    lineTo(-3.35f, 29f)
    lineTo(-3.4f, 23f)
    cubicTo(-3.35f, 12.5f, -0.9f, 3.2f, 0f, -0.2f)
    close()
}
private val HairRoots = Color(0xFF54463D)
private val HairSides = Brush.horizontalGradient(
    0f to Color(0x4D000000), 0.3f to Color(0x0D000000), 0.5f to Color.Transparent, 0.75f to Color(0x14000000), 1f to Color(0x57000000),
    startX = -3.4f, endX = 3.4f,
)
private val BrushCollar = shades(3.85f, 0f to 0xFF5A5A5A, 0.12f to 0xFF707070, 0.45f to 0xFF6C6C6C, 0.68f to 0xFF505050, 0.86f to 0xFF3F3F3F, 1f to 0xFF404040)
private val BrushHandle = barrel(5.05f)

private fun DrawScope.brush(hair: Color, edge: Color, tone: ColorFilter) {
    fun faded(by: Float) = lerp(hair, HairRoots, by)
    drawPath(
        BrushHair,
        Brush.verticalGradient(
            0f to hair, 0.11f to faded(0.1f), 0.28f to faded(0.33f), 0.455f to faded(0.55f), 0.63f to faded(0.75f), 0.8f to faded(0.88f), 1f to HairRoots,
            startY = 0f, endY = 29f,
        ),
    )
    clipPath(BrushHair) {
        for (x in floatArrayOf(-2.1f, -0.8f, 0.7f, 2f)) {
            drawLine(Color(0x1F000000), Offset(x * 0.2f, 5f), Offset(x, 29f), strokeWidth = 0.3f)
        }
    }
    drawPath(BrushHair, HairSides)
    edgeOfTip(BrushHair, edge)
    ring(3.85f, top = 28.4f, height = 5.4f, corner = 0.9f, BrushCollar, tone)
    edgeOfLight(3.2f, 28.7f)
    shaft(5.05f, top = 32.1f, corner = 2f, BrushHandle, tone)
    edgeOfLight(3.6f, 32.4f, alpha = 0.14f)
}

// Rainbow pen
private val RainbowBody = shape { addRoundRect(RoundRect(-5.1f, 1.9f, 5.1f, END + 10f, CornerRadius(5.1f))) }
private val RainbowColors = Brush.linearGradient(
    0f to Color(0xFFF8D6A2), 0.071f to Color(0xFFF3BE76), 0.125f to Color(0xFFEE8C57), 0.18f to Color(0xFFE5616B), 0.235f to Color(0xFFCD4FA4),
    0.311f to Color(0xFF9551E8), 0.389f to Color(0xFF5568EA), 0.471f to Color(0xFF4169D3), 0.544f to Color(0xFF3B57A0), 0.635f to Color(0xFF394975),
    0.8f to Color(0xFF2D3658), 1f to Color(0xFF242A42),
    start = Offset.Zero, end = Offset(20.6f, 45.8f),
)
private val RainbowGloss = Brush.horizontalGradient(
    0f to Color(0x33FFFFFF), 0.2f to Color(0x38FFFFFF), 0.35f to Color(0x5CFFFFFF), 0.6f to Color(0x12FFFFFF), 0.75f to Color.Transparent, 1f to Color(0x24FFFFFF),
    startX = -5.1f, endX = 5.1f,
)
private val RainbowGlow = Brush.radialGradient(0f to Color(0xF2FFFFFF), 0.35f to Color(0xBFFFFFFF), 1f to Color.Transparent, center = Offset.Zero, radius = 1f)

private fun DrawScope.rainbowPen() {
    drawPath(RainbowBody, RainbowColors)
    drawPath(RainbowBody, RainbowGloss)
    clipPath(RainbowBody) {
        withTransform({
            translate(-1.75f, 13.8f)
            scale(3f, 14.5f, pivot = Offset.Zero)
        }) { drawCircle(RainbowGlow, radius = 1f, center = Offset.Zero) }
    }
}

// Lasso
private val LassoNib = shape {
    moveTo(-0.45f, 0.6f)
    quadraticTo(0f, -0.4f, 0.45f, 0.6f)
    lineTo(1.4f, 5f)
    lineTo(-1.4f, 5f)
    close()
}
private val LassoNibFill = shades(1.4f, 0f to 0xFF3C3C3C, 0.35f to 0xFF5A5A5A, 0.6f to 0xFF434343, 1f to 0xFF303030)
private val LassoCone = shape {
    moveTo(-1.45f, 5.1f)
    lineTo(1.45f, 5.1f)
    lineTo(4.7f, 21f)
    lineTo(-4.7f, 21f)
    close()
}
private val LassoConeFill = shades(4.7f, 0f to 0xFF353535, 0.3f to 0xFF464646, 0.55f to 0xFF383838, 0.82f to 0xFF282828, 1f to 0xFF353535)
private val LassoBody = shape {
    moveTo(-4.85f, 21.2f)
    quadraticTo(0f, 20f, 4.85f, 21.2f)
    lineTo(4.85f, END)
    lineTo(-4.85f, END)
    close()
}
private val LassoBodyFill = shades(4.85f, 0f to 0xFF2D2D2D, 0.2f to 0xFF343434, 0.4f to 0xFF3A3A3A, 0.7f to 0xFF2A2A2A, 1f to 0xFF2E2E2E)
private val LassoRing = shape {
    moveTo(-4.8f, 21.2f)
    quadraticTo(0f, 20f, 4.8f, 21.2f)
}
private val LassoRingFill = shades(4.8f, 0f to 0xFF484848, 0.35f to 0xFF6A6A6A, 0.7f to 0xFF4C4C4C, 1f to 0xFF3C3C3C)
private val LassoFrame = shape { addRoundRect(RoundRect(-3.05f, 26.4f, 3.05f, 37.6f, CornerRadius(0.9f))) }
private val LassoDashes = Stroke(0.55f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.4f, 0.95f)))
private val LassoStripes = shape {
    for (y in 0..3) {
        val top = 25.6f + y * 4.2f
        moveTo(-3.05f, top + 3.6f)
        lineTo(3.05f, top)
        lineTo(3.05f, top + 2.1f)
        lineTo(-3.05f, top + 5.7f)
        close()
    }
}

private fun DrawScope.lasso(tone: ColorFilter) {
    drawPath(LassoBody, LassoBodyFill, colorFilter = tone)
    drawPath(LassoCone, LassoConeFill, colorFilter = tone)
    drawPath(LassoNib, LassoNibFill, colorFilter = tone)
    drawLine(Color(0xFF6C6C6C), Offset(-1.35f, 5f), Offset(1.35f, 5f), strokeWidth = 0.4f, colorFilter = tone)
    drawPath(LassoRing, LassoRingFill, style = Stroke(1f), colorFilter = tone)
    clipPath(LassoFrame) { drawPath(LassoStripes, Color(0xFF585858), colorFilter = tone) }
    drawPath(LassoFrame, Color(0xFF7F7F7F), style = LassoDashes, colorFilter = tone)
}

// Eraser
private val EraserBody = shape {
    addRoundRect(RoundRect(-11.45f, 0f, 11.45f, END, topLeftCornerRadius = CornerRadius(4.7f), topRightCornerRadius = CornerRadius(4.7f)))
}
private val EraserFill = Brush.verticalGradient(
    0f to Color(0xFF353535), 0.09f to Color(0xFF383838), 0.13f to Color(0xFF484848), 0.33f to Color(0xFF484848), 0.5f to Color(0xFF3F3F3F), 1f to Color(0xFF393939),
    startY = 0f, endY = END,
)
private val EraserSides = Brush.horizontalGradient(
    0f to Color(0x5E000000), 0.06f to Color(0x42000000), 0.17f to Color.Transparent, 0.83f to Color.Transparent, 0.95f to Color(0x4D000000), 1f to Color(0x6E000000),
    startX = -11.45f, endX = 11.45f,
)
private val EraserWave = shape {
    moveTo(-3.8f, 30.4f)
    cubicTo(-3.3f, 27.2f, -1.5f, 26.6f, 0f, 29f)
    cubicTo(1.5f, 31.4f, 3.3f, 30.8f, 3.8f, 27.6f)
}
private val MarkAtRest = Color(0xFF7C7C7C)

/** The two signs stand for its two ways: dots for single pixels, a line for whole strokes. In use, the chosen one is lit. */
private fun DrawScope.eraser(mode: EraserMode?, tone: ColorFilter) {
    drawPath(EraserBody, EraserFill, colorFilter = tone)
    drawPath(EraserBody, EraserSides)
    drawPath(EraserBody, Color(0x1FFFFFFF), style = Stroke(0.4f))
    val pixels = if (mode == EraserMode.PIXEL) Color.White else MarkAtRest
    for (i in 0..3) drawRect(pixels, Offset(-3.9f + i * 1.95f, if (i % 2 == 0) 18.25f else 16.3f), Size(1.95f, 1.95f))
    drawLine(Color(0xFF666666), Offset(-3.9f, 24f), Offset(3.9f, 24f), strokeWidth = 0.4f, colorFilter = tone)
    drawPath(EraserWave, if (mode == EraserMode.STROKE) Color.White else MarkAtRest, style = Stroke(0.85f, cap = StrokeCap.Round))
}

// Ruler
private val RulerPlate = shape {
    addRoundRect(RoundRect(-11.5f, 0f, 11.5f, END, topLeftCornerRadius = CornerRadius(0.9f), topRightCornerRadius = CornerRadius(0.9f)))
}

private fun DrawScope.ruler(tone: ColorFilter) {
    clipPath(RulerPlate) {
        fun band(from: Float, to: Float, argb: Long) = drawRect(Color(argb), Offset(from, 0f), Size(to - from, END), colorFilter = tone)
        band(-11.5f, -5.75f, 0xFF3B3B3B)
        band(-5.75f, 0.1f, 0xFF4B4B4B)
        band(0.1f, 5.8f, 0xFF464646)
        band(5.8f, 11.5f, 0xFF393939)
        drawLine(Color(0x33FFFFFF), Offset(-11.5f, 0.2f), Offset(11.5f, 0.2f), strokeWidth = 0.4f)
        for (i in 0..20) {
            val y = 11.6f + i * 2.35f
            val long = i % 5 == 0
            val color = if (long) Color(0xFF919191) else Color(0xFF6E6E6E)
            val reach = if (long) 3.4f else 1.6f
            drawLine(color, Offset(-11.5f, y), Offset(-11.5f + reach, y), strokeWidth = 0.45f, colorFilter = tone)
            drawLine(color, Offset(11.5f, y), Offset(11.5f - reach, y), strokeWidth = 0.45f, colorFilter = tone)
        }
    }
}

/** The felt of the highlighter at rest. In use it shows the ink instead, as the lead of the pencil and the hair of the brush do. */
private val RestingFelt = SuminekoBrand.Oat

/**
 * Draws [tool]. [inUse] goes from 0 at rest to 1 while it is in use: then its tip and a line on its barrel have the color of
 * the [ink], and the eraser shows its [eraserMode]. [onDark] tells the bar of the dark theme from the light one.
 */
internal fun DrawScope.drawBarTool(tool: EditorTool, ink: Color, inUse: Float, onDark: Boolean, eraserMode: EraserMode? = null) {
    val used = inUse.coerceIn(0f, 1f)
    val tone = if (onDark) OnDarkBar else OnLightBar
    val shown = if (onDark) ink.seenOnBar(0.12f) else ink.copy(alpha = 1f)
    val edge = if (onDark) Color.Transparent else SuminekoBrand.Ink.copy(alpha = 0.6f)
    val restingLead = if (onDark) SuminekoBrand.Foam else SuminekoBrand.Ink
    val restingHair = if (onDark) SuminekoBrand.Caramel else SuminekoBrand.Cocoa
    when (tool) {
        EditorTool.BALLPOINT, EditorTool.FINELINER -> ballpoint(tone)
        EditorTool.PENCIL -> pencil(lerp(restingLead, shown, used), edge, tone)
        EditorTool.FOUNTAIN -> fountain(tone)
        EditorTool.HIGHLIGHTER -> highlighter(lerp(RestingFelt, lerp(SuminekoBrand.Ink, shown, 0.85f), used), edge, tone)
        EditorTool.BRUSH -> brush(lerp(restingHair, shown, used), edge, tone)
        EditorTool.AI_PEN, EditorTool.RAINBOW -> rainbowPen()
        EditorTool.LASSO -> lasso(tone)
        EditorTool.ERASER -> eraser(eraserMode.takeIf { used > 0.5f }, tone)
        EditorTool.RULER -> ruler(tone)
        EditorTool.TEXT, EditorTool.EYEDROPPER -> Unit
    }
    if (used <= 0f) return
    val hasInk = tool.isDrawingTool && tool != EditorTool.AI_PEN && tool != EditorTool.RAINBOW
    val line = if (hasInk) ink.seenOnBar(0.2f) else Color.White
    drawLine(Color.Black.copy(alpha = 0.5f * used), Offset(0f, 40.4f), Offset(0f, 52.9f), strokeWidth = 2.3f, cap = StrokeCap.Round)
    drawLine(line.copy(alpha = used), Offset(0f, 40.4f), Offset(0f, 52.9f), strokeWidth = 1.3f, cap = StrokeCap.Round)
}

/** One of the three colors, [radius] wide. A [ring] goes around the one in use, with a little of the bar in between. */
internal fun DrawScope.drawBarColor(center: Offset, radius: Float, color: Color, inUse: Float, ring: Color, onDark: Boolean) {
    val dp = radius / 9.9f
    if (inUse > 0f) {
        val width = 2.2f * dp * inUse
        drawCircle(ring, radius = radius + 1.8f * dp + width / 2f, center = center, style = Stroke(width))
    }
    drawCircle(color, radius = radius, center = center)
    // An ink like the bar would be lost on it without an edge: a light one on the light bar, a dark one on the dark bar.
    val edge = when {
        !onDark -> SuminekoBrand.Ink
        color.luminance() < 0.08f -> SuminekoBrand.Foam.copy(alpha = 0.5f)
        else -> SuminekoBrand.Foam.copy(alpha = 0.16f)
    }
    drawCircle(edge, radius = radius - 0.5f * dp, center = center, style = Stroke(1f * dp))
}
