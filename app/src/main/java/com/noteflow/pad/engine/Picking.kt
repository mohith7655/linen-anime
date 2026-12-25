package com.noteflow.pad.engine

import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.model.StrokePoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Things on a page that are selected and moved together. */
data class Pick(
    val strokes: Set<String> = emptySet(),
    val texts: Set<String> = emptySet(),
    val shapes: Set<String> = emptySet(),
) {
    val size: Int get() = strokes.size + texts.size + shapes.size
    val isEmpty: Boolean get() = size == 0

    operator fun plus(other: Pick) = Pick(strokes + other.strokes, texts + other.texts, shapes + other.shapes)
}

/** What is under the pen. */
sealed interface Touched {
    data class Text(val id: String) : Touched

    /** @param isOnLine whether the pen is on its line. Otherwise it is on the paper inside. */
    data class Shape(val id: String, val isOnLine: Boolean) : Touched

    /** A box, a line or an arrow that was drawn by hand, with what is in it. */
    data class Sketch(val all: Pick) : Touched
}

/**
 * Finds what the Select tool takes hold of.
 *
 * A page keeps every word by itself, but for the writer a line of text is one thing, and so is a box with its words. So
 * touching a word picks its whole line, and touching a box picks what is in it as well.
 *
 * @param isDrawing whether the page holds a drawing. Then ink is only picked stroke by stroke, and a loop can start on it.
 * @param boundsOf the room that a text takes up.
 */
class Picking(private val page: PageContent, private val isDrawing: Boolean = false, private val boundsOf: (BeautifiedTextItem) -> FloatRect) {

    /** What is at a place, or null for free paper and handwriting. [reach] is how far beside a line the pen may be. */
    fun at(x: Float, y: Float, reach: Float): Touched? {
        val text = page.texts.asReversed().filter { it.text.isNotBlank() }.mapNotNull { item ->
            boundsOf(item).takeIf { it.expand(TEXT_REACH).contains(x, y) }?.let { item.id to toLetters(item, it, x, y) }
        }.minByOrNull { it.second }
        val line = page.shapes.asReversed().map { it.id to toOutline(it, x, y) - it.strokeWidth / 2f }
            .filter { it.second <= reach }.minByOrNull { it.second }
        if (text != null && (line == null || text.second <= line.second)) return Touched.Text(text.first)
        if (line != null) return Touched.Shape(line.first, isOnLine = true)
        // A loop often starts close to something that was drawn, so the pen has to be on its line.
        if (!isDrawing) sketchAt(x, y, 0.6f * reach)?.let { return Touched.Sketch(it) }
        // Where boxes lie in one another, the smallest one is meant.
        return page.shapes.asReversed().filter { DiagramLogic.isContainerShape(it) && isInside(it, x, y) }
            .minByOrNull { DiagramLogic.shapeRect(it).run { width * height } }?.let { Touched.Shape(it.id, isOnLine = false) }
    }

    /** Ink at a place: what was drawn there, or the whole line of handwriting. */
    fun inkAt(x: Float, y: Float, reach: Float): Pick? {
        if (!isDrawing) sketchAt(x, y, reach)?.let { return it }
        val stroke = strokesAt(x, y, reach).firstOrNull() ?: return null
        return when {
            stroke.groupId != null -> group(stroke.groupId)
            isDrawing -> Pick(strokes = setOf(stroke.id))
            else -> Pick(strokes = rowOf(stroke).ids())
        }
    }

    /** Single handwritten word cluster around [x], [y] (letters + dots/crossbars, stopping at word spaces). */
    fun wordInkAt(x: Float, y: Float, reach: Float): Pick? {
        val stroke = strokesAt(x, y, reach).firstOrNull() ?: return null
        if (stroke.groupId != null) return group(stroke.groupId)
        return Pick(strokes = wordOf(stroke).ids())
    }

