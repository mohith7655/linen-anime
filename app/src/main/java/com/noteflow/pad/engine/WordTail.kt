package com.noteflow.pad.engine

import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import kotlin.math.abs

/**
 * The last converted word on a row, which new ink may still belong to.
 *
 * A pause can fall inside a word. By then its first letters are typed, and typed letters rarely end exactly where
 * the ink did. The writer goes on either from the letters on screen or from where the pen was.
 */
internal class WordTail(
    val item: BeautifiedTextItem,
    /** Box of the handwriting the item was read from. */
    val ink: FloatRect,
    /** Right edge of the typed letters. */
    val shownRight: Float,
    /** Typed baseline minus the baseline of the handwriting. */
    val shownDrop: Float,
    /** How much further down the handwriting is at its end than in its middle. */
    val endDrop: Float = 0f,
) {
    /** Moves new ink next to the handwriting of the word, as if there had been no pause. */
    data class Join(val dx: Float, val dy: Float, val gap: Float)

    private val height = maxOf(ink.height, item.inkHeight, 1f)

    /** How tall the writing is, judging by this word and the ink that comes next. */
    fun height(next: FloatRect): Float = maxOf(height, next.height)

    fun reach(next: FloatRect): Float = minOf(abs(next.left - ink.right), abs(next.left - shownRight))

    /** Whether [next], the start of the new ink, stands beside the word or reaches into its last letter. */
    fun isOnRow(next: FloatRect): Boolean {
        val h = maxOf(height, next.height)
        val gap = maxOf(next.left - ink.right, next.left - shownRight)
        if (gap < -OVERLAP * h || reach(next) > 2.5f * h) return false
        val level = minOf(abs(next.centerY - ink.centerY), abs(next.centerY - ink.centerY - shownDrop)) <= 0.53f * h
        val shared = maxOf(shared(next, 0f), shared(next, shownDrop))
        // A row may climb. But ink that starts below the last letter is most likely the next row.
        return if (gap >= -0.25f * h) level || shared >= 0.25f else shared >= 0.6f
    }

    /** Whether one of the [others], the text around this word, stands between it and [next]. Nobody finishes a word across the next one. */
    fun isCutOff(next: FloatRect, others: List<FloatRect>): Boolean = others.any { other ->
        other.left > item.x && other.centerX < next.left &&
            minOf(other.bottom, next.bottom) - maxOf(other.top, next.top) > 0.25f * minOf(other.height, next.height)
    }

    /** How much of its height the lower of [next] and the word has in common with the other. */
    private fun shared(next: FloatRect, drop: Float): Float =
        (minOf(next.bottom, ink.bottom + drop) - maxOf(next.top, ink.top + drop)) / minOf(next.height, ink.height).coerceAtLeast(1f)

    /** Where [next] may have been meant to go on with the word, the likeliest place first. Empty when it starts too far away. */
    fun joins(next: FloatRect): List<Join> {
        val h = maxOf(height, next.height)
        val written = Join(0f, 0f, next.left - ink.right)
        val shown = Join(ink.right - shownRight, -shownDrop, next.left - shownRight)
        val near = listOf(shown, written).filter { it.gap in -OVERLAP * h..WORD_GAP * h }
        if (near.size == 2 && abs(shown.gap - written.gap) < 0.15f * h) return listOf(shown)
        // Nobody writes across letters they can see, or back across ink that they have just written.
        // Only the last letter is sometimes finished later, or has the next one tucked in below it.
        return near.filter { it.gap >= -0.12f * h }.sortedBy { it.gap }.ifEmpty { near.sortedByDescending { it.gap } }
    }

    /** A sign that was added to the end of the word, and where it goes. */
    class Sign(val join: Join, val char: Char)

    /**
     * What a small stroke adds to the word, if it stands at the end of it: a full stop, a comma, or the dot of a sign that is there already.
     *
     * @param tall height of capitals in the size of the word.
     */
    fun signAt(mark: FloatRect, tall: Float): Sign? {
        val join = joins(mark).firstOrNull { it.gap in -0.5f * tall..0.8f * tall } ?: return null
        val written = item.baselineY - shownDrop + endDrop
        // The writer looks at the type by now, but the hand may still follow the ink.
        val baseline = listOf(item.baselineY, written).minBy { abs((mark.top + mark.bottom) / 2f - it) }
        val top = (mark.top - baseline) / tall
        val bottom = (mark.bottom - baseline) / tall
        val level = (top + bottom) / 2f
        val isDot = mark.isDot(tall)
        val end = item.text.last()
        val lastDot = item.sourceStrokes.lastOrNull()?.rawBounds()?.takeIf { it.isDot(tall) }
        val char = when {
            isDot && end in "?!" && level in -0.4f..0.35f -> end
            isDot && end == '.' && lastDot != null && isColon(lastDot, FloatRect(mark.left + join.dx, mark.top, mark.right + join.dx, mark.bottom), tall) -> ':'
            isDot && level in -0.25f..0.35f -> '.'
            // A comma hangs below the line. An "i" without its dot is as small, but stands on it, or on the next one.
            mark.width <= 0.45f * tall && mark.height in 0.15f * tall..0.6f * tall && level >= -0.08f && bottom >= 0.1f && top <= 0.5f -> ','
            else -> return null
        }
        return Sign(join.copy(dy = written - baseline), char)
    }

    companion object {
        fun FloatRect.isDot(tall: Float) = maxOf(width, height) <= 0.22f * tall

        /**
         * Whether a small stroke belongs to other new ink rather than to a word that was there already.
         *
         * @param before what was written since the pause until this stroke, and [after] what followed.
         * @param gap from the word to the stroke.
         */
        fun isPartOf(mark: FloatRect, before: List<FloatRect>, after: List<FloatRect>, gap: Float, tall: Float): Boolean {
            fun distance(other: FloatRect) = maxOf(other.left - mark.right, mark.left - other.right, 0f)
            fun drop(other: FloatRect) = other.centerY - mark.centerY
            val earlier = before.filterNot { isColon(it, mark, tall) }
            val later = after.filterNot { isColon(mark, it, tall) }
            // Dots and commas come after their letters. On the row below, there may be an "i".
            if (earlier.any { it.height > 0.12f * tall && distance(it) <= 0.6f * tall && abs(drop(it)) <= 1.1f * tall }) return true
            // Small letters stand side by side, and a "!" has its dot below.
            val isTiny = maxOf(mark.width, mark.height) <= 0.12f * tall
            if (!isTiny && (earlier + later).any { drop(it) in -0.3f * tall..tall && distance(it) <= 1.2f * tall }) return true
            // The first stroke of a "y" looks like a comma too, but nobody writes the next word that close to one.
            return later.any { it.height > 0.3f * tall && drop(it) in -1.3f * tall..1.9f * tall && distance(it) <= maxOf(maxOf(gap, 0f) + 0.08f * tall, 0.2f * tall) }
        }

        /** Whether two strokes are a colon, or a semicolon. An "i" looks like that too, but its dot comes last. */
        fun isColon(first: FloatRect, second: FloatRect, tall: Float): Boolean {
            val drop = second.centerY - first.centerY
            if (!first.isDot(tall) || abs(second.centerX - first.centerX) > 0.3f * tall) return false
            if (second.isDot(tall)) return abs(drop) in 0.2f * tall..tall
            // The pen may touch the paper just before a letter. That dot is not above the letter.
            return drop in 0.2f * tall..tall && second.top >= first.bottom && second.height <= 0.6f * tall && second.width <= 0.45f * tall
        }

        /** The word with a sign that [signAt] found. A colon and a semicolon replace the first half of themselves. */
        fun withSign(text: String, sign: Char): String = when {
            text.last() == sign && sign in "?!" -> text
            sign in ":;" && text.last() in ".," -> text.dropLast(1) + sign
            else -> text + sign
        }

        /** No letter stands further from its word, as a share of the height of the writing. Up to there, the reading decides. */
        private const val WORD_GAP = 1.1f

        /** How far new ink can reach into the last letter. */
        private const val OVERLAP = 0.7f

        fun List<InkStroke>.moved(join: Join): List<InkStroke> =
            if (join.dx == 0f && join.dy == 0f) this
            else map { s -> s.copy(points = s.points.map { it.copy(x = it.x + join.dx, y = it.y + join.dy) }) }

        /** How many letters to add, drop or change to get from one text to the other. */
        fun distance(a: String, b: String): Int {
            var last = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val row = IntArray(b.length + 1)
                row[0] = i
                for (j in 1..b.length) row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                last = row
            }
            return last[b.length]
        }

        /** "hell" followed by "hello" is a second attempt at the word, not the rest of it. */
        fun isRepeat(before: String, joined: String): Boolean =
            before.length >= 3 && joined.length > before.length &&
                joined.startsWith(before, ignoreCase = true) && joined.drop(before.length).startsWith(before, ignoreCase = true)
    }
}
