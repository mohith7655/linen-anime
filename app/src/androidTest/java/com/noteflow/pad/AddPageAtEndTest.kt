package com.noteflow.pad

import android.graphics.RectF
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import com.noteflow.pad.model.AppThemeMode
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.UserPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The + below the last page of a notebook. */
class AddPageAtEndTest {
    private val finger = MotionEvent.TOOL_TYPE_FINGER
    private val pen = MotionEvent.TOOL_TYPE_STYLUS

    private fun page(i: Int, color: PaperColor = PaperColor.WHITE, template: PaperTemplate = PaperTemplate.LINED, chapter: String? = null) = PageData(
        id = "add-p$i", index = i, paperTemplate = template.id, paperColor = color.id,
        content = PageContent(chapterId = chapter, chapterTitle = chapter?.let { "Chapter $it" }),
    )

    private fun note(pages: Int, inNotebook: Boolean = true) = NoteMeta(
        id = "add-note", notebookId = if (inNotebook) "add-notebook" else null, title = "Add", singlePageNote = !inNotebook,
        paperTemplate = PaperTemplate.LINED.id, paperColor = PaperColor.WHITE.id, pageCount = pages, autoBeautify = false,
    )

    private fun prefs(full: Boolean = false) = UserPrefs(autoBeautify = false, fullScreenPage = full)

    private val EditorHarness.pageIds: List<String> get() = onMain { canvas.pages.map { it.id } }

    /** The + on the screen, or null while none of it can be tapped. */
    private fun EditorHarness.plus(): RectF? = onMain {
        val at = IntArray(2)
        canvas.getLocationOnScreen(at)
        canvas.addPageButton()?.takeIf { it.centerY() < canvas.height }?.apply { offset(at[0].toFloat(), at[1].toFloat()) }
    }

    private fun EditorHarness.waitUntilStill() {
        var last = Float.NaN
        var same = 0
        waitUntil("the page stands still") {
            same = if (canvas.panY == last) same + 1 else 0
            last = canvas.panY
            same >= 4
        }
    }

    /** Scrolls down until all of the + is there. */
    private fun EditorHarness.toTheEnd(): RectF {
        val x = onMain { canvas.width * 0.5f }
        val h = onMain { canvas.height.toFloat() }
        repeat(12) {
            waitUntilStill()
            if (onMain { canvas.addPageButton()?.let { it.bottom < canvas.height - 16f * density } == true }) return plus()!!
            drag((0..12).map { x to h * 0.75f - h * 0.45f * it / 12 }, finger, stepMs = 12)
        }
        throw AssertionError("The + did not come: ${onMain { "${canvas.addPageButton()} of ${canvas.height}, pan ${canvas.panY}, zoom ${canvas.zoom}" }}")
    }

    private fun EditorHarness.strokes(): Int = onMain { canvas.pages.sumOf { it.content.strokes.size } }

    /** The window that asks what the new page is to look like. */
    private fun EditorHarness.asks(): Boolean = shows("Paper color", partial = false)

    private fun EditorHarness.tapPlus(plus: RectF, tool: Int = finger) {
        tap(plus.centerX(), plus.centerY(), tool)
        assertTrue("it asks for the paper", soon({ it }) { asks() })
        settle(400)
    }

    @Test
    fun aTapAsksForColorPatternAndSizeAndAddsThatPage() {
        for (full in listOf(false, true)) EditorHarness().use { h ->
            h.open(note(2), listOf(page(0), page(1, PaperColor.BLACK, PaperTemplate.GRID)), prefs(full))
            val plus = h.toTheEnd()
            h.screenshot("add-page-plus-$full")
            h.tapPlus(plus)
            h.screenshot("add-page-asks-$full")
            for (part in listOf("Add Page 3", "Paper color", "Paper pattern", "Paper size & orientation")) assertTrue(part, h.shows(part, partial = false))
            assertEquals("nothing is added yet", 2, h.pageIds.size)
            h.click("Cream")
            h.click(PaperTemplate.LINED.label)
            h.click("A5 H")
            h.click("Add Page")
            h.settle(600)
            h.screenshot("add-page-added-$full")
            val pages = h.onMain { h.canvas.pages }
            assertEquals(3, pages.size)
            assertEquals(listOf("add-p0", "add-p1"), pages.take(2).map { it.id })
            assertEquals("as chosen", Triple("cream", PaperTemplate.LINED.id, "a5_land"), Triple(pages[2].paperColor, pages[2].paperTemplate, pages[2].aspectRatio))
            assertEquals("the others stay", PaperColor.BLACK.id, pages[1].paperColor)
            val saved = h.app.localStore.loadPages("add-note", PaperTemplate.LINED.id, PaperColor.WHITE.id)
            assertEquals("it is saved", pages.map { it.id }, saved.map { it.id })
            // A page that lies on its side is short, so the end of the one before it stays in view above it.
            val shown = h.onMain { h.canvas.screenToPageCoords(h.canvas.width * 0.5f, h.canvas.height * 0.5f)?.first }
            assertEquals("the new page is shown", pages[2].id, shown)

            // The pen can do it too. Whoever changes their mind adds nothing, and the taps leave no ink.
            h.tapPlus(h.toTheEnd(), pen)
            h.click("Cancel")
            h.settle(900)
            assertEquals("cancelled", 3, h.pageIds.size)
            assertEquals("no ink", 0, h.strokes())
        }
    }