    /** The words that stand on one line with a text, from left to right. A gap as between the columns of a table ends the line. */
    fun lineOf(textId: String): List<BeautifiedTextItem> {
        val item = page.texts.firstOrNull { it.id == textId } ?: return emptyList()
        val level = page.texts.filter { it === item || it.text.isNotBlank() && it.groupId == item.groupId && isLevel(it, item) }
            .sortedBy { it.x }
        val at = level.indexOf(item)
        var from = at
        while (from > 0 && isNext(level[from - 1], level[from])) from--
        var to = at
        while (to < level.lastIndex && isNext(level[to], level[to + 1])) to++
        return level.subList(from, to + 1)
    }

    private fun isNext(a: BeautifiedTextItem, b: BeautifiedTextItem): Boolean = b.x - boundsOf(a).right <= COLUMN * maxOf(a.fontSize, b.fontSize)

    /** A box and what is in it, or just the line or arrow. */
    fun withContents(shape: ShapeItem): Pick = Pick(shapes = setOf(shape.id)) + inside(shape)

    /** Everything in a group, and what has been put into its boxes since. */
    fun group(id: String): Pick {
        val members = membersOf(setOf(id))
        return page.shapes.filter { it.id in members.shapes }.fold(members) { all, shape -> all + inside(shape) }
    }

    private fun inside(box: ShapeItem): Pick {
        if (!DiagramLogic.isContainerShape(box)) return Pick()
        val rect = DiagramLogic.shapeRect(box)
        val texts = page.texts.filter { item ->
            item.text.isNotBlank() && boundsOf(item).let { rect.contains(it.centerX, it.centerY) && item.fontSize * 0.8f <= rect.height }
        }
        val strokes = DiagramLogic.findWrappedStrokesForShape(box, page.strokes)
        val shapes = page.shapes.filter { other ->
            val r = DiagramLogic.shapeRect(other)
            other.id != box.id && r.width * r.height <= rect.width * rect.height &&
                rect.expand(EDGE).let { it.contains(r.left, r.top) && it.contains(r.right, r.bottom) }
        }
        val groups = (texts.mapNotNull { it.groupId } + strokes.mapNotNull { it.groupId } + shapes.mapNotNull { it.groupId }).toSet()
        return Pick(strokes.ids(), texts.mapTo(mutableSetOf()) { it.id }, shapes.mapTo(mutableSetOf()) { it.id }) + membersOf(groups)
    }

    private fun membersOf(groups: Set<String>) = if (groups.isEmpty()) Pick() else Pick(
        page.strokes.filter { it.groupId in groups }.ids(),
        page.texts.filter { it.groupId in groups }.mapTo(mutableSetOf()) { it.id },
        page.shapes.filter { it.groupId in groups }.mapTo(mutableSetOf()) { it.id },
    )

    /** How far a place is from the letters themselves. The room around them may overlap with that of the next line. */
    private fun toLetters(item: BeautifiedTextItem, bounds: FloatRect, x: Float, y: Float): Float {
        val top = item.baselineY - 0.5f * item.fontSize
        val bottom = maxOf(item.baselineY, bounds.bottom - 0.35f * item.fontSize)
        return hypot(maxOf(bounds.left - x, 0f, x - bounds.right), maxOf(top - y, 0f, y - bottom))
    }

    private fun toOutline(shape: ShapeItem, x: Float, y: Float): Float {
        val r = DiagramLogic.shapeRect(shape)
        val corners = when (ShapeKind.fromId(shape.kind)) {
            ShapeKind.LINE, ShapeKind.ARROW -> return toSegment(shape.left, shape.top, shape.right, shape.bottom, x, y)
            ShapeKind.CIRCLE -> List(OVAL_CORNERS) { i ->
                val a = 2 * PI * i / OVAL_CORNERS
                r.centerX + r.width / 2f * cos(a).toFloat() to r.centerY + r.height / 2f * sin(a).toFloat()
            }
            ShapeKind.TRIANGLE -> listOf(r.centerX to r.top, r.right to r.bottom, r.left to r.bottom)
            ShapeKind.RECTANGLE, ShapeKind.ROUNDED_RECT -> listOf(r.left to r.top, r.right to r.top, r.right to r.bottom, r.left to r.bottom)
        }
        return corners.indices.minOf { i ->
            val (ax, ay) = corners[i]
            val (bx, by) = corners[(i + 1) % corners.size]
            toSegment(ax, ay, bx, by, x, y)
        }
    }

