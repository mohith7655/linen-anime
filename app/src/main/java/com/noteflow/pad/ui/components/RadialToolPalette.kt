package com.noteflow.pad.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.ShapeKind
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

sealed class RadialHit {
    data object None : RadialHit()
    data object Center : RadialHit()
    data class ToolWedge(val tool: EditorTool) : RadialHit()
    data object UndoWedge : RadialHit()
    data class FixedColor(val argb: Long) : RadialHit()
    data class CustomPreset(val index: Int) : RadialHit()
    data class ShapeChoice(val kind: ShapeKind) : RadialHit()
}

object RadialPaletteGeometry {
    val BOX_SIZE_DP = 372.dp
    const val CENTER_OFFSET_X = 0.50f
    const val CENTER_OFFSET_Y = 0.52f
    const val INNER_R = 0.136f
    const val OUTER_R = 0.286f
    const val ARC_MID_R = 0.390f
    const val ARC_HIT_R = 0.068f

    // Right/Top-Right Color Arc: White, Blue, Black + 3 top-bar custom circles
    const val COLOR_ARC_START_DEG = -78f
    const val COLOR_ARC_STEP_DEG = 25f

    // Symmetrical Left Shapes Arc: Rectangle, Rounded Box, Circle, Triangle, Arrow
    const val SHAPE_ARC_START_DEG = 122f
    const val SHAPE_ARC_STEP_DEG = 29f

    val FIXED_COLORS = listOf(
        0xFFF5F5F7L, // White
        0xFF3B82F6L, // Blue
        0xFF141418L, // Black
    )

    val SHAPES = listOf(
        ShapeKind.RECTANGLE,
        ShapeKind.ROUNDED_RECT,
        ShapeKind.CIRCLE,
        ShapeKind.TRIANGLE,
        ShapeKind.ARROW,
    )

    val WEDGES = listOf(
        RadialWedge(EditorTool.BALLPOINT, -90f, isUndo = false),   // Top: Pen
        RadialWedge(EditorTool.BRUSH, -30f, isUndo = false),       // Top-Right: Brush
        RadialWedge(EditorTool.HIGHLIGHTER, 30f, isUndo = false),  // Bottom-Right: Highlighter
        RadialWedge(EditorTool.ERASER, 90f, isUndo = false),       // Bottom: Eraser
        RadialWedge(null, 150f, isUndo = true),                    // Bottom-Left: Undo
        RadialWedge(EditorTool.LASSO, -150f, isUndo = false),      // Top-Left: Lasso
    )

