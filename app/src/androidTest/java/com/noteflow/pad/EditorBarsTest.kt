package com.noteflow.pad

import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.noteflow.pad.model.AppThemeMode
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.UserPrefs
import com.noteflow.pad.ui.components.EditorBars
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar across the top, and the second bar that a double tap shows and hides. */
class EditorBarsTest {
    private val finger = MotionEvent.TOOL_TYPE_FINGER

    private fun page(i: Int, paper: PaperColor = PaperColor.WHITE) = PageData(
        id = "bars-p$i", index = i, paperTemplate = PaperTemplate.LINED.id, paperColor = paper.id, content = PageContent(),
    )

    private fun note(pages: Int) = NoteMeta(
        id = "bars-note", notebookId = "bars-notebook", title = "Bars", paperTemplate = PaperTemplate.LINED.id,
        paperColor = PaperColor.WHITE.id, pageCount = pages, autoBeautify = false,
    )

    private val inTheTopBar = listOf(
        "Back", "Pen", "Pencil", "Fountain", "Highlighter", "Brush", "Rainbow pen", "Select", "Eraser", "Ruler",
        "Color 1", "Color 2", "Color 3", "Show second bar", "Undo", "Redo", "Share or export", "More options",
    )

    private fun EditorHarness.doubleTap(x: Float, y: Float, tool: Int = finger, pause: Long = 110) {
        val t = SystemClock.uptimeMillis()
        tap(x, y, tool, holdMs = 40, sync = false, at = t)
        SystemClock.sleep(pause)
        tap(x + 6f, y + 5f, tool, holdMs = 40, sync = false, at = t + 40 + pause)
        settle(450)
    }

    private fun EditorHarness.secondBarShows() = shows("Hide second bar", false) && shows("Zoom in", false)
    private fun EditorHarness.secondBarIsHidden() = shows("Show second bar", false) && !shows("Zoom in", false) && !shows("Manage pages", false)
    private fun EditorHarness.ink() = onMain { canvas.pages.sumOf { it.content.strokes.size } }

