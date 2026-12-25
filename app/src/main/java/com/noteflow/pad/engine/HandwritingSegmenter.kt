package com.noteflow.pad.engine

import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import kotlin.math.abs
import kotlin.math.hypot

/** Finds the rows and words in handwriting. Every group of strokes comes back in the order it was written, as the reader needs it. */
internal object HandwritingSegmenter {
    private class Trace(val stroke: InkStroke, val order: Int, val box: FloatRect)

    private fun traces(ink: List<InkStroke>) = ink.inPenOrder().mapIndexed { index, stroke -> Trace(stroke, index, stroke.rawBounds()) }
        .filterNot { it.box.isEmpty }

    private fun List<Trace>.ink() = sortedBy { it.order }.map { it.stroke }

    private fun List<Trace>.height(): Float {
        val heights = map { it.box.height }.filter { it > 0f }.sorted()
        return heights.getOrNull(heights.size * 4 / 5)?.coerceAtLeast(1f) ?: 1f
    }

    /** A dot, a comma or a crossbar. Small words that are written in one stroke are as flat, but not as straight. */
    private fun Trace.isMark(h: Float): Boolean {
        val flat = (box.height < h * 0.32f && box.width < h * 1.45f) ||
            (box.width < h * 3f && box.height < h * 0.45f && box.height < box.width * 0.42f)
        return flat && (box.width < h * 0.32f || stroke.isStraight(h))
    }

    private fun InkStroke.isStraight(h: Float): Boolean {
        var length = 0f
        var from = points.first()
        for ((i, p) in points.withIndex()) {
            val step = hypot(p.x - from.x, p.y - from.y)
            // Trembling adds length too.
            if (step < 0.08f * h && i < points.lastIndex) continue
            length += step
            from = p
        }
        val box = rawBounds()
        return length <= 1.3f * hypot(box.width, box.height)
    }

    private fun distanceX(a: FloatRect, b: FloatRect) = maxOf(a.left - b.right, b.left - a.right, 0f)

    /** The height at which these strokes stand, in the middle of the letters. */
    private fun List<Trace>.level(): Float = map { it.box.centerY }.sorted()[size / 2]

    /**
     * Splits ink into rows by following the pen, which goes on to the right along a row and jumps back to start the next.
     *
     * Positions alone do not tell rows apart. Messy ones climb, sag, change in size and run into each other.
     */
    fun lines(strokes: List<InkStroke>): List<List<InkStroke>> {
        val all = traces(strokes)
        val height = all.height()
        val (marks, bodies) = all.partition { it.isMark(height) }.let { (m, b) -> if (b.isEmpty()) b to m else m to b }
        val runs = mutableListOf<MutableList<Trace>>()
        for (trace in bodies) {
            if (runs.lastOrNull()?.isFollowedBy(trace, height) == true) runs.last() += trace else runs += mutableListOf(trace)
        }
        val rows = rowsOf(runs, height).map { it.toMutableList() }.toMutableList()
        attachMarks(rows, marks, all.maxOfOrNull { it.box.height }?.coerceIn(height, height * 1.5f) ?: height)
        return rows.sortedBy { it.level() }.map { it.ink() }
    }

    /** Whether the pen went on with the same row: to the right, or a little back to finish a letter. */
    private fun List<Trace>.isFollowedBy(next: Trace, height: Float): Boolean {
        val last = last().box
        val box = next.box
        // Letters of a title may differ in height by more than small print is tall.
        val heights = (takeLast(3) + next).map { it.box.height }.sorted()
        val h = heights[heights.size - 2].coerceIn(height, 3f * height)
        val drop = (box.centerY - takeLast(3).level()) / h
        val gap = (box.left - takeLast(4).maxOf { it.box.right }) / h
        if (gap >= -0.4f) return gap <= WIDEST_GAP && drop in -1.5f..1.25f
        // Two tall letters right below each other are the start of a list.
        val isBelow = box.top >= last.bottom - 0.1f * h && minOf(last.height, box.height) >= 0.65f * h
        // The bar of a "T" may start far to the left of its stem.
        val back = if (box.right >= last.left) 2f else 1.1f
        return box.left >= last.left - back * h && drop in -1.2f..1.05f && !isBelow
    }

