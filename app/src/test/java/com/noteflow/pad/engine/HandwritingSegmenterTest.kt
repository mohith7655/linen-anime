package com.noteflow.pad.engine

import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.StrokePoint
import com.noteflow.pad.model.TextEraserPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandwritingSegmenterTest {
    /** Shaped like an "n", so that it stands upright. */
    private fun stroke(id: String, x: Int, y: Int, width: Int, height: Int) = InkStroke(
        id = id, points = listOf(x to y, x to y + height, x + width to y + height / 2, x + width to y + height)
            .map { (px, py) -> StrokePoint(px.toFloat(), py.toFloat()) },
    )

    private fun rows(ink: List<InkStroke>) = HandwritingSegmenter.lines(ink).map { row -> row.map { it.id } }

    /** The words of a single row, given what it was read as. */
    private fun words(ink: List<InkStroke>, text: String, earlier: HandwritingSegmenter.Earlier? = null) =
        HandwritingSegmenter.assign(HandwritingSegmenter.lines(ink).single(), text.split(' '), earlier).map { word -> word.ink.map { it.id } }

    /** Letters that are 20 wide and 40 tall, side by side. */
    private fun letters(name: String, count: Int, x: Int, y: Int, climb: Int = 0) =
        List(count) { stroke("$name$it", x + it * 26, y - it * climb, 20, 40) }

    @Test fun delayedMarksStayWithBodiesAndPreservePenOrder() {
        val ink = listOf(
            stroke("h", 10, 90, 23, 50), stroke("i", 40, 109, 3, 31),
            stroke("t", 82, 96, 4, 44), stroke("o", 95, 108, 24, 32),
            stroke("bar", 73, 111, 23, 1), stroke("dot", 40, 94, 0, 0),
        )
        assertEquals(listOf(listOf("h", "i", "dot"), listOf("t", "o", "bar")), words(ink, "hi to"))
    }

    @Test fun twoRuledRowsAndLateDotDoNotCollapse() {
        val ink = listOf(
            stroke("upper", 10, 72, 90, 37), stroke("lower", 9, 128, 78, 37),
            stroke("i", 95, 135, 3, 30), stroke("dot", 95, 120, 0, 0),
        )
        assertEquals(listOf(listOf("upper"), listOf("lower", "i", "dot")), rows(ink))
    }

    @Test fun rowsThatClimbIntoEachOtherAreFollowedByThePen() {
        val first = letters("a", 20, x = 10, y = 300)
        val climbing = letters("b", 20, x = 10, y = 360, climb = 5)
        assertEquals("ends above the end of the first row", 265f, climbing.last().rawBounds().top, 0f)
        assertEquals(listOf(first, climbing).map { row -> row.map { it.id } }.toSet(), rows(first + climbing).toSet())
    }

    @Test fun aLongBarStaysWithItsLetterAboveSmallOnes() {
        val stem = InkStroke(id = "stem", points = listOf(StrokePoint(53f, 2f), StrokePoint(56f, 51f)))
        val bar = InkStroke(id = "bar", points = listOf(StrokePoint(20f, 0f), StrokePoint(50f, 16f), StrokePoint(81f, 4f)))
        val small = List(8) { stroke("$it", 60 + it * 38, 29, 30, 23) }
        assertEquals(listOf(listOf("stem", "bar") + small.map { it.id }), rows(listOf(stem, bar) + small))
    }

    @Test fun theStartOfALetterIsReadAgainWithTheRest() {
        fun line(id: String, x0: Int, y0: Int, x1: Int, y1: Int, at: Long = 1_000L, color: Long = 0L) = InkStroke(
            id = id, points = listOf(StrokePoint(x0.toFloat(), y0.toFloat()), StrokePoint(x1.toFloat(), y1.toFloat())), createdAt = at, colorArgb = color,
        )
        fun start(next: InkStroke, vararg unread: InkStroke) = HandwritingSegmenter.startOf(listOf(next), unread.toList()).map { it.id }

        val stem = line("stem", 100, 60, 100, 100)
        assertEquals("the bar of a T", listOf("stem"), start(line("bar", 80, 60, 120, 60, at = 4_000L), stem))
        assertEquals("the next letter", listOf("stem"), start(stroke("o", 112, 80, 20, 20).copy(createdAt = 4_000L, colorArgb = 0L), stem))
        assertEquals("another word", emptyList<String>(), start(line("far", 180, 60, 180, 100, at = 4_000L), stem))
        assertEquals("another row", emptyList<String>(), start(line("below", 100, 150, 100, 190, at = 4_000L), stem))
        assertEquals("much later", emptyList<String>(), start(line("bar", 80, 60, 120, 60, at = 40_000L), stem))
        assertEquals("another pen", emptyList<String>(), start(line("bar", 80, 60, 120, 60, at = 4_000L, color = 0xFFFF0000), stem))
        assertEquals("an arrow", emptyList<String>(), start(line("l", 230, 60, 230, 100, at = 4_000L), line("arrow", 60, 80, 220, 80)))
    }

    @Test fun aListHasOneRowForEachEntry() {
        val digits = List(6) { stroke("$it", 100 + it % 2 * 4, 100 + it * 52, 18, 40) }
        assertEquals(digits.map { listOf(it.id) }, rows(digits))
        val indented = letters("title", 2, x = 10, y = 100) + letters("entry", 4, x = 60, y = 160)
        assertEquals(2, rows(indented).size)
    }

    @Test fun aWordThatIsAddedLaterGoesToTheEndOfItsRow() {
        val first = letters("a", 4, x = 10, y = 100)
        val second = letters("b", 9, x = 10, y = 170)
        val added = letters("c", 3, x = 140, y = 104)
        assertEquals(listOf(first + added, second).map { row -> row.map { it.id } }, rows(first + second + added))
    }

    @Test fun afterAPauseThePenMayGoOnAStepHigherOrLower() {
        val last = letters("a", 4, x = 10, y = 100)
        assertEquals(0.9f, HandwritingSegmenter.step(last, letters("b", 4, x = 150, y = 136))!!, 0.01f)
        assertEquals(-0.9f, HandwritingSegmenter.step(last, letters("b", 4, x = 150, y = 64))!!, 0.01f)
        assertNull("the next row", HandwritingSegmenter.step(last, letters("b", 4, x = 10, y = 156)))
        assertNull("an indented row", HandwritingSegmenter.step(last, letters("b", 4, x = 130, y = 160)))
        assertNull("another column", HandwritingSegmenter.step(last, letters("b", 4, x = 400, y = 100)))
    }

    @Test fun aLargeTitleAndSmallPrintShareAPage() {
        val title = List(5) { stroke("T$it", 10 + it * 75, if (it % 2 == 0) 100 else 160, 60, if (it % 2 == 0) 120 else 60) }
        val small = List(4) { row -> List(12) { stroke("$row.$it", 10 + it * 26, 270 + row * 60, 20, 40) } }
        assertEquals((listOf(title) + small).map { row -> row.map { it.id } }, rows(title + small.flatten()))
    }

    @Test fun marksGoToTheRowThatWasJustWritten() {
        val upper = letters("u", 5, x = 10, y = 100)
        val dot = stroke("dot", 70, 147, 3, 3)
        val lower = letters("l", 5, x = 10, y = 160)
        assertEquals("a point below a letter", listOf(5 + 1, 5), rows(upper + dot + lower).map { it.size })
        assertEquals("the dot of an i", listOf(5, 5 + 1), rows(upper + lower + dot).map { it.size })
    }

    @Test fun slantedCursiveAndWidePrintScaleWithTheWriting() {
        for (s in listOf(1, 2, 5)) {
            val cursive = listOf(stroke("a", 10*s, 100*s, 92*s, 42*s), stroke("b", 129*s, 84*s, 73*s, 39*s))
            assertEquals(listOf(listOf("a"), listOf("b")), words(cursive, "some word"))
            val print = listOf(10, 45, 80, 115, 173, 208).mapIndexed { index, x ->
                stroke(index.toString(), x*s, (100 - index*5)*s, 19*s, 40*s)
            }
            assertEquals(listOf(listOf("0", "1", "2", "3"), listOf("4", "5")), words(print, "hope so"))
        }
    }

    @Test fun lateMarksGoToTheWordTheyWereWrittenOver() {
        val ink = stroke("ink", 90, 90, 70, 50)
        val word = BeautifiedTextItem(
            text = "hit", x = 90f, baselineY = 140f, sourceStrokes = listOf(ink), createdAt = 50_000,
            inkRightX = 160f, inkHeight = 50f, colorArgb = ink.colorArgb,
        )
        val far = word.copy(id = "far", sourceStrokes = listOf(stroke("far", 15, 90, 62, 50)), inkRightX = 77f)
        val dot = stroke("dot", 127, 91, 1, 1)
        val bar = stroke("bar", 143, 106, 24, 1)
        val next = stroke("next", 187, 90, 98, 50)
        fun delayed(ink: List<InkStroke>, vararg items: BeautifiedTextItem) =
            HandwritingSegmenter.delayedMarks(ink, items.toList(), word.fontId, 51_000)
        assertEquals(mapOf(word.id to listOf(dot, bar)), delayed(listOf(dot, bar, next), far, word))
        val snapped = word.copy(baselineY = 188f, fontSize = 42f)
        assertEquals("the typed word stands on the next rule", mapOf(word.id to listOf(dot)), delayed(listOf(dot), snapped))
        assertEquals("too late, or not the same word any more", emptyMap<String, List<InkStroke>>(), delayed(
            listOf(dot), word.copy(createdAt = 38_000), word.copy(sourceStrokes = emptyList()), word.copy(eraserPaths = listOf(TextEraserPath())),
            word.copy(groupId = "diagram"), word.copy(inkRightX = 170f), word.copy(colorArgb = 1L), word.copy(text = "hit it"),
        ))
    }

    @Test fun smallLettersNextToLargeOnesAreNoMarks() {
        val ink = stroke("ink", 90, 60, 160, 160)
        val word = BeautifiedTextItem(
            text = "Hi", x = 90f, baselineY = 220f, sourceStrokes = listOf(ink), createdAt = 50_000, inkRightX = 250f, inkHeight = 160f, colorArgb = ink.colorArgb,
        )
        fun delayed(vararg new: InkStroke) = HandwritingSegmenter.delayedMarks(new.toList(), listOf(word), word.fontId, 51_000)
        val small = List(4) { stroke("small$it", 150 + it * 26, 70, 20, 34) }
        assertEquals("a word on its own", emptyMap<String, List<InkStroke>>(), delayed(*small.toTypedArray()))
        val dot = stroke("dot", 170, 40, 6, 6)
        assertEquals(mapOf(word.id to listOf(dot)), delayed(dot))
    }

    @Test fun aNewWordAboveAnEarlierOneKeepsItsStrokes() {
        val dot = stroke("dot", 243, 771, 4, 2)
        val jun = listOf(stroke("j", 258, 815, 23, 88), dot, stroke("u", 285, 818, 40, 37), stroke("n", 345, 820, 27, 36))
        val word = BeautifiedTextItem(
            text = "jun", x = 243f, baselineY = 856f, sourceStrokes = jun, createdAt = 50_000, inkRightX = 372f, inkHeight = 131f, colorArgb = dot.colorArgb,
        )
        fun delayed(vararg new: InkStroke) = HandwritingSegmenter.delayedMarks(new.toList(), listOf(word), word.fontId, 51_000)[word.id].orEmpty().map { it.id }
        val fe = arrayOf(stroke("stem", 358, 722, 12, 36), stroke("top", 349, 722, 48, 10), stroke("bar", 369, 733, 31, 5), stroke("e", 397, 738, 39, 22))
        assertEquals("the far dot makes the word look three letters tall", emptyList<String>(), delayed(*fe))
        val me = arrayOf(stroke("m", 262, 740, 44, 30), stroke("e", 312, 741, 22, 29), stroke("stop", 366, 766, 3, 3))
        assertEquals("a full stop belongs to the word before it", emptyList<String>(), delayed(*me))
        assertEquals("a dot by itself", listOf("late"), delayed(stroke("late", 262, 796, 4, 4)))
    }

    @Test fun theLastDotOfAWordMayStandFarBehindIt() {
        val bhai = listOf(stroke("b", 0, 106, 37, 34), stroke("h", 53, 104, 33, 37), stroke("a", 100, 112, 33, 30), stroke("i", 136, 113, 16, 25))
        val word = BeautifiedTextItem(
            text = "bhai", x = 0f, baselineY = 142f, sourceStrokes = bhai, createdAt = 50_000, inkRightX = 152f, inkHeight = 38f, colorArgb = bhai[0].colorArgb,
        )
        fun delayed(vararg new: InkStroke) = HandwritingSegmenter.delayedMarks(new.toList(), listOf(word), word.fontId, 51_000)[word.id].orEmpty().map { it.id }
        val dot = stroke("dot", 170, 100, 2, 3)
        assertEquals(listOf("dot"), delayed(dot))
        assertEquals("a dot on the line is a full stop", emptyList<String>(), delayed(stroke("stop", 170, 138, 2, 3)))
        assertEquals("too far", emptyList<String>(), delayed(stroke("next", 184, 100, 2, 3)))
        assertEquals("the dot of a new letter", emptyList<String>(), delayed(stroke("j", 176, 112, 10, 40), dot))
    }

    @Test fun gapsBetweenWordsAreMeasuredInLetters() {
        val letters = HandwritingSegmenter.letters(letters("a", 2, 0, 60) + letters("b", 3, 100, 60))
        assertEquals("from 46 to 100, next to letters 40 tall", 1.35f, letters.gaps(listOf("to", "day")).single()!!, 0.05f)
        assertEquals("a space where there is none", 0.15f, letters.gaps(listOf("today", "s")).single() ?: 0.15f, 0.2f)
        assertEquals(emptyList<Float?>(), letters.gaps(listOf("today")))
    }

    @Test fun theDotOfAQuestionMarkStaysWithItsCurl() {
        val curl = stroke("curl", 130, 70, 24, 32)
        val dot = stroke("dot", 140, 125, 3, 3)
        assertEquals("written by itself after a pause", listOf(listOf("curl", "dot")), rows(listOf(curl, dot)))
        // A bullet stands as far below the row before it, but the pen comes from the end of that row.
        val item = letters("b", 4, x = 40, y = 170)
        assertEquals(2, rows(letters("a", 4, x = 10, y = 100) + stroke("bullet", 12, 186, 4, 4) + item).size)

        val word = BeautifiedTextItem(
            text = "know", x = 20f, baselineY = 128f, inkRightX = 124f, inkHeight = 40f, createdAt = 50_000,
            sourceStrokes = letters("k", 4, x = 20, y = 88) + stroke("l", 122, 88, 2, 40),
        )
        fun delayed(vararg ink: InkStroke) = HandwritingSegmenter.delayedMarks(ink.toList(), listOf(word), word.fontId, now = 52_000).keys
        assertEquals("the word does not take it", emptySet<String>(), delayed(curl, dot.copy(points = dot.points.map { it.copy(x = it.x - 12f, y = it.y - 6f) })))
    }

    @Test fun nearbySpacesCanBeNarrowerThanAGapInsideLoosePrint() {
        val ink = listOf(stroke("go", 10, 100, 40, 40), stroke("sl", 61, 100, 34, 40), stroke("ow", 109, 100, 36, 40))
        assertEquals(listOf(listOf("go"), listOf("sl", "ow")), words(ink, "go slow"))
        assertEquals(listOf(listOf("go", "sl", "ow")), words(ink, "single"))
    }

    @Test fun wordsInOneStrokeStayTogether() {
        val words = HandwritingSegmenter.assign(listOf(stroke("all", 10, 100, 200, 40)), listOf("in", "a", "row"))
        assertEquals(0..2, words.single().tokens)
    }

    @Test fun aPauseIsUsuallyASpaceButNotInsideAWordThatGoesOn() {
        val old = letters("o", 3, x = 10, y = 100)
        val new = letters("n", 3, x = 92, y = 100)
        val ids = old.map { it.id }
        val next = new.map { it.id }
        assertEquals("the first word is still the same", listOf(ids, next), words(old + new, "all out", HandwritingSegmenter.Earlier(ids.toSet(), "all")))
        val goesOn = words(old + new, "allow me", HandwritingSegmenter.Earlier(ids.toSet(), "all"))
        assertEquals("the first word has grown", true, goesOn.first().containsAll(ids) && goesOn.first().size > ids.size)
    }

    @Test fun modelCannotJoinAcrossColumnsOrInkColors() {
        val a = stroke("one", 10, 100, 30, 40)
        val b = stroke("two", 120, 100, 40, 40)
        val c = stroke("three", 163, 100, 60, 40).copy(colorArgb = 0xFFAABBCC)
        val words = HandwritingSegmenter.assign(listOf(a, b, c), listOf("onetwothree"))
        assertEquals(listOf(listOf(a), listOf(b), listOf(c)), words.map { it.ink })
        words.forEach { assertNull("each has to be read by itself", it.tokens) }
    }

    @Test fun realisticStylusDotsAndCrossbarsStayWithWords() {
        val ink = listOf(
            stroke("h", 20, 100, 22, 60),
            stroke("i", 50, 122, 4, 38),
            stroke("t1", 66, 108, 6, 52),
            stroke("i2", 142, 122, 4, 38),
            stroke("t2", 158, 108, 6, 52),
            stroke("dot1", 50, 108, 8, 8),
            stroke("bar1", 56, 121, 24, 9),
            stroke("dot2", 142, 108, 8, 8),
            stroke("bar2", 149, 121, 24, 9),
        )
        assertEquals(listOf(listOf("h", "i", "t1", "dot1", "bar1"), listOf("i2", "t2", "dot2", "bar2")), words(ink, "hit it"))
    }

    @Test fun tallCapitalDoesNotCollapseSpaceBeforeFollowingWord() {
        val ink = listOf(
            stroke("A", 20, 60, 44, 96),
            stroke("c", 104, 110, 24, 46),
            stroke("a", 136, 110, 24, 46),
            stroke("t", 168, 86, 12, 70),
        )
        assertEquals(listOf(listOf("A"), listOf("c", "a", "t")), words(ink, "A cat"))
    }
}