    /** Shared pixel-exact hit test used by BOTH tap selection and hold-and-slide selection! */
    fun hitTest(
        localX: Float,
        localY: Float,
        boxSizePx: Float,
        presetCount: Int,
        allowOuterCapture: Boolean = true,
    ): RadialHit {
        if (boxSizePx <= 0f) return RadialHit.None
        val cx = boxSizePx * CENTER_OFFSET_X
        val cy = boxSizePx * CENTER_OFFSET_Y
        val innerR = boxSizePx * INNER_R
        val outerR = boxSizePx * OUTER_R
        val arcMidR = boxSizePx * ARC_MID_R
        val arcHitR = boxSizePx * ARC_HIT_R

        val customCount = presetCount.coerceIn(0, 3)
        val totalDots = FIXED_COLORS.size + customCount

        // 1. Check Right Color Arc dots first
        for (i in 0 until totalDots) {
            val deg = COLOR_ARC_START_DEG + COLOR_ARC_STEP_DEG * i
            val rad = deg * (PI / 180.0)
            val dx = cx + (cos(rad) * arcMidR).toFloat()
            val dy = cy + (sin(rad) * arcMidR).toFloat()
            if (hypot(localX - dx, localY - dy) <= arcHitR) {
                return if (i < FIXED_COLORS.size) {
                    RadialHit.FixedColor(FIXED_COLORS[i])
                } else {
                    RadialHit.CustomPreset(i - FIXED_COLORS.size)
                }
            }
        }

        // 2. Check Left Shapes Arc icons
        for (i in SHAPES.indices) {
            val deg = SHAPE_ARC_START_DEG + SHAPE_ARC_STEP_DEG * i
            val rad = deg * (PI / 180.0)
            val dx = cx + (cos(rad) * arcMidR).toFloat()
            val dy = cy + (sin(rad) * arcMidR).toFloat()
            if (hypot(localX - dx, localY - dy) <= arcHitR) {
                return RadialHit.ShapeChoice(SHAPES[i])
            }
        }

        val dist = hypot(localX - cx, localY - cy)
        if (dist < innerR) return RadialHit.Center

        // 3. If dragging beyond outerR into either side arc span, snap smoothly to nearest dot/shape!
        if (dist > outerR + boxSizePx * 0.03f && allowOuterCapture && dist <= boxSizePx * 0.68f) {
            val rawDeg = (atan2(localY - cy, localX - cx) * (180.0 / PI)).toFloat()
            val colorEndDeg = COLOR_ARC_START_DEG + COLOR_ARC_STEP_DEG * (totalDots - 1)
            if (rawDeg in (COLOR_ARC_START_DEG - 12f)..(colorEndDeg + 12f)) {
                val nearest = ((rawDeg - COLOR_ARC_START_DEG) / COLOR_ARC_STEP_DEG).roundToInt().coerceIn(0, totalDots - 1)
                return if (nearest < FIXED_COLORS.size) {
                    RadialHit.FixedColor(FIXED_COLORS[nearest])
                } else {
                    RadialHit.CustomPreset(nearest - FIXED_COLORS.size)
                }
            }
            val posDeg = if (rawDeg < 0f) rawDeg + 360f else rawDeg
            val shapeEndDeg = SHAPE_ARC_START_DEG + SHAPE_ARC_STEP_DEG * SHAPES.lastIndex
            if (posDeg in (SHAPE_ARC_START_DEG - 12f)..(shapeEndDeg + 12f)) {
                val nearest = ((posDeg - SHAPE_ARC_START_DEG) / SHAPE_ARC_STEP_DEG).roundToInt().coerceIn(0, SHAPES.lastIndex)
                return RadialHit.ShapeChoice(SHAPES[nearest])
            }
        }

        // 4. Inner 6-wedge ring
        val maxRing = if (allowOuterCapture) boxSizePx * 0.68f else outerR + 6f
        if (dist in innerR..maxRing) {
            var angleDeg = (atan2(localY - cy, localX - cx) * (180.0 / PI)).toFloat()
            if (angleDeg < -120f) angleDeg += 360f
            val idx = ((angleDeg + 120f) / 60f).toInt().coerceIn(0, 5)
            val chosen = WEDGES[idx]
            return if (chosen.isUndo) RadialHit.UndoWedge else RadialHit.ToolWedge(chosen.tool!!)
        }

        return RadialHit.None
    }
}

data class RadialWedge(
    val tool: EditorTool?,
    val centerDeg: Float,
    val isUndo: Boolean,
)

/**
 * Symmetrical Concept 2 floating radial palette:
 *  - Center 6-wedge ring: Pen · Brush · Highlighter · Eraser · Undo · Lasso
 *  - Right curved arc: White · Blue · Black | 3 live top-bar custom color circles
 *  - Left curved arc: Rectangle · Rounded Box · Circle · Triangle · Arrow
 *  - Supports BOTH hold-and-slide flick selection AND lift-then-tap!
 *  - Intentionally NO Beautify pill on this ring.
 */