    /**
     * The strokes of [unread] that are the start of [next]. They were no word by themselves, for a stem or a bar means
     * nothing until the rest of the letter is there.
     */
    fun startOf(next: List<InkStroke>, unread: List<InkStroke>): List<InkStroke> {
        val new = traces(next)
        val old = traces(unread)
        if (new.isEmpty() || old.isEmpty() || old.size > 3) return emptyList()
        val first = new.first()
        val last = old.last().stroke
        val height = (old + new).height()
        val start = FloatRect.unionAll(old.map { it.box })
        val isNear = distanceX(first.box, start) <= 0.6f * height &&
            maxOf(first.box.top - start.bottom, start.top - first.box.bottom) <= 0.5f * height
        val isPartOfLetter = start.width <= 2.5f * height && start.height <= 2f * height
        val isSamePen = last.colorArgb == first.stroke.colorArgb && last.groupId == first.stroke.groupId
        val isSoon = first.stroke.createdAt - last.createdAt <= 20_000L
        return if (isNear && isPartOfLetter && isSamePen && isSoon && first.box.right >= start.left) old.ink() else emptyList()
    }

    /**
     * How far the pen went up or down when it went on from [last] to [next] after a pause, as a multiple of the height
     * of the writing. Null when it did not go on with that row.
     */
    fun step(last: List<InkStroke>, next: List<InkStroke>): Float? {
        val old = traces(last)
        val new = traces(next)
        val height = (old + new).height()
        fun List<Trace>.bodies() = filterNot { it.isMark(height) }.ifEmpty { this }
        val a = old.bodies()
        val b = new.bodies()
        if (a.isEmpty() || b.isEmpty()) return null
        val gap = (b.first().box.left - a.maxOf { it.box.right }) / height
        if (gap < -0.4f || gap > WIDEST_GAP) return null
        return ((b.take(3).level() - a.takeLast(3).level()) / height).takeIf { it in -1f..1f || a.isFollowedBy(b.first(), height) }
    }

    /** Puts runs together that stand on one row, such as a word that was added later. The best match goes first. */
    private fun rowsOf(runs: List<List<Trace>>, height: Float): List<List<Trace>> {
        class Match(val a: List<Trace>, val b: List<Trace>, val misfit: Float)

        val rows = runs.toMutableList()
        fun matches(run: List<Trace>, others: List<List<Trace>>) =
            others.map { Match(it, run, misfit(it, run, height)) }.filter { it.misfit < 1f }

        val open = rows.flatMapIndexed { i, run -> matches(run, rows.subList(0, i)) }.toMutableList()
        while (open.isNotEmpty()) {
            val best = open.minBy { it.misfit }
            rows.removeAll { it === best.a || it === best.b }
            open.removeAll { it.a === best.a || it.a === best.b || it.b === best.a || it.b === best.b }
            val row = (best.a + best.b).sortedBy { it.order }
            open += matches(row, rows)
            rows += row
        }
        return rows
    }

    /** How badly two runs fit on one row. From 1 on, they do not. */
    private fun misfit(one: List<Trace>, other: List<Trace>, height: Float): Float {
        val (a, b) = if (one.minOf { it.box.left } <= other.minOf { it.box.left }) one to other else other to one
        val h = maxOf(a.height(), b.height()).coerceIn(height, 3f * height)
        fun List<Trace>.width() = maxOf { it.box.right } - minOf { it.box.left }
        val gap = b.minOf { it.box.left } - a.maxOf { it.box.right }
        if (gap > WIDEST_GAP * h) return Float.POSITIVE_INFINITY
        if (-gap < h && -gap < 0.35f * minOf(a.width(), b.width())) {
            // They stand side by side. Compare the ends that face each other, since the row may climb.
            val end = a.sortedByDescending { it.box.right }.take(4).level()
            val start = b.sortedBy { it.box.left }.take(4).level()
            return abs(start - end) / h
        }
        val (short, long) = if (a.size < b.size) a to b else b to a
        val offsets = short.mapNotNull { trace ->
            long.filter { distanceX(it.box, trace.box) < 0.8f * h }
                .sortedBy { distanceX(it.box, trace.box) + 0.1f * abs(it.box.centerX - trace.box.centerX) }.take(4)
                .ifEmpty { null }?.let { trace.box.centerY - it.level() }
        }.sorted()
        if (offsets.isEmpty()) return Float.POSITIVE_INFINITY
        // A word that was fitted into a gap may stand a little off. Words right above other words are another row.
        val room = if (short.size <= 2) 0.6f else 0.7f - 0.5f * (short.coveredBy(long) / 0.6f).coerceAtMost(1f)
        return abs(offsets[offsets.size / 2]) / (room * h)
    }

