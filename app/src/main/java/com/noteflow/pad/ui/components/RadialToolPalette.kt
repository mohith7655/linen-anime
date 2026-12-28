package com.noteflow.pad.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.ui.theme.SuminekoBrand
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** What is at a place of the ring that opens when the pen is held still. */
sealed class RadialHit {
    /** Nothing. Lifting the pen or tapping there closes the ring. */
    data object None : RadialHit()

    /** The hole that the pen starts in. Lifting it there leaves the ring open. */
    data object Center : RadialHit()
    data class ToolWedge(val tool: EditorTool) : RadialHit()
    data class CustomPreset(val index: Int) : RadialHit()
    data class ShapeChoice(val kind: ShapeKind) : RadialHit()
}

/**
 * Where things are on the ring: tools above, inks below, and a wedge on the left that fans out into shapes. The hand that
 * holds the pen covers the right. Distances are parts of the ring's radius. Angles are in degrees and go clockwise from the right.
 */
object RadialPaletteGeometry {
    val RADIUS = 112.dp
    const val HOLE = 0.415f
    const val TOOL_AT = 0.7075f
    const val INK_AT = 0.725f
    const val INK_SIZE = 0.119f
    const val SHAPE_AT = 1.205f
    const val FAN = 1.42f
    const val FAN_HALF_DEG = 45f

    /** Room around it for the outline and the shadow. */
    const val MARGIN = 0.06f

    /** A pen that is held always moves a little. Up to here it has not gone anywhere yet. */
    const val STILL = 0.11f

    /** A pen that slides further out than this wants none of it. */
    private const val REACH = 2.2f
    private const val TOOL_HALF_DEG = 19f
    private const val INK_HALF_DEG = 13.5f
    private const val SHAPE_FIRST_DEG = 213f
    private const val SHAPE_STEP_DEG = 16.5f

    /** The middle of the fan. */
    const val FAN_DEG = 180f

    /** The tools and their angles. */
    val TOOLS = listOf(EditorTool.BALLPOINT to -110f, EditorTool.HIGHLIGHTER to -72f, EditorTool.ERASER to -34f)
    private val INKS = listOf(117f, 90f, 63f)

    /** From top to bottom. */
    val SHAPES = listOf(ShapeKind.CIRCLE, ShapeKind.RECTANGLE, ShapeKind.TRIANGLE, ShapeKind.ARROW, ShapeKind.ROUNDED_RECT)

    fun inkAngle(index: Int): Float = INKS[index]

    fun shapeAngle(index: Int): Float = SHAPE_FIRST_DEG - SHAPE_STEP_DEG * index

    /** The part of the ring or of the fan that belongs to [hit], as its first angle and its sweep. */
    fun sectorOf(hit: RadialHit): Pair<Float, Float>? = when (hit) {
        is RadialHit.ToolWedge -> TOOLS.firstOrNull { it.first == hit.tool }?.let { it.second - TOOL_HALF_DEG to 2 * TOOL_HALF_DEG }
        is RadialHit.CustomPreset -> INKS.getOrNull(hit.index)?.let { it - INK_HALF_DEG to 2 * INK_HALF_DEG }
        is RadialHit.ShapeChoice -> SHAPES.indexOf(hit.kind).takeIf { it >= 0 }?.let { i ->
            val from = if (i == SHAPES.lastIndex) FAN_DEG - FAN_HALF_DEG else shapeAngle(i) - SHAPE_STEP_DEG / 2
            val to = if (i == 0) FAN_DEG + FAN_HALF_DEG else shapeAngle(i) + SHAPE_STEP_DEG / 2
            from to to - from
        }
        else -> null
    }

    /** The ring opens around the pen, but always inside [width] by [height]. Tells where its center is. */
    fun place(penX: Float, penY: Float, width: Float, height: Float, radius: Float): Offset {
        val plain = radius * (1f + MARGIN)
        val fan = radius * (FAN + MARGIN)
        return Offset(penX.coerceIn(fan, maxOf(fan, width - plain)), penY.coerceIn(plain, maxOf(plain, height - plain)))
    }

