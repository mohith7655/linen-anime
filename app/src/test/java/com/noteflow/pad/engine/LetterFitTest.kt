package com.noteflow.pad.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterFitTest {
    private val letters = LetterFit(listOf(listOf("y", "g", "Y"), listOf("o", "0", "a"), listOf("o", "a", "d")))

    @Test fun theLettersFitTheWordThatWasWritten() {
        assertEquals(1f, letters.of("yoo"), 0f)
        assertEquals("capitals and digits of the same shape", 1f, letters.of("Yo0"), 0f)
        assertTrue(letters.of("you") < 0.7f)
        assertEquals("two letters in one stroke", 1f, LetterFit(listOf(listOf("th"), listOf("e"))).of("the"), 0f)
        assertEquals("nothing to compare", 0f, letters.of("?!"), 0f)
    }

    @Test fun onlyLettersThatDifferCount() {
        assertEquals(1f, letters.gain("yoo", over = "you")!!, 0f)
        assertEquals(-1f / 3f, letters.gain("goo", over = "yoo")!!, 0.001f)
        assertNull("another number of letters", letters.gain("yo", over = "you"))
        assertNull("nothing looks like that letter", letters.gain("yox", over = "yoo"))
    }

    @Test fun aClosedRingIsNoU() {
        val last = listOf("o", "u")
        fun gain(openness: Float?) = LetterFit(listOf(listOf("s"), listOf("o"), last), listOf(null, null, openness)).gain("soo", over = "sou")!!
        assertEquals("unknown shape", 1f / 3f, gain(null), 0.001f)
        assertEquals("a bowl", 1f / 3f, gain(0.6f), 0.001f)
        assertEquals("a ring", 2f, gain(0.1f), 0.001f)
        assertTrue("a wide gap", gain(0.35f) in 0.6f..1.6f)
    }

    @Test fun aPlainBarIsNoLetterWithADot() {
        val fit = LetterFit(listOf(listOf("v", "V"), listOf("I", "l", "1", "i")))
        assertTrue(fit.of("vl") > fit.of("vi"))
        assertTrue(fit.of("VI") > fit.of("vi"))
    }
}