    /** Share of the width of these letters that has others above, below or on it. */
    private fun List<Trace>.coveredBy(others: List<Trace>): Float {
        val spans = others.map { it.box }.sortedBy { it.left }
        var width = 0f
        var covered = 0f
        for (trace in this) {
            width += maxOf(trace.box.width, 1f)
            var from = trace.box.left
            for (span in spans) {
                val start = maxOf(span.left, from)
                val end = minOf(span.right, trace.box.right)
                if (end <= start) continue
                covered += end - start
                from = end
            }
        }
        return covered / width
    }

    /**
     * Gives dots, commas and crossbars to the letters they belong to. They do not bridge gaps.
     * A stem below a dot is preferred to a descender above it, and so is the word that the pen has just been at.
     */
    private fun attachMarks(groups: MutableList<MutableList<Trace>>, marks: List<Trace>, height: Float) {
        class Anchor(val trace: Trace, val group: MutableList<Trace>, val start: Int)

        val anchors = groups.flatMap { group ->
            val start = group.minOf { it.order }
            group.map { Anchor(it, group, start) }
        }.sortedBy { it.trace.order }
        fun near(a: FloatRect, b: FloatRect) = maxOf(distanceX(a, b), a.top - b.bottom, b.top - a.bottom) / height
        for (mark in marks) {
            val b = mark.box
            val before = anchors.lastOrNull { it.trace.order < mark.order }?.takeIf { near(b, it.trace.box) < 1f }?.group
            val after = anchors.firstOrNull { it.trace.order > mark.order }?.takeIf { near(b, it.trace.box) < 0.4f }?.group
            var best: MutableList<Trace>? = null
            var bestScore = Float.POSITIVE_INFINITY
            for (anchor in anchors) {
                val stroke = anchor.trace.stroke
                if (mark.stroke.colorArgb != stroke.colorArgb || mark.stroke.groupId != stroke.groupId) continue
                val a = anchor.trace.box
                val h = maxOf(a.height, height)
                val dx = distanceX(b, a)
                val dy = b.centerY - a.centerY
                // The dot of a "?" is further down than anything else that belongs to a letter.
                val isDotBelow = anchor.trace.order == mark.order - 1 && dx <= 0.35f * h && maxOf(b.width, b.height) <= 0.32f * h
                if (dx > h * 1.15f || dy !in -2.2f * h..(if (isDotBelow) 1.6f else 1.12f) * h) continue
                var score = dx + 0.15f * abs(b.centerX - a.centerX).coerceAtMost(h) + 0.35f * abs(dy + 0.32f * h)
                if (anchor.group === before) score -= 0.6f * h
                // Nobody dots an "i" before it is there. Only the bar of a "T" or an "E" may come first.
                if (anchor.start > mark.order) score += if (anchor.group === after) 0.3f * h else h
                if (score < bestScore) {
                    bestScore = score
                    best = anchor.group
                }
            }
            if (best == null) groups.add(mutableListOf(mark)) else best.add(mark)
        }
    }