@Composable
fun RadialToolPalette(
    activeTool: EditorTool,
    presetColors: List<Long>,
    selectedPresetIdx: Int,
    hoveredHit: RadialHit,
    onSelectTool: (EditorTool) -> Unit,
    onUndo: () -> Unit,
    onSelectFixedColor: (Long) -> Unit,
    onSelectPresetIndex: (Int) -> Unit,
    onInsertShape: (ShapeKind) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.72f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 480f),
        label = "radial_scale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(stiffness = 520f),
        label = "radial_alpha",
    )

    val wedges = RadialPaletteGeometry.WEDGES
    val fixedColors = RadialPaletteGeometry.FIXED_COLORS
    val shapes = RadialPaletteGeometry.SHAPES
    val customSlots = listOf(0, 1, 2).filter { it < presetColors.size }
    val totalDots = fixedColors.size + customSlots.size

    val colorStartDeg = RadialPaletteGeometry.COLOR_ARC_START_DEG
    val colorStepDeg = RadialPaletteGeometry.COLOR_ARC_STEP_DEG
    val colorEndDeg = colorStartDeg + colorStepDeg * (totalDots - 1)

    val shapeStartDeg = RadialPaletteGeometry.SHAPE_ARC_START_DEG
    val shapeStepDeg = RadialPaletteGeometry.SHAPE_ARC_STEP_DEG
    val shapeEndDeg = shapeStartDeg + shapeStepDeg * shapes.lastIndex

    Box(
        modifier = modifier
            .size(RadialPaletteGeometry.BOX_SIZE_DP)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
            .pointerInput(activeTool, selectedPresetIdx, presetColors.toList()) {
                detectTapGestures { tap ->
                    when (val hit = RadialPaletteGeometry.hitTest(tap.x, tap.y, size.width.toFloat(), presetColors.size, allowOuterCapture = false)) {
                        is RadialHit.FixedColor -> onSelectFixedColor(hit.argb)
                        is RadialHit.CustomPreset -> onSelectPresetIndex(hit.index)
                        is RadialHit.ShapeChoice -> onInsertShape(hit.kind)
                        is RadialHit.ToolWedge -> onSelectTool(hit.tool)
                        is RadialHit.UndoWedge -> onUndo()
                        RadialHit.Center, RadialHit.None -> onDismiss()
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.size(RadialPaletteGeometry.BOX_SIZE_DP)) {
            val cx = size.width * RadialPaletteGeometry.CENTER_OFFSET_X
            val cy = size.height * RadialPaletteGeometry.CENTER_OFFSET_Y
            val center = Offset(cx, cy)
            val innerR = size.width * RadialPaletteGeometry.INNER_R
            val outerR = size.width * RadialPaletteGeometry.OUTER_R
            val midR = (innerR + outerR) * 0.5f

            val arcMidR = size.width * RadialPaletteGeometry.ARC_MID_R
            val arcTrackStroke = size.width * 0.112f
            val dotRadius = size.width * 0.036f
            val arcRect = Rect(cx - arcMidR, cy - arcMidR, cx + arcMidR, cy + arcMidR)

            // === LEFT CURVED SHAPES ARC CAPSULE ===
            drawCapsuleArc(arcRect, shapeStartDeg, shapeEndDeg - shapeStartDeg, arcTrackStroke)

            val shapeIconSize = size.width * 0.044f
            for (i in shapes.indices) {
                val kind = shapes[i]
                val deg = shapeStartDeg + shapeStepDeg * i
                val rad = deg * (PI / 180.0)
                val sc = Offset(
                    x = cx + (cos(rad) * arcMidR).toFloat(),
                    y = cy + (sin(rad) * arcMidR).toFloat(),
                )
                val isHoveredShape = hoveredHit is RadialHit.ShapeChoice && hoveredHit.kind == kind
                if (isHoveredShape) {
                    drawCircle(
                        color = Color(0xCC3B82F6),
                        radius = dotRadius * 1.48f,
                        center = sc,
                    )
                    drawCircle(
                        color = Color(0xFF93C5FD),
                        radius = dotRadius * 1.48f,
                        center = sc,
                        style = Stroke(width = 2.2f),
                    )
                }
                val sColor = if (isHoveredShape) Color.White else Color(0xFFE5E5E7)
                drawMiniShapeIcon(kind, sc, shapeIconSize, sColor)
            }

            // === RIGHT CURVED COLOR ARC CAPSULE ===
            drawCapsuleArc(arcRect, colorStartDeg, colorEndDeg - colorStartDeg, arcTrackStroke)

            if (customSlots.isNotEmpty()) {
                val sepDeg = colorStartDeg + colorStepDeg * (fixedColors.size - 0.5f)
                val sepRad = sepDeg * (PI / 180.0)
                val rIn = arcMidR - arcTrackStroke * 0.34f
                val rOut = arcMidR + arcTrackStroke * 0.34f
                drawLine(
                    color = Color(0xFF5A5A62),
                    start = Offset(cx + (cos(sepRad) * rIn).toFloat(), cy + (sin(sepRad) * rIn).toFloat()),
                    end = Offset(cx + (cos(sepRad) * rOut).toFloat(), cy + (sin(sepRad) * rOut).toFloat()),
                    strokeWidth = 2f,
                    cap = StrokeCap.Round,
                )
            }

            val activeColorArgb = presetColors.getOrNull(selectedPresetIdx) ?: 0xFFF5F5F7L
            for (i in 0 until totalDots) {
                val deg = colorStartDeg + colorStepDeg * i
                val rad = deg * (PI / 180.0)
                val dotCenter = Offset(
                    x = cx + (cos(rad) * arcMidR).toFloat(),
                    y = cy + (sin(rad) * arcMidR).toFloat(),
                )
                val isFixed = i < fixedColors.size
                val dotArgb = if (isFixed) fixedColors[i] else presetColors[customSlots[i - fixedColors.size]]
                val customSlotIdx = if (!isFixed) customSlots[i - fixedColors.size] else -1
                val isSelectedCustom = !isFixed && customSlotIdx == selectedPresetIdx
                val isActiveMatch = isFixed && (dotArgb and 0xFFFFFFL) == (activeColorArgb and 0xFFFFFFL)
                val isHoveredDot = (isFixed && hoveredHit is RadialHit.FixedColor && hoveredHit.argb == dotArgb) ||
                    (!isFixed && hoveredHit is RadialHit.CustomPreset && hoveredHit.index == customSlotIdx)

                val drawR = if (isHoveredDot) dotRadius * 1.25f else dotRadius
                if (isHoveredDot) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.88f),
                        radius = drawR + 4.2f,
                        center = dotCenter,
                        style = Stroke(width = 3.1f),
                    )
                } else if (isSelectedCustom) {
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color(0xFFFF5F6D),
                                Color(0xFFFFC371),
                                Color(0xFF4ADE80),
                                Color(0xFF38BDF8),
                                Color(0xFFA78BFA),
                                Color(0xFFFF5F6D),
                            ),
                            center = dotCenter,
                        ),
                        radius = drawR + 4.2f,
                        center = dotCenter,
                    )
                    drawCircle(color = Color(0xFF2B2B30), radius = drawR + 1.8f, center = dotCenter)
                } else if (isActiveMatch) {
                    drawCircle(
                        color = Color(0xFF60A5FA),
                        radius = drawR + 3.4f,
                        center = dotCenter,
                        style = Stroke(width = 2.4f),
                    )
                }

                drawCircle(color = Color(dotArgb.toInt()), radius = drawR, center = dotCenter)
                val c = Color(dotArgb.toInt())
                if ((c.red + c.green + c.blue) < 0.45f) {
                    drawCircle(color = Color(0xFF7B7B84), radius = drawR, center = dotCenter, style = Stroke(width = 1.6f))
                }
            }

            // === INNER 6-WEDGE RADIAL RING ===
            drawCircle(color = Color.Black.copy(alpha = 0.48f), radius = outerR + 3f, center = Offset(cx, cy + 6f))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF222226), Color(0xFF2F2F34), Color(0xFF28282C)),
                    center = center,
                    radius = outerR,
                ),
                radius = outerR,
                center = center,
            )

            wedges.forEach { w ->
                val isSelected = !w.isUndo && w.tool == activeTool
                val isHoveredWedge = (w.isUndo && hoveredHit is RadialHit.UndoWedge) ||
                    (!w.isUndo && hoveredHit is RadialHit.ToolWedge && hoveredHit.tool == w.tool)
                if (isSelected || isHoveredWedge) {
                    val startRad = (w.centerDeg - 30f) * (PI / 180.0)
                    val endRad = (w.centerDeg + 30f) * (PI / 180.0)
                    val iconCenter = Offset(
                        x = cx + (cos(w.centerDeg * (PI / 180.0)) * midR).toFloat(),
                        y = cy + (sin(w.centerDeg * (PI / 180.0)) * midR).toFloat(),
                    )
                    val wedgePath = Path().apply {
                        arcTo(Rect(cx - outerR, cy - outerR, cx + outerR, cy + outerR), w.centerDeg - 30f, 60f, true)
                        lineTo(cx + (cos(endRad) * innerR).toFloat(), cy + (sin(endRad) * innerR).toFloat())
                        arcTo(Rect(cx - innerR, cy - innerR, cx + innerR, cy + innerR), w.centerDeg + 30f, -60f, false)
                        lineTo(cx + (cos(startRad) * outerR).toFloat(), cy + (sin(startRad) * outerR).toFloat())
                        close()
                    }
                    val glowColors = if (isHoveredWedge) {
                        listOf(Color(0xEE60A5FA), Color(0x883B82F6), Color(0x442563EB))
                    } else {
                        listOf(Color(0xAA3B82F6), Color(0x442563EB), Color(0x181D4ED8))
                    }
                    drawPath(
                        path = wedgePath,
                        brush = Brush.radialGradient(colors = glowColors, center = iconCenter, radius = (outerR - innerR) * 0.96f),
                    )
                    drawPath(
                        path = wedgePath,
                        color = if (isHoveredWedge) Color(0xFF93C5FD) else Color(0x8860A5FA),
                        style = Stroke(width = if (isHoveredWedge) 2.4f else 1.6f),
                    )
                }
            }

            drawCircle(color = Color(0xEE18181B), radius = innerR, center = center)

            for (k in 0 until 6) {
                val sepRad = (-120f + k * 60f) * (PI / 180.0)
                drawLine(
                    color = Color(0xFF4B4B52),
                    start = Offset(cx + (cos(sepRad) * innerR).toFloat(), cy + (sin(sepRad) * innerR).toFloat()),
                    end = Offset(cx + (cos(sepRad) * outerR).toFloat(), cy + (sin(sepRad) * outerR).toFloat()),
                    strokeWidth = 1.4f,
                )
            }

            drawCircle(color = Color(0xFF56565E), radius = outerR, center = center, style = Stroke(width = 1.6f))
            drawCircle(color = Color(0xFF4C4C54), radius = innerR, center = center, style = Stroke(width = 1.4f))

            drawCircle(color = Color.White, radius = size.width * 0.023f, center = center)
            drawCircle(color = Color(0xFF5B5B63), radius = size.width * 0.015f, center = center)

            val iconScale = size.width * 0.052f
            wedges.forEach { w ->
                val rad = w.centerDeg * (PI / 180.0)
                val ic = Offset(
                    x = cx + (cos(rad) * midR).toFloat(),
                    y = cy + (sin(rad) * midR).toFloat(),
                )
                val isSelected = !w.isUndo && w.tool == activeTool
                val isHoveredWedge = (w.isUndo && hoveredHit is RadialHit.UndoWedge) ||
                    (!w.isUndo && hoveredHit is RadialHit.ToolWedge && hoveredHit.tool == w.tool)
                val tint = if (isHoveredWedge) Color.White else if (isSelected) Color(0xFFE0F2FE) else Color(0xFFE5E5E7)
                when {
                    w.isUndo -> drawUndoIcon(ic, iconScale, tint)
                    w.tool == EditorTool.BALLPOINT -> drawPenNibIcon(ic, iconScale, tint)
                    w.tool == EditorTool.BRUSH -> drawBrushIcon(ic, iconScale, tint)
                    w.tool == EditorTool.HIGHLIGHTER -> drawHighlighterIcon(ic, iconScale, tint)
                    w.tool == EditorTool.ERASER -> drawEraserIcon(ic, iconScale, tint)
                    w.tool == EditorTool.LASSO -> drawLassoIcon(ic, iconScale, tint)
                }
            }
        }
    }
}

