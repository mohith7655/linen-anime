package com.noteflow.pad.engine

import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.RulerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** One dp is two page units here, unless a test says otherwise. */
class RulerGeometryTest {
    private val dp = 2f
    private val screen = FloatRect(0f, 100f, 1600f, 2400f)
    private val ruler = RulerState(visible = true, centerX = 800f, centerY = 1000f, length = 960f)

    private fun grips(r: RulerState, area: FloatRect = screen, unit: Float = dp) = RulerGeometry.grips(r, area, unit)

    /** The two ends of the ruler on the page. */
    private fun ends(r: RulerState) = RulerGeometry.toPage(r, -r.length / 2f, 0f) to RulerGeometry.toPage(r, r.length / 2f, 0f)

    @Test
    fun theEndsTheKnobsAndTheBodyAreHeldApart() {
        val g = grips(ruler)!!
        assertEquals(-480f, g.left!!, 0.01f)
        assertEquals(480f, g.right!!, 0.01f)
        for (wide in listOf(true, false)) {
            fun endAt(lx: Float, ly: Float = 0f) = RulerGeometry.endAt(ruler, g, 800f + lx, 1000f + ly, dp, wide)
            fun knobAt(lx: Float) = RulerGeometry.isOnKnob(ruler, g, 800f + lx, 1000f, dp, wide)
            assertEquals("The left end", -1f, endAt(-470f))
            assertEquals("The right end", 1f, endAt(470f))
            assertEquals("The middle of the handle", 1f, endAt(480f - g.endWidth / 2f))
            assertEquals("The middle of the ruler is no end", 0f, endAt(0f))
            assertEquals("The knob is no end", 0f, endAt(g.knob(1f)!!))
            assertTrue("The left knob", knobAt(g.knob(-1f)!!))
            assertTrue("The right knob", knobAt(g.knob(1f)!!))
            assertFalse("The end is no knob", knobAt(470f))
            assertFalse("The middle is no knob", knobAt(0f))
            assertTrue("The body", RulerGeometry.isOnBody(ruler, 800f, 1030f, dp, wide))
        }
    }

    @Test
    fun aFingerMayMissAnEndButAPenBesideItDraws() {
        val g = grips(ruler)!!
        fun endAt(lx: Float, ly: Float, wide: Boolean) = RulerGeometry.endAt(ruler, g, 800f + lx, 1000f + ly, dp, wide)
        assertEquals("A finger 15 dp beyond the end", 1f, endAt(510f, 0f, wide = true))
        assertEquals("A pen there writes", 0f, endAt(510f, 0f, wide = false))
        assertEquals("A pen on the edge of the ruler draws along it", 0f, endAt(460f, -54f, wide = false))
        assertEquals("And beside it", 0f, endAt(460f, 60f, wide = false))
        assertFalse("Not the body either", RulerGeometry.isOnBody(ruler, 1260f, 946f, dp, wide = false))
        // From afar the ruler is thin, but a finger is not
        val far = 12f
        val seenFromAfar = grips(ruler, FloatRect(-3000f, -3000f, 3000f, 3000f), far)!!
        assertEquals("A finger 20 dp above a thin ruler", 1f, RulerGeometry.endAt(ruler, seenFromAfar, 1270f, 1000f - 240f, far, wide = true))
    }

    @Test
    fun theHandlesKeepTheirSizeOnTheScreen() {
        val long = ruler.copy(length = 3000f)
        val wideScreen = FloatRect(-4000f, -4000f, 4000f, 4000f)
        val near = grips(long, wideScreen, 1f)!!
        val far = grips(long, wideScreen, 4f)!!
        assertEquals(near.endWidth * 4f, far.endWidth, 0.01f)
        assertEquals(near.knobInset * 4f, far.knobInset, 0.01f)
        // A ruler that looks short still has room for all of them
        for (unit in listOf(1f, 3f, 6f, 11f)) {
            val g = grips(ruler, wideScreen, unit)!!
            val radius = RulerGeometry.knobRadius(ruler, unit)
            assertTrue("The knob is beside the handle at $unit", g.knobInset - radius > g.endWidth)
            assertTrue("The knobs are apart at $unit", g.knob(1f)!! - radius > 0f)
        }
    }

    @Test
    fun anEndThatIsOffTheScreenIsHeldAtTheEdgeOfTheScreen() {
        val long = ruler.copy(length = 5000f)
        val g = grips(long)!!
        val left = RulerGeometry.toPage(long, g.left!!, 0f).first
        val right = RulerGeometry.toPage(long, g.right!!, 0f).first
        assertTrue("At the left edge: $left", left in 0f..20f)
        assertTrue("At the right edge: $right", right in 1580f..1600f)
        assertEquals("There it can be held", 1f, RulerGeometry.endAt(long, g, right - 10f, 1000f, dp, wide = true))

        // Moved to the side, it has its own end on the screen and the other one at the edge
        val aside = ruler.copy(centerX = 1500f)
        val g2 = grips(aside)!!
        assertEquals(-480f, g2.left!!, 0.01f)
        assertTrue(RulerGeometry.toPage(aside, g2.right!!, 0f).first in 1580f..1600f)

        // With only a bit of it left there is one end, and none when it is gone
        val almostGone = grips(ruler.copy(centerX = 2000f))!!
        assertNotNull(almostGone.left)
        assertNull(almostGone.right)
        assertNull(grips(ruler.copy(centerX = 4000f)))
    }

