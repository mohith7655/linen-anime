package com.noteflow.pad.engine

import com.noteflow.pad.model.InkStroke
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** In the order the strokes were written. A pasted copy keeps the times of the original, so it goes after it as a whole. */
internal fun List<InkStroke>.inPenOrder(): List<InkStroke> {
    val seen = mutableMapOf<Pair<Long, Long>, Int>()
    fun InkStroke.start() = points.first().t
    return filter { it.points.isNotEmpty() }
        .map { it to if (it.start() == 0L) 1 else seen.merge(it.createdAt to it.start(), 1, Int::plus)!! }
        // The time of a point starts over when the device restarts.
        .sortedWith(compareBy({ it.second }, { it.first.createdAt }, { it.first.start() })).map { it.first }
}

/**
 * One row of handwriting, and ways to tidy it up before it is read.
 *
 * People write uphill, slanted, in waves and with a trembling hand. The reader does best with level, upright letters.
 */
internal class InkLine(val strokes: List<List<Point>>, private val ids: List<String> = emptyList()) {
    class Point(val x: Float, val y: Float, val t: Long)

    /** Height of a tall letter. A single swash or a dot does not count. */
    val tall: Float by lazy {
        val heights = strokes.map { it.height() }.sorted()
        (heights.getOrNull(heights.size * 4 / 5) ?: 0f).coerceAtLeast(4f)
    }

    /** Turns the row so that its letters stand on a level line. */
    fun levelled(): InkLine {
        val angle = -atan(slope())
        if (angle == 0f) return this
        val c = cos(angle)
        val s = sin(angle)
        return each { Point(it.x * c - it.y * s, it.x * s + it.y * c, it.t) }
    }

    /** How much the feet of the letters rise or fall. The median ignores descenders and odd letters. */
    fun slope(): Float {
        val feet = feet()
        if (feet.size < 4 || feet.maxOf { it.x } - feet.minOf { it.x } < 1.5f * tall) return 0f
        val slopes = feet.indices.flatMap { i ->
            (0 until i).mapNotNull { j ->
                val dx = feet[i].x - feet[j].x
                if (abs(dx) > 0.5f * tall) (feet[i].y - feet[j].y) / dx else null
            }
        }.sorted()
        return if (slopes.isEmpty()) 0f else slopes[slopes.size / 2].coerceIn(-0.7f, 0.7f)
    }

    private fun feet(): List<Point> = strokes.filter { it.height() >= 0.32f * tall }
        .map { s -> Point((s.minOf { it.x } + s.maxOf { it.x }) / 2f, s.maxOf { it.y }, 0L) }

    /** Takes the slant out of the letters. A single letter says too little about the hand, since "v" and "/" lean by nature. */
    fun upright(): InkLine {
        val lean = lean()
        return if (lean == 0f) this else each { Point(it.x - lean * it.y, it.y, it.t) }
    }

    private fun lean(): Float {
        val step = 0.12f * tall
        val stems = mutableListOf<Pair<Float, Float>>()
        for (stroke in strokes) {
            var from = stroke.first()
            for (p in stroke) {
                val dx = p.x - from.x
                val dy = p.y - from.y
                if (hypot(dx, dy) < step) continue
                if (abs(dy) > 0.9f * abs(dx)) stems += dx / dy to abs(dy)
                from = p
            }
        }
        val length = stems.sumOf { it.second.toDouble() }.toFloat()
        if (length < 3.5f * tall) return 0f
        stems.sortBy { it.first }
        var rest = length / 2f
        for ((lean, part) in stems) {
            rest -= part
            if (rest <= 0f) return lean.coerceIn(-0.9f, 0.9f)
        }
        return 0f
    }

