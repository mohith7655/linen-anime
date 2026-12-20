package com.noteflow.pad.engine

import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Smart diagramming engine for NoteFlow Pad:
 *  - Auto-attaches rectangles/squares/circles drawn or placed around words (`groupId`)
 *    so the word + shape select, move, resize, and delete as ONE component.
 *  - Auto-connects arrows (`fromShapeId` / `toShapeId`) edge-to-edge between shapes and
 *    re-routes them live whenever either shape moves!
 */
object DiagramLogic {

    fun shapeRect(shape: ShapeItem): FloatRect = FloatRect(
        left = minOf(shape.left, shape.right),
        top = minOf(shape.top, shape.bottom),
        right = maxOf(shape.left, shape.right),
        bottom = maxOf(shape.top, shape.bottom),
    )

    fun textApproxRect(item: BeautifiedTextItem): FloatRect {
        val right = maxOf(
            item.inkRightX,
            item.x + maxOf(item.fontSize * 0.8f, item.text.length * item.fontSize * 0.44f),
        )
        return FloatRect(
            left = item.x,
            top = item.baselineY - item.fontSize * 0.90f,
            right = right,
            bottom = item.baselineY + item.fontSize * 0.30f,
        )
    }

    /** True if shape is a connectable container (not a line/arrow). */
    fun isContainerShape(shape: ShapeItem): Boolean =
        shape.kind != ShapeKind.ARROW.id && shape.kind != ShapeKind.LINE.id

    /** Finds the best nearest container shape whose padded box contains `(px, py)`. */
    fun findShapeAtPoint(
        shapes: List<ShapeItem>,
        px: Float,
        py: Float,
        pad: Float = 44f,
        excludeId: String? = null,
    ): ShapeItem? {
        return shapes.asReversed()
            .filter { isContainerShape(it) && it.id != excludeId }
            .firstOrNull { shapeRect(it).expand(pad).contains(px, py) }
    }

    /** Computes clean edge-midpoint anchor coordinates between two shapes. */
    fun nearestEdgeAnchors(from: FloatRect, to: FloatRect): Pair<Pair<Float, Float>, Pair<Float, Float>> {
        val dx = to.centerX - from.centerX
        val dy = to.centerY - from.centerY
        return if (abs(dx) >= abs(dy)) {
            if (dx >= 0f) {
                (from.right to from.centerY) to (to.left to to.centerY)
            } else {
                (from.left to from.centerY) to (to.right to to.centerY)
            }
        } else {
            if (dy >= 0f) {
                (from.centerX to from.bottom) to (to.centerX to to.top)
            } else {
                (from.centerX to from.top) to (to.centerX to to.bottom)
            }
        }
    }

    /** Builds a crisp glued connector arrow linking `fromShape` -> `toShape`. */
    fun makeConnectorArrow(
        fromShape: ShapeItem,
        toShape: ShapeItem,
        colorArgb: Long,
        strokeWidth: Float = 3.5f,
        alpha: Float = 1f,
    ): ShapeItem {
        val (start, end) = nearestEdgeAnchors(shapeRect(fromShape), shapeRect(toShape))
        return ShapeItem(
            kind = ShapeKind.ARROW.id,
            left = start.first,
            top = start.second,
            right = end.first,
            bottom = end.second,
            strokeColorArgb = colorArgb,
            strokeWidth = strokeWidth,
            alpha = alpha,
            fromShapeId = fromShape.id,
            toShapeId = toShape.id,
        )
    }

    /**
     * Re-routes ALL connector arrows live so arrows stay glued edge-to-edge whenever
     * either connected shape (or its grouped word+shape component) moves or resizes!
     */
    fun updateConnectedArrows(shapes: List<ShapeItem>): List<ShapeItem> {
        val byId = shapes.associateBy { it.id }
        var changed = false
        val updated = shapes.map { sh ->
            if (sh.kind != ShapeKind.ARROW.id || (sh.fromShapeId == null && sh.toShapeId == null)) {
                sh
            } else {
                val from = sh.fromShapeId?.let { byId[it] }
                val to = sh.toShapeId?.let { byId[it] }
                when {
                    from != null && to != null -> {
                        val (start, end) = nearestEdgeAnchors(shapeRect(from), shapeRect(to))
                        if (sh.left != start.first || sh.top != start.second || sh.right != end.first || sh.bottom != end.second) {
                            changed = true
                            sh.copy(left = start.first, top = start.second, right = end.first, bottom = end.second)
                        } else sh
                    }
                    from == null && to == null -> {
                        changed = true
                        sh.copy(fromShapeId = null, toShapeId = null)
                    }
                    else -> {
                        changed = true
                        sh.copy(
                            fromShapeId = from?.id,
                            toShapeId = to?.id,
                        )
                    }
                }
            }
        }
        return if (changed) updated else shapes
    }

