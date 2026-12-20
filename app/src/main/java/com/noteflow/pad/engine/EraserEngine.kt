package com.noteflow.pad.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.EraserMode
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.StrokePoint
import com.noteflow.pad.model.TextEraserPath
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * High-speed vector paintbrush eraser for NoteFlow Pad:
 *  - Ink strokes:
 *      * PIXEL mode slices out ONLY the path segments touched by the circular brush.
 *      * STROKE mode deletes the whole touched stroke in 1 tap.
 *  - Beautified / typed text:
 *      * PIXEL mode punches TRUE pixel-exact circular brush strokes (`TextEraserPath`) through
 *        individual letters — NEVER deletes an entire letter just because you grazed a corner!
 *      * STROKE mode deletes the whole touched text item in 1 tap (Mi Canvas parity).
 *
 * Called purely in-memory on `StylusCanvasView` during `ACTION_MOVE` (zero disk/gzip/Compose lag
 * at 120Hz!), and pruned + committed once on `ACTION_UP`.
 */
object EraserEngine {
    data class EraseResult(
        val content: PageContent,
        val changed: Boolean,
        val removedStrokeIds: Set<String> = emptySet(),
        val removedTextIds: Set<String> = emptySet(),
        val touchedTextIds: Set<String> = emptySet(),
    )

    private const val STROKE_SUBDIV_STEP = 4.0f
    private const val MAX_SUBDIV_STEPS = 192
    private const val MAX_TEXT_MASK_POINTS = 180

    fun eraseAlongSegment(
        context: Context,
        content: PageContent,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        radius: Float,
        mode: EraserMode = EraserMode.PIXEL,
    ): EraseResult {
        val segMinX = min(ax, bx) - radius
        val segMinY = min(ay, by) - radius
        val segMaxX = max(ax, bx) + radius
        val segMaxY = max(ay, by) + radius
        val sweepBounds = FloatRect(segMinX, segMinY, segMaxX, segMaxY)

        var anyChanged = false
        val removedStrokeIds = mutableSetOf<String>()
        val removedTextIds = mutableSetOf<String>()
        val touchedTextIds = mutableSetOf<String>()

        // 1. Ink strokes
        val nextStrokes = ArrayList<InkStroke>(content.strokes.size)
        for (stroke in content.strokes) {
            val hitR = radius + stroke.width * 0.45f
            if (!stroke.bounds().expand(hitR).intersects(sweepBounds)) {
                nextStrokes.add(stroke)
                continue
            }
            if (mode == EraserMode.STROKE) {
                val hit = if (stroke.points.size == 1) {
                    distPointToSegment(stroke.points[0].x, stroke.points[0].y, ax, ay, bx, by) <= hitR
                } else {
                    (1 until stroke.points.size).any { i ->
                        segmentDistance(
                            stroke.points[i - 1].x, stroke.points[i - 1].y,
                            stroke.points[i].x, stroke.points[i].y,
                            ax, ay, bx, by,
                        ) <= hitR
                    }
                }
                if (hit) {
                    anyChanged = true
                    removedStrokeIds.add(stroke.id)
                } else {
                    nextStrokes.add(stroke)
                }
                continue
            }
            val pieces = sliceStroke(stroke, ax, ay, bx, by, hitR)
            if (pieces == null) {
                nextStrokes.add(stroke)
            } else {
                anyChanged = true
                if (pieces.isEmpty()) {
                    removedStrokeIds.add(stroke.id)
                } else {
                    if (pieces.none { it.id == stroke.id }) removedStrokeIds.add(stroke.id)
                    nextStrokes.addAll(pieces)
                }
            }
        }

        // 2. Beautified / typed text
        val nextTexts = ArrayList<BeautifiedTextItem>(content.texts.size)
        for (item in content.texts) {
            val rawTb = PageRenderer.textBounds(context, item)
            if (!rawTb.expand(radius + 4f).intersects(sweepBounds)) {
                nextTexts.add(item)
                continue
            }
            if (!segmentIntersectsExpandedRect(ax, ay, bx, by, rawTb.left, rawTb.top, rawTb.right, rawTb.bottom, radius)) {
                nextTexts.add(item)
                continue
            }
            if (mode == EraserMode.STROKE) {
                anyChanged = true
                removedTextIds.add(item.id)
                continue
            }
            // True pixel-level eraser mask: append smooth brush segment to item.eraserPaths!
            val updated = appendTextMaskSegment(item, ax, ay, bx, by, radius)
            if (updated !== item) {
                anyChanged = true
                touchedTextIds.add(item.id)
            }
            nextTexts.add(updated)
        }

        if (!anyChanged) {
            return EraseResult(content = content, changed = false)
        }
        return EraseResult(
            content = content.copy(strokes = nextStrokes, texts = nextTexts),
            changed = true,
            removedStrokeIds = removedStrokeIds,
            removedTextIds = removedTextIds,
            touchedTextIds = touchedTextIds,
        )
    }

