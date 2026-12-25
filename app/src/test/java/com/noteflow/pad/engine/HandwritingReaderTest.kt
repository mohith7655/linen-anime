package com.noteflow.pad.engine

import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.StrokePoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandwritingReaderTest {
    private val vocabulary = Vocabulary(setOf("you", "yo", "your", "go", "to", "too", "our", "out", "there"))

    private fun stroke(id: String, points: List<Pair<Float, Float>>) =
        InkStroke(id = id, points = points.mapIndexed { i, (x, y) -> StrokePoint(x, y, 0.6f, 10L * i) })

    private fun y(x: Float) = listOf(
        stroke("y1", listOf(x to 60f, x + 10f to 86f, x + 19f to 98f)), stroke("y2", listOf(x + 38f to 58f, x + 24f to 92f, x + 6f to 132f, x - 2f to 140f)),
    )

    /** A ring that is open at the top for this share of it. */
    private fun ring(id: String, x: Float, open: Float = 0f) = stroke(id, (0..20).map { i ->
        val angle = -PI / 2 - PI * open - 2 * PI * (1 - open) * i / 20
        (x + 19f + 19f * cos(angle)).toFloat() to (80f + 21f * sin(angle)).toFloat()
    })

    private fun bowl(id: String, x: Float) = stroke(id, listOf(x to 60f, x + 1f to 84f, x + 10f to 100f, x + 23f to 97f, x + 32f to 80f, x + 33f to 60f))

    /** Reads a "y", a ring and a [last] letter. Whole words are taken for "you" every time, and the last letter for the [likely] ones. */
    private fun read(last: InkStroke, likely: List<String>): Map<String, Float> = runBlocking {
        val ink = y(100f) + ring("o", 152f) + last
        val letters = listOf(listOf("y", "g"), listOf("o", "0", "a"), likely)
        var letter = 0
        val recognizer = object : InkRecognizer {
            override suspend fun recognize(line: InkLine, before: String, ruled: Boolean) =
                if (line.strokes.size == ink.size) listOf("you", "You", "your", "yoo") else letters[letter++ % letters.size]
        }
        ReadingVote.chances(HandwritingReader(recognizer, vocabulary).readWord(ink, "", null))
    }

    @Test fun yooIsNotTheSameAsYou() {
        val rings = read(ring("last", 204f), listOf("o", "0", "a", "d"))
        assertEquals("a closed ring is no u, however common the word", "yoo", rings.keys.first())
        assertTrue("the common word is still on offer", rings.getValue("you") > 0.1f)

        val bowl = read(bowl("last", 204f), listOf("u", "v", "o"))
        assertEquals("you", bowl.keys.first())
        assertTrue("${bowl["you"]}", bowl.getValue("you") > 0.95f)
    }

    @Test fun aRingThatIsNotQuiteClosedLeavesADoubt() {
        val chances = read(ring("last", 204f, open = 0.1f), listOf("o", "u", "c"))
        assertTrue("$chances", chances.getValue("you") < 0.8f && chances.getValue("yoo") > 0.2f)
        val open = read(ring("last", 204f, open = 0.3f), listOf("u", "o", "v"))
        assertTrue("$open", open.keys.first() == "you" && open.getValue("you") > 0.95f)
    }

    /** Reads a row of bowls. Whole words come out as [words] every time, and the letters one by one as those of [letters]. */
    private fun read(letters: String, words: List<String>): Map<String, Float> = runBlocking {
        val ink = letters.indices.map { bowl("$it", 100f + 45f * it) }
        var letter = 0
        val recognizer = object : InkRecognizer {
            override suspend fun recognize(line: InkLine, before: String, ruled: Boolean) =
                if (line.strokes.size == ink.size) words else listOf(letters[letter++ % letters.length].toString())
        }
        val reader = HandwritingReader(recognizer, vocabulary)
        val reading = reader.read(ink, "")
        ReadingVote.chances(reader.asWritten(ink, reading.scores, reading.agreed.single()))
    }

    @Test fun aLongWordIsLeftToTheWordList() {
        val chances = read("thene", listOf("thene", "there"))
        assertEquals("one letter off an ordinary word", "there", chances.keys.first())
        assertTrue("but no reading said so: $chances", chances.getValue("there") < 0.8f && chances.getValue("thene") > 0.2f)
        assertTrue("one did", read("there", listOf("there", "thene")).getValue("there") > 0.95f)
    }

    @Test fun aRingIsLessOpenThanABowl() {
        assertEquals(0f, HandwritingDisambiguator.openness(ring("ring", 0f))!!, 0.02f)
        val open = listOf(0.05f, 0.1f, 0.2f).map { HandwritingDisambiguator.openness(ring("ring", 0f, it))!! }
        assertEquals(open.sorted(), open)
        assertTrue("$open", open[1] < 0.35f && open[2] > 0.45f)
        assertTrue(HandwritingDisambiguator.openness(bowl("u", 0f))!! > 0.6f)
    }
}