    /** Finds dots and crossbars that were added to a word after it was converted, before the next new word can take them. */
    fun delayedMarks(
        strokes: List<InkStroke>,
        existing: List<BeautifiedTextItem>,
        fontId: String,
        now: Long,
    ): Map<String, List<InkStroke>> {
        class Word(val item: BeautifiedTextItem, val ink: FloatRect) {
            val letters = item.sourceStrokes.map { it.rawBounds() }

            private val tall: Float = traces(item.sourceStrokes).height()

            // A dot far above its letter makes a word look taller than it is written.
            val height: Float = maxOf(item.inkHeight, ink.height).coerceIn(1f, 1.3f * tall)

            // Next to a letter with a long tail, the small letters of a new word would be low enough for a mark.
            private val lowest = letters.map { it.height }.filter { it > 0.3f * tall }.sorted().let { it.getOrNull((it.size - 1) / 2) } ?: tall

            fun distance(mark: FloatRect) = letters.minOf { distanceX(it, mark) }

            /** How far behind the word a mark may stand. A quick hand leaves the dot of its last "i" a good way off. */
            fun reach(mark: FloatRect): Float {
                val isDot = maxOf(mark.width, mark.height) <= 0.25f * height && ink.bottom - mark.centerY >= 0.5f * tall
                return height * if (isDot && mark.centerX > ink.right) 0.7f else 0.15f
            }

            fun isMarkedBy(stroke: InkStroke, box: FloatRect) =
                item.colorArgb == stroke.colorArgb && item.groupId == stroke.groupId &&
                    box.height < minOf(0.32f * height, 0.8f * lowest) && box.width < 1.35f * height &&
                    box.centerX in (ink.left - height * 0.15f)..(ink.right + reach(box)) &&
                    box.centerY in (ink.top - height * 0.85f)..(ink.bottom - height * 0.15f)
        }

        val recent = existing.filter {
            now - it.createdAt <= 12_000L && it.fontId == fontId && it.sourceStrokes.isNotEmpty() &&
                it.eraserPaths.isEmpty() && it.text.none(Char::isWhitespace)
        }.map { Word(it, FloatRect.unionAll(it.sourceStrokes.map { s -> s.rawBounds() })) }
            // Leave out words that were moved or pasted away from their ink. The typed baseline may have snapped to a rule.
            .filter {
                val snap = 1.5f * maxOf(it.item.fontSize, it.ink.height, PageRenderer.RULED_SPACING * 0.84f)
                abs(it.ink.right - it.item.inkRightX) <= 1f && abs(it.ink.bottom - it.item.baselineY) <= snap
            }
        if (recent.isEmpty()) return emptyMap()
        val all = traces(strokes)
        // Next to large writing, small letters are no higher than its marks. So the new ink is compared with itself as well.
        val size = all.height()
        val delayed = mutableMapOf<String, MutableList<InkStroke>>()
        for (trace in all) {
            val box = trace.box
            val word = recent.filter { it.isMarkedBy(trace.stroke, box) }
                .minByOrNull { it.distance(box) + 0.35f * abs(box.centerY - it.ink.top) } ?: continue
            val h = word.height
            val dx = word.distance(box)
            fun isLetter(it: Trace) = size > 0.16f * h && it.box.height > 0.3f * size && it.box.width < 2.5f * it.box.height
            if (dx > maxOf(0.3f * h, word.reach(box)) || all.any { other ->
                // What comes after new letters belongs to them, even above ink that was there before.
                val near = if (other.order < trace.order) maxOf(dx, 1.2f * minOf(h, size)) else dx
                other !== trace && (other.box.height > 0.32f * h || isLetter(other)) &&
                    abs(other.box.centerY - box.centerY) <= 1.45f * h &&
                    distanceX(other.box, box) <= near + 0.08f * h
            }) continue
            // Letters stand side by side.
            if (isLetter(trace) && all.any { other ->
                other !== trace && isLetter(other) && distanceX(other.box, box) <= 0.5f * size &&
                    minOf(other.box.bottom, box.bottom) - maxOf(other.box.top, box.top) >= 0.5f * minOf(other.box.height, box.height)
            }) continue
            delayed.getOrPut(word.item.id) { mutableListOf() }.add(trace.stroke)
        }
        return delayed
    }

    /** Ink that belongs together, and which of the words it was read as. Null when the ink has to be read by itself. */
    class Word(val tokens: IntRange?, val ink: List<InkStroke>)

    /**
     * Divides a row between the words it was read as.
     *
     * Words end at wide gaps, and take about as much room as their letters need. Both hints are needed: messy writing
     * has gaps inside words that are wider than its spaces.
     *
     * @param earlier ink on the row from before the writer paused.
     */
    fun assign(line: List<InkStroke>, tokens: List<String>, earlier: Earlier? = null): List<Word> {
        val all = upright(line)
        val height = all.height()
        val (marks, bodies) = all.partition { it.isMark(height) }.let { (m, b) -> if (b.isEmpty()) b to m else m to b }
        if (bodies.isEmpty()) return listOf(Word(tokens.indices, line))

        // New ink follows the old, even where it reaches into the last letter.
        val row = bodies.sortedWith(compareBy({ earlier != null && it.stroke.id !in earlier.ids }, { it.box.left }))
        val pause = if (earlier == null) 0 else row.count { it.stroke.id in earlier.ids }
        val boxes = row.map { it.box }
        val division = if (earlier == null || tokens.size == 1 || pause !in 1 until row.size) divide(boxes, tokens, height)
        else {
            val inside = divide(boxes, tokens, height, pause, inside = true)
            val between = divide(boxes, tokens, height, pause, inside = false)
            if (between.cost - inside.cost <= earlier.hint(tokens.first())) between else inside
        }
        val groups = division.strokes.map { row.slice(it).toMutableList() }.toMutableList()
        attachMarks(groups, marks, height)
        return groups.zip(division.tokens).flatMap { (group, range) -> parted(group, range, height) }
    }