    /**
     * Merges `(ax, ay) -> (bx, by)` smoothly into `item.eraserPaths`, keeping path count small
     * and eliminating redundant nearly-identical points for ultra-fast rendering & tiny JSON size.
     */
    private fun appendTextMaskSegment(
        item: BeautifiedTextItem,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        radius: Float,
    ): BeautifiedTextItem {
        val last = item.eraserPaths.lastOrNull()
        val canExtendLast = last != null &&
            abs(last.radius - radius) < 0.8f &&
            last.xs.isNotEmpty() &&
            last.xs.size < MAX_TEXT_MASK_POINTS &&
            hypot(ax - last.xs.last(), ay - last.ys.last()) <= max(4f, radius * 0.85f)

        val nextPaths = if (canExtendLast) {
            val prevX = last.xs.last()
            val prevY = last.ys.last()
            if (hypot(bx - prevX, by - prevY) < 1.5f) {
                return item
            }
            val merged = last.copy(
                xs = last.xs + bx,
                ys = last.ys + by,
            )
            item.eraserPaths.dropLast(1) + merged
        } else {
            val newPath = if (hypot(bx - ax, by - ay) < 0.8f) {
                TextEraserPath(radius = radius, xs = listOf(ax), ys = listOf(ay))
            } else {
                TextEraserPath(radius = radius, xs = listOf(ax, bx), ys = listOf(ay, by))
            }
            item.eraserPaths + newPath
        }
        return item.copy(eraserPaths = nextPaths)
    }

    /**
     * Called once on `ACTION_UP` after pixel-erasing beautified text: if 100% of a touched word's
     * ink pixels were erased, removes the invisible empty `BeautifiedTextItem` cleanly.
     */
    fun pruneFullyErasedTexts(
        context: Context,
        content: PageContent,
        touchedTextIds: Set<String>,
    ): Pair<PageContent, Set<String>> {
        if (touchedTextIds.isEmpty()) return content to emptySet()
        val removed = mutableSetOf<String>()
        val kept = content.texts.filter { item ->
            if (item.id !in touchedTextIds || item.eraserPaths.isEmpty()) {
                true
            } else {
                val hasVisible = hasAnyVisibleTextPixel(context, item)
                if (!hasVisible) removed.add(item.id)
                hasVisible
            }
        }
        return if (removed.isEmpty()) {
            content to emptySet()
        } else {
            content.copy(texts = kept) to removed
        }
    }