    private fun isInside(shape: ShapeItem, x: Float, y: Float): Boolean {
        val r = DiagramLogic.shapeRect(shape)
        if (!r.contains(x, y)) return false
        return when (ShapeKind.fromId(shape.kind)) {
            ShapeKind.CIRCLE -> hypot((x - r.centerX) / (r.width / 2f), (y - r.centerY) / (r.height / 2f)) <= 1f
            ShapeKind.TRIANGLE -> abs(x - r.centerX) <= (y - r.top) / r.height * r.width / 2f
            else -> true
        }
    }

    /** The strokes at a place, the nearest one first. */
    private fun strokesAt(x: Float, y: Float, reach: Float): List<InkStroke> = page.strokes.asReversed()
        .filter { it.points.isNotEmpty() && it.bounds().expand(reach).contains(x, y) }
        .map { it to toLine(it.points, x, y) - it.width / 2f }.filter { it.second <= reach }.sortedBy { it.second }.map { it.first }

    private fun sketchAt(x: Float, y: Float, reach: Float): Pick? = strokesAt(x, y, reach).firstNotNullOfOrNull { stroke ->
        val parts = sketchOf(stroke) ?: return@firstNotNullOfOrNull null
        val frame = FloatRect.unionAll(parts.map { it.rawBounds() })
        val pick = Pick(strokes = parts.ids()) + membersOf(parts.mapNotNullTo(mutableSetOf()) { it.groupId })
        if (!isFrame(parts, frame)) pick
        else pick + inside(ShapeItem(kind = ShapeKind.RECTANGLE.id, left = frame.left, top = frame.top, right = frame.right, bottom = frame.bottom))
    }

    /** All strokes of a box, a line or an arrow that was drawn by hand, or null when a stroke may just as well be a letter. */
    private fun sketchOf(stroke: InkStroke): List<InkStroke>? {
        if (isOutline(stroke)) return listOf(stroke)
        if (!isStraight(stroke, SIDE)) return null
        val parts = mutableListOf(stroke)
        var at = 0
        while (at < parts.size) {
            val part = parts[at++]
            parts += page.strokes.filter { other -> parts.none { it === other } && other.points.isNotEmpty() && belongs(other, part) }
        }
        return parts.takeIf {
            parts.any { isStraight(it, LONG) } || parts.size >= 3 && isFrame(parts, FloatRect.unionAll(parts.map { it.rawBounds() }))
        }
    }

    /** Whether a stroke is the next side of the box that [part] is a side of, or the head of its arrow. */
    private fun belongs(other: InkStroke, part: InkStroke): Boolean {
        if (!isStraight(part, SIDE)) return false
        val corners = listOf(part.points.first(), part.points.last())
        val length = hypot(corners[1].x - corners[0].x, corners[1].y - corners[0].y)
        if (isStraight(other, SIDE)) {
            // Sides meet at a corner, though not exactly. What touches a line further along is something else.
            val ends = listOf(other.points.first(), other.points.last())
            val span = hypot(ends[1].x - ends[0].x, ends[1].y - ends[0].y)
            return corners.any { c ->
                ends.any { e -> hypot(e.x - c.x, e.y - c.y) <= JOINT + 0.12f * minOf(length, span) } &&
                    (toLine(other.points, c.x, c.y) <= JOINT || ends.any { toLine(part.points, it.x, it.y) <= JOINT })
            }
        }
        // The head of an arrow lies back along its line. A letter that only touches the end does not.
        val head = other.rawBounds()
        val size = maxOf(head.width, head.height)
        val along = ((head.centerX - corners[0].x) * (corners[1].x - corners[0].x) + (head.centerY - corners[0].y) * (corners[1].y - corners[0].y)) / length
        return size <= 0.4f * length && along in 0f..length && corners.any { toLine(other.points, it.x, it.y) <= JOINT } &&
            toSegment(corners[0].x, corners[0].y, corners[1].x, corners[1].y, head.centerX, head.centerY) <= 0.35f * size + 3f
    }

