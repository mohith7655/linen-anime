package com.noteflow.pad.engine

import android.content.Context
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Rect
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.TextSizeChoice
import com.noteflow.pad.ui.theme.NoteFlowFonts
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

object TextSizing {
    const val MIN = 20f
    const val MAX = 240f
    const val STEP = 4f

    /** Free space kept at the right edge of a page. */
    const val PAGE_EDGE = 16f

    /** Match the cap height to the 56-unit spacing of a ruled sheet on every paper type. */
    fun defaultSize(context: Context, fontId: String): Float = sizeFor(context, fontId, TextSizeChoice.ORDINARY)

    /** The size at which the capitals of a font are [capHeight] page units tall. */
    fun sizeFor(context: Context, fontId: String, capHeight: Float): Float = (capHeight / capitals(context, fontId)).coerceIn(MIN, MAX)

    /** How tall the capitals of a font are at size 1. */
    internal fun capitals(context: Context, fontId: String): Float = letters(context, fontId, "H").height.coerceAtLeast(0.36f)

    /** How tall the capitals are in most of these texts, or in ordinary text when there are none. */
    fun usualCapHeight(context: Context, texts: List<BeautifiedTextItem>): Float {
        val heights = texts.filter { it.text.isNotBlank() }.map { it.fontSize * capitals(context, it.fontId) to letterCount(it.text) + 1 }.sortedBy { it.first }
        var half = heights.sumOf { it.second } / 2
        return heights.firstOrNull { (_, letters) -> half -= letters; half < 0 }?.first ?: TextSizeChoice.ORDINARY
    }

    /** How far a line of text has to be below another one, so that their letters do not run into each other. */
    internal fun lineDistance(context: Context, fontId: String, size: Float, sizeAbove: Float = size): Float =
        // Where a "g" meets an "h", a slight touch does no harm.
        0.92f * (letters(context, fontId, "g").bottom * sizeAbove - letters(context, fontId, "h").top * size)

    /** Where the ink of some letters begins and ends around their baseline, at size 1. Down is positive. */
    internal class Letters(val top: Float, val bottom: Float) {
        val height: Float get() = bottom - top
    }

    internal fun letters(context: Context, fontId: String, text: String): Letters {
        val r = Rect()
        measuringPaint(context, fontId).getTextBounds(text, 0, text.length, r)
        return Letters(r.top / 200f, r.bottom / 200f)
    }