    private fun oneBarFromEdgeToEdge(portrait: Boolean) {
        EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)), portrait = portrait)
            val top = h.onMain { IntArray(2).also(h.canvas::getLocationOnScreen)[1] }
            val bar = Rect(0, top, h.onMain { h.canvas.width }, top + (EditorBars.TOP_BAR_HEIGHT.value * h.density).toInt())
            val controls = h.labels().filter { (_, r) -> !r.isEmpty && r.centerY() in bar.top..bar.bottom }.sortedBy { it.second.left }
            assertEquals("only these, in this order", inTheTopBar, controls.map { it.first })
            for ((label, r) in controls) {
                assertTrue("$label is cut off: $r in $bar", r.left >= bar.left && r.right <= bar.right)
                assertTrue("$label is too small to hit: $r", r.width() >= 14f * h.density)
            }
            for ((a, b) in controls.zipWithNext()) assertTrue("${a.first} ${a.second} lies over ${b.first} ${b.second}", a.second.right <= b.second.left + 1)
            assertTrue("the second bar is hidden at first", h.secondBarIsHidden())

            // The bar is one flat color from the left edge of the screen to the right one.
            val shot = h.inst.uiAutomation.takeScreenshot()
            val color = EditorBars.TopBar.toArgb()
            // Along its lower edge the tools stand in the middle.
            val free = listOf(0, 3, bar.right - 4, bar.right - 1)
            for ((y, places) in listOf(bar.top + 2 to free + bar.width() / 3, bar.bottom - 3 to free)) for (x in places) {
                assertEquals("at $x, $y", Integer.toHexString(color), Integer.toHexString(shot.getPixel(x, y)))
            }
            h.screenshot(if (portrait) "bars-top-portrait" else "bars-top-landscape")
        }
    }

    @Test
    fun theTopBarGoesFromEdgeToEdgeInPortrait() = oneBarFromEdgeToEdge(portrait = true)

    @Test
    fun theTopBarGoesFromEdgeToEdgeInLandscape() = oneBarFromEdgeToEdge(portrait = false)

    @Test
    fun aDoubleTapShowsAndHidesTheSecondBar() {
        EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)))
            val (x, y) = h.visibleCenter().let { (px, py) -> h.screen(px, py) }
            fun place() = h.onMain { Triple(h.canvas.zoom, h.canvas.panX, h.canvas.panY) }
            val before = place()
            // With whatever is in use
            for (tool in listOf("Pen", "Highlighter", "Rainbow pen", "Eraser", "Select")) {
                if (tool != "Pen") h.click(tool)
                assertTrue("$tool: hidden", h.secondBarIsHidden())
                h.doubleTap(x, y)
                assertTrue("$tool: a double tap shows it. ${h.labels().map { it.first }}", h.secondBarShows())
                if (tool == "Pen") h.screenshot("bars-second")
                h.doubleTap(x, y)
                assertTrue("$tool: and hides it", h.secondBarIsHidden())
            }
            assertEquals("the page stays where it is", before, place())
            assertEquals("and nothing is drawn", 0, h.ink())
        }
    }

    @Test
    fun aDoubleTapWorksInEveryView() {
        for (dark in listOf(false, true)) for (full in listOf(false, true)) {
            EditorHarness().use { h ->
                val prefs = UserPrefs(autoBeautify = false, fullScreenPage = full)
                val paper = if (dark) PaperColor.BLACK else PaperColor.WHITE
                h.open(note(2), listOf(page(0, paper), page(1, paper)), prefs, portrait = !dark, theme = if (dark) AppThemeMode.DARK else AppThemeMode.LIGHT)
                val (x, y) = h.visibleCenter().let { (px, py) -> h.screen(px, py) }
                val what = "dark=$dark full=$full"
                h.doubleTap(x, y)
                assertTrue("$what: shown", h.secondBarShows())
                h.screenshot("bars-second-${if (dark) "dark-landscape" else "light"}-${if (full) "full" else "page"}")

                // A locked page ignores a finger that would move it, but not a double tap. No finger could pull it down from under
                // the bars, so it makes room for them by itself.
                h.click("Lock zoom")
                h.settle(500)
                fun pageTop() = h.screen(0f, 0f).second
                assertTrue("$what, locked: the page begins at ${pageTop()}, below the bars", pageTop() >= h.placeOf("Next page").bottom)
                h.doubleTap(x, y)
                assertTrue("$what, locked: hidden", h.secondBarIsHidden())
                h.settle(500)
                val topBar = h.placeOf("Pen").top + EditorBars.TOP_BAR_HEIGHT.value * h.density
                assertTrue("$what, locked: the page is back up at ${pageTop()}, below $topBar", pageTop() in topBar - 2f..topBar + 14f * h.density)
                h.doubleTap(x, y)
                assertTrue("$what, locked: shown", h.shows("Unlock zoom", false))
                h.screenshot("bars-second-${if (dark) "dark-landscape" else "light"}-${if (full) "full" else "page"}-locked")
                h.click("Unlock zoom")
                h.doubleTap(x, y)
                assertTrue("$what: hidden again", h.secondBarIsHidden())
                assertEquals(0, h.ink())
            }
        }
    }

    @Test
    fun otherTapsLeaveItHidden() {
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)))
            val (x, y) = h.visibleCenter().let { (px, py) -> h.screen(px, py) }
            h.tap(x, y, finger)
            h.settle(900)
            h.tap(x, y, finger)
            h.settle(500)
            assertTrue("two taps with a pause between them", h.secondBarIsHidden())
            val t = SystemClock.uptimeMillis()
            h.tap(x - 150f * h.density, y, finger, holdMs = 40, sync = false, at = t)
            SystemClock.sleep(110)
            h.tap(x + 150f * h.density, y, finger, holdMs = 40, sync = false, at = t + 150)
            h.settle(500)
            assertTrue("two taps far from each other", h.secondBarIsHidden())
            assertEquals(0, h.ink())

            // The pen writes two dots.
            h.doubleTap(x, y, MotionEvent.TOOL_TYPE_STYLUS)
            assertTrue("two dots with the pen", h.secondBarIsHidden())
            assertEquals(2, h.ink())
        }
    }

    /** Two taps of a finger that draws are two dots. The top bar takes a double tap then, too. */
    @Test
    fun aDoubleTapOnAFreeSpotOfTheTopBarAlwaysWorks() {
        for (fingersDraw in listOf(false, true)) EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)), UserPrefs(autoBeautify = false, drawWithFingers = fingersDraw))
            val (x, y) = h.visibleCenter().let { (px, py) -> h.screen(px, py) }
            if (fingersDraw) {
                h.doubleTap(x, y)
                assertTrue("nothing but dots", h.secondBarIsHidden())
                assertEquals(2, h.ink())
            }
            val pen = h.placeOf("Pen")
            val spot = (h.placeOf("Back").right + pen.left) * 0.5f
            h.doubleTap(spot, pen.exactCenterY())
            assertTrue("fingersDraw=$fingersDraw: shown", h.secondBarShows())
            h.doubleTap(spot, pen.exactCenterY())
            assertTrue("fingersDraw=$fingersDraw: hidden", h.secondBarIsHidden())
            // With the lasso a finger does not draw, so the page takes a double tap.
            val ink = h.ink()
            h.click("Select")
            h.doubleTap(x, y + 300f)
            assertTrue("fingersDraw=$fingersDraw, lasso: shown", h.secondBarShows())
            assertEquals(ink, h.ink())
        }
    }

    @Test
    fun theSmallButtonBehindTheColorsShowsAndHidesIt() {
        EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)))
            val button = h.placeOf("Show second bar")
            val second = h.placeOf("Color 2").exactCenterX()
            val third = h.placeOf("Color 3").exactCenterX()
            assertEquals("it follows the third color as that follows the second", third - second, button.exactCenterX() - third, 8f * h.density)
            assertTrue("and before Undo", button.right <= h.placeOf("Undo").left + 1)
            h.click("Show second bar")
            assertTrue(h.secondBarShows())
            assertEquals("the button stays where it is", button, h.placeOf("Hide second bar"))
            h.click("Hide second bar")
            assertTrue(h.secondBarIsHidden())
        }
    }

    @Test
    fun theSecondBarHasItsTwoPillsBelowTheTopBar() {
        EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)))
            h.showSecondBar()
            val topBar = h.placeOf("Pen").top + EditorBars.TOP_BAR_HEIGHT.value * h.density
            // Some of these are in both bars, and here it is the lower one that counts.
            fun lower(label: String) = h.labels().filter { it.first == label && !it.second.isEmpty }.maxBy { it.second.top }.second
            fun assertInRow(labels: List<String>): Rect {
                val places = labels.map(::lower)
                for ((i, pair) in places.zipWithNext().withIndex()) {
                    assertTrue("${labels[i]} ${pair.first} stands before ${labels[i + 1]} ${pair.second}", pair.first.right <= pair.second.left + 1)
                }
                assertTrue("one row: $places", places.all { abs(it.centerY() - places[0].centerY()) < 3f * h.density })
                return Rect(places.first()).apply { places.forEach(::union) }
            }
            val big = assertInRow(listOf("Back", "Manage pages", "Undo", "Redo", "Add page", "Share or export", "Beautify as I write", "Beautify options", "More options"))
            val small = assertInRow(listOf("Lock zoom", "Zoom out", "Zoom in", "Reset zoom", "Full screen"))
            assertTrue("the big pill $big is below the top bar, which ends at $topBar", big.top >= topBar)
            assertTrue("and the zoom $small below that", small.top >= big.bottom)
            assertTrue("both on the left", big.left < 40f * h.density && small.left < 40f * h.density)
        }
    }

    /** Where a panel is, from something inside it. */
    private fun EditorHarness.assertPanelIsUnder(button: Rect, inside: String, what: String) {
        val panel = placeOf(inside)
        val width = onMain { canvas.width }
        // A panel is up to 340 dp wide and does not go over the edge of the screen.
        val middle = button.exactCenterX().coerceIn(180f * density, width - 180f * density)
        assertTrue("$what: $inside at $panel is not under $button", abs(panel.exactCenterX() - middle) < 185f * density && panel.top > button.top)
    }

    @Test
    fun panelsOpenUnderTheButtonThatWasTapped() {
        for (portrait in listOf(true, false)) EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)), portrait = portrait)
            fun upper(label: String) = h.labels().filter { it.first == label && !it.second.isEmpty }.minBy { it.second.top }.second
            fun lower(label: String) = h.labels().filter { it.first == label && !it.second.isEmpty }.maxBy { it.second.top }.second
            fun check(button: Rect, inside: String, what: String) {
                h.tap(button.exactCenterX(), button.exactCenterY(), finger)
                h.settle(400)
                h.assertPanelIsUnder(button, inside, "$what, portrait=$portrait")
                h.tap(button.exactCenterX(), button.exactCenterY(), finger)
                h.settle(400)
                assertFalse("$what: the same button closes it", h.shows(inside, false))
            }
            check(upper("Pen"), "Stroke width", "Pen")
            check(upper("Color 1"), "Eyedropper", "Color 1")
            check(upper("More options"), "Clear page content", "More")
            check(upper("Share or export"), "Share / Export PDF file", "Share")
            h.showSecondBar()
            check(lower("More options"), "Clear page content", "More in the second bar")
            check(lower("Share or export"), "Share / Export PDF file", "Share in the second bar")
            check(lower("Beautify options"), "Convert as I write", "Beautify")
        }
    }

    @Test
    fun inANarrowWindowTheToolsScrollAndTheRestStays() {
        EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1)), portrait = false, width = 393.dp)
            val edge = h.onMain { IntArray(2).also(h.canvas::getLocationOnScreen)[0] }
            val right = edge + h.onMain { h.canvas.width }
            fun assertInside(label: String) = h.placeOf(label).let { assertTrue("$label at $it is not in $edge..$right", it.left >= edge && it.right <= right && it.width() >= 13f * h.density) }
            for (label in listOf("Back", "Show second bar", "Undo", "Redo", "Share or export", "More options")) assertInside(label)
            h.screenshot("bars-narrow")
            val pen = h.placeOf("Pencil")
            h.drag((0..14).map { (pen.exactCenterX() - it * 12f * h.density) to pen.exactCenterY() }, finger, stepMs = 12)
            h.settle(900)
            h.showSecondBar()
            assertInside("Hide second bar")
            for (label in listOf("Zoom in", "Lock zoom")) assertInside(label)
            h.screenshot("bars-narrow-second")
        }
    }
}