    private fun isStraight(stroke: InkStroke, least: Float): Boolean {
        val from = stroke.points.first()
        val to = stroke.points.last()
        val span = hypot(to.x - from.x, to.y - from.y)
        return span >= least && stroke.points.all { toSegment(from.x, from.y, to.x, to.y, it.x, it.y) <= 0.06f * span }
    }

    /** A line that runs around something and comes back to where it began, larger than a letter. */
    private fun isOutline(stroke: InkStroke): Boolean {
        if (stroke.points.size < 8) return false
        val b = stroke.rawBounds()
        val short = minOf(b.width, b.height)
        if (short < 60f || maxOf(b.width, b.height) < 100f) return false
        val from = stroke.points.first()
        val to = stroke.points.last()
        return hypot(to.x - from.x, to.y - from.y) <= 0.35f * short && isFrame(listOf(stroke), b)
    }

    /** Whether strokes only run around the edge of their box, on all sides. */
    private fun isFrame(strokes: List<InkStroke>, box: FloatRect): Boolean {
        if (box.width < 60f || box.height < 40f) return false
        val points = strokes.flatMap { stroke -> stroke.points.zipWithNext().flatMap { (a, b) -> between(a, b) } }
        val inX = 0.37f * box.width
        val inY = 0.37f * box.height
        if (points.any { (x, y) -> x in box.left + inX..box.right - inX && y in box.top + inY..box.bottom - inY }) return false
        val near = 0.2f
        fun covered(along: (Pair<Float, Float>) -> Float, isThere: (Pair<Float, Float>) -> Boolean) =
            points.filter(isThere).mapTo(mutableSetOf()) { (along(it) * 9.99f).toInt() }.size >= 5
        fun shareX(p: Pair<Float, Float>) = (p.first - box.left) / box.width
        fun shareY(p: Pair<Float, Float>) = (p.second - box.top) / box.height
        // A triangle has a side at the bottom and two that lean, an oval bends away from its corners.
        val sides = listOf(
            covered(::shareX) { shareY(it) <= near }, covered(::shareX) { shareY(it) >= 1f - near },
            covered(::shareY) { shareX(it) <= near }, covered(::shareY) { shareX(it) >= 1f - near },
        ).count { it }
        val round = (0 until 12).count { i ->
            points.any { p -> ((Math.toDegrees(kotlin.math.atan2((shareY(p) - 0.5f).toDouble(), (shareX(p) - 0.5f).toDouble())) + 360.0) / 30.0).toInt() % 12 == i }
        }
        return round >= 11 && (sides >= 3 || strokes.size == 1)
    }

    private fun between(a: StrokePoint, b: StrokePoint): List<Pair<Float, Float>> {
        val steps = (hypot(b.x - a.x, b.y - a.y) / 8f).toInt() + 1
        return List(steps) { i -> a.x + (b.x - a.x) * i / steps to a.y + (b.y - a.y) * i / steps } + (b.x to b.y)
    }

    /** The handwriting that stands on one line with a stroke. */
    private fun rowOf(stroke: InkStroke): List<InkStroke> {
        val open = page.strokes.filter { it !== stroke && it.points.isNotEmpty() && !isOutline(it) && !isStraight(it, LONG) }
            .mapTo(mutableListOf()) { it to it.rawBounds() }
        val row = mutableListOf(stroke)
        var box = stroke.rawBounds()
        while (true) {
            val tall = box.height.coerceIn(24f, 120f)
            val next = open.filter { (_, b) ->
                val gap = maxOf(b.left - box.right, box.left - b.right)
                val overlap = minOf(b.bottom, box.bottom) - maxOf(b.top, box.top)
                gap <= WORD_GAP * tall && if (b.height >= 0.35f * tall) overlap >= 0.4f * minOf(b.height, box.height)
                    else b.centerY in box.top - 0.5f * tall..box.bottom + 0.35f * tall // a dot or a comma
            }
            if (next.isEmpty()) return row
            open -= next.toSet()
            row += next.map { it.first }
            box = FloatRect.unionAll(next.map { it.second } + box)
        }
    }

