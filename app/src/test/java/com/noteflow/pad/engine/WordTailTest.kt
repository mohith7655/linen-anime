package com.noteflow.pad.engine

import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordTailTest {
    /** A word written from x 100 to 200 in letters 40 tall, typed so that it ends at [shownRight]. */
    private fun tail(shownRight: Float) =
        WordTail(BeautifiedTextItem(text = "hell", x = 100f, inkHeight = 40f), FloatRect(100f, 100f, 200f, 140f), shownRight, shownDrop = 4f)

    private fun letter(left: Float, top: Float = 110f) = FloatRect(left, top, left + 20f, top + 30f)

    @Test fun continuesFromTheInkOrFromTheTypedLetters() {
        val typedIsShorter = tail(shownRight = 150f)
        val fromInk = typedIsShorter.joins(letter(206f)).first()
        assertEquals("the ink goes on where the pen stopped", 0f, fromInk.dx, 0.01f)

        val fromLetters = typedIsShorter.joins(letter(156f)).first()
        assertEquals("the ink goes on where the typed word ends", 50f, fromLetters.dx, 0.01f)
        assertEquals(-4f, fromLetters.dy, 0.01f)
    }

    @Test fun nobodyWritesAcrossTypedLetters() {
        val typedIsLonger = tail(shownRight = 260f)
        assertEquals("after the typed word", -60f, typedIsLonger.joins(letter(266f)).first().dx, 0.01f)
        assertEquals("only one place when both are the same", 1, tail(shownRight = 203f).joins(letter(210f)).size)
    }

    @Test fun aWordFurtherAwayIsANewWord() {
        assertEquals(emptyList<WordTail.Join>(), tail(shownRight = 200f).joins(letter(250f)))
        assertFalse("up to there the reading decides", tail(shownRight = 200f).joins(letter(222f)).isEmpty())
    }

    @Test fun aWordWithOtherTextBehindItIsFinished() {
        // The bar of a last "t" can reach right across the next word.
        val word = tail(shownRight = 200f)
        val next = letter(260f)
        assertTrue(word.isCutOff(next, listOf(FloatRect(205f, 115f, 250f, 140f))))
        assertFalse("on the next row", word.isCutOff(next, listOf(FloatRect(205f, 150f, 250f, 180f))))
        assertFalse("behind the new ink", word.isCutOff(next, listOf(FloatRect(300f, 115f, 340f, 140f))))
        assertFalse("before the word", word.isCutOff(next, listOf(FloatRect(20f, 115f, 90f, 140f))))
    }

    @Test fun theLastLetterCanBeFinishedLater() {
        // The arms of a "k" reach back to its stem.
        assertTrue(tail(200f).isOnRow(FloatRect(182f, 112f, 206f, 141f)))
        assertEquals(1, tail(200f).joins(FloatRect(182f, 112f, 206f, 141f)).size)
    }

    @Test fun theNextRowIsNotTheSameRow() {
        assertTrue(tail(200f).isOnRow(letter(206f)))
        assertTrue("a climbing row", tail(200f).isOnRow(letter(206f, top = 88f)))
        assertFalse(tail(200f).isOnRow(letter(206f, top = 170f)))
        assertFalse("ink before the word", tail(200f).isOnRow(letter(60f)))
    }

    /** Capitals are 40 tall here. The word was written on a line at 140 and typed on one at 144. */
    private fun sign(left: Float, top: Float, width: Float, height: Float, text: String = "hell", shownRight: Float = 170f) =
        WordTail(BeautifiedTextItem(text = text, inkHeight = 40f, baselineY = 144f), FloatRect(100f, 100f, 200f, 140f), shownRight, shownDrop = 4f)
            .signAt(FloatRect(left, top, left + width, top + height), tall = 40f)

    @Test fun signsGoToTheEndOfTheTypedWordOrOfTheInk() {
        val typed = sign(174f, 142f, 3f, 3f)!!
        assertEquals('.', typed.char)
        assertEquals("moved next to the ink", 30f, typed.join.dx, 0.01f)
        assertEquals('.', sign(204f, 138f, 3f, 3f)!!.char)
        assertEquals("a comma hangs below the line", ',', sign(174f, 140f, 5f, 14f)!!.char)
        assertEquals("under a slanted last letter", '.', sign(160f, 146f, 3f, 3f)!!.char)
    }

    @Test fun onlyASmallStrokeAtTheEndIsASign() {
        assertEquals("the dot of an i", null, sign(160f, 112f, 3f, 3f))
        assertEquals("a stem that stands on the line", null, sign(174f, 122f, 3f, 22f))
        assertEquals("a letter", null, sign(174f, 122f, 20f, 22f))
        assertEquals("a hyphen", null, sign(174f, 130f, 14f, 2f))
        assertEquals("too far away", null, sign(240f, 142f, 3f, 3f))
        assertEquals("below another letter", null, sign(110f, 142f, 3f, 3f))
        assertEquals("a letter on the next row", null, sign(174f, 172f, 10f, 22f))
    }

    @Test fun dotsCompleteSignsThatAreThere() {
        assertEquals("what?", WordTail.withSign("what?", sign(164f, 142f, 3f, 3f, "what?")!!.char))
        assertEquals("yes;", WordTail.withSign("yes,", ';'))
        assertEquals("never at the cost of a letter", "yes;", WordTail.withSign("yes", ';'))
        assertEquals("so..", WordTail.withSign("so.", sign(176f, 142f, 3f, 3f, "so.")!!.char))
        assertEquals("yes,", WordTail.withSign("yes", ','))
    }

    @Test fun signsAreWrittenBeforeOtherNewLetters() {
        fun isPartOfNew(mark: FloatRect, before: List<FloatRect> = emptyList(), after: List<FloatRect> = emptyList()) =
            WordTail.isPartOf(mark, before, after, gap = 4f, tall = 40f)
        val dot = FloatRect(204f, 140f, 207f, 143f)
        val comma = FloatRect(204f, 138f, 210f, 154f)
        val nextWord = listOf(FloatRect(230f, 100f, 250f, 142f), FloatRect(254f, 118f, 270f, 142f))
        assertFalse("a full stop, and then the next word", isPartOfNew(dot, after = nextWord))
        assertFalse("a comma, and then the next word", isPartOfNew(comma, after = nextWord))
        assertTrue("the dot of an i on the next row", isPartOfNew(dot, before = listOf(FloatRect(206f, 152f, 208f, 164f))))
        assertTrue("the end of a new word", isPartOfNew(FloatRect(276f, 140f, 279f, 143f), before = nextWord))
        assertTrue("small letters", isPartOfNew(FloatRect(204f, 134f, 212f, 143f), after = listOf(FloatRect(214f, 134f, 222f, 143f))))
        assertTrue("the dot below makes it a !", isPartOfNew(comma, after = listOf(FloatRect(206f, 160f, 208f, 162f))))
        assertFalse("three dots", isPartOfNew(dot, after = listOf(FloatRect(212f, 140f, 215f, 143f), FloatRect(220f, 140f, 223f, 143f))))
        val upper = FloatRect(203f, 122f, 209f, 128f)
        val lower = FloatRect(204f, 138f, 210f, 144f)
        assertFalse("the dots of a colon", isPartOfNew(lower, before = listOf(upper)) || isPartOfNew(upper, after = listOf(lower)))
        assertTrue("an i has its dot last", isPartOfNew(upper, before = listOf(FloatRect(204f, 134f, 207f, 146f))))
    }

    @Test fun aDotBeforeALetterIsNoHalfOfASemicolon() {
        val dot = FloatRect(204f, 108f, 207f, 110f)
        assertTrue("a comma below it", WordTail.isColon(dot, FloatRect(203f, 134f, 209f, 152f), 40f))
        assertFalse("the first stroke of a y", WordTail.isColon(dot, FloatRect(204f, 112f, 220f, 140f), 40f))
        assertFalse("a stroke that starts beside the dot", WordTail.isColon(dot, FloatRect(204f, 106f, 210f, 128f), 40f))
    }

    @Test fun twoDotsAreAColon() {
        fun dot(x: Float, y: Float) = InkStroke(points = listOf(StrokePoint(x, y), StrokePoint(x + 2f, y + 2f)))
        fun tail(dot: InkStroke) = WordTail(
            BeautifiedTextItem(text = "note.", inkHeight = 40f, baselineY = 144f, sourceStrokes = listOf(dot)), FloatRect(100f, 100f, 200f, 144f), 200f, shownDrop = 0f,
        )
        assertEquals("the lower dot comes later", ':', tail(dot(198f, 126f)).signAt(FloatRect(197f, 142f, 199f, 144f), 40f)!!.char)
        assertEquals("the upper dot comes later", ':', tail(dot(198f, 142f)).signAt(FloatRect(199f, 126f, 201f, 128f), 40f)!!.char)
        assertEquals("another full stop", '.', tail(dot(198f, 142f)).signAt(FloatRect(208f, 142f, 210f, 144f), 40f)!!.char)
        assertEquals("note:", WordTail.withSign("note.", ':'))
    }

    @Test fun countsTheLettersThatDiffer() {
        assertEquals(0, WordTail.distance("same", "same"))
        assertEquals(3, WordTail.distance("kitten", "sitting"))
        assertEquals(4, WordTail.distance("", "word"))
    }

    @Test fun aSecondAttemptIsNotTheRestOfTheWord() {
        assertTrue(WordTail.isRepeat("hell", "hellhello"))
        assertFalse(WordTail.isRepeat("hell", "hello"))
        assertFalse(WordTail.isRepeat("ha", "haha"))
    }
}
