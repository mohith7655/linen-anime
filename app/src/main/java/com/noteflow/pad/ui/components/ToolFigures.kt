package com.noteflow.pad.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.ui.theme.LinenBrand

/**
 * The tools on the tool ring. The bar across the top has its own, see [BarTools]. A tool stands upright in a box of
 * [FIGURE_WIDTH] by [FIGURE_HEIGHT] units, with its tip at the top.
 */
internal const val FIGURE_WIDTH = 32f
internal const val FIGURE_HEIGHT = 64f

private const val CX = FIGURE_WIDTH / 2f
private val Ink = LinenBrand.Sumi
private val Outline = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val FineOutline = Stroke(width = 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)

private val DarkBody = Color(0xFF555559)
private val Wood = Color(0xFFE6DFD3)
private val Bristles = Color(0xFF2B2B2E)
private val Sleeve = Color(0xFF566270)
private val RulerBody = Color(0xFFE8E4DA)

/** A matte body: a little light on the left and shade on the right. */
private fun matte(base: Color, halfWidth: Float): Brush = Brush.horizontalGradient(
    0f to lerp(base, Color.White, 0.20f),
    0.36f to base,
    0.68f to base,
    1f to lerp(base, Color.Black, 0.17f),
    startX = CX - halfWidth,
    endX = CX + halfWidth,
)

private fun DrawScope.part(path: Path, fill: Brush, outline: Stroke = Outline) {
    drawPath(path, fill)
    drawPath(path, Ink, style = outline)
}

private fun DrawScope.part(path: Path, fill: Color, outline: Stroke = Outline) {
    drawPath(path, fill)
    drawPath(path, Ink, style = outline)
}

private fun DrawScope.block(left: Float, top: Float, width: Float, height: Float, radius: Float, fill: Brush, outline: Stroke = Outline) {
    drawRoundRect(fill, Offset(left, top), Size(width, height), CornerRadius(radius, radius))
    drawRoundRect(Ink, Offset(left, top), Size(width, height), CornerRadius(radius, radius), style = outline)
}

private fun DrawScope.gleam(x: Float, from: Float, to: Float, strength: Float = 0.34f) =
    drawLine(Color.White.copy(alpha = strength), Offset(x, from), Offset(x, to), strokeWidth = 1.3f, cap = StrokeCap.Round)

/** A barrel that starts [halfTop] wide at [top] and gets narrower towards its round end. */
private fun barrel(top: Float, halfTop: Float, bottom: Float, halfBottom: Float) = Path().apply {
    moveTo(CX - halfTop, top)
    lineTo(CX - halfBottom, bottom - halfBottom)
    quadraticTo(CX - halfBottom, bottom, CX, bottom)
    quadraticTo(CX + halfBottom, bottom, CX + halfBottom, bottom - halfBottom)
    lineTo(CX + halfTop, top)
    close()
}

/**
 * Draws [tool] in figure units. The collar of the highlighter has the color of the [ink]. [twinkle] goes from 0 to 1 for the
 * stars around the rainbow pen.
 */