    /** Follows a row that wanders up and down. */
    fun straightened(): InkLine {
        val feet = feet().sortedBy { it.x }
        if (feet.size < 4) return this
        fun median(points: List<Point>) = points.map { it.y }.sorted()[points.size / 2]
        val middle = median(feet)
        val left = feet.first().x
        val knots = List(((feet.last().x - left) / tall).toInt() + 2) { i ->
            median(feet.sortedBy { abs(it.x - left - i * tall) }.take(5))
        }
        val soft = knots.indices.map { i -> knots.subList(maxOf(0, i - 1), minOf(knots.size, i + 2)).average().toFloat() }
        return each { p ->
            val at = ((p.x - left) / tall).coerceIn(0f, soft.lastIndex.toFloat())
            val i = at.toInt()
            val foot = soft[i] + (soft[minOf(i + 1, soft.lastIndex)] - soft[i]) * (at - i)
            Point(p.x, p.y - foot + middle, p.t)
        }
    }

    /** Takes the trembling out of the strokes, and leaves their ends where they are. */
    fun smoothed(): InkLine {
        val reach = 0.05f * tall
        return withStrokes(strokes.map { s ->
            if (s.size < 5) return@map s
            val way = FloatArray(s.size)
            for (i in 1 until s.size) way[i] = way[i - 1] + hypot(s[i].x - s[i - 1].x, s[i].y - s[i - 1].y)
            s.indices.map { i ->
                val r = minOf(reach, way[i], way.last() - way[i])
                var a = i
                while (a > 0 && way[i] - way[a - 1] <= r) a--
                var b = i
                while (b < s.lastIndex && way[b + 1] - way[i] <= r) b++
                var x = 0f
                var y = 0f
                for (j in a..b) {
                    x += s[j].x
                    y += s[j].y
                }
                Point(x / (b - a + 1), y / (b - a + 1), s[i].t)
            }
        })
    }

    /** The same shapes drawn at one steady speed. */
    fun evenPaced(): InkLine {
        val step = 0.06f * tall
        var t = 0L
        return withStrokes(strokes.map { s ->
            t += 180
            val out = mutableListOf(Point(s.first().x, s.first().y, t))
            var from = s.first()
            var need = step
            for (p in s.drop(1)) {
                var d = hypot(p.x - from.x, p.y - from.y)
                while (d >= need) {
                    val f = need / d
                    t += 10
                    from = Point(from.x + (p.x - from.x) * f, from.y + (p.y - from.y) * f, t)
                    out += from
                    d -= need
                    need = step
                }
                need -= d
                from = p
            }
            t += 10
            out += Point(s.last().x, s.last().y, t)
            out
        })
    }

    /** Makes [x], [y] the origin, which stays in place when the row is levelled. */
    fun centeredOn(x: Float, y: Float): InkLine = each { Point(it.x - x, it.y - y, it.t) }

    /** Moves the row to the top left corner and scales it to [height]. */
    fun scaledTo(height: Float): InkLine {
        val left = left
        val top = strokes.minOf { s -> s.minOf { it.y } }
        val scale = height / (strokes.maxOf { s -> s.maxOf { it.y } } - top).coerceAtLeast(8f)
        return each { Point((it.x - left) * scale, (it.y - top) * scale, it.t) }
    }

    val width: Float get() = strokes.maxOf { s -> s.maxOf { it.x } }
    val left: Float get() = strokes.minOf { s -> s.minOf { it.x } }

    private fun withStrokes(changed: List<List<Point>>) = InkLine(changed, ids)

    private fun each(change: (Point) -> Point) = withStrokes(strokes.map { it.map(change) })

    /** The strokes with these ids. */
    fun only(wanted: Collection<String>): List<List<Point>> = strokes.filterIndexed { i, _ -> ids[i] in wanted }

    companion object {
        /** In the order they were written. Long pauses are cut short, since ink from before and after a break is read together. */
        fun of(ink: List<InkStroke>): InkLine {
            val written = ink.inPenOrder()
            var t = 0L
            var last = written.firstOrNull()?.points?.first()?.t ?: 0L
            return InkLine(written.map { stroke ->
                stroke.points.mapIndexed { i, p ->
                    val pause = p.t - last
                    t += if (i == 0) pause.coerceIn(25L, 450L) else pause.coerceIn(1L, 220L)
                    last = p.t
                    Point(p.x, p.y, t)
                }
            }, written.map { it.id })
        }

        private fun List<Point>.height() = maxOf { it.y } - minOf { it.y }
    }
}
