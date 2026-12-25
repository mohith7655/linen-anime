package com.noteflow.pad

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.noteflow.pad.EditorHarness.Contact
import com.noteflow.pad.engine.RulerGeometry
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.RulerState
import com.noteflow.pad.model.UserPrefs
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ruler is moved and turned by its body and knobs. Its ends make it longer: a tap up to the edges of the screen, a pull as far as one likes. */
class RulerFlowTest {
    private val finger = MotionEvent.TOOL_TYPE_FINGER
    private val pen = MotionEvent.TOOL_TYPE_STYLUS

    private fun page(i: Int) = PageData(
        id = "ruler-p$i", index = i, paperTemplate = PaperTemplate.GRID.id, paperColor = PaperColor.WHITE.id, content = PageContent(),
    )

    private fun note(pages: Int) = NoteMeta(
        id = "ruler-note", notebookId = "ruler-notebook", title = "Ruler", paperTemplate = PaperTemplate.GRID.id,
        paperColor = PaperColor.WHITE.id, pageCount = pages, autoBeautify = false,
    )

    private val EditorHarness.ruler: RulerState get() = onMain { canvas.rulerState }
    private val EditorHarness.width: Float get() = onMain { canvas.width.toFloat() }

    /** The place on the screen that is so far along the ruler from its middle, and so far across it. */
    private fun EditorHarness.onRuler(along: Float, across: Float = 0f): Pair<Float, Float> = onMain {
        val at = IntArray(2)
        canvas.getLocationOnScreen(at)
        val (x, y) = RulerGeometry.toPage(canvas.rulerState, along, across)
        (at[0] + x * canvas.zoom + canvas.panX) to (at[1] + y * canvas.zoom + canvas.panY)
    }

    /** The middle of the handle at an end that is on the screen. */
    private fun EditorHarness.handle(side: Float): Pair<Float, Float> {
        val inward = minOf(15f * density / onMain { canvas.zoom }, ruler.length * 0.08f)
        return onRuler(side * (ruler.length * 0.5f - inward))
    }

    private fun EditorHarness.tapAt(place: Pair<Float, Float>, tool: Int = finger) {
        tap(place.first, place.second, tool)
        settle(700)
    }

    private fun EditorHarness.pull(from: Pair<Float, Float>, dx: Float, dy: Float = 0f, tool: Int = finger) {
        drag((0..24).map { (from.first + dx * it / 24) to (from.second + dy * it / 24) }, tool, stepMs = 10)
        settle(400)
    }

    private fun EditorHarness.openWithRuler(prefs: UserPrefs = UserPrefs(autoBeautify = false), portrait: Boolean = true) {
        open(note(2), listOf(page(0), page(1)), prefs, portrait)
        click("Ruler")
        assertTrue(ruler.visible)
    }

    private fun EditorHarness.assertAcross(what: String) {
        val gap = 10f * density
        val (left, _) = onRuler(-ruler.length * 0.5f)
        val (right, _) = onRuler(ruler.length * 0.5f)
        assertTrue("$what: from $left to $right of $width", left in 0f..gap && right in width - gap..width)
    }

    @Test
    fun aTapOnAnEndMakesItReachAcrossTheScreenAndBack() {
        EditorHarness().use { h ->
            h.openWithRuler()
            val first = h.ruler
            val (l, _) = h.onRuler(-first.length * 0.5f)
            val (r, _) = h.onRuler(first.length * 0.5f)
            assertTrue("it comes with both ends on the screen: $l to $r", l > 20f && r < h.width - 20f)
            h.screenshot("ruler-first")
            for ((tool, side) in listOf(finger to 1f, finger to -1f, pen to 1f, pen to -1f)) {
                val what = "${if (tool == pen) "pen" else "finger"}, end $side"
                h.tapAt(h.handle(side), tool)
                h.assertAcross(what)
                assertEquals("$what: on the same line", first.centerY, h.ruler.centerY, 0.01f)
                if (tool == finger && side == 1f) h.screenshot("ruler-across")
                h.tapAt(h.handle(side), tool)
                assertEquals("$what: back to the length it had", first.length, h.ruler.length, 0.5f)
            }
            assertEquals("no ink", 0, h.content().strokes.size)

            // A finger that rests on an end only holds the ruler.
            val (x, y) = h.handle(1f)
            h.tap(x, y, finger, holdMs = 1100)
            h.settle(400)
            assertEquals("held, not tapped", first.length, h.ruler.length, 0.5f)

            // Moved while it is long, it still gets shorter by a tap.
            h.tapAt(h.handle(1f))
            h.pull(h.onRuler(0f), dx = 0f, dy = 260f)
            h.assertAcross("moved down")
            h.tapAt(h.handle(-1f))
            assertEquals(first.length, h.ruler.length, 0.5f)
        }
    }

