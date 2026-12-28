package com.noteflow.pad

import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.unit.dp
import com.noteflow.pad.engine.LinenInks
import com.noteflow.pad.engine.ModelStatus
import com.noteflow.pad.engine.PageRenderer
import com.noteflow.pad.engine.TextSizing
import com.noteflow.pad.engine.certainty
import com.noteflow.pad.engine.isDoubtful
import com.noteflow.pad.engine.otherReadings
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.BeautifyFont
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.model.TextSizeChoice
import com.noteflow.pad.model.UserPrefs
import com.noteflow.pad.ui.components.EditorBars
import com.noteflow.pad.ui.components.RadialPaletteGeometry
import com.noteflow.pad.ui.components.ThumbnailsSidebarWidth
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uses the real editor with a pen and a finger, the way a person does. */
class EditorFlowTest {
    private fun page(i: Int, vararg texts: String) = PageData(
        id = "flow-p$i", index = i, paperTemplate = PaperTemplate.GRID.id, paperColor = PaperColor.BLACK.id,
        content = PageContent(
            texts = texts.mapIndexed { n, text ->
                BeautifiedTextItem(id = "flow-t$i-$n", text = text, x = 420f, baselineY = 700f + n * 112f, fontSize = 60f, colorArgb = 0xFFF0F0F2)
            },
        ),
    )

    private fun note(pages: Int, auto: Boolean = false) = NoteMeta(
        id = "flow-note", notebookId = "flow-notebook", title = "Flow", paperTemplate = PaperTemplate.GRID.id,
        paperColor = PaperColor.BLACK.id, pageCount = pages, autoBeautify = auto,
    )

    private fun EditorHarness.reader() {
        runBlocking { app.beautifyEngine.ensureModelReady("en-US") }
        assertEquals(ModelStatus.READY, app.beautifyEngine.statusFor("en-US"))
    }

    /** "hello" with an h of 90 page units at scale 1, starting at x, y. */
    private fun hello(x: Float, y: Float, k: Float): List<List<Pair<Float, Float>>> {
        fun p(vararg q: Pair<Float, Float>) = q.map { (a, b) -> (x + (a - 100f) * k) to (y + (b - 100f) * k) }
        val o = (0..14).map { i ->
            val a = i * (2.0 * Math.PI / 14.0)
            (292f + cos(a).toFloat() * 19f) to (166f + sin(a).toFloat() * 23f)
        }.toTypedArray()
        return listOf(
            p(100f to 100f, 100f to 190f, 100f to 145f, 118f to 132f, 134f to 142f, 136f to 190f),
            p(158f to 165f, 192f to 160f, 186f to 140f, 162f to 144f, 158f to 172f, 174f to 190f, 196f to 184f),
            p(216f to 100f, 218f to 182f, 226f to 190f),
            p(246f to 100f, 248f to 182f, 256f to 190f),
            p(*o),
        )
    }

    /** "yoo" with small letters 42 page units tall at scale 1. The first "o" begins at x + 52, and the top of all is at y. */
    private fun yoo(x: Float, y: Float, k: Float): List<List<Pair<Float, Float>>> {
        fun p(vararg q: Pair<Float, Float>) = q.map { (a, b) -> (x + a * k) to (y + b * k) }
        fun ring(left: Float) = (0..16).map { i ->
            val a = -Math.PI / 2 - 2 * Math.PI * i / 16
            (left + 19f + 19f * cos(a).toFloat()) to (21f + 21f * sin(a).toFloat())
        }.toTypedArray()
        return listOf(p(0f to 2f, 8f to 20f, 19f to 40f), p(38f to 0f, 26f to 30f, 8f to 68f, -2f to 84f), p(*ring(52f)), p(*ring(104f)))
    }

    private fun EditorHarness.text(page: Int = 0) = content(page).texts.joinToString(" ") { it.text }

    private fun EditorHarness.log(message: String) {
        Log.i(TAG, message)
    }

    private fun EditorHarness.waitForText(page: Int = 0) =
        waitUntil("the handwriting became text", 20_000) { canvas.pages[page].content.texts.isNotEmpty() }

    /** How many of 12 hues are clearly visible in a part of the page. */
    private fun EditorHarness.huesIn(box: FloatRect): Set<Int> {
        val shot = inst.uiAutomation.takeScreenshot()
        val (l, t) = screen(box.left, box.top)
        val (r, b) = screen(box.right, box.bottom)
        val count = IntArray(12)
        val hsv = FloatArray(3)
        for (y in t.toInt().coerceAtLeast(0) until b.toInt().coerceAtMost(shot.height)) {
            for (x in l.toInt().coerceAtLeast(0) until r.toInt().coerceAtMost(shot.width)) {
                Color.colorToHSV(shot.getPixel(x, y), hsv)
                if (hsv[1] > 0.35f && hsv[2] > 0.5f) count[(hsv[0] / 30f).toInt() % 12]++
            }
        }
        return count.indices.filter { count[it] > 60 }.toSet()
    }

    private class Panel(val name: String, val sign: String, val open: EditorHarness.() -> Unit)

    private val panels = listOf(
        Panel("pen settings", "Stroke width") { click("Pen") },
        Panel("colors", "Eyedropper") { click("Color 1") },
        Panel("beautify", "Convert as I write") { showSecondBar(); click("Beautify options") },
        Panel("more", "Clear page content") { click("More options") },
        Panel("pages", "Thumbnails") { showSecondBar(); click("Manage pages") },
        Panel("export", "Share / Export PDF file") { click("Share or export") },
    )