    @Test
    fun aQuickSecondTapDoesNoHarm() = EditorHarness().use { h ->
        h.open(note(1), listOf(page(0)), prefs())
        val plus = h.toTheEnd()
        val t = SystemClock.uptimeMillis()
        h.tap(plus.centerX(), plus.centerY(), pen, at = t)
        h.tap(plus.centerX(), plus.centerY(), pen, at = t + 180)
        h.settle(900)
        h.screenshot("add-page-double-tap")
        assertEquals("no page", 1, h.pageIds.size)
        assertEquals("no ink", 0, h.strokes())
    }

    @Test
    fun scrollingRestingAndTheWritingHandAddNothing() = EditorHarness().use { h ->
        h.open(note(2), listOf(page(0), page(1)), prefs())
        var plus = h.toTheEnd()
        val y0 = h.onMain { h.canvas.panY }
        h.drag((0..12).map { plus.centerX() to plus.centerY() - 30f * it * h.density / 2.75f }, finger, stepMs = 12)
        h.settle(600)
        h.drag((0..12).map { plus.centerX() to plus.centerY() + 40f * it * h.density / 2.75f }, finger, stepMs = 12)
        h.settle(600)
        assertTrue("a pull that begins on it moves the page", h.onMain { h.canvas.panY } > y0 + 60f)
        assertFalse("pulled", h.asks())

        plus = h.toTheEnd()
        h.tap(plus.centerX(), plus.centerY(), finger, holdMs = 1100)
        h.settle(500)
        assertFalse("a hand that rests on it", h.asks())

        // The pen hovers over the last lines while its hand touches the +.
        h.inst.runOnMainSync {
            val at = IntArray(2)
            h.canvas.getLocationOnScreen(at)
            val now = SystemClock.uptimeMillis()
            val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = pen })
            val coords = arrayOf(MotionEvent.PointerCoords().apply { x = plus.centerX() - at[0] - 100f * h.density; y = plus.top - at[1] - 90f * h.density })
            val hover = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
            h.canvas.onHoverEvent(hover)
            hover.recycle()
        }
        h.tap(plus.centerX(), plus.centerY(), finger)
        h.settle(500)
        assertFalse("the hand that writes", h.asks())
        h.settle(500)
        h.tapPlus(plus)
        assertEquals("nothing is added by itself", 2, h.pageIds.size)
    }

    @Test
    fun insideAChapterThePageGoesIntoThatChapter() = EditorHarness().use { h ->
        h.open(note(3), listOf(page(0, chapter = "a"), page(1, chapter = "a"), page(2, chapter = "b")), prefs())
        assertEquals("only the chapter is shown", listOf("add-p0", "add-p1"), h.pageIds)
        h.tapPlus(h.toTheEnd())
        assertTrue("it names the chapter", h.shows("Add Page to Chapter a", partial = false))
        h.click("Add Page")
        h.settle(600)
        assertEquals("a", h.onMain { h.canvas.pages.last().content.chapterId })
        assertEquals(3, h.pageIds.size)
        val saved = h.app.localStore.loadPages("add-note", PaperTemplate.LINED.id, PaperColor.WHITE.id)
        assertEquals(listOf("a", "a", "a", "b"), saved.map { it.content.chapterId })
    }

    @Test
    fun aPageThatJustFitsStillShowsIt() = EditorHarness().use { h ->
        h.open(note(1), listOf(page(0)), prefs(), portrait = false)
        val plus = h.toTheEnd()
        h.screenshot("add-page-landscape")
        h.tapPlus(plus)
        h.screenshot("add-page-asks-landscape")
        h.click("Add Page")
        h.settle(600)
        assertEquals(2, h.pageIds.size)
    }

    @Test
    fun aSinglePageNoteHasNone() {
        EditorHarness().use { h ->
            h.open(note(1, inNotebook = false), listOf(page(0)), prefs())
            assertNull(h.onMain { h.canvas.addPageButton() })
        }
        EditorHarness().use { h ->
            h.open(note(1), listOf(page(0)), prefs())
            assertNotNull(h.onMain { h.canvas.addPageButton() })
        }
    }

    @Test
    fun itFitsTheNight() = EditorHarness().use { h ->
        h.open(note(1), listOf(page(0, PaperColor.BLACK)), prefs(), theme = AppThemeMode.DARK)
        h.toTheEnd()
        h.screenshot("add-page-night")
    }
}