    @Test
    fun anEndCanBePulled() {
        EditorHarness().use { h ->
            h.openWithRuler()
            for (tool in listOf(finger, pen)) for (side in listOf(1f, -1f)) {
                val what = "${if (tool == pen) "pen" else "finger"}, end $side"
                val before = h.ruler
                val still = h.onRuler(-side * before.length * 0.5f)
                val pulled = h.onRuler(side * before.length * 0.5f)
                val by = 60f * h.density
                h.pull(h.handle(side), dx = side * by, tool = tool)
                val after = h.onRuler(-side * h.ruler.length * 0.5f)
                assertEquals("$what: the other end stays", still.first, after.first, 1.5f)
                assertEquals("$what: the end goes along", pulled.first + side * by, h.onRuler(side * h.ruler.length * 0.5f).first, 12f * h.density)
                assertTrue("$what: longer", h.ruler.length > before.length)
                h.pull(h.handle(side), dx = -side * by, tool = tool)
                assertEquals("$what: and shorter again", before.length, h.ruler.length, 24f * h.density / h.onMain { h.canvas.zoom })
            }
            assertEquals("no ink", 0, h.content().strokes.size)
        }
    }

    @Test
    fun anEndThatIsOffTheScreenIsStillAtHand() {
        EditorHarness().use { h ->
            h.openWithRuler()
            h.tapAt(h.handle(1f))
            h.zoomTo(h.onMain { h.canvas.zoom } * 2f)
            // Its own ends are far outside now. The handles wait at the edges of the screen.
            val (left, _) = h.onRuler(-h.ruler.length * 0.5f)
            val (right, _) = h.onRuler(h.ruler.length * 0.5f)
            assertTrue("from $left to $right", left < -50f && right > h.width + 50f)
            h.screenshot("ruler-ends-outside")
            val before = h.ruler
            val y = h.onRuler(0f).second
            // Outward there is nothing to gain. Inward the end comes along with its handle, and the other one stays outside.
            h.pull((h.width - 26f * h.density) to y, dx = 20f * h.density)
            assertEquals(before, h.ruler)
            h.pull((h.width - 21f * h.density) to y, dx = -80f * h.density)
            val end = h.onRuler(h.ruler.length * 0.5f).first
            assertTrue("its end is at $end of ${h.width}", abs(end - (h.width - 86f * h.density)) < 14f * h.density)
            assertEquals("the other end stays", left, h.onRuler(-h.ruler.length * 0.5f).first, 2f)
            assertTrue("the note is still open", h.shows("Pen", false))

            // Swiping in from the side brings the end, it does not leave the note.
            h.pull((2f * h.density) to y, dx = 120f * h.density)
            assertTrue("the note is still open", h.shows("Pen", false))
            assertTrue("the left end is on the screen", h.onRuler(-h.ruler.length * 0.5f).first > 60f * h.density)
            h.tapAt(h.handle(-1f))
            h.assertAcross("from short to long")

            // It already reaches across what is on the screen, so another tap makes it shorter, with both ends in sight.
            h.tapAt((21f * h.density) to h.onRuler(0f).second)
            val l = h.onRuler(-h.ruler.length * 0.5f).first
            val r = h.onRuler(h.ruler.length * 0.5f).first
            assertTrue("both ends are on the screen: $l to $r", l > 0f && r < h.width)
            h.tapAt(h.handle(-1f))
            h.assertAcross("across the enlarged page")
        }
    }