    /** The strokes of a level row with upright letters. */
    private fun upright(line: List<InkStroke>): List<Trace> {
        val straight = InkLine.of(line).levelled().upright().strokes
        return line.inPenOrder().mapIndexed { i, stroke ->
            val points = straight[i]
            Trace(stroke, i, FloatRect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y }))
        }
    }

    /** The [strokes] of letters from left to right, without dots and crossbars, and their [boxes] when the letters stand upright. */
    class Letters(private val strokes: List<InkStroke>, val boxes: List<FloatRect>, private val marks: List<FloatRect>, private val height: Float) {
        /** How wide the gap in front of each of these [words] is, but not the first, as a multiple of the height of a tall letter. Null where a word starts within a stroke. */
        fun gaps(words: List<String>): List<Float?> {
            if (boxes.isEmpty()) return List(words.size - 1) { null }
            val division = divide(boxes, words, height)
            val right = boxes.map { it.right }.runningReduce(::maxOf)
            val starts = division.tokens.zip(division.strokes).associate { (words, strokes) -> words.first to strokes.first }
            return List(words.size - 1) { i -> starts[i + 1]?.let { (boxes[it].left - right[it - 1]) / height } }
        }

        /**
         * How one of the words stands next to the others, as multiples of the height of a tall letter.
         *
         * @param gap the narrowest gap around it.
         * @param innerGap the widest gap between the letters of the word next to it, and [lastGap] the one before its last letter.
         * @param rise how far it reaches above the small letters of that word, as a multiple of their height, and [drop] how far below them.
         * @param isDotted whether there is a dot below it, as in "?" and "!".
         * @param shapes how many shapes it has side by side.
         */
        class Part(val ink: List<InkStroke>, val gap: Float, val innerGap: Float, val lastGap: Float, val rise: Float, val drop: Float, val isDotted: Boolean, val shapes: Int)

        /** The word number [at], or null where it does not start with a stroke of its own. */
        fun part(words: List<String>, at: Int): Part? {
            if (boxes.isEmpty()) return null
            val division = divide(boxes, words, height)
            val i = division.tokens.indexOfFirst { it.first == at && it.last == at }.takeIf { it >= 0 } ?: return null
            val own = division.strokes[i]
            val ink = strokes.slice(own)
            val beside = boxes.slice(division.strokes.getOrNull(i - 1) ?: division.strokes.getOrNull(i + 1) ?: return Part(ink, 1f, 0f, 0f, 0f, 0f, false, 1))
            val before = boxes.take(own.first).maxOfOrNull { it.right }
            val behind = boxes.drop(own.last + 1).minOfOrNull { it.left }
            val box = FloatRect.unionAll(boxes.slice(own))
            val gap = minOf(if (before == null) 1f else (box.left - before) / height, if (behind == null) 1f else (behind - box.right) / height)
            fun gapsIn(row: List<FloatRect>): List<Float> {
                val right = row.map { it.right }.runningReduce(::maxOf)
                return (1 until row.size).map { (row[it].left - right[it - 1]) / height }
            }
            val gaps = gapsIn(beside)
            val letters = beside.filter { it.height > 0.3f * height }.ifEmpty { beside }.sortedBy { it.height }
            val small = letters[(letters.size - 1) * 3 / 10].height
            val level = letters.filter { it.height <= 1.3f * small }
            fun middle(edges: List<Float>) = edges.sorted()[edges.size / 2]
            val isDotted = marks.any { it.top > box.bottom - 0.2f * box.height && it.width < 0.3f * height && it.centerX in box.left - 0.2f * height..box.right + 0.2f * height }
            return Part(ink, gap, maxOf(gaps.maxOrNull() ?: 0f, 0f), gaps.lastOrNull() ?: 0f, (middle(level.map { it.top }) - box.top) / small, (box.bottom - middle(level.map { it.bottom })) / small, isDotted, 1 + gapsIn(boxes.slice(own)).count { it > 0.04f })
        }
    }

    fun letters(line: List<InkStroke>): Letters {
        val all = upright(line)
        val height = all.height()
        val letters = all.filterNot { it.isMark(height) }.ifEmpty { all }.sortedBy { it.box.left }
        return Letters(letters.map { it.stroke }, letters.map { it.box }, (all - letters.toSet()).map { it.box }, height)
    }

    /** Ink from before a pause, and the word that it was read as. */
    class Earlier(val ids: Set<String>, val text: String) {
        /**
         * How much worse the words may fit when the pause is taken for a space. People like to pause between words.
         * When the row starts with the same word as before, it very likely was one, and when that word has grown, it was not.
         */
        fun hint(first: String): Float {
            val old = text.filter { it.isLetterOrDigit() }
            val new = first.filter { it.isLetterOrDigit() }
            return when {
                new.equals(old, ignoreCase = true) -> 0.9f
                new.startsWith(old, ignoreCase = true) -> -0.6f
                else -> -0.3f
            }
        }
    }

    private class Division(val cost: Float, val strokes: List<IntRange>, val tokens: List<IntRange>)

    /** The cheapest way to give all strokes to all words, both from left to right. A word may be known to end, or not to end, at [pause]. */
    private fun divide(row: List<FloatRect>, tokens: List<String>, height: Float, pause: Int = 0, inside: Boolean = false): Division {
        val left = row.map { it.left }
        val right = row.map { it.right }.runningReduce(::maxOf)
        // How wide each word would be if the row was written evenly.
        val letters = tokens.map { token -> token.sumOf { widthOf(it).toDouble() }.toFloat() }
        val unit = (right.last() - left.min()) / (letters.sum() + SPACE_WIDTH * tokens.lastIndex).coerceAtLeast(0.5f)

        // Digits are not joined, so a number has as many shapes side by side as it has digits.
        val digits = tokens.map { token -> token.length.takeIf { token.all(Char::isDigit) } }
        fun shapes(from: Int, to: Int) = 1 + (from + 1 until to).count { left[it] > right[it - 1] - 0.04f * height }

        // cost[t][s] is for giving the first s strokes to the first t words.
        val cost = Array(tokens.size + 1) { FloatArray(row.size + 1) { Float.POSITIVE_INFINITY } }
        val from = Array(tokens.size + 1) { arrayOfNulls<Pair<Int, Int>>(row.size + 1) }
        cost[0][0] = 0f
        for (t in 1..tokens.size) for (s in 1..row.size) for (t0 in 0 until t) for (s0 in 0 until s) {
            if (cost[t0][s0].isInfinite() || if (inside) s == pause else pause in s0 + 1 until s) continue
            val wanted = (letters.subList(t0, t).sum() + SPACE_WIDTH * (t - t0 - 1)) * unit
            val gap = if (s0 == 0) 0f else (left[s0] - right[s0 - 1]) / height
            val c = cost[t0][s0] + 0.45f * abs(right[s - 1] - left[s0] - wanted) / height - 1.3f * minOf(gap, 0.8f) +
                // Only words that are written in one stroke cannot be told apart.
                1.6f * (t - t0 - 1) +
                (if (t - t0 == 1) digits[t0]?.let { 0.7f * abs(shapes(s0, s) - it) } ?: 0f else 0f)
            if (c < cost[t][s]) {
                cost[t][s] = c
                from[t][s] = t0 to s0
            }
        }
        val strokes = mutableListOf<IntRange>()
        val words = mutableListOf<IntRange>()
        var t = tokens.size
        var s = row.size
        while (t > 0) {
            val (t0, s0) = from[t][s]!!
            strokes.add(0, s0 until s)
            words.add(0, t0 until t)
            t = t0
            s = s0
        }
        return Division(cost[tokens.size][row.size], strokes, words)
    }

    /** Ink in another color, in another frame or in another column is never the same word, whatever it was read as. */
    private fun parted(group: List<Trace>, tokens: IntRange, height: Float): List<Word> {
        val parts = mutableListOf<MutableList<Trace>>()
        var edge = 0f
        for (trace in group.sortedBy { it.box.left }) {
            val last = parts.lastOrNull()?.last()?.stroke
            val same = last != null && last.colorArgb == trace.stroke.colorArgb && last.groupId == trace.stroke.groupId &&
                trace.box.left - edge <= 1.8f * height
            if (same) parts.last().add(trace) else parts.add(mutableListOf(trace))
            edge = if (same) maxOf(edge, trace.box.right) else trace.box.right
        }
        return parts.map { Word(tokens.takeIf { parts.size == 1 }, it.ink()) }
    }

    private const val SPACE_WIDTH = 1.44f

    /** The widest gap within a row, as a multiple of the height of the writing. */
    private const val WIDEST_GAP = 4f

    /** Width of a letter, compared with an "a". */
    private fun widthOf(letter: Char): Float = when {
        letter in "ijlI1.,;:!'|()-" -> 0.5f
        letter in "frtsc\"" -> 0.75f
        letter in "mwMW" -> 1.5f
        letter.isUpperCase() -> 1.25f
        else -> 1f
    }
}