    /**
     * Distinguishes hand-drawn Circle/Oval from Rectangle/Square using normalized corner occupancy.
     * In normalized unit-square space ([0..1] x [0..1]), a true ellipse's closest point to any
     * corner sits at distance 0.2071, while rectangle/square corners sit near 0.00..0.10.
     */
    fun detectCircleOrRectangle(strokes: List<InkStroke>, box: FloatRect): ShapeKind {
        val w = box.width.coerceAtLeast(1f)
        val h = box.height.coerceAtLeast(1f)
        val normCornerTol = 0.135f
        val corners = listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)
        var hitCorners = 0
        for ((cx, cy) in corners) {
            val near = strokes.any { s ->
                s.points.any { p ->
                    val nx = (p.x - box.left) / w
                    val ny = (p.y - box.top) / h
                    hypot(nx - cx, ny - cy) <= normCornerTol
                }
            }
            if (near) hitCorners++
        }
        return if (hitCorners >= 3) ShapeKind.RECTANGLE else ShapeKind.CIRCLE
    }

    /**
     * Checks if 1-2 hand-drawn strokes form a connector arrow from one container shape
     * to another container shape! Returns `(fromShape, toShape)` or null.
     */
    fun detectDrawnArrowConnection(
        strokes: List<InkStroke>,
        existingShapes: List<ShapeItem>,
    ): Pair<ShapeItem, ShapeItem>? {
        if (strokes.isEmpty() || strokes.size > 3 || existingShapes.count { isContainerShape(it) } < 2) return null
        // Pick the longest stroke as the shaft
        val shaft = strokes.maxByOrNull { s ->
            val b = s.rawBounds()
            hypot(b.width, b.height)
        } ?: return null
        if (shaft.points.size < 2) return null

        val first = shaft.points.first()
        val last = shaft.points.last()
        val span = hypot(last.x - first.x, last.y - first.y)
        if (span < 45f) return null

        // Verify the shaft is reasonably straight (drawn distance <= 1.55 * straight distance)
        var pathLen = 0f
        for (i in 1 until shaft.points.size) {
            pathLen += hypot(shaft.points[i].x - shaft.points[i - 1].x, shaft.points[i].y - shaft.points[i - 1].y)
        }
        if (pathLen > span * 1.65f) return null

        val startShape = findShapeAtPoint(existingShapes, first.x, first.y, pad = 64f) ?: return null
        val endShape = findShapeAtPoint(existingShapes, last.x, last.y, pad = 64f, excludeId = startShape.id) ?: return null
        // Guard: if multiple strokes were drawn, extra strokes must be short arrowhead ticks near either endpoint
        // (so multi-stroke boxes or words drawn near two shapes are NEVER misread as connector arrows!).
        val shaftLen = span
        val extras = strokes.filter { it.id != shaft.id }
        if (extras.any { ex ->
                val eb = ex.rawBounds()
                val eDiag = hypot(eb.width, eb.height)
                val nearEnd = hypot(eb.centerX - last.x, eb.centerY - last.y) <= maxOf(70f, shaftLen * 0.35f)
                val nearStart = hypot(eb.centerX - first.x, eb.centerY - first.y) <= maxOf(70f, shaftLen * 0.35f)
                eDiag > shaftLen * 0.45f || (!nearEnd && !nearStart)
            }
        ) {
            return null
        }
        return startShape to endShape
    }

    /** Finds all existing words wrapped underneath a container shape so we can auto-group them. */
    fun findAllWrappedTextsForShape(
        shape: ShapeItem,
        existingTexts: List<BeautifiedTextItem>,
    ): List<BeautifiedTextItem> {
        if (!isContainerShape(shape)) return emptyList()
        val rect = shapeRect(shape)
        if (rect.width < 24f || rect.height < 24f) return emptyList()
        return existingTexts.filter { item ->
            val tr = textApproxRect(item)
            rect.contains(tr.centerX, tr.centerY) && rect.height >= item.fontSize * 0.8f
        }
    }

    /** Finds an existing word wrapped underneath a newly inserted shape so we can auto-group them. */
    fun findWrappedTextForShape(
        shape: ShapeItem,
        existingTexts: List<BeautifiedTextItem>,
    ): BeautifiedTextItem? = findAllWrappedTextsForShape(shape, existingTexts).firstOrNull()

    /**
     * Finds normal handwritten canvas ink strokes wrapped inside a container shape so shapes
     * drawn over un-beautified handwriting auto-link as ONE grouped component.
     */
    fun findWrappedStrokesForShape(
        shape: ShapeItem,
        existingStrokes: List<InkStroke>,
        excludeIds: Set<String> = emptySet(),
    ): List<InkStroke> {
        if (!isContainerShape(shape)) return emptyList()
        val rect = shapeRect(shape)
        if (rect.width < 24f || rect.height < 24f) return emptyList()
        return existingStrokes.filter { stroke ->
            if (stroke.id in excludeIds || stroke.points.isEmpty()) return@filter false
            val sb = stroke.rawBounds()
            // Never swallow page-wide underlines, dividers, or larger outer frames
            if (sb.width > rect.width * 1.15f || sb.height > rect.height * 1.15f) return@filter false
            if (rect.contains(sb.centerX, sb.centerY)) return@filter true
            val insideCount = stroke.points.count { p -> rect.contains(p.x, p.y) }
            insideCount >= stroke.points.size * 0.6f
        }
    }

    /**
     * When a grouped word's text is edited to be longer or shorter, smoothly resizes
     * its attached frame shape around it so the component stays crisp and centered.
     */
    fun resizeAttachedFramesForText(
        shapes: List<ShapeItem>,
        updatedText: BeautifiedTextItem,
        newTextBounds: FloatRect,
    ): List<ShapeItem> {
        val gId = updatedText.groupId ?: return shapes
        val resized = shapes.map { sh ->
            if (sh.groupId == gId && isContainerShape(sh)) {
                val padX = if (sh.kind == ShapeKind.CIRCLE.id) 34f else 24f
                val padY = if (sh.kind == ShapeKind.CIRCLE.id) 24f else 18f
                sh.copy(
                    left = newTextBounds.left - padX,
                    top = newTextBounds.top - padY,
                    right = newTextBounds.right + padX,
                    bottom = newTextBounds.bottom + padY,
                )
            } else sh
        }
        return updateConnectedArrows(resized)
    }

    fun newGroupId(): String = UUID.randomUUID().toString()
}