    @Test
    fun aLineRunsAlongTheWholeRuler() {
        EditorHarness().use { h ->
            h.openWithRuler(UserPrefs(autoBeautify = false, fullScreenPage = true))
            h.tapAt(h.handle(1f))
            h.assertAcross("full screen")
            val half = h.ruler.length * 0.5f
            val thick = h.ruler.halfThickness
            // Above the upper edge, from one end to the other, right past both handles
            val from = h.onRuler(-half + 12f, -thick - 14f)
            val to = h.onRuler(half - 12f, -thick - 14f)
            h.drag((0..60).map { i -> (from.first + (to.first - from.first) * i / 60) to (from.second + 5f * (i % 3 - 1)) }, pen, stepMs = 8)
            h.settle(400)
            h.screenshot("ruler-line")
            val line = h.content().strokes.single()
            val ys = line.points.map { it.y }
            assertTrue("straight: ${ys.min()} to ${ys.max()}", ys.max() - ys.min() < 0.6f)
            assertTrue("as long as the ruler: ${line.points.last().x - line.points.first().x} of ${half * 2}", line.points.last().x - line.points.first().x > half * 2f - 60f)
        }
    }

    @Test
    fun itCanStillBeMovedAndTurned() {
        EditorHarness().use { h ->
            h.openWithRuler()
            val start = h.ruler
            h.pull(h.onRuler(0f), dx = 40f, dy = 180f)
            assertTrue("moved down: ${start.centerY} to ${h.ruler.centerY}", h.ruler.centerY > start.centerY + 100f)
            assertEquals(start.length, h.ruler.length, 0.01f)
            assertEquals(0f, h.ruler.angleDeg, 0.01f)

            // The knob beside the right end, a quarter of a turn
            val zoom = h.onMain { h.canvas.zoom }
            val knob = h.ruler.length * 0.5f - minOf(64f * h.density / zoom, h.ruler.length * 0.3f)
            val (mx, my) = h.onRuler(0f)
            val r = knob * zoom
            h.drag((0..30).map { i -> Math.toRadians(3.0 * i).let { a -> (mx + r * Math.cos(a).toFloat()) to (my + r * Math.sin(a).toFloat()) } }, finger, stepMs = 12)
            h.settle(400)
            assertEquals("upright", 90f, h.ruler.angleDeg, 0.01f)
            assertEquals(start.length, h.ruler.length, 0.01f)
            h.screenshot("ruler-upright")

            // Upright it reaches from the top bar to the lower end of the screen.
            h.tapAt(h.handle(1f))
            val top = h.onRuler(-h.ruler.length * 0.5f).second
            val bottom = h.onRuler(h.ruler.length * 0.5f).second
            val bar = h.placeOf("Pen").bottom
            assertTrue("from $top (the bar ends at $bar) to $bottom", top > bar - 3f * h.density && bottom > h.onMain { h.canvas.height } * 0.85f)
            h.screenshot("ruler-upright-across")
            h.tapAt(h.handle(-1f))
            assertEquals(start.length, h.ruler.length, 0.5f)
            assertEquals("no ink", 0, h.content().strokes.size)
        }
    }