internal fun DrawScope.drawToolFigure(
    tool: EditorTool,
    ink: Color = LinenBrand.Slate,
    blink: Boolean = false,
    showFace: Boolean = true,
    twinkle: Float = 0.5f,
) {
    fun face(x: Float, y: Float, spread: Float, radius: Float, light: Boolean, open: Boolean = false, wink: Boolean = false) {
        if (showFace) drawKawaiiFace(cx = x, cy = y, eyeSpread = spread, eyeRadius = radius, lightFace = light, smileOpen = open, winkRight = wink, blink = blink)
    }

    when (tool) {
        EditorTool.BALLPOINT -> {
            val body = Path().apply {
                moveTo(CX - 2.3f, 11f)
                quadraticTo(CX - 5.4f, 17f, CX - 5.6f, 25f)
                lineTo(CX - 5.6f, 56f)
                quadraticTo(CX - 5.6f, 62f, CX, 62f)
                quadraticTo(CX + 5.6f, 62f, CX + 5.6f, 56f)
                lineTo(CX + 5.6f, 25f)
                quadraticTo(CX + 5.4f, 17f, CX + 2.3f, 11f)
                close()
            }
            part(body, matte(DarkBody, 5.6f))
            val tip = Path().apply {
                moveTo(CX - 2.3f, 11f)
                lineTo(CX - 0.8f, 3.6f)
                quadraticTo(CX, 2.4f, CX + 0.8f, 3.6f)
                lineTo(CX + 2.3f, 11f)
                close()
            }
            part(tip, LinenBrand.Pebble)
            // The ring where it opens
            drawRect(LinenBrand.Pebble, Offset(CX - 5.6f, 25f), Size(11.2f, 3.2f))
            drawLine(Ink, Offset(CX - 5.6f, 25f), Offset(CX + 5.6f, 25f), strokeWidth = 1.4f)
            drawLine(Ink, Offset(CX - 5.6f, 28.2f), Offset(CX + 5.6f, 28.2f), strokeWidth = 1.4f)
            gleam(CX - 3.5f, 44f, 56f)
            face(CX - 0.9f, 35.5f, spread = 2.3f, radius = 1.3f, light = true)
            block(CX + 4.2f, 31f, 3.8f, 21f, 1.9f, matte(LinenBrand.Pebble, 8f), FineOutline)
        }

        EditorTool.PENCIL -> {
            val wood = Path().apply {
                moveTo(CX - 5.8f, 21f)
                lineTo(CX, 3.2f)
                lineTo(CX + 5.8f, 21f)
                close()
            }
            part(wood, matte(Wood, 5.8f))
            val lead = Path().apply {
                moveTo(CX - 2.1f, 9.7f)
                lineTo(CX, 3.2f)
                lineTo(CX + 2.1f, 9.7f)
                close()
            }
            part(lead, Bristles, FineOutline)
            val body = Path().apply {
                moveTo(CX - 5.8f, 21f)
                quadraticTo(CX - 3.9f, 17.4f, CX - 2f, 21f)
                quadraticTo(CX, 17.4f, CX + 2f, 21f)
                quadraticTo(CX + 3.9f, 17.4f, CX + 5.8f, 21f)
                lineTo(CX + 5.8f, 60f)
                quadraticTo(CX + 5.8f, 61.5f, CX + 4.3f, 61.5f)
                lineTo(CX - 4.3f, 61.5f)
                quadraticTo(CX - 5.8f, 61.5f, CX - 5.8f, 60f)
                close()
            }
            part(body, matte(LinenBrand.Graphite, 5.8f))
            // The edges of its six sides, apart from where the face is
            for (x in floatArrayOf(CX - 2f, CX + 2f)) {
                drawLine(Ink.copy(alpha = 0.45f), Offset(x, 21f), Offset(x, 29f), strokeWidth = 1f)
                drawLine(Ink.copy(alpha = 0.45f), Offset(x, 43f), Offset(x, 60f), strokeWidth = 1f)
            }
            face(CX, 34.5f, spread = 2.6f, radius = 1.3f, light = true)
        }

        EditorTool.FOUNTAIN -> {
            part(barrel(top = 32f, halfTop = 5f, bottom = 62f, halfBottom = 3.6f), matte(LinenBrand.Pebble, 5.4f))
            gleam(CX - 2.8f, 37f, 52f, strength = 0.8f)
            val nib = Path().apply {
                moveTo(CX, 2.6f)
                quadraticTo(CX - 2.4f, 10f, CX - 6.6f, 18.5f)
                quadraticTo(CX - 4.4f, 23f, CX - 4.4f, 28.5f)
                lineTo(CX + 4.4f, 28.5f)
                quadraticTo(CX + 4.4f, 23f, CX + 6.6f, 18.5f)
                quadraticTo(CX + 2.4f, 10f, CX, 2.6f)
                close()
            }
            part(nib, matte(LinenBrand.Paper, 6.6f))
            drawLine(Ink, Offset(CX, 4f), Offset(CX, 12.5f), strokeWidth = 1.3f, cap = StrokeCap.Round)
            drawCircle(Ink, radius = 1.5f, center = Offset(CX, 13.4f))
            block(CX - 5.6f, 28.2f, 11.2f, 4.2f, 1.6f, matte(LinenBrand.Slate, 5.6f))
            face(CX, 19.5f, spread = 2.3f, radius = 1.2f, light = false)
        }

        EditorTool.HIGHLIGHTER -> {
            block(CX - 7.4f, 54f, 14.8f, 7.5f, 1.8f, matte(DarkBody, 7.4f))
            val chisel = Path().apply {
                moveTo(CX - 3f, 14f)
                lineTo(CX - 3f, 7.6f)
                lineTo(CX + 3f, 3.8f)
                lineTo(CX + 3f, 14f)
                close()
            }
            part(chisel, LinenBrand.Pebble)
            val shoulder = Path().apply {
                moveTo(CX - 4f, 13f)
                lineTo(CX + 4f, 13f)
                quadraticTo(CX + 4.6f, 18.5f, CX + 8.4f, 22.5f)
                lineTo(CX - 8.4f, 22.5f)
                quadraticTo(CX - 4.6f, 18.5f, CX - 4f, 13f)
                close()
            }
            part(shoulder, matte(DarkBody, 8.4f))
            val body = Path().apply {
                moveTo(CX - 9.6f, 25.5f)
                lineTo(CX + 9.6f, 25.5f)
                lineTo(CX + 8.8f, 54.5f)
                quadraticTo(CX + 8.7f, 56f, CX + 7.2f, 56f)
                lineTo(CX - 7.2f, 56f)
                quadraticTo(CX - 8.7f, 56f, CX - 8.8f, 54.5f)
                close()
            }
            part(body, matte(LinenBrand.Paper, 9.6f))
            block(CX - 9.6f, 22f, 19.2f, 4.2f, 1.2f, matte(ink, 9.6f))
            face(CX, 36.5f, spread = 3.8f, radius = 1.5f, light = false)
        }

        EditorTool.BRUSH -> {
            part(barrel(top = 30f, halfTop = 5.2f, bottom = 62f, halfBottom = 3f), matte(LinenBrand.Slate, 5.4f))
            gleam(CX - 2.9f, 43f, 54f)
            val hair = Path().apply {
                moveTo(CX + 0.8f, 2f)
                cubicTo(CX - 0.8f, 8f, CX - 6.8f, 10.5f, CX - 3.8f, 19.5f)
                lineTo(CX + 3.8f, 19.5f)
                cubicTo(CX + 6.6f, 11f, CX + 2.4f, 8f, CX + 0.8f, 2f)
                close()
            }
            part(hair, Bristles)
            val shine = Path().apply {
                moveTo(CX - 0.4f, 8f)
                quadraticTo(CX - 3f, 11.5f, CX - 2f, 16f)
            }
            drawPath(shine, LinenBrand.Chalk.copy(alpha = 0.5f), style = FineOutline)
            val ferrule = Path().apply {
                moveTo(CX - 3.8f, 19f)
                lineTo(CX + 3.8f, 19f)
                lineTo(CX + 5.2f, 30.5f)
                lineTo(CX - 5.2f, 30.5f)
                close()
            }
            part(ferrule, matte(Wood, 5.2f))
            drawLine(Ink, Offset(CX - 4.7f, 27f), Offset(CX + 4.7f, 27f), strokeWidth = 1.2f)
            face(CX, 36f, spread = 2.4f, radius = 1.3f, light = true)
        }

        EditorTool.RAINBOW, EditorTool.AI_PEN, EditorTool.FINELINER -> {
            drawLine(Ink, Offset(CX, 3.4f), Offset(CX, 9f), strokeWidth = 2.6f, cap = StrokeCap.Round)
            val step = Path().apply {
                moveTo(CX - 1.9f, 8f)
                lineTo(CX + 1.9f, 8f)
                lineTo(CX + 3.8f, 15f)
                lineTo(CX - 3.8f, 15f)
                close()
            }
            part(step, LinenBrand.Pebble)
            block(CX - 5.8f, 14.5f, 11.6f, 47f, 3.2f, matte(LinenBrand.Paper, 5.8f))
            if (tool == EditorTool.FINELINER) {
                for (y in floatArrayOf(21f, 52f)) block(CX - 5.8f, y, 11.6f, 3f, 0.4f, matte(LinenBrand.Slate, 5.8f), FineOutline)
                face(CX, 34f, spread = 2.5f, radius = 1.3f, light = false, wink = true)
            } else {
                // Bands in the quiet inks stand for all colors at once
                val bands = listOf(LinenBrand.Clay, LinenBrand.Taupe, LinenBrand.Sage, LinenBrand.Slate)
                bands.forEachIndexed { i, band -> drawRect(matte(lerp(band, LinenBrand.Paper, 0.14f), 5.8f), Offset(CX - 5.8f, 18.4f + i * 3f), Size(11.6f, 3f)) }
                drawLine(Ink, Offset(CX - 5.8f, 18.4f), Offset(CX + 5.8f, 18.4f), strokeWidth = 1.2f)
                drawLine(Ink, Offset(CX - 5.8f, 30.4f), Offset(CX + 5.8f, 30.4f), strokeWidth = 1.2f)
                drawRoundRect(Ink, Offset(CX - 5.8f, 14.5f), Size(11.6f, 47f), CornerRadius(3.2f, 3.2f), style = Outline)
                face(CX, 36.5f, spread = 2.5f, radius = 1.3f, light = false)
                drawSparkle(Offset(CX + 9.6f, 8.5f), size = 2.6f + 1.8f * twinkle, color = LinenBrand.Slate)
                drawSparkle(Offset(CX - 9.4f, 15f), size = 3f - 1.4f * twinkle, color = LinenBrand.SlateNight)
            }
        }

        EditorTool.LASSO -> {
            // A rope with a loop, its end hanging down
            val end = Path().apply {
                moveTo(CX + 3.5f, 27.5f)
                cubicTo(CX + 9.5f, 32f, CX - 7f, 34.5f, CX - 0.5f, 40f)
                cubicTo(CX + 5f, 44.5f, CX - 3f, 50f, CX + 1f, 60f)
            }
            drawPath(end, Ink, style = Stroke(width = 6.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(end, LinenBrand.TaupeNight, style = Stroke(width = 2.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val at = Offset(CX - 11.2f, 7f)
            val loop = Size(22.4f, 20.5f)
            val middle = Offset(CX, 17.25f)
            drawOval(LinenBrand.Paper, at, loop)
            drawOval(Ink, at, loop, style = Stroke(width = 6.8f))
            drawOval(LinenBrand.TaupeNight, at, loop, style = Stroke(width = 3.3f))
            for (i in 0 until 16) {
                withTransform({
                    scale(scaleX = 1f, scaleY = loop.height / loop.width, pivot = middle)
                    rotate(degrees = i * 22.5f, pivot = middle)
                }) {
                    drawLine(LinenBrand.Charcoal, Offset(CX + 9.9f, middle.y - 1.1f), Offset(CX + 12.3f, middle.y + 1.1f), strokeWidth = 1f, cap = StrokeCap.Round)
                }
            }
            face(CX, 16f, spread = 3.1f, radius = 1.4f, light = false)
        }

        EditorTool.ERASER -> {
            val rubber = Path().apply {
                moveTo(CX - 9f, 56f)
                lineTo(CX - 9f, 15.5f)
                quadraticTo(CX - 9f, 10f, CX - 3.5f, 10f)
                lineTo(CX + 3.5f, 10f)
                quadraticTo(CX + 9f, 10f, CX + 9f, 15.5f)
                lineTo(CX + 9f, 56f)
                quadraticTo(CX + 9f, 61f, CX + 4f, 61f)
                lineTo(CX - 4f, 61f)
                quadraticTo(CX - 9f, 61f, CX - 9f, 56f)
                close()
            }
            part(rubber, matte(LinenBrand.Paper, 9f))
            block(CX - 9.8f, 22.5f, 19.6f, 29f, 1.8f, matte(Sleeve, 9.8f))
            gleam(CX - 7.2f, 42f, 48f)
            face(CX, 34.5f, spread = 3.7f, radius = 1.5f, light = true)
        }

        EditorTool.RULER -> {
            block(CX - 8.8f, 8f, 17.6f, 53.5f, 2.4f, matte(RulerBody, 8.8f))
            for (i in 0 until 12) {
                val y = 12.5f + i * 4f
                drawLine(Ink, Offset(CX - 8.8f, y), Offset(CX - if (i % 3 == 0) 3.6f else 5.8f, y), strokeWidth = 1.25f, cap = StrokeCap.Round)
            }
            face(CX + 2.6f, 33f, spread = 2.4f, radius = 1.3f, light = false)
        }

        else -> Unit
    }
}

/** Two dots for eyes, blushing cheeks and a small smile. */
internal fun DrawScope.drawKawaiiFace(
    cx: Float,
    cy: Float,
    eyeSpread: Float,
    eyeRadius: Float,
    lightFace: Boolean,
    smileOpen: Boolean = false,
    winkRight: Boolean = false,
    blink: Boolean = false,
) {
    val fg = if (lightFace) LinenBrand.Chalk else LinenBrand.Sumi
    val line = eyeRadius * 0.86f
    val cheek = LinenBrand.Sakura.copy(alpha = if (lightFace) 0.8f else 1f)
    for (side in floatArrayOf(-1f, 1f)) {
        drawOval(
            cheek,
            topLeft = Offset(cx + side * (eyeSpread + eyeRadius * 0.95f) - eyeRadius * 0.95f, cy + eyeRadius * 1.05f),
            size = Size(eyeRadius * 1.9f, eyeRadius * 1.3f),
        )
    }
    for (side in floatArrayOf(-1f, 1f)) {
        val x = cx + side * eyeSpread
        if (blink || (winkRight && side > 0f)) {
            val lid = Path().apply {
                moveTo(x - eyeRadius, cy + eyeRadius * 0.2f)
                quadraticTo(x, cy - eyeRadius * 0.8f, x + eyeRadius, cy + eyeRadius * 0.2f)
            }
            drawPath(lid, fg, style = Stroke(width = line, cap = StrokeCap.Round))
        } else {
            drawCircle(fg, radius = eyeRadius, center = Offset(x, cy))
            if (!lightFace) drawCircle(Color.White, radius = eyeRadius * 0.34f, center = Offset(x - eyeRadius * 0.3f, cy - eyeRadius * 0.32f))
        }
    }
    val half = eyeSpread * 0.55f
    val top = cy + eyeRadius * 1.35f
    val mouth = Path().apply {
        moveTo(cx - half, top)
        quadraticTo(cx, top + eyeRadius * if (smileOpen) 2.3f else 1.5f, cx + half, top)
        if (smileOpen) close()
    }
    if (smileOpen) drawPath(mouth, fg) else drawPath(mouth, fg, style = Stroke(width = line, cap = StrokeCap.Round))
}

/** A star with four points. */
internal fun DrawScope.drawSparkle(center: Offset, size: Float, color: Color) {
    if (size <= 0.3f) return
    val near = size * 0.18f
    val star = Path().apply {
        moveTo(center.x, center.y - size)
        quadraticTo(center.x + near, center.y - near, center.x + size, center.y)
        quadraticTo(center.x + near, center.y + near, center.x, center.y + size)
        quadraticTo(center.x - near, center.y + near, center.x - size, center.y)
        quadraticTo(center.x - near, center.y - near, center.x, center.y - size)
        close()
    }
    drawPath(star, color)
}

private val RainbowSelectionRing = listOf(
    Color(0xFFFF4D4D),
    Color(0xFFFFA62B),
    Color(0xFFFFEB3B),
    Color(0xFF4CD964),
    Color(0xFF34C7F4),
    Color(0xFF5856D6),
    Color(0xFFD946EF),
    Color(0xFFFF4D4D),
)

/** A drop of ink on the tool ring. A rainbow goes around the one in use. */
internal fun DrawScope.drawInkOrb(
    center: Offset,
    radius: Float,
    color: Color,
    selected: Boolean,
    line: Float,
    blink: Boolean = false,
) {
    val luminance = color.luminance()
    drawCircle(color, radius = radius, center = center)
    drawCircle(LinenBrand.Sumi, radius = radius, center = center, style = Stroke(line))
    drawArc(
        color = Color.White.copy(alpha = if (luminance > 0.36f) 0.75f else 0.3f),
        startAngle = 200f,
        sweepAngle = 48f,
        useCenter = false,
        topLeft = Offset(center.x - radius * 0.72f, center.y - radius * 0.72f),
        size = Size(radius * 1.44f, radius * 1.44f),
        style = Stroke(line * 0.8f, cap = StrokeCap.Round),
    )
    drawKawaiiFace(
        cx = center.x,
        cy = center.y - radius * 0.04f,
        eyeSpread = radius * 0.36f,
        eyeRadius = radius * 0.13f,
        // From here on a dark face is clearer than a light one.
        lightFace = luminance < 0.18f,
        blink = blink,
    )
    if (selected) {
        drawCircle(
            brush = Brush.sweepGradient(RainbowSelectionRing, center = center),
            radius = radius + line * 2.15f,
            center = center,
            style = Stroke(line * 1.2f),
        )
    }
}