    /** The upper left corner of the ring, with its fan and its shadow. */
    fun corner(center: Offset, radius: Float): Offset = center - Offset(radius * (FAN + MARGIN), radius * (1f + MARGIN))

    /**
     * What is [dx], [dy] away from the center. Both are in the unit of [radius]. For a pen that is [sliding] only the
     * direction counts once it has left the hole, so that a quick flick is enough.
     */
    fun hitTest(dx: Float, dy: Float, radius: Float, presetCount: Int, sliding: Boolean): RadialHit {
        if (radius <= 0f) return RadialHit.None
        val far = hypot(dx, dy) / radius
        if (far < HOLE) return RadialHit.Center
        if (sliding && far > REACH) return RadialHit.None

        val deg = degrees(dx, dy)
        // Left of the pen, where the angles go from 180 to -180
        val fanDeg = if (deg < 0f) deg + 360f else deg
        if (abs(fanDeg - FAN_DEG) <= FAN_HALF_DEG) {
            if (!sliding && far > FAN + MARGIN) return RadialHit.None
            val i = ((SHAPE_FIRST_DEG - fanDeg) / SHAPE_STEP_DEG).roundToInt().coerceIn(0, SHAPES.lastIndex)
            return RadialHit.ShapeChoice(SHAPES[i])
        }
        if (!sliding && far > 1f + MARGIN) return RadialHit.None

        TOOLS.firstOrNull { abs(it.second - deg) <= TOOL_HALF_DEG }?.let { return RadialHit.ToolWedge(it.first) }
        val ink = INKS.indexOfFirst { abs(it - deg) <= INK_HALF_DEG }
        return if (ink in 0 until presetCount) RadialHit.CustomPreset(ink) else RadialHit.None
    }

    private fun degrees(x: Float, y: Float): Float = (atan2(y, x) * (180.0 / PI)).toFloat()
}

/**
 * The ring of quick tools around a pen that is held still: pen, marker and eraser, the three inks of the bar, and shapes in a
 * fan on the left, where no hand covers them. Slide to something and lift the pen, or lift it first and then tap.
 */
