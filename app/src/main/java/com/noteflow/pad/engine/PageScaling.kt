package com.noteflow.pad.engine

import android.content.Context
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.PageContent
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Makes all text on a page larger or smaller, over and over while the size bar moves.
 *
 * Titles stay larger than the rest. Each line begins where it was and grows to the right. It only moves down where it would
 * run into the line above it, by whole rules on ruled paper.
 */
class PageScaling(
    private val context: Context, private val page: PageContent, private val pageWidth: Float, private val pageHeight: Float, private val rule: Float?,
) {
    /** A word as it is, with its measures at size 1. */
    private class Word(val item: BeautifiedTextItem, val capital: Float, val width: Float, val top: Float, val bottom: Float) {
        val right = item.x + width * item.fontSize
    }

    private class Placed(val word: Word, val size: Float, val x: Float, val baseline: Float) {
        val right = x + word.width * size
        val growth = size / word.item.fontSize
    }

    private val words = page.texts.filter { it.text.isNotBlank() }.map { item ->
        val bounds = PageRenderer.textBounds(context, item)
        val lines = item.text.count { it == '\n' }
        val below = if (lines == 0) 0f else (bounds.bottom - item.baselineY) * lines / (lines + 1)
        Word(
            item, TextSizing.capitals(context, item.fontId), bounds.width / item.fontSize,
            TextSizing.letters(context, item.fontId, "h").top, TextSizing.letters(context, item.fontId, "g").bottom + below / item.fontSize,
        )
    }
    private val lines = words.groupBy { it.item.baselineY }.toSortedMap().values.map { line -> line.sortedBy { it.item.x } }
    private val limits = lines.map(::rightLimit)
    private val usual = TextSizing.usualCapHeight(context, page.texts)

    /** The page with capitals of this height in most of its text. */
    fun at(capHeight: Float): PageContent {
        if (words.isEmpty()) return page
        val sizes = words.associateWith { word ->
            // Untidy writing differs a little in size without a reason. A title differs more.
            val share = word.capital * word.item.fontSize / usual
            TextSizing.sizeFor(context, word.item.fontId, capHeight * if (TextSizing.isSameSize(share, 1f)) 1f else share)
        }
        val end = maxOf(pageHeight - TextSizing.PAGE_EDGE, words.maxOf { it.item.baselineY + it.bottom * it.item.fontSize })
        val placed = largest { part -> place(sizes, part).takeIf { all -> all.maxOf { it.baseline + it.word.bottom * it.size } <= end } }
        val changed = placed.filter { it.size != it.word.item.fontSize || abs(it.x - it.word.item.x) > 0.5f || it.baseline != it.word.item.baselineY }
        return with(TextSizing) {
            page.withTexts(context, changed.associate { p ->
                val was = p.word.item
                was.id to finalized(was.copy(fontSize = p.size, x = p.x, baselineY = p.baseline), was, p.growth, p.growth)
            })
        }
    }

    /** What [attempt] gives for the whole change if that works, or else for as much of it as possible. */
    private fun <T : Any> largest(attempt: (Float) -> T?): T {
        attempt(1f)?.let { return it }
        var fits = 0f
        var tooMuch = 1f
        repeat(6) {
            val part = (fits + tooMuch) / 2f
            if (attempt(part) != null) fits = part else tooMuch = part
        }
        return checkNotNull(attempt(fits))
    }

    /** Takes all words part of the way to their new [sizes], and finds a place for them. */
    private fun place(sizes: Map<Word, Float>, part: Float): List<Placed> {
        val done = mutableListOf<Placed>()
        for ((line, limit) in lines.zip(limits)) {
            // A line that would leave the page or run into other text stays smaller.
            val row = largest { share ->
                set(line) { it.item.fontSize + (sizes.getValue(it) - it.item.fontSize) * part * share }.takeIf { row -> row.maxOf { it.right } <= limit + 0.1f }
            }
            val down = row.maxOf { word -> done.maxOfOrNull { distanceMissing(it, word) } ?: 0f }
            val shift = if (rule != null && down > 0f) ceil(down / rule - 0.02f) * rule else down
            row.mapTo(done) { Placed(it.word, it.size, it.x, it.baseline + shift) }
        }
        return done
    }

    /** Sets a line from the left on. Spaces grow with the words, but a new column begins where it was. */
    private fun set(line: List<Word>, size: (Word) -> Float): List<Placed> {
        val row = mutableListOf<Placed>()
        for (word in line) {
            val item = word.item
            val now = size(word)
            val before = row.lastOrNull()
            val gap = item.x - (before?.word?.right ?: 0f)
            val x = when {
                before == null -> item.x
                gap > COLUMN * maxOf(item.fontSize, before.word.item.fontSize) -> maxOf(item.x, before.right + 0.3f * now)
                else -> before.right + gap * now / item.fontSize
            }
            row += Placed(word, now, x, item.baselineY)
        }
        return row
    }

    /** How far a word has to move down to keep clear of one above it. Lines that were too close already stay about as close. */
    private fun distanceMissing(above: Placed, word: Placed): Float {
        if (above.x >= word.right || word.x >= above.right) return 0f
        val was = word.word.item.baselineY - above.word.item.baselineY
        if (was <= 0f) return 0f
        // Where a "g" meets an "h", a slight touch does no harm.
        val clear = 0.92f * (above.word.bottom * above.size - word.word.top * word.size)
        return (above.baseline + minOf(clear, was * maxOf(above.growth, word.growth, 1f)) - word.baseline).coerceAtLeast(0f)
    }

    /** Up to where a line can grow: the edge of the page, or text on another line that stands next to it. */
    private fun rightLimit(line: List<Word>): Float {
        val right = line.maxOf { it.right }
        val item = line.first().item
        val next = words.filter { other ->
            other.item.x >= right && other !in line && abs(other.item.baselineY - item.baselineY) < 0.7f * maxOf(other.item.fontSize, item.fontSize)
        }.minOfOrNull { it.item.x - 0.3f * item.fontSize }
        return maxOf(right, minOf(pageWidth - TextSizing.PAGE_EDGE, next ?: pageWidth))
    }

    private companion object {
        /** A gap this wide, as a share of the text size, separates columns. */
        const val COLUMN = 1.2f
    }
}