    /** The strokes of a single handwritten word (connected letters + i-dots/t-crossbars, stopping at inter-word spaces). */
    private fun wordOf(stroke: InkStroke): List<InkStroke> {
        val open = page.strokes.filter { it !== stroke && it.points.isNotEmpty() && !isOutline(it) && !isStraight(it, LONG) }
            .mapTo(mutableListOf()) { it to it.rawBounds() }
        val word = mutableListOf(stroke)
        var box = stroke.rawBounds()
        while (true) {
            val tall = box.height.coerceIn(24f, 120f)
            val next = open.filter { (_, b) ->
                val gap = maxOf(b.left - box.right, box.left - b.right)
                val overlap = minOf(b.bottom, box.bottom) - maxOf(b.top, box.top)
                gap <= 0.28f * tall && if (b.height >= 0.35f * tall) overlap >= 0.35f * minOf(b.height, box.height)
                    else b.centerY in box.top - 0.55f * tall..box.bottom + 0.35f * tall
            }
            if (next.isEmpty()) return word
            open -= next.toSet()
            word += next.map { it.first }
            box = FloatRect.unionAll(next.map { it.second } + box)
        }
    }

    private fun List<InkStroke>.ids(): Set<String> = mapTo(mutableSetOf()) { it.id }

    companion object {
        /** A gap between words that is this wide, as a part of their size, separates columns. */
        const val COLUMN = 1.4f

        /** Words whose baselines are closer than this part of their size stand on one line. */
        private const val LEVEL = 0.35f
        private const val TEXT_REACH = 14f

        /** The widest space between two handwritten words, as a part of the height of their letters. */
        private const val WORD_GAP = 1.3f

        /** How far something may stick out of a box and still be in it. */
        private const val EDGE = 6f

        /** Strokes this long are no letters. */
        private const val LONG = 140f

        /** The shortest side of a box that was drawn line by line. */
        private const val SIDE = 40f

        /** How far apart the ends of its lines may be. */
        private const val JOINT = 16f
        private const val OVAL_CORNERS = 48

        /** Whether two words stand on one line. */
        fun isLevel(a: BeautifiedTextItem, b: BeautifiedTextItem): Boolean = abs(a.baselineY - b.baselineY) <= LEVEL * minOf(a.fontSize, b.fontSize)

        private fun toLine(points: List<StrokePoint>, x: Float, y: Float): Float =
            if (points.size == 1) hypot(points[0].x - x, points[0].y - y)
            else (1 until points.size).minOf { i -> toSegment(points[i - 1].x, points[i - 1].y, points[i].x, points[i].y, x, y) }

        fun toSegment(ax: Float, ay: Float, bx: Float, by: Float, x: Float, y: Float): Float {
            val dx = bx - ax
            val dy = by - ay
            val along = if (dx == 0f && dy == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
            return hypot(ax + along * dx - x, ay + along * dy - y)
        }
    }
}

/** Things that go along with the pen, but not so far off the page that nobody could reach them any more. */
class Moving(val what: Pick, box: FloatRect, pageWidth: Float, pageHeight: Float, unlimited: Boolean = false) {
    private val rangeX = if (unlimited) -100_000f..100_000f else range(box.left, box.right, pageWidth)
    private val rangeY = if (unlimited) -100_000f..100_000f else range(box.top, box.bottom, pageHeight)
    private var penX = 0f
    private var penY = 0f

    /** How far they have come. */
    var x = 0f
        private set
    var y = 0f
        private set

    /** Takes the next step of the pen, and tells how far they go with it. */
    fun step(dx: Float, dy: Float): Pair<Float, Float> {
        penX += dx
        penY += dy
        val fromX = x
        val fromY = y
        x = penX.coerceIn(rangeX)
        y = penY.coerceIn(rangeY)
        return x - fromX to y - fromY
    }