    private fun hasAnyVisibleTextPixel(context: Context, item: BeautifiedTextItem): Boolean {
        val tb = PageRenderer.textBounds(context, item)
        if (tb.isEmpty || tb.width <= 1f || tb.height <= 1f) return false
        val maxDim = 96f
        val scale = minOf(1f, maxDim / max(tb.width, tb.height))
        val bw = ceil(tb.width * scale).toInt().coerceIn(4, 96)
        val bh = ceil(tb.height * scale).toInt().coerceIn(4, 96)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(scale, scale)
        canvas.translate(-tb.left, -tb.top)

        val textPaint = PageRenderer.textPaintFor(context, item).apply { alpha = 255 }
        val fm = textPaint.fontMetrics
        val lineHeight = (fm.descent - fm.ascent) * 1.18f
        item.text.split("\n").forEachIndexed { idx, line ->
            canvas.drawText(line, item.x, item.baselineY + idx * lineHeight, textPaint)
        }
        val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (ep in item.eraserPaths) {
            if (ep.xs.isEmpty()) continue
            if (ep.xs.size == 1) {
                clearPaint.style = Paint.Style.FILL
                canvas.drawCircle(ep.xs[0], ep.ys[0], ep.radius, clearPaint)
            } else {
                clearPaint.style = Paint.Style.STROKE
                clearPaint.strokeWidth = ep.radius * 2f
                val path = Path().apply {
                    moveTo(ep.xs[0], ep.ys[0])
                    for (i in 1 until ep.xs.size) lineTo(ep.xs[i], ep.ys[i])
                }
                canvas.drawPath(path, clearPaint)
            }
        }
        val pixels = IntArray(bw * bh)
        bmp.getPixels(pixels, 0, bw, 0, 0, bw, bh)
        bmp.recycle()
        return pixels.any { Color.alpha(it) > 20 }
    }

    /**
     * Returns `null` if stroke was completely untouched by the eraser capsule.
     * Returns `emptyList()` if completely erased, or 1+ surviving split pieces otherwise.
     */
    private fun sliceStroke(
        stroke: InkStroke,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        hitR: Float,
    ): List<InkStroke>? {
        val pts = stroke.points
        if (pts.isEmpty()) return emptyList()

        if (pts.size == 1) {
            val p = pts[0]
            return if (distPointToSegment(p.x, p.y, ax, ay, bx, by) <= hitR) emptyList() else null
        }

        var anyHit = false
        for (i in 1 until pts.size) {
            if (segmentDistance(pts[i - 1].x, pts[i - 1].y, pts[i].x, pts[i].y, ax, ay, bx, by) <= hitR) {
                anyHit = true
                break
            }
        }
        if (!anyHit) return null

        val runs = mutableListOf<MutableList<StrokePoint>>()
        var currentRun: MutableList<StrokePoint>? = null

        fun addSurvivor(p: StrokePoint) {
            var run = currentRun
            if (run == null) {
                run = mutableListOf()
                runs.add(run)
                currentRun = run
            }
            val last = run.lastOrNull()
            if (last == null || hypot(p.x - last.x, p.y - last.y) >= 0.6f) {
                run.add(p)
            }
        }

        if (distPointToSegment(pts[0].x, pts[0].y, ax, ay, bx, by) > hitR) {
            addSurvivor(pts[0])
        }

        for (i in 1 until pts.size) {
            val p0 = pts[i - 1]
            val p1 = pts[i]
            val segDistToEraser = segmentDistance(p0.x, p0.y, p1.x, p1.y, ax, ay, bx, by)
            if (segDistToEraser > hitR + 0.5f) {
                addSurvivor(p1)
            } else {
                val len = hypot(p1.x - p0.x, p1.y - p0.y)
                val steps = ceil(len / STROKE_SUBDIV_STEP).toInt().coerceIn(2, MAX_SUBDIV_STEPS)
                for (s in 1..steps) {
                    val t = s.toFloat() / steps.toFloat()
                    val sx = p0.x + (p1.x - p0.x) * t
                    val sy = p0.y + (p1.y - p0.y) * t
                    if (distPointToSegment(sx, sy, ax, ay, bx, by) > hitR) {
                        addSurvivor(
                            StrokePoint(
                                x = sx,
                                y = sy,
                                pressure = p0.pressure + (p1.pressure - p0.pressure) * t,
                                t = (p0.t + ((p1.t - p0.t) * t).toLong()),
                                tilt = p0.tilt + (p1.tilt - p0.tilt) * t,
                            )
                        )
                    } else {
                        currentRun = null
                    }
                }
            }
        }

        val survivingRuns = runs.filter { it.size >= 2 }
        if (survivingRuns.isEmpty()) return emptyList()

        return survivingRuns.mapIndexed { idx, runPts ->
            stroke.copy(
                id = if (idx == 0) stroke.id else UUID.randomUUID().toString(),
                points = runPts,
            )
        }
    }