private fun DrawScope.drawCapsuleArc(rect: Rect, startDeg: Float, sweepDeg: Float, trackStroke: Float) {
    drawArc(
        color = Color.Black.copy(alpha = 0.42f),
        startAngle = startDeg,
        sweepAngle = sweepDeg,
        useCenter = false,
        topLeft = Offset(rect.left, rect.top + 5f),
        size = Size(rect.width, rect.height),
        style = Stroke(width = trackStroke + 3f, cap = StrokeCap.Round),
    )
    drawArc(
        color = Color(0xFF4F4F56),
        startAngle = startDeg,
        sweepAngle = sweepDeg,
        useCenter = false,
        topLeft = rect.topLeft,
        size = Size(rect.width, rect.height),
        style = Stroke(width = trackStroke + 2.5f, cap = StrokeCap.Round),
    )
    drawArc(
        color = Color(0xFF2B2B30),
        startAngle = startDeg,
        sweepAngle = sweepDeg,
        useCenter = false,
        topLeft = rect.topLeft,
        size = Size(rect.width, rect.height),
        style = Stroke(width = trackStroke, cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawMiniShapeIcon(kind: ShapeKind, c: Offset, r: Float, color: Color) {
    val stroke = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (kind) {
        ShapeKind.RECTANGLE -> {
            drawRect(color = color, topLeft = Offset(c.x - r * 0.72f, c.y - r * 0.54f), size = Size(r * 1.44f, r * 1.08f), style = stroke)
        }
        ShapeKind.ROUNDED_RECT -> {
            drawRoundRect(
                color = color,
                topLeft = Offset(c.x - r * 0.72f, c.y - r * 0.54f),
                size = Size(r * 1.44f, r * 1.08f),
                cornerRadius = CornerRadius(r * 0.34f, r * 0.34f),
                style = stroke,
            )
        }
        ShapeKind.CIRCLE -> {
            drawCircle(color = color, radius = r * 0.66f, center = c, style = stroke)
        }
        ShapeKind.TRIANGLE -> {
            val tri = Path().apply {
                moveTo(c.x, c.y - r * 0.68f)
                lineTo(c.x + r * 0.74f, c.y + r * 0.56f)
                lineTo(c.x - r * 0.74f, c.y + r * 0.56f)
                close()
            }
            drawPath(tri, color = color, style = stroke)
        }
        ShapeKind.ARROW -> {
            val sx = c.x - r * 0.62f
            val sy = c.y + r * 0.58f
            val ex = c.x + r * 0.62f
            val ey = c.y - r * 0.58f
            drawLine(color, Offset(sx, sy), Offset(ex, ey), strokeWidth = 2.6f, cap = StrokeCap.Round)
            drawLine(color, Offset(ex, ey), Offset(ex - r * 0.56f, ey), strokeWidth = 2.6f, cap = StrokeCap.Round)
            drawLine(color, Offset(ex, ey), Offset(ex, ey + r * 0.56f), strokeWidth = 2.6f, cap = StrokeCap.Round)
        }
        ShapeKind.LINE -> {
            drawLine(color, Offset(c.x - r * 0.66f, c.y + r * 0.52f), Offset(c.x + r * 0.66f, c.y - r * 0.52f), strokeWidth = 2.6f, cap = StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawPenNibIcon(c: Offset, r: Float, color: Color) {
    rotate(degrees = 38f, pivot = c) {
        val nib = Path().apply {
            moveTo(c.x, c.y - r * 1.05f)
            lineTo(c.x + r * 0.62f, c.y - r * 0.05f)
            lineTo(c.x + r * 0.34f, c.y + r * 0.68f)
            lineTo(c.x - r * 0.34f, c.y + r * 0.68f)
            lineTo(c.x - r * 0.62f, c.y - r * 0.05f)
            close()
        }
        drawPath(nib, color = color, style = Stroke(2.6f, join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawLine(color, Offset(c.x, c.y - r * 0.96f), Offset(c.x, c.y - r * 0.02f), strokeWidth = 2.2f)
        drawCircle(color, radius = r * 0.14f, center = Offset(c.x, c.y + r * 0.06f))
        drawLine(color, Offset(c.x - r * 0.44f, c.y + r * 0.92f), Offset(c.x + r * 0.44f, c.y + r * 0.92f), strokeWidth = 2.8f, cap = StrokeCap.Round)
    }
}

private fun DrawScope.drawBrushIcon(c: Offset, r: Float, color: Color) {
    rotate(degrees = 42f, pivot = c) {
        drawRoundRect(
            color = color,
            topLeft = Offset(c.x - r * 0.16f, c.y - r * 1.05f),
            size = Size(r * 0.32f, r * 1.15f),
            cornerRadius = CornerRadius(r * 0.16f, r * 0.16f),
            style = Stroke(2.4f),
        )
        val bristles = Path().apply {
            moveTo(c.x - r * 0.30f, c.y + r * 0.15f)
            quadraticTo(c.x - r * 0.45f, c.y + r * 0.72f, c.x, c.y + r * 1.06f)
            quadraticTo(c.x + r * 0.45f, c.y + r * 0.72f, c.x + r * 0.30f, c.y + r * 0.15f)
            close()
        }
        drawPath(bristles, color = color, style = Stroke(2.4f, join = StrokeJoin.Round))
    }
}

private fun DrawScope.drawHighlighterIcon(c: Offset, r: Float, color: Color) {
    rotate(degrees = 38f, pivot = c) {
        drawRoundRect(
            color = color,
            topLeft = Offset(c.x - r * 0.44f, c.y - r * 0.75f),
            size = Size(r * 0.88f, r * 1.05f),
            cornerRadius = CornerRadius(r * 0.18f, r * 0.18f),
            style = Stroke(2.5f),
        )
        val tip = Path().apply {
            moveTo(c.x - r * 0.28f, c.y + r * 0.30f)
            lineTo(c.x + r * 0.28f, c.y + r * 0.30f)
            lineTo(c.x + r * 0.28f, c.y + r * 0.72f)
            lineTo(c.x - r * 0.28f, c.y + r * 0.96f)
            close()
        }
        drawPath(tip, color = color, style = Stroke(2.4f, join = StrokeJoin.Round))
    }
}

private fun DrawScope.drawEraserIcon(c: Offset, r: Float, color: Color) {
    rotate(degrees = -35f, pivot = c) {
        drawRoundRect(
            color = color,
            topLeft = Offset(c.x - r * 0.72f, c.y - r * 0.48f),
            size = Size(r * 1.44f, r * 0.96f),
            cornerRadius = CornerRadius(r * 0.22f, r * 0.22f),
            style = Stroke(2.5f),
        )
        drawLine(color, Offset(c.x - r * 0.08f, c.y - r * 0.46f), Offset(c.x - r * 0.08f, c.y + r * 0.46f), strokeWidth = 2.3f)
    }
    drawLine(color.copy(alpha = 0.8f), Offset(c.x - r * 0.22f, c.y + r * 0.82f), Offset(c.x + r * 0.76f, c.y + r * 0.82f), strokeWidth = 2.4f, cap = StrokeCap.Round)
}

private fun DrawScope.drawUndoIcon(c: Offset, r: Float, color: Color) {
    val arc = Path().apply {
        moveTo(c.x - r * 0.68f, c.y - r * 0.14f)
        lineTo(c.x + r * 0.16f, c.y - r * 0.14f)
        quadraticTo(c.x + r * 0.82f, c.y - r * 0.14f, c.x + r * 0.82f, c.y + r * 0.34f)
        quadraticTo(c.x + r * 0.82f, c.y + r * 0.82f, c.x + r * 0.12f, c.y + r * 0.82f)
        lineTo(c.x - r * 0.18f, c.y + r * 0.82f)
    }
    drawPath(arc, color = color, style = Stroke(2.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawLine(color, Offset(c.x - r * 0.68f, c.y - r * 0.14f), Offset(c.x - r * 0.28f, c.y - r * 0.56f), strokeWidth = 2.7f, cap = StrokeCap.Round)
    drawLine(color, Offset(c.x - r * 0.68f, c.y - r * 0.14f), Offset(c.x - r * 0.28f, c.y + r * 0.28f), strokeWidth = 2.7f, cap = StrokeCap.Round)
}

private fun DrawScope.drawLassoIcon(c: Offset, r: Float, color: Color) {
    drawOval(
        color = color,
        topLeft = Offset(c.x - r * 0.78f, c.y - r * 0.72f),
        size = Size(r * 1.56f, r * 1.15f),
        style = Stroke(width = 2.6f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f), 0f)),
    )
    drawCircle(color = color, radius = r * 0.18f, center = Offset(c.x - r * 0.22f, c.y + r * 0.44f), style = Stroke(2.3f))
    drawLine(color, Offset(c.x - r * 0.28f, c.y + r * 0.62f), Offset(c.x - r * 0.44f, c.y + r * 0.96f), strokeWidth = 2.5f, cap = StrokeCap.Round)
}