    private companion object {
        /** This much of them stays on the page. */
        const val ON_PAGE = 48f

        fun range(from: Float, to: Float, page: Float): ClosedFloatingPointRange<Float> {
            val part = minOf(ON_PAGE, to - from)
            return minOf(0f, part - to)..maxOf(0f, page - part - from)
        }
    }
}

/** Words by the lines that they stand on, from top to bottom and from left to right. */
fun linesOf(texts: List<BeautifiedTextItem>): List<List<BeautifiedTextItem>> = buildList {
    var rest = texts.filter { it.text.isNotBlank() }.sortedBy { it.baselineY }
    while (rest.isNotEmpty()) {
        val (line, below) = rest.partition { Picking.isLevel(it, rest.first()) }
        add(line.sortedBy { it.x })
        rest = below
    }
}

/**
 * The page with some things moved. An arrow between two boxes follows them, and comes loose when it is moved alone.
 *
 * @param withInk whether text takes the handwriting along that it was made from. Nobody sees that, so it can wait until a drag ends.
 */
fun PageContent.moved(what: Pick, dx: Float, dy: Float, withInk: Boolean = true): PageContent = copy(
    strokes = if (what.strokes.isEmpty()) strokes else strokes.map { if (it.id in what.strokes) it.moved(dx, dy) else it },
    texts = if (what.texts.isEmpty()) texts else texts.map { if (it.id in what.texts) it.moved(dx, dy, withInk) else it },
    shapes = if (what.shapes.isEmpty()) shapes else DiagramLogic.updateConnectedArrows(
        shapes.map { shape ->
            if (shape.id !in what.shapes) return@map shape
            val ends = listOfNotNull(shape.fromShapeId, shape.toShapeId)
            val isLoose = ends.none { it in what.shapes }
            shape.copy(
                left = shape.left + dx, right = shape.right + dx, top = shape.top + dy, bottom = shape.bottom + dy,
                fromShapeId = if (isLoose) null else shape.fromShapeId, toShapeId = if (isLoose) null else shape.toShapeId,
            )
        },
    ),
)

/** The page without some things. */
fun PageContent.without(what: Pick): PageContent = copy(
    strokes = strokes.filterNot { it.id in what.strokes },
    texts = texts.filterNot { it.id in what.texts },
    shapes = DiagramLogic.updateConnectedArrows(shapes.filterNot { it.id in what.shapes }),
)

/** Lets the handwriting behind some texts catch up with them. */
fun PageContent.withInkMoved(texts: Set<String>, dx: Float, dy: Float): PageContent =
    if (texts.isEmpty()) this else copy(texts = this.texts.map { if (it.id in texts) it.withInkMoved(dx, dy) else it })

fun InkStroke.moved(dx: Float, dy: Float): InkStroke = copy(points = points.map { it.copy(x = it.x + dx, y = it.y + dy) })

fun BeautifiedTextItem.moved(dx: Float, dy: Float, withInk: Boolean = true): BeautifiedTextItem = copy(
    x = x + dx, baselineY = baselineY + dy,
    eraserPaths = eraserPaths.map { path -> path.copy(xs = path.xs.map { it + dx }, ys = path.ys.map { it + dy }) },
).let { if (withInk) it.withInkMoved(dx, dy) else it }

private fun BeautifiedTextItem.withInkMoved(dx: Float, dy: Float) =
    copy(inkRightX = inkRightX + dx, sourceStrokes = sourceStrokes.map { it.moved(dx, dy) })

/**
 * Finds handwriting strokes inside a user-drawn beautify box [box].
 * Excludes highlighter strokes so background highlights stay intact, includes grazing dots/descenders via a small margin,
 * and rejects large surrounding frames or adjacent words that merely touch the outer border of [box].
 */
fun strokesInBeautifyBox(strokes: List<InkStroke>, box: FloatRect): Set<String> {
    if (box.isEmpty || strokes.isEmpty()) return emptySet()
    val padded = box.expand(6f)
    val hit = mutableSetOf<String>()
    for (s in strokes) {
        if (s.tool == com.noteflow.pad.model.EditorTool.HIGHLIGHTER.name || s.points.isEmpty()) continue
        val sb = s.rawBounds()
        if (!padded.intersects(sb)) continue
        val centerInside = padded.contains(sb.centerX, sb.centerY) &&
            sb.width <= padded.width * 1.25f &&
            sb.height <= padded.height * 1.35f
        val insidePts = s.points.count { padded.contains(it.x, it.y) }
        val majorityInside = insidePts * 100 >= s.points.size * 45
        val dotInside = s.points.size <= 2 && insidePts > 0
        if (centerInside || majorityInside || dotInside) {
            hit += s.id
        }
    }
    return hit
}