    private fun measuringPaint(context: Context, fontId: String) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = NoteFlowFonts.androidTypeface(context, fontId)
        textSize = 200f
    }

    /**
     * How the lines of some letters are spread out: their [middle] height, how far they are from it on average, and their width.
     *
     * Handwriting is compared with type by this. Top and bottom edges say less, as one long loop would make a word look large.
     */
    internal class Look(val middle: Float, val spread: Float, val width: Float) {
        class Builder {
            private var length = 0.0
            private var sum = 0.0
            private var squares = 0.0
            private var left = Float.POSITIVE_INFINITY
            private var right = Float.NEGATIVE_INFINITY

            fun line(x0: Float, y0: Float, x1: Float, y1: Float) {
                val d = hypot(x1 - x0, y1 - y0).toDouble()
                length += d
                sum += d * (y0 + y1) / 2
                squares += d * (y0.toDouble() * y0 + y0.toDouble() * y1 + y1.toDouble() * y1) / 3
                left = minOf(left, x0, x1)
                right = maxOf(right, x0, x1)
            }

            fun build(scale: Float = 1f): Look? {
                if (length <= 0.0) return null
                val middle = sum / length
                val spread = sqrt((squares / length - middle * middle).coerceAtLeast(0.0))
                return Look(middle.toFloat() / scale, spread.toFloat() / scale, (right - left) / scale)
            }
        }

        companion object {
            fun of(strokes: List<List<InkLine.Point>>): Look? = Builder().apply {
                for (s in strokes) for (i in 1 until s.size) line(s[i - 1].x, s[i - 1].y, s[i].x, s[i].y)
            }.build()
        }
    }

    /** The look of typed letters around their baseline, at size 1. */
    private fun typedLook(context: Context, fontId: String, text: String): Look? {
        val path = Path()
        measuringPaint(context, fontId).getTextPath(text, 0, text.length, 0f, 0f, path)
        val outline = PathMeasure(path, false)
        val look = Look.Builder()
        val from = FloatArray(2)
        val to = FloatArray(2)
        do {
            val steps = (outline.length / 8f).toInt() + 1
            if (!outline.getPosTan(0f, from, null)) continue
            for (i in 1..steps) {
                outline.getPosTan(outline.length * i / steps, to, null)
                look.line(from[0], from[1], to[0], to[1])
                to.copyInto(from)
            }
        } while (outline.nextContour())
        return look.build(200f)
    }

    /** A handwritten word: the text it was read as, and the look of its ink once its row is level. */
    internal class Written(val text: String, val ink: Look) {
        /** Punctuation and long words say little or nothing extra about the size of the writing. */
        val weight: Int = text.count { it.isLetterOrDigit() }.coerceAtMost(8)
    }

    /**
     * How large some words were written: the [size] at which typed words look as large, and the size by the height of their
     * letters alone.
     */
    internal class Measured(val size: Float, val tall: Float)

    /** Null when only marks were read. */
    internal fun measure(context: Context, fontId: String, words: List<Written>): Measured? {
        val sizes = words.mapNotNull { word ->
            val type = typedLook(context, fontId, word.text) ?: return@mapNotNull null
            val tall = (word.ink.spread / type.spread.coerceAtLeast(0.02f)).coerceAtLeast(1f)
            val wide = (word.ink.width / type.width.coerceAtLeast(0.02f)).coerceAtLeast(1f)
            // The width of a single letter says nothing.
            Triple(ln(if (word.weight == 1) tall else sqrt(tall * wide)), ln(tall), word.weight)
        }
        return Measured(
            exp(average(sizes.map { (size, _, weight) -> size to weight }) ?: return null),
            exp(average(sizes.map { (_, tall, weight) -> tall to weight })!!),
        )
    }

    /** The size at which typed words look as large as they were written, or null when only marks were read. */
    internal fun writtenSize(context: Context, fontId: String, words: List<Written>): Float? = measure(context, fontId, words)?.size

    /** The baseline the words were written on. */
    internal fun writtenBaseline(context: Context, fontId: String, words: List<Written>): Float {
        val size = writtenSize(context, fontId, words)
        return average(
            words.mapNotNull { word ->
                typedLook(context, fontId, word.text)?.let { word.ink.middle - (size ?: 0f) * it.middle to word.weight }
            },
        ) ?: words.maxOf { it.ink.middle + it.ink.spread }
    }

    private fun average(values: List<Pair<Float, Int>>): Float? {
        val weight = values.sumOf { it.second }
        return if (weight == 0) null else values.sumOf { it.first.toDouble() * it.second }.toFloat() / weight
    }

    /** Text of one size that is already on a page. */
    internal class Used(
        val size: Float,
        /** The size that its handwriting had. */
        val written: Float,
        val letters: Int,
        /** Whether it was set by hand. Then this is the size for this writing, whatever the ink says. */
        val chosen: Boolean = false,
        /** Whether all of it was converted just now, so that its size may still change. */
        val fresh: Boolean = false,
        val lines: Int = 1,
        /** For each of its lines that stands below another one, the largest size that keeps clear of that one. */
        val rooms: List<Float> = emptyList(),
        /** The largest size at which none of its lines runs into the text behind it. */
        val widest: Float = MAX,
        /** Whether it stands somewhere else on the page. New text only takes this size if it is about as large anyway. */
        val elsewhere: Boolean = false,
        /** The size of the handwriting by its height alone. */
        val tall: Float = written,
    ) {
        fun elsewhere() = Used(size, written, letters, chosen, elsewhere = true, tall = tall)

        /** A single line that was made larger or smaller by hand says nothing about the lines after it. */
        val isTitle: Boolean get() = chosen && lines == 1 && apart(size, written) > SAME_SIZE
    }

    /** @param roomBehind up to where a line of text may reach on the right. */
    internal fun usedSizes(
        context: Context, fontId: String, texts: List<BeautifiedTextItem>,
        roomBehind: (List<BeautifiedTextItem>) -> Float = { Float.POSITIVE_INFINITY }, isFresh: (BeautifiedTextItem) -> Boolean,
    ): List<Used> {
        val scales = texts.map { it.fontId }.distinct().associateWith { sameLook(context, it, fontId) }
        return texts.filter { it.text.isNotBlank() }.groupBy { it.fontSize * scales.getValue(it.fontId) }.map { (size, items) ->
            // Long words tell the size best, and a few of them are enough.
            val written = measure(context, fontId, items.sortedByDescending { letterCount(it.text) }.take(16).mapNotNull(::writtenAs))
            val lines = items.groupBy { it.baselineY }.values
            Used(
                size, written?.size ?: size, items.sumOf { letterCount(it.text) }, tall = written?.tall ?: size,
                // Corrected and resized text has no time of its own any more.
                chosen = written == null || items.any { it.createdAt == 0L },
                fresh = items.all(isFresh), lines = lines.size, rooms = lines.mapNotNull { room(context, fontId, it, texts) },
                widest = lines.minOf { line ->
                    val left = line.minOf { it.x }
                    size * (roomBehind(line) - left) / (line.maxOf { it.x + width(context, it) } - left).coerceAtLeast(1f)
                },
            )
        }
    }

    /** The largest size for a line of text that keeps clear of the line above it, or null when there is none. */
    internal fun room(context: Context, fontId: String, line: List<BeautifiedTextItem>, texts: List<BeautifiedTextItem>): Float? {
        val baseline = line.first().baselineY
        return texts.filter { a -> a.baselineY < baseline && line.any { b -> a.x < b.x + width(context, b) && b.x < a.x + width(context, a) } }
            .maxOfOrNull { it.baselineY }?.let { (baseline - it) / lineDistance(context, fontId, 1f) }
    }

    /**
     * How far the size of a row can be off, as a factor, although the writer meant nothing by it. A few letters say less
     * about it than a whole row. What is further off keeps its own size, so that text stays about as large as it was written.
     */
    internal fun doubt(letters: Int): Float = when {
        letters < 4 -> 1.4f
        letters < 8 -> 1.3f
        else -> 1.25f
    }

    /** The same for a word and the words before it on its line. The limits hold for 98 in 100 words of real writers. */
    private fun doubtInRow(letters: Int): Float = 1.2f * doubt(letters)

    /**
     * Whether writing is larger or smaller than other writing by more than [limit]. An untidy hand makes letters taller or
     * wider by chance, but rarely both at once. So a real difference shows in the height and in the width, unless it is
     * large anyway. Much taller or much lower letters are enough as well, because height is what one sees first.
     */
    private fun differs(size: Float, tall: Float, other: Float, otherTall: Float, limit: Float): Boolean {
        val by = ln(size / other)
        val byHeight = ln(tall / otherTall)
        val byWidth = 2f * by - byHeight
        val both = (if (by > 0f) minOf(byHeight, byWidth) else -maxOf(byHeight, byWidth)) > ln(BOTH)
        val isTaller = abs(by) > ln(AS_LARGE) && byHeight / by > 0f && abs(byHeight) > ln(1.15f * limit)
        return isTaller || abs(by) > ln(if (both) limit else 1.1f * limit)
    }

    internal fun apart(a: Float, b: Float): Float = maxOf(a / b, b / a)

    internal fun isSameSize(a: Float, b: Float): Boolean = apart(a, b) <= SAME_SIZE

    /**
     * A new row of text.
     *
     * @param written how large it was written, or null when that cannot be told.
     * @param follows the size of the text on the page that the row goes on with.
     * @param room the largest size that keeps clear of the line above.
     * @param finishes whether the row starts with the rest of the word before it.
     * @param now the size of the words before it on its line, if they still change along with it. Then the row counts them as well.
     * @param tall how large it was written by its height alone.
     */
    internal class NewRow(
        val written: Float?, val letters: Int, val follows: Float? = null, val room: Float? = null, val finishes: Boolean = false,
        val now: Float? = null, val tall: Float? = written,
    )

    /**
     * @param rows the size for each new row, or null when its writing does not tell.
     * @param changed new sizes for text on the page, by the size it has now.
     */
    internal class Settled(val rows: List<Float?>, val changed: Map<Float, Float>)

    /**
     * Finds the sizes for new rows of text. Each comes out about as large as it was written. Rows that differ no more than
     * an even hand does get one size together, and the one that is on the page already if it suits them.
     *
     * The first word of a text may have been an odd one. When the next words show that, it changes along with them.
     * Text that none of the new rows belongs to keeps its size.
     * People who write very tall letters on narrow lines get smaller text, or it would run into the lines above and below.
     * Where the text only just does not fit, it keeps its size and the new row moves down by up to [ROW_SHIFT].
     *
     * @param rule the largest size that keeps clear of the next line when every rule is used, on ruled paper.
     */
    internal fun settle(rows: List<NewRow>, used: List<Used>, rule: Float? = null): Settled {
        class Hand(val typed: Used?) {
            var letters = typed?.letters ?: 0
            private var sum = typed?.let { ln(it.written) * it.letters } ?: 0f
            private var tallSum = typed?.let { ln(it.tall) * it.letters } ?: 0f
            val written: Float get() = exp(sum / letters)

            /** The size that the lines of the new rows have so far. */
            private var now: Float? = null

            /** Whether there is new writing in this size. */
            var hasGrown = false

            private val rooms = typed?.takeIf { it.fresh }?.rooms.orEmpty().toMutableList()

            fun add(row: NewRow) {
                sum += ln(row.written!!) * row.letters
                tallSum += ln(row.tall ?: row.written) * row.letters
                letters += row.letters
                now = now ?: row.now
                row.room?.let(rooms::add)
                hasGrown = true
            }

            /** How far most lines are apart, as the largest size that keeps clear of the line above. A few narrow ones do not count. */
            private val lines: Float get() {
                val sorted = rooms.sorted().ifEmpty { return MAX }
                return sorted[sorted.size / 2].let { if (rule != null && it >= PageRenderer.NOT_RULED * rule) floor(it / rule + 0.2f).coerceAtLeast(1f) * rule else sorted[sorted.size / 3] }
            }

            private val room: Float get() = maxOf(CLOSER * lines, 0.6f * written)

            /** Lines on the page stay where they are, so their text only grows as far as each of them has space. */
            private val target: Float get() {
                if (typed == null || !typed.fresh) return minOf(written, room)
                val tightest = typed.rooms.minOrNull()?.times(CLOSER) ?: MAX
                return minOf(written, room, maxOf(minOf(tightest, typed.widest), typed.size))
            }

            private fun fits(size: Float) = size <= 1.05f * room && apart(size, target) <= AS_LARGE

            /** Text on the page keeps its size as long as it is enough to move the next row down a little. */
            private fun stays(size: Float): Boolean {
                val half = rooms.sorted().getOrElse(rooms.size / 2) { MAX }
                val isClear = size <= 1.05f * room || rule == null && (size <= (if (rooms.size == 1) 1.6f else 1.4f) * lines || size <= half)
                return isClear && (typed!!.letters >= ENOUGH_LETTERS || size in target / AS_LARGE..written * AS_LARGE)
            }

            /** Whether a new row is about as large as this. */
            fun suits(row: NewRow): Boolean {
                if (typed?.isTitle == true) return false
                if (typed?.elsewhere == true) return apart(typed.written, row.written!!) <= AS_LARGE
                // Text that came out larger than it was written, and that cannot change any more, counts as large as it is.
                val shown = if (typed == null || typed.fresh || typed.chosen) 1f else maxOf(1f, typed.size / written)
                return !differs(row.written!!, row.tall ?: row.written, shown * written, shown * exp(tallSum / letters), doubt(minOf(letters, row.letters)))
            }

            fun size(): Float = typed?.size?.takeIf { typed.chosen || stays(it) }
                ?: now?.takeIf(::fits)
                ?: used.filter { it !== typed && fits(it.size) }.minByOrNull { apart(it.size, written) }?.size
                ?: ((target / 2f).roundToInt() * 2f).coerceIn(MIN, MAX)
        }

        val hands = used.filter { it.letters > 0 }.map { Hand(it) }.toMutableList()
        val hand = arrayOfNulls<Hand>(rows.size)
        // Long rows say most about the size of the writing.
        for (i in rows.indices.sortedByDescending { rows[it].letters }) {
            val row = rows[i]
            if (row.finishes) hands.firstOrNull { it.typed?.size == row.follows }?.hasGrown = true
            val written = row.written.takeIf { row.letters > 0 } ?: continue
            val near = hands.filter { it.suits(row) }
            val best = near.minOfOrNull { apart(it.written, written) } ?: 0f
            // Within a row, a change of size is less likely to be meant.
            val own = hands.firstOrNull { row.follows != null && it.typed?.size == row.follows && apart(it.written, written) <= doubtInRow(row.letters) }
                ?: near.filter { apart(it.written, written) <= 1.1f * best }.maxByOrNull { it.letters }
                ?: Hand(null).also { hands += it }
            own.add(row)
            hand[i] = own
        }
        val changed = hands.filter { it.typed?.fresh == true && it.hasGrown && it.size() != it.typed.size }.associate { it.typed!!.size to it.size() }
        // Text in another font may look larger than this font gets.
        return Settled(hand.map { it?.size()?.coerceIn(MIN, MAX) }, changed)
    }

    /** How far a row may be moved down to keep clear of the one above, as a part of its text size. */
    internal const val ROW_SHIFT = 0.35f

    /** Text up to this much larger or smaller than its writing, as a factor, still looks as large. */
    private const val AS_LARGE = 1.12f

    /** Writing of another size is at least this much larger or smaller both in height and in width. */
    private const val BOTH = 1.1f

    /** Up to this factor, a size that was set by hand does not make a line a title. */
    private const val SAME_SIZE = 1.3f

    /**
     * How much larger text may be than what keeps clear of the line above. Its tall letters are then about as tall as the
     * lines are apart, like those of many writers. They only touch what hangs down right above them.
     */
    private const val CLOSER = 1.2f

    /** The size of this much writing is no accident. */
    private const val ENOUGH_LETTERS = 40

    private fun letterCount(text: String) = text.count { it.isLetterOrDigit() }

    /** The size in font [to] that looks as large as size 1 in font [from]. */
    private fun sameLook(context: Context, from: String, to: String): Float {
        if (from == to) return 1f
        fun look(id: String) = typedLook(context, id, "The quick brown fox jumps over the lazy dog")?.let { sqrt(it.spread * it.width) } ?: 1f
        return look(from) / look(to)
    }

    /**
     * Sets the text that is already on a page in another font, or in its own one if [newFont] is null. It looks as large
     * as before, or as large as it was written if it is to match the handwriting.
     */
    fun restyle(context: Context, page: PageContent, newFont: String?, matchWriting: Boolean, pageWidth: Float): PageContent {
        fun wasWritten(item: BeautifiedTextItem) = item.sourceStrokes.isNotEmpty() && item.inkHeight > 0f
        val changed = mutableMapOf<String, BeautifiedTextItem>()
        val texts = page.texts.filter { it.text.isNotBlank() }
        val lines = texts.groupBy { it.baselineY }.toSortedMap().values.toList()
        val fonts = lines.map { newFont ?: it.first().fontId }
        val sizes = if (!matchWriting) lines.map { null } else settle(
            lines.zip(fonts) { line, fontId ->
                val written = line.filter(::wasWritten).mapNotNull(::writtenAs)
                val measured = measure(context, fontId, written)
                NewRow(measured?.size, written.sumOf { letterCount(it.text) }, room = room(context, fontId, line, texts), tall = measured?.tall)
            },
            used = emptyList(),
        ).rows
        for ((i, line) in lines.withIndex()) {
            val result = reset(context, line, newFont, pageWidth) { item ->
                sizes[i]?.takeIf { wasWritten(item) } ?: (item.fontSize * sameLook(context, item.fontId, newFont ?: item.fontId)).coerceIn(MIN, MAX)
            }
            val old = line.associateBy { it.id }
            for (item in result) {
                val was = old.getValue(item.id)
                if (item.fontId == was.fontId && item.fontSize == was.fontSize && abs(item.x - was.x) < 0.5f) continue
                val stretchX = width(context, item) / width(context, was).coerceAtLeast(1f)
                val stretchY = item.fontSize / was.fontSize.coerceAtLeast(1f)
                changed[item.id] = finalized(item, was, stretchX, stretchY)
            }
        }
        return page.withTexts(context, changed)
    }

    /** Sets the words of a line in other sizes, from the left on. */
    internal fun reset(
        context: Context, line: List<BeautifiedTextItem>, newFont: String?, pageWidth: Float, size: (BeautifiedTextItem) -> Float,
    ): List<BeautifiedTextItem> {
        fun set(shrink: Float): List<BeautifiedTextItem> {
            var before: Pair<BeautifiedTextItem, BeautifiedTextItem>? = null
            return line.sortedBy { it.x }.map { item ->
                val restyled = item.copy(fontId = newFont ?: item.fontId, fontSize = (size(item) * shrink).coerceAtLeast(MIN))
                // Words of a sentence keep one space between them. A wider gap, as in a table, stays as wide as it was.
                val x = before?.let { (was, now) ->
                    val gap = item.x - was.x - width(context, was)
                    val prose = gap <= 1.6f * PageRenderer.textPaintFor(context, item).measureText(" ")
                    now.x + width(context, now) +
                        if (prose) PageRenderer.textPaintFor(context, restyled).measureText(" ") else gap * shrink
                } ?: item.x
                restyled.copy(x = x).also { before = item to it }
            }
        }

        val result = set(1f)
        val left = result.first().x
        val right = result.last().let { it.x + width(context, it) }
        // Some fonts run much wider than others. A line that would leave the page gets smaller instead.
        val limit = maxOf(pageWidth - PAGE_EDGE, line.maxOf { it.x + width(context, it) })
        return if (right > limit) set(((limit - left) / (right - left)).coerceIn(0.5f, 1f)) else result
    }

    /** The handwriting that a word was converted from. */
    internal fun writtenAs(item: BeautifiedTextItem): Written? =
        Look.of(InkLine.of(item.sourceStrokes).levelled().strokes)?.let { Written(item.text, it) }

    private fun width(context: Context, item: BeautifiedTextItem) = PageRenderer.textBounds(context, item).width

    /** Like correcting a word, an explicit change of style ends its recognition. Erased parts stay with their letters. */
    internal fun finalized(item: BeautifiedTextItem, was: BeautifiedTextItem, stretchX: Float, stretchY: Float) = item.copy(
        createdAt = 0L,
        eraserPaths = item.eraserPaths.map { path ->
            path.copy(
                radius = path.radius * stretchY,
                xs = path.xs.map { item.x + (it - was.x) * stretchX },
                ys = path.ys.map { item.baselineY + (it - was.baselineY) * stretchY },
            )
        },
    )

    /** Puts changed words back on the page and fits the frames around them. */
    internal fun PageContent.withTexts(context: Context, changed: Map<String, BeautifiedTextItem>): PageContent {
        if (changed.isEmpty()) return this
        val all = texts.map { changed[it.id] ?: it }
        var frames = shapes
        for (groupId in changed.values.mapNotNull { it.groupId }.distinct()) {
            val members = all.filter { it.groupId == groupId }
            val bounds = members.map { PageRenderer.textBounds(context, it) } +
                strokes.filter { it.groupId == groupId }.map { it.bounds() }
            frames = DiagramLogic.resizeAttachedFramesForText(frames, members.first(), FloatRect.unionAll(bounds))
        }
        return copy(texts = all, shapes = frames)
    }
}