    @Test
    fun pullingAnEndKeepsTheOtherOneAndTheScaleInPlace() {
        for (angle in listOf(0f, 30f, 90f, -135f)) for (side in listOf(-1f, 1f)) {
            val r = ruler.copy(angleDeg = angle, scaleOrigin = 5f)
            val (anchorX, anchorY) = RulerGeometry.toPage(r, -side * 480f, 0f)
            val (toX, toY) = RulerGeometry.toPage(r, side * 1000f, 37f)
            val longer = RulerGeometry.resizeFromAnchor(r, side, anchorX, anchorY, toX, toY, ahead = 20f)
            assertEquals("From -480 to 1020 at $angle", 1500f, longer.length, 0.5f)
            val stays = RulerGeometry.toPage(longer, -side * longer.length / 2f, 0f)
            assertEquals("The other end stays at $angle", anchorX, stays.first, 0.5f)
            assertEquals("The other end stays at $angle", anchorY, stays.second, 0.5f)
            val markBefore = RulerGeometry.toPage(r, r.scaleOrigin, 0f)
            val markAfter = RulerGeometry.toPage(longer, longer.scaleOrigin, 0f)
            assertEquals("The marks stay at $angle", markBefore.first, markAfter.first, 0.5f)
            assertEquals("The marks stay at $angle", markBefore.second, markAfter.second, 0.5f)
            val shortest = RulerGeometry.resizeFromAnchor(r, side, anchorX, anchorY, anchorX, anchorY)
            assertEquals("It cannot vanish", RulerGeometry.MIN_LENGTH, shortest.length, 0.01f)
        }
    }

    @Test
    fun aTapOnAnEndReachesAcrossTheScreenAndBack() {
        assertFalse(RulerGeometry.reachesAcross(ruler, screen, dp))
        val across = RulerGeometry.tapEnd(ruler, screen, dp)
        val (a, b) = ends(across)
        assertTrue("From the left edge: ${a.first}", a.first in 0f..20f)
        assertTrue("To the right edge: ${b.first}", b.first in 1580f..1600f)
        assertEquals("At the same height", 1000f, across.centerY, 0.01f)
        assertTrue(RulerGeometry.reachesAcross(across, screen, dp))

        val back = RulerGeometry.tapEnd(across, screen, dp)
        assertEquals("As long as it was", 960f, back.length, 0.5f)
        assertFalse(RulerGeometry.reachesAcross(back, screen, dp))

        // Also after it was moved up or down, and a bit to the side
        val moved = across.copy(centerX = across.centerX + 60f, centerY = 1700f)
        assertEquals("It gets shorter after moving", 960f, RulerGeometry.tapEnd(moved, screen, dp).length, 0.5f)

        // It remembers a length that was set by pulling
        val own = ruler.copy(length = 700f)
        assertEquals(700f, RulerGeometry.tapEnd(RulerGeometry.tapEnd(own, screen, dp), screen, dp).length, 0.5f)
    }

    @Test
    fun aTapOnAnEndKeepsTheRulerOnItsLine() {
        for (angle in listOf(0f, 20f, 45f, 90f, -60f, 135f, 180f)) {
            // Its middle is far off the screen, but it runs across it
            val base = RulerState(visible = true, centerX = 800f, centerY = 1200f, angleDeg = angle, length = 9000f)
            val (x, y) = RulerGeometry.toPage(base, 3000f, 0f)
            val r = base.copy(centerX = x, centerY = y)
            val once = RulerGeometry.tapEnd(r, screen, dp)
            val twice = RulerGeometry.tapEnd(once, screen, dp)
            for (after in listOf(once, twice)) {
                val (_, offLine) = RulerGeometry.toLocal(r, after.centerX, after.centerY)
                assertTrue("Off its line by $offLine at $angle", abs(offLine) < 0.5f)
                val (a, b) = ends(after)
                for ((px, py) in listOf(a, b)) {
                    assertTrue("$px at $angle", px in -1f..1601f)
                    assertTrue("$py at $angle", py in 99f..2401f)
                }
            }
        }
    }

    @Test
    fun switchedOnItLiesInTheMiddleAndFits() {
        val on = RulerGeometry.switchedOn(RulerState(), screen, dp)
        assertTrue(on.visible)
        assertEquals(800f, on.centerX, 0.01f)
        assertEquals(1250f, on.centerY, 0.01f)
        assertEquals(960f, on.length, 0.01f)
        // Close up there is less to see of the page
        val closeUp = RulerGeometry.switchedOn(RulerState(), FloatRect(300f, 300f, 1000f, 1300f), 1f)
        assertTrue("Both ends are on the screen: ${closeUp.length}", closeUp.length in 360f..600f)
        // From afar it would look tiny
        val afar = RulerGeometry.switchedOn(RulerState(), FloatRect(-6000f, -6000f, 6000f, 6000f), 11f)
        assertTrue("Large enough to take hold of: ${afar.length}", afar.length >= 2600f)
        // One that reached across the screen does so again
        val across = RulerGeometry.tapEnd(ruler, screen, dp)
        assertTrue(RulerGeometry.reachesAcross(RulerGeometry.switchedOn(across.copy(visible = false), screen, dp), screen, dp))
    }
}
