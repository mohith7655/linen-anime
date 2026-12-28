package com.noteflow.pad

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.noteflow.pad.model.AppThemeMode
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.UserPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lock leaves only the page, the tools and the colors on the screen, and the page still moves. */
class CanvasLockTest {
    private val finger = MotionEvent.TOOL_TYPE_FINGER

    /** What stays in the top bar, in the same place as before. */
    private val kept = listOf(
        "Pen", "Pencil", "Fountain", "Highlighter", "Brush", "Rainbow pen", "Select", "Eraser", "Ruler",
        "Color 1", "Color 2", "Color 3", "Undo", "Redo",
    )

    private val pages = List(3) { i ->
        PageData(id = "lock-p$i", index = i, paperTemplate = PaperTemplate.LINED.id, paperColor = PaperColor.WHITE.id, content = PageContent())
    }

    private val note = NoteMeta(
        id = "lock-note", notebookId = "lock-notebook", title = "Lock", paperTemplate = PaperTemplate.LINED.id,
        paperColor = PaperColor.WHITE.id, pageCount = pages.size, autoBeautify = false,
    )

    private fun EditorHarness.middle() = visibleCenter().let { (px, py) -> screen(px, py) }
    private fun EditorHarness.ink() = onMain { canvas.pages.sumOf { it.content.strokes.size } }

    private fun EditorHarness.doubleTap() {
        val (x, y) = middle()
        val t = SystemClock.uptimeMillis()
        tap(x, y, finger, holdMs = 40, sync = false, at = t)
        SystemClock.sleep(110)
        tap(x + 6f, y + 5f, finger, holdMs = 40, sync = false, at = t + 150)
        settle(450)
    }

    private fun EditorHarness.pinchOut() {
        val (x, y) = middle()
        val a = EditorHarness.Contact(0, finger, x - 100f, y)
        val b = EditorHarness.Contact(1, finger, x + 100f, y)
        val t = SystemClock.uptimeMillis()
        injectAll(MotionEvent.ACTION_DOWN, listOf(a), a, t)
        injectAll(MotionEvent.ACTION_POINTER_DOWN, listOf(a, b), b, t)
        repeat(20) {
            a.x -= 12f
            b.x += 12f
            SystemClock.sleep(12)
            injectAll(MotionEvent.ACTION_MOVE, listOf(a, b), a, t)
        }
        injectAll(MotionEvent.ACTION_POINTER_UP, listOf(a, b), b, t)
        injectAll(MotionEvent.ACTION_UP, listOf(a), a, t)
        settle(600)
    }

    private fun EditorHarness.systemBarsShow(): List<Boolean> = onMain {
        val insets = ViewCompat.getRootWindowInsets(activity.window.decorView)!!
        listOf(WindowInsetsCompat.Type.statusBars(), WindowInsetsCompat.Type.navigationBars()).map(insets::isVisible)
    }

    private fun EditorHarness.lock() {
        showSecondBar()
        click("Lock canvas")
        assertTrue("it says how to unlock", shows("to unlock"))
        // The message goes after a moment.
        soon({ !it }) { shows("to unlock") }
        settle(400)
    }

    private fun EditorHarness.assertUnlocked(what: String) {
        assertTrue("$what: the top bar is back", soon({ it }) { shows("Pen", false) && shows("More options", false) })
        assertTrue("$what: and the way out of the note", shows("Back", false))
        assertFalse("$what: no button to unlock", shows("Unlock", false))
        assertEquals("$what: the bars of Android are back", listOf(true, true), soon({ it == listOf(true, true) }) { systemBarsShow() })
    }

    private fun EditorHarness.controls() = labels().filter { !it.second.isEmpty }