    internal fun distPointToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq <= 1e-6f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    internal fun segmentDistance(
        p0x: Float, p0y: Float, p1x: Float, p1y: Float,
        q0x: Float, q0y: Float, q1x: Float, q1y: Float,
    ): Float {
        if (segmentsIntersect(p0x, p0y, p1x, p1y, q0x, q0y, q1x, q1y)) return 0f
        return minOf(
            distPointToSegment(p0x, p0y, q0x, q0y, q1x, q1y),
            distPointToSegment(p1x, p1y, q0x, q0y, q1x, q1y),
            distPointToSegment(q0x, q0y, p0x, p0y, p1x, p1y),
            distPointToSegment(q1x, q1y, p0x, p0y, p1x, p1y),
        )
    }

    private fun segmentsIntersect(
        ax: Float, ay: Float, bx: Float, by: Float,
        cx: Float, cy: Float, dx: Float, dy: Float,
    ): Boolean {
        fun orient(px: Float, py: Float, qx: Float, qy: Float, rx: Float, ry: Float): Float =
            (qy - py) * (rx - qx) - (qx - px) * (ry - qy)
        fun onSeg(px: Float, py: Float, qx: Float, qy: Float, rx: Float, ry: Float): Boolean =
            qx <= max(px, rx) && qx >= min(px, rx) && qy <= max(py, ry) && qy >= min(py, ry)

        val o1 = orient(ax, ay, bx, by, cx, cy)
        val o2 = orient(ax, ay, bx, by, dx, dy)
        val o3 = orient(cx, cy, dx, dy, ax, ay)
        val o4 = orient(cx, cy, dx, dy, bx, by)
        if ((o1 > 0f && o2 < 0f || o1 < 0f && o2 > 0f) && (o3 > 0f && o4 < 0f || o3 < 0f && o4 > 0f)) return true
        if (o1 == 0f && onSeg(ax, ay, cx, cy, bx, by)) return true
        if (o2 == 0f && onSeg(ax, ay, dx, dy, bx, by)) return true
        if (o3 == 0f && onSeg(cx, cy, ax, ay, dx, dy)) return true
        if (o4 == 0f && onSeg(cx, cy, bx, by, dx, dy)) return true
        return false
    }

    private fun segmentIntersectsExpandedRect(
        ax: Float, ay: Float, bx: Float, by: Float,
        left: Float, top: Float, right: Float, bottom: Float,
        radius: Float,
    ): Boolean {
        val exL = left - radius
        val exT = top - radius
        val exR = right + radius
        val exB = bottom + radius
        if (max(ax, bx) < exL || min(ax, bx) > exR || max(ay, by) < exT || min(ay, by) > exB) return false
        if (ax in left..right && ay in top..bottom) return true
        if (bx in left..right && by in top..bottom) return true
        val dTop = segmentDistance(ax, ay, bx, by, left, top, right, top)
        val dBot = segmentDistance(ax, ay, bx, by, left, bottom, right, bottom)
        val dLeft = segmentDistance(ax, ay, bx, by, left, top, left, bottom)
        val dRight = segmentDistance(ax, ay, bx, by, right, top, right, bottom)
        return minOf(dTop, dBot, dLeft, dRight) <= radius
    }
}