@Composable
fun RadialToolPalette(
    activeTool: EditorTool,
    presetColors: List<Long>,
    selectedPresetIdx: Int?,
    strokeColor: Color,
    strokeWidth: Dp,
    hoveredHit: RadialHit,
    onPick: (RadialHit) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { opened = true }
    val grown by animateFloatAsState(if (opened) 1f else 0.78f, spring(dampingRatio = 0.74f, stiffness = 520f), label = "ring_size")
    val shown by animateFloatAsState(if (opened) 1f else 0f, spring(stiffness = 700f), label = "ring_alpha")

    val geometry = RadialPaletteGeometry
    val fanSide = geometry.FAN + geometry.MARGIN
    val plainSide = 1f + geometry.MARGIN
    val box = DpSize(geometry.RADIUS * (fanSide + plainSide), geometry.RADIUS * (2 * plainSide))
    val pick by rememberUpdatedState(onPick)
    val dismiss by rememberUpdatedState(onDismiss)

    Canvas(
        modifier = modifier
            .size(box)
            .graphicsLayer {
                scaleX = grown
                scaleY = grown
                alpha = shown
                transformOrigin = TransformOrigin(fanSide / (fanSide + plainSide), 0.5f)
            }
            .semantics { contentDescription = "Tool ring" }
            .pointerInput(presetColors.size) {
                val r = geometry.RADIUS.toPx()
                detectTapGestures { tap ->
                    val hit = geometry.hitTest(tap.x - r * fanSide, tap.y - r * plainSide, r, presetColors.size, sliding = false)
                    if (hit == RadialHit.Center || hit == RadialHit.None) dismiss() else pick(hit)
                }
            },
    ) {
        val r = geometry.RADIUS.toPx()
        val c = Offset(r * fanSide, r * plainSide)
        val line = 2.dp.toPx()
        val edge = Stroke(width = line, join = StrokeJoin.Round, cap = StrokeCap.Round)
        fun at(deg: Float, far: Float): Offset {
            val a = deg * (PI / 180.0)
            return Offset(c.x + (cos(a) * r * far).toFloat(), c.y + (sin(a) * r * far).toFloat())
        }
        val rim = Rect(c, r)
        val hole = Rect(c, r * geometry.HOLE)
        val fanRim = Rect(c, r * geometry.FAN)

        /** A piece between two circles. */
        fun sector(from: Float, sweep: Float, inner: Rect, outer: Rect) = Path().apply {
            arcTo(outer, from, sweep, forceMoveTo = true)
            arcTo(inner, from + sweep, -sweep, forceMoveTo = false)
            close()
        }

        val fanWide = 2 * geometry.FAN_HALF_DEG
        val fanFrom = geometry.FAN_DEG - geometry.FAN_HALF_DEG
        val sheet = Path().apply {
            fillType = PathFillType.EvenOdd
            arcTo(rim, fanFrom + fanWide, 360f - fanWide, forceMoveTo = true)
            arcTo(fanRim, fanFrom, fanWide, forceMoveTo = false)
            close()
            addOval(hole)
        }

        // The paper
        translate(left = line, top = 3.dp.toPx()) { drawPath(sheet, SuminekoBrand.Ink.copy(alpha = 0.14f)) }
        drawPath(sheet, SuminekoBrand.Milk)
        drawPath(sector(fanFrom, fanWide, hole, rim), SuminekoBrand.Latte)
        geometry.sectorOf(hoveredHit)?.let { (from, sweep) ->
            val isShape = hoveredHit is RadialHit.ShapeChoice
            drawPath(sector(from, sweep, if (isShape) rim else hole, if (isShape) fanRim else rim), SuminekoBrand.Latte)
        }

        // The ink lines
        drawCircle(SuminekoBrand.Ink, radius = rim.width / 2, center = c, style = edge)
        drawCircle(SuminekoBrand.Ink, radius = hole.width / 2, center = c, style = edge)
        val fan = Path().apply {
            val from = at(fanFrom, geometry.HOLE)
            val corner = at(fanFrom, geometry.FAN)
            val to = at(fanFrom + fanWide, geometry.HOLE)
            moveTo(from.x, from.y)
            lineTo(corner.x, corner.y)
            arcTo(fanRim, fanFrom, fanWide, forceMoveTo = false)
            lineTo(to.x, to.y)
        }
        drawPath(fan, SuminekoBrand.Ink, style = edge)

        // A stroke of the pen as it is set now
        val sample = Path().apply {
            val from = at(189f, 0.28f)
            val bend = at(187.5f, 0.47f)
            val to = at(195.5f, 0.645f)
            moveTo(from.x, from.y)
            quadraticTo(bend.x, bend.y, to.x, to.y)
        }
        val wide = strokeWidth.coerceIn(1.6.dp, 9.dp).toPx()
        if (strokeColor.luminance() > 0.62f) drawPath(sample, SuminekoBrand.Ink, style = Stroke(wide + line * 1.2f, cap = StrokeCap.Round))
        drawPath(sample, strokeColor, style = Stroke(wide, cap = StrokeCap.Round))

        // Tools, turned towards the middle or away from it
        val unit = r * 0.47f / FIGURE_HEIGHT
        for ((tool, deg) in geometry.TOOLS) {
            val spot = at(deg, geometry.TOOL_AT)
            val turn = if (tool == EditorTool.BALLPOINT) deg - 90f else deg + 90f
            if (tool == activeTool) {
                rotate(degrees = deg + 90f, pivot = spot) {
                    val frame = Size(r * 0.27f, r * 0.49f)
                    val corner = CornerRadius(r * 0.1f, r * 0.1f)
                    val from = Offset(spot.x - frame.width / 2, spot.y - frame.height / 2)
                    drawRoundRect(SuminekoBrand.Latte, from, frame, corner)
                    drawRoundRect(SuminekoBrand.Cocoa, from, frame, corner, style = Stroke(line))
                }
            }
            val size = if ((hoveredHit as? RadialHit.ToolWedge)?.tool == tool) unit * 1.1f else unit
            withTransform({
                translate(left = spot.x - FIGURE_WIDTH / 2 * size, top = spot.y - FIGURE_HEIGHT / 2 * size)
                rotate(degrees = turn, pivot = Offset(FIGURE_WIDTH / 2 * size, FIGURE_HEIGHT / 2 * size))
                // The clip of the pen is on its upper side.
                if (tool == EditorTool.BALLPOINT) scale(scaleX = -1f, scaleY = 1f, pivot = Offset(FIGURE_WIDTH / 2 * size, 0f))
                scale(scaleX = size, scaleY = size, pivot = Offset.Zero)
            }) {
                // The pen points down, and a face that lies on its side looks wrong.
                val upright = tool != EditorTool.BALLPOINT && abs(deg + 90f) <= 45f
                drawToolFigure(tool, ink = strokeColor.copy(alpha = 1f), showFace = upright)
            }
        }

        // Inks
        for (i in 0 until minOf(3, presetColors.size)) {
            val dot = r * geometry.INK_SIZE * if ((hoveredHit as? RadialHit.CustomPreset)?.index == i) 1.12f else 1f
            drawInkOrb(at(geometry.inkAngle(i), geometry.INK_AT), dot, Color(presetColors[i].toInt()), selected = i == selectedPresetIdx, line = line * 0.9f)
        }

        // Shapes
        geometry.SHAPES.forEachIndexed { i, kind ->
            val spot = at(geometry.shapeAngle(i), geometry.SHAPE_AT)
            val isHovered = (hoveredHit as? RadialHit.ShapeChoice)?.kind == kind
            drawShapeIcon(kind, spot, r * if (isHovered) 0.108f else 0.096f, SuminekoBrand.Ink, line)
        }
    }
}