    @Test
    fun aTapOutsideOnlyClosesThePanel() {
        EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)))
            val (px, py) = h.visibleCenter()
            // Below every panel. Only the thumbnails go down that far, and they stand at the left.
            val (sx, sy) = h.screen(px, py).let { (x, y) -> x to y + h.onMain { h.canvas.height } * 0.36f }
            val palm = {
                val t = SystemClock.uptimeMillis()
                h.inject(MotionEvent.ACTION_DOWN, sx + 200f, sy + 160f, t, MotionEvent.TOOL_TYPE_FINGER, major = 60f)
                SystemClock.sleep(60)
                h.inject(MotionEvent.ACTION_CANCEL, sx + 200f, sy + 160f, t, MotionEvent.TOOL_TYPE_FINGER, major = 60f)
            }
            val taps = listOf<Pair<String, () -> Unit>>(
                "pen tap" to { h.tap(sx, sy) },
                // A hand does not wait until the app has caught up.
                "two pen taps" to { val t = SystemClock.uptimeMillis(); repeat(2) { h.tap(sx + 5f * it, sy, sync = false, at = t + 135L * it); SystemClock.sleep(90) } },
                "three pen taps" to { val t = SystemClock.uptimeMillis(); repeat(3) { h.tap(sx, sy, sync = false, at = t + 165L * it); SystemClock.sleep(120) } },
                "finger tap" to { h.tap(sx, sy, MotionEvent.TOOL_TYPE_FINGER) },
                "palm, then pen" to { palm(); h.tap(sx, sy) },
                "long pen press" to { h.tap(sx, sy, holdMs = 700) },
            )
            val failures = mutableListOf<String>()
            for (panel in panels) for ((how, tap) in taps) {
                // The guard after the previous case must not hide a problem in this one.
                h.settle(700)
                panel.open(h)
                assertTrue("${panel.name} did not open: ${h.labels().map { it.first }}", h.shows(panel.sign))
                tap()
                h.settle(500)
                val ink = h.content().strokes.size + h.content(1).strokes.size
                val open = h.shows(panel.sign)
                if (open || ink != 0) failures += "${panel.name}, $how: open=$open strokes=$ink"
                if (h.shows("Undo", false)) h.log("${panel.name}, $how ok=${!open && ink == 0}")
                if (open) h.tap(sx, sy, MotionEvent.TOOL_TYPE_FINGER)
            }
            assertEquals(emptyList<String>(), failures)
        }
    }

    @Test
    fun buttonsOutsideThePanelWorkAndCloseIt() {
        EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)))
            h.showSecondBar()
            h.click("Pen")
            assertTrue(h.shows("Stroke width"))
            assertTrue(h.shows("1 / 2", false))
            h.click("Next page")
            assertFalse("a tap on the page button closes the panel", h.shows("Stroke width"))
            assertTrue("and still turns the page", h.soon({ it }) { h.shows("2 / 2", false) })

            h.click("More options")
            h.click("Beautify options")
            assertTrue("one panel can lead to another", h.shows("Convert as I write"))
            val pen = h.placeOf("Pen")
            h.click("Pen")
            assertTrue("the button of another panel opens that one", h.shows("Stroke width") && !h.shows("Convert as I write"))
            // By position, because the panel is called "Pen" too.
            h.tap(pen.exactCenterX(), pen.exactCenterY(), MotionEvent.TOOL_TYPE_FINGER)
            h.settle(350)
            assertFalse("the same button closes it", h.shows("Stroke width"))

            // Inside a panel nothing closes and nothing is drawn.
            h.click("Pen")
            val label = h.placeOf("Opacity")
            h.tap(label.exactCenterX(), label.exactCenterY())
            h.settle(300)
            assertTrue(h.shows("Stroke width"))
            assertEquals(0, h.content().strokes.size)
        }
    }

    @Test
    fun writingStraightAfterClosingAPanelIsKeptWhole() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)))
            h.click("Pen")
            val (px, py) = h.visibleCenter()
            val (sx, sy) = h.screen(px, py + 200f)
            h.tap(sx, sy)
            SystemClock.sleep(60)
            h.drag((0..30).map { (sx - 150f + it * 10f) to (sy + 40f) })
            h.settle(400)
            assertFalse(h.shows("Stroke width"))
            val stroke = h.content().strokes.single()
            val zoom = h.onMain { h.canvas.zoom }
            assertEquals("the stroke starts where the pen went down", px - 150f / zoom, stroke.points.first().x, 3f)
            assertEquals(300f / zoom, stroke.rawBounds().width, 6f)

            // A moment later a dot is a dot again.
            h.settle(700)
            h.tap(sx, sy + 120f)
            h.settle(300)
            assertEquals(2, h.content().strokes.size)
        }
    }

    /** Holds the pen still until the ring of tools is there, slides it so many radii to [deg], and lifts it. */
    private fun EditorHarness.holdAndSlide(x: Float, y: Float, deg: Float, far: Float) {
        val r = RadialPaletteGeometry.RADIUS.value * density * far
        val a = Math.toRadians(deg.toDouble())
        val t = SystemClock.uptimeMillis()
        inject(MotionEvent.ACTION_DOWN, x, y, t)
        val end = t + 4000 * patience
        while (!shows("Tool ring", false) && SystemClock.uptimeMillis() < end) SystemClock.sleep(60)
        val opened = shows("Tool ring", false)
        for (i in 1..6) {
            inject(MotionEvent.ACTION_MOVE, x + r * i / 6 * cos(a).toFloat(), y + r * i / 6 * sin(a).toFloat(), t)
            SystemClock.sleep(16)
        }
        // In any case, or Android would ignore the pen in whatever comes next.
        inject(MotionEvent.ACTION_UP, x + r * cos(a).toFloat(), y + r * sin(a).toFloat(), t)
        assertTrue("the ring opens under a pen that is held", opened)
        settle(400)
    }

    @Test
    fun thePenPicksFromTheRingThatOpensUnderIt() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)))
            val (px, py) = h.visibleCenter()
            val (x, y) = h.screen(px, py)
            fun tool() = h.onMain { h.canvas.activeTool }
            fun open() = h.shows("Tool ring", false)

            h.holdAndSlide(x, y, deg = -34f, far = 0.7f)
            assertEquals(EditorTool.ERASER, tool())
            assertFalse("it closes", open())
            h.holdAndSlide(x, y, deg = -72f, far = 1.7f)
            assertEquals("a longer flick does it too", EditorTool.HIGHLIGHTER, tool())
            h.holdAndSlide(x, y, deg = 90f, far = 0.72f)
            assertEquals("the ink in the middle", LinenInks.quick[1].onBlack, h.onMain { h.canvas.inkColorArgb })
            assertEquals(EditorTool.HIGHLIGHTER, tool())

            // Lifted where it was held, the ring stays to be tapped.
            h.holdAndSlide(x, y, deg = 0f, far = 0f)
            assertTrue("it stays open", open())
            val r = RadialPaletteGeometry.RADIUS.value * h.density
            val a = Math.toRadians(-110.0)
            h.tap(x + 0.7f * r * cos(a).toFloat(), y + 0.7f * r * sin(a).toFloat())
            // For a moment after a tap that closes something, the page waits to see whether the pen really means it.
            h.settle(700)
            assertEquals(EditorTool.BALLPOINT, tool())
            assertFalse(open())
            h.holdAndSlide(x, y, deg = 0f, far = 0f)
            h.tap(x, y + 2.2f * r)
            h.settle(700)
            assertFalse("a tap beside it only closes it", open())
            assertEquals(EditorTool.BALLPOINT, tool())

            // The shapes are on the left, where no hand covers them.
            h.holdAndSlide(x, y, deg = 180f, far = 1.2f)
            assertTrue("the shape in the middle of the fan", h.shows("Drag to draw Triangle"))
            h.click("Cancel")
            h.holdAndSlide(x, y, deg = 0f, far = 1.2f)
            assertFalse("there are none on the right", h.shows("Drag to draw", false))
            assertFalse(open())
            val right = h.onMain { h.canvas.width } - 24f
            h.holdAndSlide(right, y, deg = 180f, far = 2f)
            assertTrue("near the right edge as well", h.shows("Drag to draw"))
            h.click("Cancel")

            assertEquals("none of that is ink", 0, h.content().strokes.size)
            assertEquals(0, h.content().shapes.size)
            h.holdAndSlide(x, y, deg = -110f, far = 0.7f)
            h.drag((0..20).map { (x - 100f + it * 10f) to y })
            h.settle(300)
            assertEquals("and the pen writes again right away", 1, h.content().strokes.size)
        }
    }

    /** The eraser had already begun when the ring opened. That is forgotten, and what is written next shows. */
    @Test
    fun theRingOverTheEraserTakesNothingAway() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)))
            h.zoomTo(1.6f)
            val (px, py) = h.visibleCenter()
            val (x, y) = h.screen(px, py)
            h.drag((0..30).map { (x - 150f + it * 10f) to y })
            h.settle(200)
            val before = h.content()
            assertEquals(1, before.strokes.size)

            h.click("Eraser")
            h.holdAndSlide(x, y, deg = -110f, far = 0.7f)
            assertEquals(EditorTool.BALLPOINT, h.onMain { h.canvas.activeTool })
            assertEquals("the line is still whole", before.strokes, h.content().strokes)

            h.click("Rainbow pen")
            h.drag((0..60).map { (x - 270f + it * 9f) to (y + 200f + 34f * sin(it / 5f)) })
            h.settle(300)
            assertEquals(2, h.content().strokes.size)
            val seen = h.huesIn(h.content().strokes.last().bounds())
            h.screenshot("flow-ring-over-eraser")
            assertTrue("the new line shows: $seen", seen.size >= 4)
        }
    }

    @Test
    fun aFullScreenPageFillsTheWidthAndStaysThere() {
        EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)))
            /** The places on the page at the left and right edge of the screen, [covered] from the left. */
            fun edges(covered: Float = 0f) = h.onMain {
                val y = h.canvas.height * 0.45f
                h.canvas.screenToPageCoords(covered, y)!!.second to h.canvas.screenToPageCoords(h.canvas.width.toFloat(), y)!!.second
            }
            fun assertFills(what: String, covered: Float = 0f) {
                val (l, r) = edges(covered)
                assertTrue("$what: from $l to $r", abs(l) < 1f && abs(r - 1240f) < 1f)
            }
            // The device may have turned while the page opened, and that keeps the zoom.
            val whole = h.onMain { h.canvas.resetView(); h.canvas.zoom }
            assertTrue("room beside the page: ${edges()}", edges().first < -20f && edges().second > 1260f)

            h.showSecondBar()
            h.click("Full screen")
            assertTrue("it is remembered", h.latestPrefs.fullScreenPage)
            assertFills("full screen")
            val top = h.onMain { h.canvas.panY }
            assertEquals("from its top, right below the bar", EditorBars.TOP_BAR_HEIGHT.value * h.density, top, 1f)

            // A finger moves it up and down, never to the side.
            val (cx, cy) = h.screen(620f, 700f)
            fun swipe(dx: Float, dy: Float) {
                h.drag((0..12).map { (cx + dx * it / 12) to (cy + dy * it / 12) }, MotionEvent.TOOL_TYPE_FINGER, stepMs = 12)
                h.settle(500)
            }
            swipe(dx = -420f, dy = 0f)
            assertFills("after a swipe to the side")
            swipe(dx = 160f, dy = -500f)
            assertFills("after a swipe up")
            val scrolled = h.onMain { h.canvas.panY }
            assertTrue("it scrolls from $top to $scrolled", scrolled < top - 350f)

            // The pen writes where it touches.
            h.write(listOf((0..20).map { (300f + it * 20f) to 900f }))
            h.settle(300)
            val stroke = h.content().strokes.single()
            assertEquals(300f, stroke.points.first().x, 3f)
            assertEquals(900f, stroke.points.first().y, 3f)

            // Beside the thumbnails it fills what is left.
            h.click("Manage pages")
            h.settle(400)
            assertFills("beside the thumbnails", covered = ThumbnailsSidebarWidth.value * h.density)
            h.click("Manage pages")
            assertFills("without them")

            h.click("Exit full screen")
            assertFalse(h.latestPrefs.fullScreenPage)
            assertEquals("the whole page again", whole, h.onMain { h.canvas.zoom }, 0.01f)
        }
        // Another note opens as the last one was.
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)), prefs = UserPrefs(autoBeautify = false, fullScreenPage = true), portrait = false)
            val (l, r) = h.onMain { h.canvas.screenToPageCoords(0f, 900f)!!.second to h.canvas.screenToPageCoords(h.canvas.width.toFloat(), 900f)!!.second }
            assertTrue("from $l to $r", abs(l) < 1f && abs(r - 1240f) < 1f)
            h.showSecondBar()
            assertTrue(h.shows("Exit full screen", false) && h.shows("100%", false))
            val top = h.onMain { h.canvas.panY }

            // "Insert text" puts it near the top of the page, so the top comes into view once it is there.
            val (cx, cy) = h.screen(620f, 500f)
            h.drag((0..12).map { cx to (cy - 40f * it) }, MotionEvent.TOOL_TYPE_FINGER, stepMs = 12)
            h.settle(1200)
            val scrolled = h.onMain { h.canvas.panY }
            assertTrue("it scrolls from $top to $scrolled", scrolled < top - 350f)
            h.click("More options")
            h.click("Insert text")
            h.click("Cancel")
            assertEquals("nothing came, so it stays", scrolled, h.onMain { h.canvas.panY }, 0.5f)
            h.click("More options")
            h.click("Insert text")
            h.type("From the menu")
            h.click("Save")
            h.settle(500)
            assertEquals("From the menu", h.text())
            assertTrue("from $scrolled to ${h.onMain { h.canvas.panY }}", h.onMain { h.canvas.panY } > scrolled + 300f)
        }
    }

    @Test
    fun insertedTextComesOutBelowTheBars() {
        EditorHarness().use { h ->
            // A full-screen page is small in a narrow window, and the place where the text goes would be behind the small bars.
            h.open(note(1), listOf(page(0)), prefs = UserPrefs(autoBeautify = false, fullScreenPage = true), portrait = false, width = 393.dp)
            h.showSecondBar()
            h.click("More options")
            h.click("Insert text")
            h.type("From the menu")
            h.click("Save")
            h.settle(500)
            val top = h.screen(0f, h.onMain { PageRenderer.textBounds(h.app, h.canvas.pages[0].content.texts.single()).top }).second
            val bars = h.placeOf("Zoom in").bottom
            assertTrue("its top is at $top, the bars end at $bars", top > bars)
        }
    }

    @Test
    fun theThumbnailsLeaveAFullScreenPageInPlace() {
        EditorHarness().use { h ->
            // Half a tablet: beside the thumbnails the small bars have only just enough room. The page rests below them, as its text begins so high up.
            val first = BeautifiedTextItem(id = "flow-top", text = "Near the top", x = 140f, baselineY = 160f, fontSize = 60f, colorArgb = 0xFFF0F0F2)
            val pages = listOf(page(0).copy(content = PageContent(texts = listOf(first))), page(1), page(2))
            h.open(note(3), pages, prefs = UserPrefs(autoBeautify = false, fullScreenPage = true), portrait = false, width = 572.dp)
            h.showSecondBar()
            h.click("Exit full screen")
            h.click("Full screen")
            h.settle(400)
            val before = h.onMain { h.canvas.panY }
            assertTrue("it rests below the bars: $before", before > EditorBars.THIRD_ROW.value * h.density)
            h.click("Manage pages")
            h.settle(600)
            h.click("Close thumbnails")
            h.settle(900)
            assertEquals(before, h.onMain { h.canvas.panY }, 0.5f)
        }
    }

    @Test
    fun deletedPagesLeaveTheSidePanel() {
        EditorHarness().use { h ->
            h.open(note(4), listOf(page(0, "First"), page(1, "Second"), page(2, "Third"), page(3)))
            fun assertListed(vararg pages: String) = assertEquals(
                pages.toList(),
                h.soon({ it == pages.toList() }) { h.labels().map { it.first }.filter { it.matches(Regex("Page \\d+")) }.distinct() },
            )
            fun board() = h.onMain { h.canvas.pages.map { it.id } }
            h.showSecondBar()
            h.click("Manage pages")
            assertListed("Page 1", "Page 2", "Page 3", "Page 4")

            // Direct delete button beside Page 2 opens confirmation dialog; Cancel keeps it, Delete removes it.
            h.click("Delete page 2")
            assertTrue("must ask for confirmation before deleting", h.shows("Delete Page 2?"))
            h.click("Cancel")
            assertEquals(listOf("flow-p0", "flow-p1", "flow-p2", "flow-p3"), board())

            h.click("Delete page 2")
            h.click("Delete")
            h.settle(600)
            assertEquals(listOf("flow-p0", "flow-p2", "flow-p3"), board())
            assertListed("Page 1", "Page 2", "Page 3")
            h.screenshot("flow-pages-after-delete")

            // Even an empty page always asks for confirmation before deleting.
            h.click("Delete page 3")
            assertTrue("empty page must also ask for confirmation", h.shows("Delete Page 3?"))
            h.click("Delete")
            h.settle(600)
            assertEquals(listOf("flow-p0", "flow-p2"), board())
            assertListed("Page 1", "Page 2")

            // Adding, copying and moving show up at once, too.
            h.click("Page 2 options")
            h.click("Duplicate page")
            h.settle(600)
            assertEquals(3, board().size)
            assertListed("Page 1", "Page 2", "Page 3")
            assertEquals("still deleted after reopening", board(), h.app.localStore.loadPages("flow-note").map { it.id })
        }
    }

    @Test
    fun theRainbowPenWritesInRainbowColors() {
        EditorHarness().use { h ->
            h.open(note(1, auto = true), listOf(page(0)))
            h.reader()
            val zoom = h.zoomTo(2.56f)
            h.click("Rainbow pen")
            assertEquals(EditorTool.AI_PEN, h.onMain { h.canvas.activeTool })
            val (cx, cy) = h.visibleCenter()
            h.drag((0..60).map { h.screen(cx - 270f + it * 9f, cy - 120f + 34f * sin(it / 5f)) })
            val wave = h.content().strokes.single()
            val seen = h.huesIn(wave.bounds())
            h.log("rainbow wave hues=$seen")
            h.screenshot("flow-rainbow-ink")
            assertTrue("a long stroke runs through the rainbow: $seen", seen.size >= 5)

            // A drawing is not a word.
            h.settle(2600)
            assertEquals("", h.text())
            assertEquals(1, h.content().strokes.size)

            h.write(hello(cx - 150f, cy + 20f, 1f / zoom * 2f))
            h.waitForText()
            h.settle(300)
            h.screenshot("flow-rainbow-text")
            assertEquals("hello", h.text().lowercase())
            val item = h.content().texts.single()
            val textHues = h.huesIn(PageRenderer.textBounds(h.app, item))
            h.log("rainbow text=${item.text} hues=$textHues")
            assertTrue("the text keeps the rainbow: $textHues", item.rainbow && textHues.size >= 2)

            // A color of its own means the plain pen.
            h.click("Color 3")
            assertEquals(EditorTool.BALLPOINT, h.onMain { h.canvas.activeTool })
        }
    }

    @Test
    fun theHueSliderColorsWhiteInk() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)))
            h.click("Color 1")
            h.click("Sliders")
            val label = h.placeOf("Hue")
            val y = label.bottom + 20f * h.density
            fun saturation(): Float {
                val hsv = FloatArray(3)
                Color.colorToHSV(h.onMain { h.canvas.inkColorArgb }.toInt(), hsv)
                h.log("ink hue=${hsv[0]} saturation=${hsv[1]} value=${hsv[2]}")
                return hsv[1]
            }
            assertTrue("starts as white", saturation() < 0.1f)
            h.drag((0..20).map { (label.left + 20f + it * 14f) to y }, MotionEvent.TOOL_TYPE_FINGER)
            h.settle(300)
            h.screenshot("flow-hue")
            assertTrue("a hue was chosen", saturation() > 0.5f)
        }
    }

    /** The third tab of the color panel has the palettes for the paper of the page, and all of them. */
    @Test
    fun theDefaultTabOffersThePalettesForThePaper() {
        for (paper in PaperColor.entries) for (portrait in listOf(true, false)) EditorHarness().use { h ->
            h.open(note(1).copy(paperColor = paper.id), listOf(page(0).copy(paperColor = paper.id)), portrait = portrait)
            val what = "$paper, portrait=$portrait"
            h.click("Color 2")
            if (!h.shows("Sliders", false)) h.click("Color 2")
            h.click("Default")
            h.settle(300)
            h.screenshot("flow-palettes-${paper.id}-${if (portrait) "portrait" else "landscape"}")
            val palettes = LinenInks.palettesFor(paper)
            for (palette in palettes) {
                assertTrue("$what: ${palette.name}", h.shows(palette.name, false))
                for (ink in palette.inks) assertTrue("$what: ${ink.label}", h.shows(ink.label, false))
            }
            for (ink in listOf(palettes.first().inks[1], palettes[1].inks[2])) {
                h.click(ink.label)
                assertEquals("$what: ${ink.label}", ink.argb, h.onMain { h.canvas.inkColorArgb })
            }
            assertTrue("$what: the panel stays open to try another", h.shows("Sliders", false))
            assertEquals("$what: and the color is kept for this paper", palettes[1].inks[2].argb, when (paper) {
                PaperColor.WHITE -> h.latestPrefs.whiteInkPresets
                PaperColor.BLACK -> h.latestPrefs.blackInkPresets
                PaperColor.CREAM -> h.latestPrefs.creamInkPresets
            }!![1])
        }
    }

    @Test
    fun everyToolDoesWhatItSays() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)))
            h.zoomTo(1.6f)
            val (cx, cy) = h.visibleCenter()
            val pens = listOf(EditorTool.BALLPOINT, EditorTool.PENCIL, EditorTool.FOUNTAIN, EditorTool.HIGHLIGHTER, EditorTool.BRUSH)
            pens.forEachIndexed { i, tool ->
                if (tool != EditorTool.BALLPOINT) h.click(tool.label)
                assertEquals(tool, h.onMain { h.canvas.activeTool })
                h.drag((0..24).map { h.screen(cx - 200f + it * 14f, cy - 300f + i * 60f + 8f * sin(it / 3f)) })
                h.settle(150)
                assertEquals(tool.name, h.content().strokes.last().tool)
                assertEquals(i + 1, h.content().strokes.size)
            }
            h.screenshot("flow-tools")

            h.click("Eraser")
            h.drag((0..40).map { h.screen(cx - 230f + it * 12f, cy - 300f) })
            h.settle(300)
            val left = h.content().strokes
            assertTrue("the pen stroke is gone: ${left.map { it.tool }}", left.none { it.tool == EditorTool.BALLPOINT.name })
            assertTrue("the others are not", left.map { it.tool }.toSet().size == 4)
            h.click("Undo")
            assertEquals(5, h.content().strokes.size)

            h.click("Select")
            assertEquals(EditorTool.LASSO, h.onMain { h.canvas.activeTool })
            val loop = (0..40).map { i ->
                val a = i * (2.0 * Math.PI / 40.0)
                h.screen(cx - 32f + 230f * cos(a).toFloat(), cy - 240f + 45f * sin(a).toFloat())
            }
            h.drag(loop)
            h.settle(400)
            assertTrue("a selection has its own bar", h.shows("Duplicate"))
            assertEquals(5, h.content().strokes.size)
            h.click("Delete")
            h.settle(300)
            assertEquals("only the circled stroke is deleted", 4, h.content().strokes.size)

            h.click("Ruler")
            assertTrue(h.onMain { h.canvas.rulerState.visible })
            h.click("Ruler")
            assertFalse(h.onMain { h.canvas.rulerState.visible })
        }
    }

    @Test
    fun theBeautifyButtonIsAlwaysAtHandInPortrait() = beautifyButton(portrait = true)

    @Test
    fun theBeautifyButtonIsAlwaysAtHandInLandscape() = beautifyButton(portrait = false)

    private fun beautifyButton(portrait: Boolean) {
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)), portrait = portrait)
            h.reader()
            h.showSecondBar()
            h.screenshot(if (portrait) "flow-bar-portrait" else "flow-bar-landscape")
            val screen = h.onMain { h.activity.resources.displayMetrics.let { it.widthPixels to it.heightPixels } }
            for (label in listOf("Beautify as I write", "Beautify options", "Pen", "Rainbow pen", "Ruler", "Color 3", "Undo", "More options")) {
                val b = h.boundsOf(label)
                assertNotNull("$label is missing, portrait=$portrait", b)
                assertTrue("$label is cut off at $b, portrait=$portrait", b!!.left >= 0 && b.right <= screen.first && b.width() >= 17f * h.density)
            }
            assertTrue("the last color is cut off: ${h.boundsOf("Color 3")}", h.placeOf("Color 3").width() >= 31f * h.density)

            // Nothing to read yet.
            h.click("Beautify options")
            h.click("Beautify this page")
            assertTrue(h.shows("Write something first"))

            val zoom = h.zoomTo(2.56f)
            val (cx, cy) = h.visibleCenter()
            h.write(hello(cx - 150f, cy - 60f, 2f / zoom))
            h.settle(2200)
            assertEquals("nothing converts by itself while that is off", "", h.text())
            h.click("Beautify options")
            h.click("Beautify this page")
            h.waitForText()
            assertEquals("hello", h.text().lowercase())
            assertEquals(0, h.content().strokes.size)
            h.click("Undo")
            h.settle(300)
            assertEquals(5, h.content().strokes.size)

            // Switching it on offers to convert what is there already.
            h.click("Beautify as I write")
            assertTrue(h.isOn("Beautify as I write"))
            h.screenshot(if (portrait) "flow-on-portrait" else "flow-on-landscape")
            h.click("Convert this page")
            h.waitForText()
            assertEquals("hello", h.text().lowercase())
        }
    }

    @Test
    fun nothingConvertsWhileItIsOff() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)), UserPrefs(autoBeautify = false, pauseMs = 1000))
            h.reader()
            h.showSecondBar()
            h.zoomTo(1.6f)
            val (cx, cy) = h.visibleCenter()
            var row = 0
            fun writeHello() = h.write(hello(cx - 300f, cy - 420f + 115f * row++, 0.9f), stepMs = 2)
            assertFalse(h.isOn("Beautify as I write"))
            for (pen in listOf("Pen", "Pencil", "Fountain", "Brush", "Rainbow pen")) {
                if (pen != "Pen") h.click(pen)
                writeHello()
            }
            h.settle(2600)
            h.screenshot("flow-off")
            assertEquals("", h.text())
            assertEquals(25, h.content().strokes.size)

            // The wand switches it on. Only what comes next is converted.
            h.click("Beautify as I write")
            assertTrue(h.isOn("Beautify as I write") && h.latestPrefs.autoBeautify)
            h.settle(1800)
            assertEquals("", h.text())
            writeHello()
            h.waitForText()
            assertEquals("hello", h.text().lowercase())
            assertEquals(25, h.content().strokes.size)

            // Off again, before the pause that would have converted this. Looking the button up first would take too long.
            val wand = h.placeOf("Beautify as I write")
            writeHello()
            h.tap(wand.exactCenterX(), wand.exactCenterY(), MotionEvent.TOOL_TYPE_FINGER)
            h.settle(300)
            assertFalse(h.isOn("Beautify as I write") || h.latestPrefs.autoBeautify)
            h.settle(2600)
            assertEquals("hello", h.text().lowercase())
            assertEquals(30, h.content().strokes.size)
        }
    }

    @Test
    fun offStaysOffInEveryNote() {
        EditorHarness().use { h ->
            h.launch(UserPrefs(autoBeautify = true, pauseMs = 1000))
            h.reader()
            h.click("Quick Note")
            h.waitForPage()
            h.showSecondBar()
            assertTrue(h.isOn("Beautify as I write"))
            h.click("Beautify as I write")
            h.click("Back")
            h.settle(800)

            h.click("Quick Note")
            h.waitForPage()
            h.showSecondBar()
            assertFalse("a new note starts with it off", h.isOn("Beautify as I write"))
            h.zoomTo(1.6f)
            val (cx, cy) = h.visibleCenter()
            h.write(hello(cx - 200f, cy - 60f, 0.9f))
            h.settle(2400)
            assertEquals("", h.text())
            assertEquals(5, h.content().strokes.size)
            h.click("Back")
            h.settle(800)

            // And after the app was closed.
            h.launch(h.app.localStore.loadPrefs())
            h.click("Quick Note")
            h.waitForPage()
            h.showSecondBar()
            assertFalse("still off after a restart", h.isOn("Beautify as I write"))
        }
    }

    @Test
    fun thePenDoesNotWriteThroughFloatingControls() {
        EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)))
            val dp = h.density
            h.showSecondBar()
            val first = h.placeOf("Zoom out")
            val last = h.placeOf("Reset zoom")
            var x = first.left.toFloat()
            while (x < last.right) {
                for (dy in listOf(-15f, 0f, 15f)) {
                    h.tap(x, first.exactCenterY() + dy * dp, holdMs = 20)
                    SystemClock.sleep(20)
                }
                x += 7f * dp
            }
            val previous = h.placeOf("Previous page")
            for (dy in listOf(-14f, 0f, 14f)) h.tap(previous.left - 2f * dp, previous.exactCenterY() + dy * dp)
            h.settle(400)
            assertEquals(0, h.content().strokes.size + h.content(1).strokes.size)
        }
    }

    @Test
    fun inkIsKeptWhereThePenWas() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)))
            h.zoomTo(2.56f)
            val (cx, cy) = h.visibleCenter()
            for (k in listOf(0.4f, 0.8f, 1.6f)) {
                val word = hello(cx - 180f, cy - 90f, k)
                h.write(word)
                h.settle(200)
                val ink = h.content().strokes.takeLast(word.size)
                for ((drawn, stroke) in word.zip(ink)) {
                    assertEquals("top at $k", drawn.minOf { it.second }, stroke.points.minOf { it.y }, 1f)
                    assertEquals("bottom at $k", drawn.maxOf { it.second }, stroke.points.maxOf { it.y }, 1f)
                    assertEquals("right at $k", drawn.maxOf { it.first }, stroke.points.maxOf { it.x }, 1f)
                }
            }
        }
    }

    @Test
    fun beautifyOptionsOfferEnglishFontsAndRestyleThePage() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0, "Meeting notes", "Call the bank")))
            h.showSecondBar()
            h.click("Beautify options")
            h.screenshot("flow-beautify-panel")
            val labels = h.labels().map { it.first }
            h.log("beautify panel $labels")
            for (font in BeautifyFont.choices) assertTrue("${font.label} is missing", labels.any { it == font.label })
            assertTrue(labels.none { it.contains("Hindi", true) || it.contains("Telugu", true) || it.any { c -> c in '\u0900'..'\u0C7F' } })

            h.click(BeautifyFont.INTER.label)
            assertEquals(BeautifyFont.INTER.id, h.latestPrefs.preferredFont)
            val before = h.content().texts
            h.click("Use for text already on this page")
            h.settle(300)
            val after = h.content().texts
            assertTrue(after.all { it.fontId == BeautifyFont.INTER.id })
            assertEquals("one size for all", 1, after.map { it.fontSize }.distinct().size)
            assertEquals("lines stay where they are", before.map { it.baselineY }, after.map { it.baselineY })
            h.screenshot("flow-restyled")
            h.click("Undo")
            assertEquals(before, h.content().texts)
        }
    }

    @Test
    fun theSizeBarMakesTheTextOnThePageLargerAndSmaller() {
        EditorHarness().use { h ->
            fun text(id: String, text: String, x: Float, y: Float, size: Float) = BeautifiedTextItem(id = id, text = text, x = x, baselineY = y, fontSize = size, colorArgb = 0xFFF0F0F2)
            val before = listOf(
                text("title", "Monday", 120f, 420f, 108f),
                text("call", "Call", 120f, 560f, 54f), text("me", "me", 210f, 560f, 54f), text("price", "20", 700f, 560f, 54f),
                text("milk", "Buy milk", 120f, 630f, 54f),
            )
            h.open(note(1), listOf(page(0).copy(content = PageContent(texts = before))))
            h.showSecondBar()
            h.click("Beautify options")
            assertTrue("Small, medium and large are gone", listOf("Small", "Medium", "Large").none { h.shows(it, partial = false) })
            val bar = h.placeOf("Text size")
            val start = SystemClock.uptimeMillis()
            fun finger(action: Int, share: Float) = h.inject(action, bar.left + bar.width() * share, bar.exactCenterY(), start, MotionEvent.TOOL_TYPE_FINGER)
            fun slide(from: Float, to: Float): Map<String, BeautifiedTextItem> {
                for (i in 1..15) {
                    SystemClock.sleep(12)
                    finger(MotionEvent.ACTION_MOVE, from + (to - from) * i / 15)
                }
                h.settle(250)
                return h.content().texts.associateBy { it.id }
            }

            // The page follows the finger before it is lifted.
            finger(MotionEvent.ACTION_DOWN, 0.4f)
            val large = slide(0.4f, 0.75f)
            h.screenshot("flow-size-large")
            val larger = slide(0.75f, 0.85f)
            val small = slide(0.85f, 0.25f)
            h.screenshot("flow-size-small")
            finger(MotionEvent.ACTION_UP, 0.25f)
            h.settle(300)
            h.log("sizes ${listOf(small, before.associateBy { it.id }, large, larger).map { all -> all.values.map { it.fontSize } }}")
            for (was in before) {
                val sizes = listOf(small, large, larger).map { it.getValue(was.id) }
                assertTrue("${was.text} grows with the bar", sizes[0].fontSize < was.fontSize && was.fontSize < sizes[1].fontSize && sizes[1].fontSize < sizes[2].fontSize)
                assertTrue("${was.text} never moves up", sizes.all { it.baselineY >= was.baselineY })
                assertEquals("${was.text} stays in its place when it gets smaller", was.baselineY, sizes[0].baselineY, 0.01f)
            }
            for (all in listOf(small, large)) {
                assertEquals("text of one size stays that way", 1, all.filterKeys { it != "title" }.values.map { it.fontSize }.distinct().size)
                assertEquals("the title stays twice as large", 2f, all.getValue("title").fontSize / all.getValue("call").fontSize, 0.02f)
                assertEquals("a line begins where it was", 120f, all.getValue("call").x, 0.5f)
                assertEquals("a column stays", 700f, all.getValue("price").x, 0.5f)
                val gap = all.getValue("me").x - PageRenderer.textBounds(h.app, all.getValue("call")).right
                assertTrue("there is one space between words", gap > 0f && gap < 0.6f * all.getValue("me").fontSize)
            }
            val fixed = TextSizeChoice.fromId(h.latestPrefs.textSize).capHeight
            assertNotNull("the size is kept for new text", fixed)
            assertEquals(TextSizing.sizeFor(h.app, before[1].fontId, fixed!!), h.content().texts.first { it.id == "call" }.fontSize, 0.1f)
            h.click("Undo")
            assertEquals("the whole drag is one step", before, h.content().texts)

            // Undo has closed the panel.
            h.click("Beautify options")
            h.click("Match")
            assertEquals(TextSizeChoice.MATCH.id, h.latestPrefs.textSize)
        }
    }

    @Test
    fun convertedTextFollowsTheWriting() {
        EditorHarness().use { h ->
            h.open(note(1, auto = true), listOf(page(0)), UserPrefs(pauseMs = 1000))
            h.reader()
            val zoom = h.zoomTo(2.56f)
            val (cx, cy) = h.visibleCenter()
            // A pause in the middle of a word.
            val word = hello(cx - 150f, cy - 90f, 2f / zoom)
            h.write(word.take(3))
            h.waitForText()
            h.settle(500)
            h.log("after three letters: ${h.text()}")
            h.write(word.drop(3))
            h.waitUntil("the word was finished", 20_000) { h.canvas.pages[0].content.let { it.strokes.isEmpty() && it.texts.isNotEmpty() } }
            h.settle(400)
            h.screenshot("flow-pause")
            val item = h.content().texts.single()
            assertEquals("hello", item.text.lowercase())
            val typed = TextSizing.letters(h.app, item.fontId, item.text).height * item.fontSize
            val ink = 90f * 2f / zoom
            h.log("ink height=$ink typed=$typed size=${item.fontSize} left=${item.x} wrote at ${cx - 150f}")
            assertTrue("as large as it was written: $typed for $ink", typed in 0.88f * ink..1.15f * ink)
            assertTrue("where it was written", abs(item.x - (cx - 150f)) < 0.4f * ink)

            // A full stop goes where the typed word ends, which is not where the ink did.
            val end = item.x + PageRenderer.textPaintFor(h.app, item).measureText(item.text) + 0.12f * ink
            h.write(listOf(listOf(end to item.baselineY - 2f, end + 1f to item.baselineY - 1f)))
            h.waitUntil("the full stop was added", 20_000) { h.canvas.pages[0].content.strokes.isEmpty() }
            assertEquals("hello.", h.text().lowercase())

            // A pause after the first stroke of a letter.
            val next = hello(cx - 150f, cy + 90f, 2f / zoom)
            val h0 = next.first()
            val foot = h0.indexOf(h0.maxBy { it.second })
            h.write(listOf(h0.take(foot + 1)))
            h.settle(2600)
            h.log("after one stem: ${h.text()} strokes=${h.content().strokes.size}")
            h.write(listOf(h0.drop(foot)) + next.drop(1))
            h.waitUntil("the second word was read", 20_000) { h.canvas.pages[0].content.let { it.strokes.isEmpty() && it.texts.size >= 2 } }
            h.settle(400)
            h.screenshot("flow-first-stroke")
            assertEquals("hello. hello", h.text().lowercase())
        }
    }

    @Test
    fun newTextStaysWhereItIsWritten() {
        EditorHarness().use { h ->
            h.open(note(1, auto = true), listOf(page(0)), UserPrefs(pauseMs = 1000))
            h.reader()
            val (cx, cy) = h.visibleCenter()
            val k = 0.8f
            val tall = 90f * k
            // To the right of the first word and a little higher, then further down, and close below that one.
            val places = listOf(cx - 330f to cy - 330f, cx + 60f to cy - 380f, cx - 100f to cy + 30f, cx - 170f to cy + 160f)
            val seen = mutableMapOf<String, Pair<Float, Float>>()
            for ((i, place) in places.withIndex()) {
                val (x, y) = place
                h.write(hello(x, y, k))
                h.waitUntil("word ${i + 1} was read", 20_000) { h.canvas.pages[0].content.let { it.strokes.isEmpty() && it.texts.size > i } }
                h.settle(300)
                val texts = h.content().texts
                assertEquals("each is a text of its own", i + 1, texts.size)
                for ((id, at) in seen) assertEquals("earlier text does not move", at, texts.single { it.id == id }.let { it.x to it.baselineY })
                val item = texts.single { it.id !in seen }
                h.log("place $i wrote at $x, ${y + tall}, text at ${item.x}, ${item.baselineY}, size ${item.fontSize}: ${item.text}")
                assertEquals("hello", item.text.lowercase())
                assertTrue("${item.x} for $x", abs(item.x - x) < 0.4f * tall)
                assertTrue("${item.baselineY} for ${y + tall}", abs(item.baselineY - (y + tall)) < 0.3f * tall)
                seen[item.id] = item.x to item.baselineY
            }
            h.screenshot("flow-places")
        }
    }

    @Test
    fun aDoubtfulWordIsAskedAbout() {
        EditorHarness().use { h ->
            h.open(note(1, auto = true), listOf(page(0)), UserPrefs(pauseMs = 1000))
            h.reader()
            val (cx, cy) = h.visibleCenter()
            fun question() = h.labels().map { it.first }.firstOrNull { it.startsWith("Did you write") }
            fun write(y: Float): BeautifiedTextItem {
                val before = h.content().texts.map { it.id }
                h.write(yoo(cx - 100f, y, 1.1f))
                h.waitUntil("the word was read", 20_000) { h.canvas.pages[0].content.let { it.strokes.isEmpty() && it.texts.size > before.size } }
                h.settle(400)
                return h.content().texts.single { it.id !in before }
            }

            val word = write(cy - 250f)
            h.screenshot("flow-question")
            h.log("${word.text} ${word.certainty}% ${word.otherReadings} banner ${h.labels().map { it.first }.filter { '%' in it }}")
            assertEquals("it is not made into a more common word", "yoo", word.text.lowercase())
            assertTrue("letters and words disagree", word.isDoubtful)
            assertEquals("Did you write \"${word.text}\"? ${word.certainty}% sure", question())
            assertEquals("the word is marked", word.id, h.onMain { h.canvas.askedTextId })
            assertTrue(h.shows("Type it", partial = false))
            val (other, percent) = word.otherReadings.first()
            assertEquals("you", other.lowercase())
            h.click("$other · $percent%")
            assertEquals(other, h.text())
            assertEquals("no question about what was picked", null, h.content().texts.single().certainty)
            assertEquals(null, question())
            assertEquals(null, h.onMain { h.canvas.askedTextId })
            h.click("Undo")
            assertEquals("yoo", h.text().lowercase())

            val second = write(cy + 150f)
            h.click("Yes")
            assertEquals(second.text, h.content().texts.single { it.id == second.id }.text)
            assertEquals(null, h.content().texts.single { it.id == second.id }.certainty)
            assertEquals(null, question())
        }
    }

    // --- Select

    private fun typed(id: String, text: String, x: Float, y: Float) =
        BeautifiedTextItem(id = id, text = text, x = x, baselineY = y, fontSize = 60f, colorArgb = 0xFFF0F0F2, createdAt = 5L)

    private fun drawn(id: String, kind: ShapeKind, left: Float, top: Float, right: Float, bottom: Float) =
        ShapeItem(id = id, kind = kind.id, left = left, top = top, right = right, bottom = bottom, strokeColorArgb = 0xFFF0F0F2)

    /** Three lines of text, two boxes, a circle, a line and an arrow. */
    private fun things() = page(0).copy(
        paperTemplate = PaperTemplate.BLANK.id,
        content = PageContent(
            texts = listOf(
                typed("one", "Meeting", 120f, 260f),
                typed("buy", "Buy", 120f, 420f), typed("some", "some", 215f, 420f), typed("milk", "milk", 345f, 420f),
                typed("inside", "Inside", 760f, 330f),
            ),
            shapes = listOf(
                drawn("box", ShapeKind.RECTANGLE, 700f, 230f, 1080f, 400f), drawn("tiny", ShapeKind.RECTANGLE, 130f, 560f, 200f, 610f),
                drawn("circle", ShapeKind.CIRCLE, 760f, 540f, 960f, 740f), drawn("line", ShapeKind.LINE, 130f, 800f, 560f, 800f),
                drawn("arrow", ShapeKind.ARROW, 130f, 900f, 520f, 1010f),
            ),
        ),
    )

    private fun spots(content: PageContent): Map<String, Pair<Float, Float>> =
        content.texts.associate { it.id to (it.x to it.baselineY) } + content.shapes.associate { it.id to (it.left to it.top) }

    /** Draws a line from one place on the page to another and tells what has moved, and how far. */
    private fun EditorHarness.pull(x: Float, y: Float, dx: Float, dy: Float, tool: Int = MotionEvent.TOOL_TYPE_STYLUS, restMs: Long = 0): Map<String, Pair<Int, Int>> {
        val before = spots(content())
        val (ax, ay) = screen(x, y)
        val (bx, by) = screen(x + dx, y + dy)
        val t = SystemClock.uptimeMillis()
        inject(MotionEvent.ACTION_DOWN, ax, ay, t, tool)
        SystemClock.sleep(restMs)
        for (i in 1..20) {
            SystemClock.sleep(8)
            inject(MotionEvent.ACTION_MOVE, ax + (bx - ax) * i / 20, ay + (by - ay) * i / 20, t, tool)
        }
        inject(MotionEvent.ACTION_UP, bx, by, t, tool)
        settle(250)
        return moved(before)
    }

    private fun EditorHarness.moved(before: Map<String, Pair<Float, Float>>): Map<String, Pair<Int, Int>> =
        spots(content()).filter { (id, at) -> at != before[id] }
            .mapValues { (id, at) -> (at.first - before.getValue(id).first).roundToInt() to (at.second - before.getValue(id).second).roundToInt() }

    private fun assertMoved(what: String, moved: Map<String, Pair<Int, Int>>, dx: Int, dy: Int, vararg ids: String) {
        assertEquals("$what moves", ids.toSet(), moved.keys)
        for ((id, by) in moved) assertTrue("$what follows the pen: $id moved by $by", abs(by.first - dx) <= 2 && abs(by.second - dy) <= 2)
    }

    /** Text, lines and shapes go along when they are dragged, without being selected first. */
    @Test
    fun theSelectToolMovesTextLinesAndShapes() {
        for ((tool, full) in listOf(MotionEvent.TOOL_TYPE_STYLUS to false, MotionEvent.TOOL_TYPE_FINGER to true)) EditorHarness().use { h ->
            h.open(note(1), listOf(things()), UserPrefs(autoBeautify = false, fullScreenPage = full))
            h.click("Select")
            val who = if (tool == MotionEvent.TOOL_TYPE_FINGER) "finger" else "pen"
            fun pull(x: Float, y: Float, dx: Float, dy: Float) = h.pull(x, y, dx, dy, tool)

            assertMoved("a word, by the $who,", pull(200f, 240f, 0f, 40f), 0, 40, "one")
            assertMoved("a word that is selected", pull(200f, 280f, 0f, -40f), 0, -40, "one")
            assertMoved("a line of text", pull(260f, 405f, 30f, 30f), 30, 30, "buy", "some", "milk")
            assertMoved("a small box", pull(165f, 585f, 40f, 20f), 40, 20, "tiny")
            assertMoved("a box with what is in it", pull(1060f, 232f, 10f, 30f), 10, 30, "box", "inside")
            h.tap(h.screen(620f, 700f).first, h.screen(620f, 700f).second, tool)
            h.settle(300)
            assertMoved("a word in a box", pull(810f, 345f, 20f, 20f), 20, 20, "inside")
            assertMoved("a circle, by its middle,", pull(860f, 640f, 20f, 20f), 20, 20, "circle")
            assertMoved("a straight line", pull(340f, 800f, 20f, 30f), 20, 30, "line")
            assertMoved("an arrow", pull(325f, 955f, 20f, 20f), 20, 20, "arrow")
            assertEquals("the empty page does not", emptyMap<String, Pair<Int, Int>>(), pull(620f, 480f, 0f, 30f))
            assertEquals(EditorTool.LASSO, h.onMain { h.canvas.activeTool })

            // Every drag is one step to undo.
            repeat(9) { h.click("Undo") }
            assertEquals(things().content, h.content())
        }
    }

    /** A pen rests a moment before it drags something, and the side of the hand often touches first. */
    @Test
    fun aRestingPenAndAHandDoNotStopADrag() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(things()))
            h.click("Select")
            h.settle(400)
            assertMoved("a word, after half a second,", h.pull(200f, 240f, 0f, 40f, restMs = 550), 0, 40, "one")
            assertFalse("the ring stays away", h.shows("Tool ring", false))
            assertMoved("a line, after half a second,", h.pull(340f, 800f, 0f, 30f, restMs = 550), 0, 30, "line")

            h.settle(400)
            val before = spots(h.content())
            val (px, py) = h.screen(860f, 640f)
            val (hx, hy) = h.screen(1000f, 1150f)
            val t = SystemClock.uptimeMillis()
            fun send(action: Int, y: Float, hand: Boolean = true, pen: Boolean = true) {
                val tools = listOfNotNull(MotionEvent.TOOL_TYPE_FINGER.takeIf { hand }, MotionEvent.TOOL_TYPE_STYLUS.takeIf { pen })
                val props = tools.map { tool -> MotionEvent.PointerProperties().apply { id = if (tool == MotionEvent.TOOL_TYPE_FINGER) 0 else 1; toolType = tool } }
                val at = tools.map { tool ->
                    MotionEvent.PointerCoords().apply {
                        val isHand = tool == MotionEvent.TOOL_TYPE_FINGER
                        x = if (isHand) hx else px
                        this.y = if (isHand) hy else y
                        pressure = 0.5f
                        touchMajor = if (isHand) 60f else 8f
                        size = if (isHand) 0.1f else 0.04f
                    }
                }
                val event = MotionEvent.obtain(
                    t, SystemClock.uptimeMillis(), action, tools.size, props.toTypedArray(), at.toTypedArray(), 0, 0, 1f, 1f, 0, 0,
                    InputDevice.SOURCE_TOUCHSCREEN or InputDevice.SOURCE_STYLUS, 0,
                )
                h.inst.uiAutomation.injectInputEvent(event, true)
                event.recycle()
            }
            val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
            send(MotionEvent.ACTION_DOWN, py, pen = false)
            SystemClock.sleep(120)
            send(MotionEvent.ACTION_POINTER_DOWN or second, py)
            for (i in 1..20) {
                SystemClock.sleep(8)
                send(MotionEvent.ACTION_MOVE, py + 3f * i)
            }
            send(MotionEvent.ACTION_POINTER_UP or second, py + 60f)
            SystemClock.sleep(60)
            send(MotionEvent.ACTION_UP, py, pen = false)
            h.settle(300)
            val zoom = h.onMain { h.canvas.zoom }
            assertMoved("a circle under a pen whose hand came first", h.moved(before), 0, (60f / zoom).roundToInt(), "circle")
        }
    }

    /** What the system takes over, like a swipe for the recent apps, never leaves something half moved. */
    @Test
    fun aDragThatIsTakenAwayChangesNothing() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(things()))
            h.click("Select")
            for ((x, y) in listOf(200f to 240f, 860f to 640f)) {
                val before = h.content()
                val (ax, ay) = h.screen(x, y)
                val t = SystemClock.uptimeMillis()
                h.inject(MotionEvent.ACTION_DOWN, ax, ay, t)
                for (i in 1..12) {
                    SystemClock.sleep(8)
                    h.inject(MotionEvent.ACTION_MOVE, ax, ay + 10f * i, t)
                }
                h.waitUntil("it goes along") { h.canvas.pages[0].content != before }
                h.inject(MotionEvent.ACTION_CANCEL, ax, ay + 120f, t)
                h.settle(300)
                assertEquals("it is back where it was", before, h.content())
            }
        }
    }

    /** Only the text that is selected changes its size: with the bar, the buttons and the corner. */
    @Test
    fun selectedTextIsResizedAlone() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(things()))
            h.click("Select")
            fun sizes() = h.content().texts.associate { it.id to it.fontSize }
            fun others(vararg ids: String) = sizes().filterKeys { it !in ids }
            fun chosen() = h.onMain { h.canvas.selectedTextIds }
            fun tap(x: Float, y: Float) {
                val (sx, sy) = h.screen(x, y)
                h.tap(sx, sy)
                h.settle(500)
            }
            val asBefore = things().content.texts.associate { it.id to it.fontSize }

            tap(260f, 405f)
            assertEquals("a tap takes the whole line", setOf("buy", "some", "milk"), chosen())
            h.click("Increase text size")
            assertTrue("the line grows", listOf("buy", "some", "milk").all { sizes().getValue(it) > 60f })
            assertEquals("nothing else does", asBefore - setOf("buy", "some", "milk"), others("buy", "some", "milk"))
            h.click("Undo")

            tap(260f, 405f)
            h.click("Only this word")
            assertEquals(setOf("some"), chosen())
            val bar = h.placeOf("Size of the selected text")
            h.drag((0..20).map { bar.left + bar.width() * (0.4f + 0.02f * it) to bar.exactCenterY() }, tool = MotionEvent.TOOL_TYPE_FINGER, stepMs = 12)
            h.settle(300)
            val large = h.content()
            assertTrue("the word grows with the bar: ${sizes()}", sizes().getValue("some") > 75f)
            assertEquals("only that word", asBefore - "some", others("some"))
            assertEquals("the bar stays under the finger", bar, h.placeOf("Size of the selected text"))
            val gap = large.texts.first { it.id == "milk" }.x - PageRenderer.textBounds(h.app, large.texts.first { it.id == "some" }).right
            assertTrue("the next word makes room: $gap", gap > 0f)
            h.click("Undo")
            assertEquals("the whole drag is one step", asBefore, sizes())

            // The handle at the lower right corner of the box around the text
            tap(200f, 240f)
            assertEquals(setOf("one"), chosen())
            val box = PageRenderer.textBounds(h.app, h.content().texts.first { it.id == "one" })
            h.pull(box.right + 10f, box.bottom + 10f, 0.5f * box.width, 0.5f * box.height)
            assertEquals("the corner follows the pen", 90f, sizes().getValue("one"), 4f)
            assertEquals(asBefore - "one", others("one"))
            h.click("Default size")
            assertEquals("typed text has an ordinary size", TextSizing.defaultSize(h.app, h.content().texts.first { it.id == "one" }.fontId), sizes().getValue("one"), 0.1f)
            assertEquals(asBefore - "one", others("one"))
            h.click("Delete")
            assertEquals("Delete takes only what is selected", asBefore.keys - "one", sizes().keys)
        }
    }

    private companion object {
        const val TAG = "EditorFlow"
    }
}
