package com.noteflow.pad.engine

import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingVoteTest {
    private val vocabulary = Vocabulary(setOf("yo", "you", "dude", "good", "to", "day", "a", "go", "hey", "her"))

    /** Letters like an "n" from these places on, each 20 wide and as tall as given, on a line at 100. */
    private fun ink(vararg letters: Triple<Int, Int, Int>) = letters.mapIndexed { i, (x, top, bottom) ->
        InkStroke(id = "$i", points = listOf(x to top, x to bottom, x + 20 to (top + bottom) / 2, x + 20 to bottom).map { (a, b) -> StrokePoint(a.toFloat(), b.toFloat()) })
    }

    private val word = ink(Triple(0, 60, 100), Triple(26, 60, 100), Triple(52, 60, 100))

    private fun vote(ink: List<InkStroke>, vararg readings: List<String>) = ReadingVote(vocabulary, ink).apply { readings.forEach { add(1f, it) } }

    @Test fun whatMostReadingsSeeWins() {
        assertEquals("hey", vote(word, listOf("hey", "her"), listOf("hey"), listOf("her", "hey")).scores().keys.first())
        assertEquals("a word that nobody uses", "hey", vote(word, listOf("hcy", "hey"), listOf("hcy", "hey"), listOf("hey")).scores().keys.first())
        assertEquals("a word drawn out on purpose", "yoo", vote(word, listOf("yoo", "you"), listOf("yoo", "you")).scores().keys.first())
        assertEquals("nothing", emptyMap<String, Float>(), vote(word, emptyList()).scores())
    }

    @Test fun sloppyLettersThatLookLikeAnotherWord() {
        assertEquals("dude", vote(word, listOf("clucle", "lucle"), listOf("clucle")).scores().keys.first())
    }

    @Test fun aSpaceNeedsAGap() {
        val tight = ink(Triple(0, 60, 100), Triple(24, 60, 100), Triple(48, 60, 100), Triple(72, 60, 100), Triple(96, 60, 100))
        val apart = ink(Triple(0, 60, 100), Triple(24, 60, 100), Triple(78, 60, 100), Triple(102, 60, 100), Triple(126, 60, 100))
        val readings = arrayOf(listOf("to day", "today"), listOf("today", "to day"))
        assertTrue(vote(tight, *readings).scores().let { it.getValue("to day") < it.getValue("today") + 0.6f })
        assertTrue("a real gap", vote(apart, *readings).scores().let { it.getValue("to day") > it.getValue("today") })
    }

    @Test fun twoUnknownWordsAreNoBetterAsOne() {
        val apart = ink(Triple(0, 60, 100), Triple(24, 60, 100), Triple(78, 60, 100), Triple(102, 60, 100), Triple(126, 60, 100))
        val readings = listOf("yu ying", "yuying")
        assertEquals("yu ying", vote(apart, readings, readings, readings).scores().keys.first())
        assertEquals("one that people use", "good", vote(word, listOf("go od", "good"), listOf("go od", "good"), listOf("go od", "good")).scores().keys.first())
    }

    @Test fun theDigitsOfANumberStandInLine() {
        val hanging = ink(Triple(0, 60, 130), Triple(26, 60, 100), Triple(52, 60, 100))
        fun lead(ink: List<InkStroke>) = vote(ink, listOf("900", "goo")).scores().let { it.getValue("900") - it.getValue("goo") }
        assertTrue(lead(hanging) < lead(word) - 0.3f)
    }

    @Test fun aNumberStandsApartFromItsWord() {
        val vocabulary = Vocabulary(setOf("day", "days", "us", "use"))
        val letters = arrayOf(Triple(0, 60, 100), Triple(24, 40, 100), Triple(48, 60, 100))
        fun best(ink: List<InkStroke>, vararg texts: String) =
            ReadingVote(vocabulary, ink).apply { repeat(3) { add(1f, texts.toList()) } }.scores().keys.first()
        assertEquals("days", best(ink(*letters, Triple(74, 60, 100)), "days", "day"))
        assertEquals("a wide gap, but no taller than the letters", "days", best(ink(*letters, Triple(88, 60, 100)), "days", "day"))
        assertEquals("day 5", best(ink(*letters, Triple(110, 40, 100)), "days", "day"))
        assertEquals("day 5", best(ink(*letters, Triple(110, 40, 100)), "day5", "days"))
        val bar = InkStroke(id = "9", points = listOf(StrokePoint(100f, 40f), StrokePoint(100f, 70f), StrokePoint(100f, 100f)))
        assertEquals("day 1", best(ink(*letters) + bar, "day/", "day,"))
        assertEquals("a likelier word", "use", best(ink(Triple(0, 60, 100), Triple(24, 60, 100), Triple(70, 60, 100)), "use", "usl"))
    }

    @Test fun agreementIsLookedAtWordByWord() {
        val same = vote(word, listOf("Hey you"), listOf("hey yoo"), listOf("hey you"))
        assertEquals(listOf("Hey", null), same.agreed("hey you"))
        assertEquals("another number of words", listOf(null), vote(word, listOf("hey"), listOf("he y")).agreed("hey"))
    }

    @Test fun chancesFollowTheScores() {
        val sure = ReadingVote.chances(mapOf("hey" to 1.6f, "her" to 0.7f))
        assertTrue("$sure", sure.getValue("hey") > 0.95f && sure.getValue("her") < 0.05f)
        val close = ReadingVote.chances(mapOf("hey" to 1.1f, "her" to 1.1f))
        assertEquals(close.getValue("hey"), close.getValue("her"), 0f)
        assertTrue("both may be wrong", close.values.sum() < 1f)
        val capital = ReadingVote.chances(mapOf("hey" to 1.1f, "Hey" to 1.0f, "her" to 0.3f))
        assertEquals("the same word", capital.getValue("hey"), capital.getValue("Hey"), 0f)
        assertTrue("does not count twice", capital.getValue("hey") > 0.95f)
        assertTrue("a poor reading is no sure one", ReadingVote.chances(mapOf("hey" to 0.3f)).getValue("hey") < 0.6f)
    }

    @Test fun otherWordsAreKeptToChooseFrom() {
        val chances = linkedMapOf("Hey" to 0.7f, "hey" to 0.7f, "her" to 0.2f, "Her" to 0.2f, "hcy" to 0.05f, "xcy" to 0.001f, "you" to 0.001f, "HEY" to 0.7f)
        assertEquals("the word, other words, and one other way to write it", listOf("Hey", "her", "hcy", "you"),
            ReadingVote.worthKeeping("Hey", chances, vocabulary::isKnown).keys.toList())
        assertEquals(listOf("Hey", "her", "hey"), ReadingVote.worthKeeping("Hey", chances - "hcy" - "you", vocabulary::isKnown).keys.toList())
        assertEquals("text that no reading has", mapOf("new" to 0f), ReadingVote.worthKeeping("new", emptyMap(), vocabulary::isKnown))
    }
}
