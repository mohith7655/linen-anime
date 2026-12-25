package com.noteflow.pad.engine

import com.noteflow.pad.model.BeautifiedTextItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CertaintyTest {
    private fun read(vararg chances: Pair<String, Float>) =
        BeautifiedTextItem(text = chances.first().first, alternatives = chances.drop(1).map { it.first }, chances = mapOf(*chances), createdAt = 5L)

    @Test fun percentagesAreShownForWhatWasRead() {
        val word = read("yoo" to 0.664f, "you" to 0.33f, "Yoo" to 0.664f, "goo" to 0.0001f)
        assertEquals(66, word.certainty)
        assertTrue(word.isDoubtful)
        assertEquals("the same word has no chance of its own", listOf("you" to 33, "Yoo" to null, "goo" to 1), word.otherReadings)
        val sure = read("hey" to 0.9999f, "her" to 0f)
        assertEquals("never entirely", 99, sure.certainty)
        assertFalse(sure.isDoubtful)
    }

    @Test fun typedTextNeedsNoQuestion() {
        val typed = BeautifiedTextItem(text = "typed")
        assertNull(typed.certainty)
        assertFalse(typed.isDoubtful)
    }

    @Test fun aCorrectionIsFinal() {
        val word = read("you" to 0.6f, "yoo" to 0.3f, "yov" to 0.05f, "You" to 0.6f).corrected("yoo")
        assertEquals("yoo", word.text)
        assertNull(word.certainty)
        assertEquals("the first reading can still be chosen", listOf("you", "yov", "You"), word.otherReadings.map { it.first })
        assertEquals("nothing is added to it any more", 0L, word.createdAt)
        assertEquals("something typed", listOf("you", "yoo", "yov"), read("you" to 0.6f, "yoo" to 0.3f, "yov" to 0.05f, "You" to 0.6f).corrected("yow").alternatives)
    }
}