    @Test
    fun onlyThePageAndTheToolsAreLeftAndThePageStillMoves() {
        for (full in listOf(false, true)) EditorHarness().use { h ->
            h.open(note, pages, UserPrefs(autoBeautify = false, fullScreenPage = full), theme = if (full) AppThemeMode.DARK else AppThemeMode.LIGHT)
            val what = "full=$full"
            assertEquals("$what: at first", listOf(true, true), h.systemBarsShow())
            val placesBefore = kept.associateWith { h.placeOf(it).left }
            h.lock()
            h.screenshot("lock-${if (full) "full" else "page"}")
            assertEquals("$what: the tools, the colors and the lock are left", (kept + "Unlock").toSet(), h.controls().map { it.first }.toSet())
            assertEquals("$what: they stay where they are", placesBefore, kept.associateWith { h.placeOf(it).left })
            assertEquals("$what: nor the clock, nor the navigation bar", listOf(false, false), h.systemBarsShow())

            val (x, y) = h.middle()
            val before = h.onMain { h.canvas.panY }
            h.drag((0..20).map { x to y - it * 20f }, finger, stepMs = 12)
            h.settle(900)
            val after = h.onMain { h.canvas.panY }
            assertTrue("$what: one finger moves the page ($before to $after)", after < before - 200f)
            val zoom = h.onMain { h.canvas.zoom }
            h.pinchOut()
            assertTrue("$what: two fingers zoom ($zoom to ${h.canvas.zoom})", h.onMain { h.canvas.zoom } > zoom * 1.2f)
            assertEquals("$what: fingers leave no ink", 0, h.ink())
            h.drag((0..20).map { x + it * 8f to y + it * 3f })
            h.settle(500)
            assertEquals("$what: the pen writes", 1, h.ink())
            SystemClock.sleep(1500)
            h.doubleTap()
            h.screenshot("lock-${if (full) "full" else "page"}-moved")
            assertEquals("$what: and all that brings nothing back", (kept + "Unlock").toSet(), h.controls().map { it.first }.toSet())
            assertEquals("$what: still locked", listOf(false, false), h.systemBarsShow())
            h.click("Unlock")
            h.assertUnlocked(what)
        }
    }

    @Test
    fun toolsAndColorsWorkOnALockedCanvas() {
        EditorHarness().use { h ->
            h.open(note, pages)
            h.lock()
            val first = h.onMain { h.canvas.inkColorArgb }
            h.click("Color 2")
            assertTrue("another color", h.onMain { h.canvas.inkColorArgb } != first)
            h.click("Color 2")
            assertTrue("a second tap opens the color panel", h.soon({ it }) { h.shows("Sliders", false) })
            h.screenshot("lock-colors")
            // The first Back closes the panel, not the lock.
            h.inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            h.settle(500)
            assertFalse("the panel is closed", h.soon({ !it }) { h.shows("Sliders", false) })
            assertTrue("still locked", h.shows("Unlock", false))

            val (x, y) = h.middle()
            fun line(dy: Float) = (0..20).map { x - 100f + it * 10f to y + dy }
            h.click("Highlighter")
            assertEquals(EditorTool.HIGHLIGHTER, h.onMain { h.canvas.activeTool })
            h.drag(line(0f))
            h.settle(500)
            assertEquals("it writes", 1, h.ink())
            h.click("Undo")
            assertEquals("undone", 0, h.soon({ it == 0 }) { h.ink() })
            h.click("Redo")
            assertEquals("and back", 1, h.soon({ it == 1 }) { h.ink() })
            assertEquals("all that leaves it locked", listOf(false, false), h.systemBarsShow())
        }
    }

    @Test
    fun backUnlocksAndStaysInTheNote() {
        EditorHarness().use { h ->
            h.open(note, pages)
            h.lock()
            h.inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            h.settle(500)
            h.assertUnlocked("back")
        }
    }

    @Test
    fun theLockIsAtHandWhereFingersDraw() {
        EditorHarness().use { h ->
            h.open(note, pages, UserPrefs(autoBeautify = false, drawWithFingers = true))
            h.lock()
            h.click("Unlock")
            h.assertUnlocked("fingers draw")
            assertEquals("the tap left no ink", 0, h.ink())
        }
    }

    @Test
    fun theScreenStaysOnInTheWholeApp() {
        EditorHarness().use { h ->
            h.launch(UserPrefs(autoBeautify = false))
            val flags = h.onMain { h.activity.window.attributes.flags }
            assertTrue("in the library too", flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
        }
    }
}