    /** The pen is in one hand, just above the screen. That hand may touch an end by accident, the other one means it. */
    @Test
    fun aTapOfTheHandThatHoldsThePenDoesNotCount() {
        EditorHarness().use { h ->
            h.openWithRuler()
            val first = h.ruler.length
            val (x, y) = h.handle(1f)
            fun tapWithPenAt(px: Float, py: Float) {
                h.onMain {
                    val at = IntArray(2).also(h.canvas::getLocationOnScreen)
                    val now = SystemClock.uptimeMillis()
                    val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = pen })
                    val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = px - at[0]; this.y = py - at[1] })
                    val hover = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
                    h.canvas.onHoverEvent(hover)
                    hover.recycle()
                }
                h.tapAt(x to y)
            }
            tapWithPenAt(x - 110f * h.density, y - 90f * h.density)
            assertEquals("the hand with the pen", first, h.ruler.length, 0.5f)
            tapWithPenAt(x - 420f * h.density, y - 90f * h.density)
            h.assertAcross("the other hand")
        }
    }

    @Test
    fun thePenUsesItWhileTheHandRests() {
        EditorHarness().use { h ->
            h.openWithRuler()
            val before = h.ruler
            val (x, y) = h.handle(1f)
            val hand = Contact(0, finger, x - 40f * h.density, y + 190f * h.density, major = 90f * h.density)
            val tip = Contact(1, pen, x, y)
            val t = SystemClock.uptimeMillis()
            h.injectAll(MotionEvent.ACTION_DOWN, listOf(hand), hand, t)
            SystemClock.sleep(150)
            h.injectAll(MotionEvent.ACTION_POINTER_DOWN, listOf(hand, tip), tip, t)
            repeat(20) {
                tip.x += 3f * h.density
                SystemClock.sleep(12)
                h.injectAll(MotionEvent.ACTION_MOVE, listOf(hand, tip), tip, t)
            }
            h.injectAll(MotionEvent.ACTION_POINTER_UP, listOf(hand, tip), tip, t)
            h.injectAll(MotionEvent.ACTION_UP, listOf(hand), hand, t)
            h.settle(400)
            assertTrue("${before.length} to ${h.ruler.length}", h.ruler.length > before.length + 40f)
            assertEquals("no ink", 0, h.content().strokes.size)
        }
    }

    @Test
    fun aFingerHoldsItWhileThePenDrawsAlongIt() {
        EditorHarness().use { h ->
            h.openWithRuler()
            val before = h.ruler
            val (x, y) = h.onRuler(0f)
            val hold = Contact(0, finger, x, y)
            val start = h.onRuler(-before.length * 0.3f, -before.halfThickness - 10f)
            val tip = Contact(1, pen, start.first, start.second)
            val t = SystemClock.uptimeMillis()
            h.injectAll(MotionEvent.ACTION_DOWN, listOf(hold), hold, t)
            SystemClock.sleep(600)
            h.injectAll(MotionEvent.ACTION_POINTER_DOWN, listOf(hold, tip), tip, t)
            repeat(40) {
                tip.x += 4f * h.density
                hold.x += 0.2f
                SystemClock.sleep(8)
                h.injectAll(MotionEvent.ACTION_MOVE, listOf(hold, tip), tip, t)
            }
            h.injectAll(MotionEvent.ACTION_POINTER_UP, listOf(hold, tip), tip, t)
            h.injectAll(MotionEvent.ACTION_UP, listOf(hold), hold, t)
            h.settle(400)
            assertEquals("the ruler lies still", before, h.ruler)
            val line = h.content().strokes.single()
            val ys = line.points.map { it.y }
            assertTrue("a straight line: ${ys.min()} to ${ys.max()}", ys.max() - ys.min() < 0.6f)
        }
    }

    @Test
    fun twoFingersMoveThePageEvenIfOneLandsOnIt() {
        EditorHarness().use { h ->
            h.openWithRuler(UserPrefs(autoBeautify = false, fullScreenPage = true))
            val before = h.ruler
            val panY = h.onMain { h.canvas.panY }
            val (x, y) = h.onRuler(0f)
            val a = Contact(0, finger, x, y)
            val b = Contact(1, finger, x + 70f * h.density, y + 130f * h.density)
            val t = SystemClock.uptimeMillis()
            h.injectAll(MotionEvent.ACTION_DOWN, listOf(a), a, t)
            SystemClock.sleep(30)
            h.injectAll(MotionEvent.ACTION_POINTER_DOWN, listOf(a, b), b, t)
            repeat(20) {
                a.y -= 6f * h.density
                b.y -= 6f * h.density
                SystemClock.sleep(12)
                h.injectAll(MotionEvent.ACTION_MOVE, listOf(a, b), b, t)
            }
            SystemClock.sleep(150)
            h.injectAll(MotionEvent.ACTION_MOVE, listOf(a, b), b, t)
            h.injectAll(MotionEvent.ACTION_POINTER_UP, listOf(a, b), b, t)
            h.injectAll(MotionEvent.ACTION_UP, listOf(a), a, t)
            h.settle(700)
            assertEquals("the ruler keeps its place on the paper", before, h.ruler)
            assertTrue("the page has moved: $panY to ${h.onMain { h.canvas.panY }}", h.onMain { h.canvas.panY } < panY - 60f * h.density)
        }
    }
}
