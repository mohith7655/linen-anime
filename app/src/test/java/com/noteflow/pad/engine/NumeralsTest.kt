package com.noteflow.pad.engine

import com.noteflow.pad.engine.Numerals.Place
import com.noteflow.pad.engine.Numerals.Split.Kind
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NumeralsTest {
    private val words = setOf("chapter", "chapters", "unit", "units", "book", "of", "is", "so", "go", "us", "use", "good", "buy", "lay", "it", "ai", "or", "read", "and", "land", "um", "the", "intro")
    private fun isKnown(text: String) = text.lowercase() in words

    private fun stroke(vararg points: Pair<Int, Int>) = listOf(InkStroke(id = "a", points = points.map { (x, y) -> StrokePoint(x.toFloat(), y.toFloat()) }))
    private val bar = stroke(0 to 0, 1 to 20, 0 to 40)
    private val curl = stroke(0 to 5, 15 to 0, 25 to 12, 0 to 40, 28 to 40)

    private fun settle(
        vararg scores: Pair<String, Float>, place: Place = Place.AMONG_WORDS, ink: List<InkStroke> = curl,
        strokes: Int = 1, isEven: Boolean = false, isSmall: Boolean = false, hasDot: Boolean = false,
    ) = Numerals.settle(linkedMapOf(*scores), ink, place, Numerals.Look(strokes, isEven, isSmall, hasDot), ::isKnown).keys.first()

    @Test fun aPlainBar() {
        assertTrue(Numerals.isBar(bar))
        assertTrue("written upwards", Numerals.isBar(stroke(8 to 40, 4 to 20, 0 to 0)))
        assertTrue("slanted", Numerals.isBar(stroke(16 to 0, 8 to 20, 0 to 40)))
        assertFalse("a dash", Numerals.isBar(stroke(0 to 0, 20 to 1, 40 to 0)))
        assertFalse("a 2", Numerals.isBar(curl))
        assertFalse("a 1 with a flag", Numerals.isBar(stroke(0 to 12, 10 to 0, 10 to 20, 10 to 40)))
        assertFalse("a dot", Numerals.isBar(stroke(0 to 0, 0 to 3)))
        assertFalse("two strokes", Numerals.isBar(bar + bar))
    }

    @Test fun whereANumberComes() {
        assertEquals(Place.NUMBERED, Numerals.placeOf("Chapter", null))
        assertEquals("at the end of a row", Place.NUMBERED, Numerals.placeOf("read chapter", null))
        assertEquals(Place.NUMBERED, Numerals.placeOf("Day", "was"))
        assertEquals("the part I liked", Place.SPEAKER, Numerals.placeOf("the part", "liked"))
        assertEquals(Place.COUNTED, Numerals.placeOf("read", "of"))
        assertEquals("1 to 9", Place.COUNTED, Numerals.placeOf("see 1 to", null))
        assertEquals("go to", Place.AMONG_WORDS, Numerals.placeOf("go to", null))
        assertEquals("you and I", Place.SPEAKER, Numerals.placeOf("you and", null))
        assertEquals("1 and 2", Place.COUNTED, Numerals.placeOf("1 and", null))
        assertEquals("I am", Place.SPEAKER, Numerals.placeOf("", "am"))
        assertEquals("I started", Place.SPEAKER, Numerals.placeOf("", "started"))
        assertEquals("1 apple", Place.BEFORE_THING, Numerals.placeOf("", "apple"))
        assertEquals(Place.ALONE, Numerals.placeOf("", null))
    }

    @Test fun aBarIsAOneOrAnI() {
        val scores = arrayOf("l" to 1f, "I" to 0.95f, "1" to 0.9f)
        assertEquals("1", settle(*scores, place = Place.NUMBERED, ink = bar))
        assertEquals("1", settle(*scores, place = Place.ALONE, ink = bar))
        assertEquals("I", settle(*scores, place = Place.SPEAKER, ink = bar))
        assertEquals("1", settle("I" to 1f, "1" to 0.9f, place = Place.BEFORE_THING, ink = bar))
        assertEquals("the reader never thought of it", "1", settle("/" to 1f, "," to 0.8f, place = Place.NUMBERED, ink = bar))
        assertEquals("I with bars at both ends", "I", settle("I" to 1.2f, "1" to 0.9f, place = Place.NUMBERED))
    }

    @Test fun lettersThatAreDigitsBehindAHeading() {
        assertEquals("5", settle("s" to 1f, place = Place.NUMBERED))
        assertEquals("2", settle("z" to 1f, "2" to 0.8f, place = Place.NUMBERED))
        assertEquals("Section D", "D", settle("D" to 1f, "0" to 0.9f, place = Place.NUMBERED))
        assertEquals("part b", "b", settle("b" to 1f, "6" to 0.7f, place = Place.NUMBERED))
        assertEquals("part a", "a", settle("a" to 1f, "9" to 0.9f, place = Place.NUMBERED))
        assertEquals("12", settle("lz" to 1f, place = Place.NUMBERED))
    }

    @Test fun ordinaryWordsStay() {
        assertEquals("class is", "is", settle("is" to 1f, "15" to 0.8f, place = Place.NUMBERED, isEven = true, hasDot = true))
        assertEquals("as small as the letters around it", "is", settle("is" to 1f, "15" to 0.8f, place = Place.NUMBERED, isEven = true, isSmall = true))
        assertEquals("its o is smaller", "so", settle("so" to 1f, "50" to 0.9f, place = Place.COUNTED))
        assertEquals("its g hangs down", "go", settle("go" to 1f, "90" to 0.9f, place = Place.COUNTED))
        assertEquals("both are equally tall", "90", settle("go" to 1f, "90" to 0.8f, isEven = true))
        assertEquals("50", settle("So" to 1f, "50" to 0.7f, isEven = true))
        assertEquals("the reader is sure", "So", settle("So" to 1.5f, "50" to 0.7f, isEven = true))
    }

    @Test fun singleLettersStayUnlessItIsClose() {
        assertEquals("S", settle("S" to 1f, "5" to 0.9f, place = Place.ALONE))
        assertEquals("5", settle("S" to 1f, "5" to 0.95f, place = Place.ALONE))
        assertEquals("a 5 with a bar of its own", "5", settle("S" to 1f, "5" to 0.8f, place = Place.ALONE, strokes = 2))
        assertEquals("among words", "b", settle("b" to 1f, "6" to 0.99f))
    }

    @Test fun slashesAndHalfNumbers() {
        assertEquals("21", settle("2/" to 1f, "21" to 0.7f))
        assertEquals("1/2", settle("1/2" to 1f, "112" to 0.7f, isEven = true))
        assertEquals("Q1", settle("QI" to 1f, "Q1" to 0.7f))
        assertEquals("AI", settle("AI" to 1f, "A1" to 0.9f))
        assertEquals("UI", settle("UI" to 1f, "U1" to 0.9f))
        assertEquals("El Camino", "EI", settle("EI" to 1f, "E1" to 0.9f))
        assertEquals("not S1", "51", settle("SI" to 1f, "S1" to 0.9f, "51" to 0.8f, isEven = true))
        assertEquals("Unit 11", "11", settle("//" to 1f, place = Place.NUMBERED))
        assertEquals("//", settle("//" to 1f))
        assertEquals("or", settle("0r" to 1f, "or" to 0.8f))
    }

    private fun splits(text: String) = Numerals.splits(text, ::isKnown).map { it.text to it.kind }

    @Test fun numbersThatStickToTheirWord() {
        assertEquals(listOf("Chapter 5" to Kind.CERTAIN), splits("Chapter5"))
        assertEquals(listOf("2 of 5" to Kind.CERTAIN), splits("2of5"))
        assertEquals(listOf("Chapter 1" to Kind.BEHIND_HEADING), splits("Chapter/"))
        assertEquals(listOf("chapter 5" to Kind.PLURAL), splits("chapters"))
        assertEquals(listOf("read 1 book" to Kind.POSSIBLE), splits("read lbook"))
        assertEquals(listOf("Q1" to Kind.JOINED), splits("Q'"))
        assertEquals(listOf("chapter 1 and" to Kind.BEFORE_WORD), splits("chapter land"))
        assertEquals(listOf("chapter 1 intro" to Kind.BEFORE_WORD), splits("chapter lintro"))
        assertEquals(listOf("6 of" to Kind.POSSIBLE), splits("bof"))
        // An "i" without its dot, a drawn-out word, and commas.
        for (text in listOf("thei", "goodd", "good,", "it?", "bum", "land", "EI", "SI", "UI", "u'", "VI", "1st", "2nd", "5kg", "10am", "good", "use", "is", "v2", "book")) assertEquals(text, emptyList<Any>(), splits(text))
    }

    @Test fun digitsForLetters() {
        assertEquals("15", Numerals.digitsFor("ls"))
        assertEquals("2026", Numerals.digitsFor("zo26"))
        assertNull(Numerals.digitsFor("am"))
        assertNull(Numerals.digitsFor(""))
    }
}
