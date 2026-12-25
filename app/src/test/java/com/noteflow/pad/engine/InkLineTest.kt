package com.noteflow.pad.engine

import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.StrokePoint
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InkLineTest {
    private fun stroke(id: String, vararg points: Pair<Float, Float>, start: Long = 100L, createdAt: Long = 1L) =
        InkStroke(id = id, points = points.mapIndexed { i, (x, y) -> StrokePoint(x, y, t = start + i * 10L) }, createdAt = createdAt)

    /** Stems of 40, one next to the other, with their feet on a line that rises by [climb] from each to the next. */
    private fun stems(count: Int, climb: Float = 0f, lean: Float = 0f) = List(count) { i ->
        stroke("$i", i * 30f + lean to 60f - i * climb, i * 30f + lean / 2 to 80f - i * climb, i * 30f to 100f - i * climb, start = 100L + i * 300L)
    }

    private fun List<InkLine.Point>.foot() = maxOf { it.y }

    @Test fun copiesAndRestartsKeepTheOrderOfThePen() {
        val h = stroke("h", 0f to 0f, start = 9_000, createdAt = 1_000)
        val i = stroke("i", 20f to 0f, start = 9_400, createdAt = 1_400)
        val afterRestart = stroke("later", 40f to 0f, start = 50, createdAt = 90_000)
        val ink = listOf(h, i, h.copy(id = "h copy"), afterRestart, i.copy(id = "i copy"))
        assertEquals(listOf("h", "i", "later", "h copy", "i copy"), ink.shuffled(java.util.Random(4)).sortedBy { it.id.endsWith("copy") }.inPenOrder().map { it.id })
    }

    @Test fun longPausesAreCutShort() {
        val line = InkLine.of(listOf(stroke("a", 0f to 0f, 0f to 9f, start = 0), stroke("b", 9f to 0f, 9f to 9f, start = 60_000)))
        assertEquals(450L, line.strokes[1].first().t - line.strokes[0].last().t)
    }

    @Test fun aClimbingRowIsLevelled() {
        val feet = InkLine.of(stems(8, climb = 8f)).levelled().strokes.map { it.foot() }
        assertEquals(feet.min(), feet.max(), 1.5f)
    }

    @Test fun leaningLettersStandUpright() {
        val line = InkLine.of(stems(5, lean = 20f)).upright()
        line.strokes.forEach { s -> assertEquals(s.first().x, s.last().x, 0.5f) }
        val single = InkLine.of(stems(1, lean = 20f)).upright().strokes.single()
        assertEquals("a single stroke may be a slash", 20f, single.first().x - single.last().x, 0f)
    }

    @Test fun aWavyRowIsStraightened() {
        val wave = List(24) { i ->
            val y = 100f + 12f * sin(i * 0.4f)
            stroke("$i", i * 20f to y - 40f, i * 20f to y, start = 100L + i * 100L)
        }
        val feet = InkLine.of(wave).straightened().strokes.map { it.foot() }
        assertTrue("was 24, is ${feet.max() - feet.min()}", feet.max() - feet.min() < 13f)
    }

    @Test fun smoothingKeepsTheEndsAndPacingIsEven() {
        val shaky = stroke("s", *Array(60) { i -> i * 2f to 50f + if (i % 2 == 0) 0.8f else -0.8f })
        val tall = stroke("tall", 200f to 0f, 200f to 60f, start = 9_000)
        val smooth = InkLine.of(listOf(shaky, tall)).smoothed().strokes.first()
        assertEquals(0f to 50.8f, smooth.first().x to smooth.first().y)
        assertTrue(smooth.subList(5, 55).all { it.y in 49.7f..50.3f })
        val paced = InkLine.of(listOf(shaky, tall)).evenPaced().strokes.last()
        val steps = paced.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }.dropLast(1)
        assertEquals(steps.min(), steps.max(), 0.05f)
        assertTrue(paced.zipWithNext { a, b -> b.t - a.t }.all { it == 10L })
    }
}