/** The outline of a shape. [half] is half of its size, in pixels. */
private fun DrawScope.drawShapeIcon(kind: ShapeKind, c: Offset, half: Float, color: Color, line: Float) {
    val style = Stroke(width = line, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (kind) {
        ShapeKind.CIRCLE -> drawCircle(color, radius = half, center = c, style = style)
        ShapeKind.RECTANGLE -> drawRoundRect(color, Offset(c.x - half * 0.94f, c.y - half * 0.94f), Size(half * 1.88f, half * 1.88f), CornerRadius(line, line), style = style)
        ShapeKind.ROUNDED_RECT -> drawRoundRect(color, Offset(c.x - half * 1.05f, c.y - half * 0.76f), Size(half * 2.1f, half * 1.52f), CornerRadius(half * 0.5f, half * 0.5f), style = style)
        ShapeKind.TRIANGLE -> {
            val triangle = Path().apply {
                moveTo(c.x, c.y - half * 0.92f)
                lineTo(c.x + half, c.y + half * 0.84f)
                lineTo(c.x - half, c.y + half * 0.84f)
                close()
            }
            drawPath(triangle, color, style = style)
        }
        ShapeKind.ARROW -> {
            val arrow = Path().apply {
                moveTo(c.x - half, c.y)
                lineTo(c.x + half, c.y)
                moveTo(c.x + half * 0.32f, c.y - half * 0.66f)
                lineTo(c.x + half, c.y)
                lineTo(c.x + half * 0.32f, c.y + half * 0.66f)
            }
            drawPath(arrow, color, style = style)
        }
        ShapeKind.LINE -> drawLine(color, Offset(c.x - half, c.y), Offset(c.x + half, c.y), strokeWidth = line, cap = StrokeCap.Round)
    }
}
