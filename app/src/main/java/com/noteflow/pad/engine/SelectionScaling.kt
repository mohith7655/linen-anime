package com.noteflow.pad.engine

import android.content.Context
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.PageContent
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Makes some of the text on a page larger or smaller, over and over while its corner is dragged. All other text keeps its size.
 *
 * The first line stays on its baseline, and every line begins where it was. Words behind on the same line make room as far as
 * the page allows. Lines below come along in proportion, and on ruled paper they go from rule to rule.
 */
class SelectionScaling(
    private val context: Context, private val page: PageContent, private val ids: Set<String>,
    private val pageWidth: Float, private val pageHeight: Float, private val rule: Float?,
) {
    /** A word as it is, with its measures at size 1. */
    private class Word(val item: BeautifiedTextItem, val isChosen: Boolean, val width: Float, val below: Float) {
        val right = item.x + width * item.fontSize
    }

    private class Placed(val word: Word, val size: Float, val x: Float, val baseline: Float, width: Float = word.width * size) {
        val right = x + width
        val bottom = baseline + word.below * size
    }

    /** The lines that some of it is on, from top to bottom, with all their words. */
    private val lines: List<List<Word>> = buildList {
        val texts = page.texts.filter { it.text.isNotBlank() }.toMutableList()
        while (true) {
            val first = texts.filter { it.id in ids }.minByOrNull { it.baselineY } ?: break
            val line = texts.filter { it === first || it.groupId == first.groupId && Picking.isLevel(it, first) }
            texts.removeAll { word -> line.any { it === word } }
            add(line.sortedBy { it.x }.map { item ->
                val bounds = PageRenderer.textBounds(context, item)
                Word(item, item.id in ids, bounds.width / item.fontSize, (bounds.bottom - item.baselineY) / item.fontSize)
            })
        }
    }
    private val chosen = lines.flatten().filter { it.isChosen }

    /** How tall the capitals are in most of it. */
    val capHeight: Float = TextSizing.usualCapHeight(context, chosen.map { it.item })

    /** The page with this text [factor] times as large, as far as there is room for that. */
    fun by(factor: Float): PageContent = to { word ->
        val size = word.item.fontSize
        (size * factor).coerceIn(minOf(TextSizing.MIN, size), maxOf(TextSizing.MAX, size))
    }

    /** The page with capitals of this height in most of this text. */
    fun at(capHeight: Float): PageContent = by(capHeight / this.capHeight)

    /** The page with this text in its default size: as large as it was written, or the ordinary size for what was typed. */
    fun standard(): PageContent = writtenOr { TextSizing.defaultSize(context, it.item.fontId) }

    /** The page with this text as large as it was written. What was typed keeps its size. */
    fun asWritten(): PageContent = writtenOr { it.item.fontSize }

    private fun writtenOr(typed: (Word) -> Float): PageContent {
        fun wasWritten(item: BeautifiedTextItem) = item.sourceStrokes.isNotEmpty() && item.inkHeight > 0f
        val fontId = chosen.firstOrNull { wasWritten(it.item) }?.item?.fontId ?: return to(typed)
        // Text that is still as it was converted. What was written as large as that gets the same size again.
        val others = page.texts.filter { it.id !in ids && it.createdAt != 0L && wasWritten(it) }
        val near = mutableSetOf<BeautifiedTextItem>()
        val rows = lines.map { line ->
            val written = line.filter { it.isChosen && wasWritten(it.item) }.mapNotNull { TextSizing.writtenAs(it.item) }
            val measured = TextSizing.measure(context, fontId, written)
            val beside = others.filter { other -> line.any { it.item === other } }
            val left = line.minOf { it.item.x }
            val right = line.maxOf { it.right }
            near += beside + others.filter { other ->
                val reach = BeautifyEngine.BLOCK_DISTANCE * maxOf(measured?.size ?: 0f, other.fontSize)
                abs(other.baselineY - line.first().item.baselineY) <= reach && other.x < right && PageRenderer.textBounds(context, other).right > left
            }
            TextSizing.NewRow(measured?.size, written.sumOf { it.weight }, follows = beside.firstOrNull()?.fontSize, tall = measured?.tall)
        }
        fun used(texts: List<BeautifiedTextItem>) = TextSizing.usedSizes(context, fontId, texts) { false }
        val sizes = TextSizing.settle(rows, used(near.toList()) + used(others - near).map { it.elsewhere() }).rows
        val sizeOf = lines.zip(sizes).flatMap { (line, size) -> line.map { it to size } }.toMap()
        return to { word -> sizeOf[word]?.takeIf { wasWritten(word.item) } ?: typed(word) }
    }

    private fun to(target: (Word) -> Float): PageContent {
        if (chosen.isEmpty()) return page
        fun part(share: Float, isFinal: Boolean = false) = place(isFinal) { it.item.fontSize + (target(it) - it.item.fontSize) * share }
        var most = 1f
        if (!fits(part(1f))) {
            var tooMuch = 1f
            most = 0f
            repeat(9) {
                val share = (most + tooMuch) / 2f
                if (fits(part(share))) most = share else tooMuch = share
            }
        }
        val changed = mutableMapOf<String, BeautifiedTextItem>()
        for (p in part(most, isFinal = true)) {
            val was = p.word.item
            val hasMoved = abs(p.x - was.x) > 0.02f || abs(p.baseline - was.baselineY) > 0.02f
            val growth = p.size / was.fontSize
            if (p.word.isChosen && (growth != 1f || hasMoved)) {
                changed[was.id] = TextSizing.finalized(was.copy(fontSize = p.size, x = p.x, baselineY = p.baseline), was, growth, growth)
            } else if (hasMoved) {
                changed[was.id] = was.moved(p.x - was.x, p.baseline - was.baselineY)
            }
        }
        return with(TextSizing) { page.withTexts(context, changed) }
    }

    /** What is off the page already may stay there, but not get further away. */
    private fun fits(all: List<Placed>) = all.all { p ->
        val was = p.word.item
        !p.word.isChosen || p.right <= maxOf(pageWidth - TextSizing.PAGE_EDGE, p.word.right) + 0.1f &&
            p.bottom <= maxOf(pageHeight, was.baselineY + p.word.below * was.fontSize) + 0.1f
    }

    /** @param isFinal whether to measure the words in their new size. Letters do not get wider quite as evenly as they get taller. */
    private fun place(isFinal: Boolean, size: (Word) -> Float): List<Placed> {
        val done = mutableListOf<Placed>()
        var above: Placed? = null
        for (line in lines) {
            val tallest = line.filter { it.isChosen }.maxBy { it.item.fontSize }
            val now = line.filter { it.isChosen }.maxOf(size)
            val down = distanceDown(tallest, now, above)
            above = Placed(tallest, now, tallest.item.x, tallest.item.baselineY + down)

            // What only makes room never leaves the page for that.
            val free = (pageWidth - TextSizing.PAGE_EDGE - line.maxOf { it.right }).coerceAtLeast(0f)
            var before: Placed? = null
            for (word in line) {
                val item = word.item
                val own = if (word.isChosen) size(word) else item.fontSize
                val x = before?.let { b ->
                    val gap = item.x - b.word.right
                    when {
                        gap > Picking.COLUMN * maxOf(item.fontSize, b.word.item.fontSize) -> maxOf(item.x, b.right + 0.3f * own)
                        word.isChosen && b.word.isChosen -> b.right + gap * own / item.fontSize
                        else -> b.right + gap
                    }
                } ?: item.x
                val width = if (isFinal) PageRenderer.textBounds(context, item.copy(fontSize = own)).width else word.width * own
                before = Placed(word, own, if (word.isChosen) x else minOf(x, item.x + free), item.baselineY + down, width)
                done += before
            }
        }
        return done
    }

    /** How far a line moves down when its text gets the size [now], below the line [above] or else below the top of the page. */
    private fun distanceDown(word: Word, now: Float, above: Placed?): Float {
        val item = word.item
        if (above == null) {
            val top = TextSizing.letters(context, item.fontId, "h").top
            val missing = minOf(PAGE_TOP, item.baselineY + top * item.fontSize) - (item.baselineY + top * now)
            return if (missing <= 0.1f) 0f else if (rule == null) missing else ceil(missing / rule) * rule
        }
        val gap = item.baselineY - above.word.item.baselineY
        val moved = above.baseline - above.word.item.baselineY
        // The space before a line grows with it. What it has on top of that, as between paragraphs, stays the same.
        if (rule == null) return moved + minOf(gap / item.fontSize, 1.25f) * (now - item.fontSize)
        val clear = minOf(TextSizing.lineDistance(context, item.fontId, now, above.size), gap * maxOf(now / item.fontSize, 1f))
        return ceil((moved + clear - gap) / rule - 0.02f).coerceAtLeast(0f) * rule
    }

    private companion object {
        /** Free space above the letters of the first line. */
        const val PAGE_TOP = 6f
    }
}
