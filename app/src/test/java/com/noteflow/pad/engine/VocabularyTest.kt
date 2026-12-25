package com.noteflow.pad.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabularyTest {
    private val vocabulary = Vocabulary(setOf("make", "stop", "city", "will", "be", "together", "happy", "note", "class", "a", "i", "meeting", "do", "am"))

    @Test fun knowsTheFormsOfAWord() {
        for (word in listOf("makes", "making", "stopped", "stopping", "cities", "notes", "classes", "happily", "happiness", "unhappy", "remaking", "city's", "notes'"))
            assertTrue(word, vocabulary.isKnown(word))
        for (word in listOf("togathan", "stopp", "makess", "xy")) assertFalse(word, vocabulary.isKnown(word))
    }

    @Test fun oddReadingsCostMoreThanOrdinaryOnes() {
        assertEquals(0f, vocabulary.oddness("Make a note, stop! 12 25% 10am 2nd"), 0f)
        assertEquals("a word nobody uses", 1f, vocabulary.oddness("togathan"), 0f)
        assertTrue("a name may be new", vocabulary.oddness("Togathan") < vocabulary.oddness("togathan"))
        assertTrue("two words without a space", vocabulary.oddness("willbe") > vocabulary.oddness("togathan"))
        assertTrue("capitals inside a word", vocabulary.oddness("nOte") > 0f)
        assertEquals("all in capitals", 0f, vocabulary.oddness("STOP"), 0f)
        assertTrue("a lone letter", vocabulary.oddness("k") > vocabulary.oddness("K"))
    }

    @Test fun aCapitalStartsAWord() {
        assertTrue("two words without their space", vocabulary.oddness("LaJolla") > vocabulary.oddness("Lajolla"))
        assertEquals("a name", vocabulary.oddness("Mcdonald"), vocabulary.oddness("McDonald"), 0f)
        assertEquals("all capitals", vocabulary.oddness("JOLLA"), vocabulary.oddness("Jolla"), 0f)
    }

    @Test fun wordsCanBeDrawnOut() {
        val casual = Vocabulary(setOf("yo", "so", "hey", "you", "no", "hi", "good"))
        for (word in listOf("yoo", "yooo", "soooo", "heyyy", "Noo", "hiii", "hahaha", "hehe", "haha"))
            assertEquals(word, Vocabulary.STRETCHED, casual.oddness(word), 0f)
        for (word in listOf("yyo", "hheeyy", "sxx", "ggood")) assertTrue(word, casual.oddness(word) > Vocabulary.STRETCHED)
    }

    @Test fun someLettersLookLikeOthers() {
        val casual = Vocabulary(setOf("dude", "go", "will", "a", "hello"))
        assertEquals(listOf("dude"), casual.lookAlikes("clucle"))
        assertEquals("digits", listOf("hello"), casual.lookAlikes("he11o"))
        assertEquals("in a row", listOf("hello dude"), casual.lookAlikes("hello clude"))
        assertEquals("a word that is known", emptyList<String>(), casual.lookAlikes("will"))
        assertEquals("a number", emptyList<String>(), casual.lookAlikes("900"))
        assertEquals("a name", emptyList<String>(), casual.lookAlikes("Clude"))
    }

    @Test fun theCasualWordsAreClean() {
        val file = listOf("src/main/res/raw/casual_words.txt", "app/src/main/res/raw/casual_words.txt").map { File(it) }.first { it.exists() }
        val words = Vocabulary.wordsIn(file.readText())
        assertTrue("${words.size} words", words.size > 600)
        assertEquals("small letters", emptyList<String>(), words.filterNot { w -> w.all { it in 'a'..'z' || it in '0'..'9' || it == '\'' } })
        assertEquals("every word once", emptyList<String>(), words.groupBy { it }.filter { it.value.size > 1 }.keys.toList())
        for (word in listOf("yo", "bruh", "gonna", "idk", "priya", "dosa")) assertTrue(word, word in words)
    }

    @Test fun theWordListIsClean() {
        val file = listOf("src/main/res/raw/english_words.txt", "app/src/main/res/raw/english_words.txt").map { File(it) }.first { it.exists() }
        val words = file.readText().split(' ', '\n').filter { it.isNotBlank() }
        assertTrue("${words.size} words", words.size > 8_000)
        assertEquals("small letters, and sometimes an apostrophe", emptyList<String>(), words.filterNot { w -> w.all { it in 'a'..'z' || it == '\'' } })
        for (word in listOf("meeting", "homework", "chapter", "tomorrow", "because", "their")) assertTrue(word, word in words)
    }
}
