package com.noteflow.pad

import android.content.pm.ActivityInfo
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import com.noteflow.pad.model.NOTEBOOK_COVER_SWATCHES
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookCoverIcon
import com.noteflow.pad.model.NotebookCoverStyle
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.UserPrefs
import kotlin.math.abs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies horizontal side-by-side rows on All, vertical grids on dedicated tabs, and title-line create buttons. */
class HomeLibraryLayoutTest {
    @Test
    fun allTabScrollsSideBySideAndDedicatedTabsScrollVerticallyWithTitleButtons() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteFlowApplication
        val store = app.localStore
        val notebooksBefore = store.loadNotebooks()
        val notesBefore = store.loadNotes()
        val prefsBefore = store.loadPrefs()

        val now = System.currentTimeMillis()
        val books = (1..12).map { i ->
            NotebookMeta(
                id = "lay-nb-$i",
                title = "Book $i",
                colorHex = NOTEBOOK_COVER_SWATCHES[(i - 1) % NOTEBOOK_COVER_SWATCHES.size],
                coverStyle = NotebookCoverStyle.entries[(i - 1) % NotebookCoverStyle.entries.size].id,
                coverIcon = NotebookCoverIcon.entries[(i - 1) % NotebookCoverIcon.entries.size].id,
                paperTemplate = if (i % 2 == 0) PaperTemplate.GRID.id else PaperTemplate.LINED.id,
                paperColor = if (i % 3 == 0) PaperColor.BLACK.id else PaperColor.WHITE.id,
                createdAt = now - i * 1000L,
                updatedAt = now - i * 1000L,
            )
        }
        val bookNotes = books.map { nb ->
            NoteMeta(
                id = "lay-bn-${nb.id}",
                notebookId = nb.id,
                title = nb.title,
                pageCount = (nb.title.removePrefix("Book ").toInt() % 4) + 1,
                createdAt = nb.createdAt,
                updatedAt = nb.updatedAt,
            )
        }
        val singles = (1..8).map { i ->
            NoteMeta(
                id = "lay-sp-$i",
                notebookId = null,
                singlePageNote = true,
                title = "Single $i",
                paperTemplate = PaperTemplate.LINED.id,
                paperColor = PaperColor.WHITE.id,
                createdAt = now - i * 1000L,
                updatedAt = now - i * 1000L,
            )
        }
        val canvases = (1..8).map { i ->
            NoteMeta(
                id = "lay-cv-$i",
                notebookId = null,
                singlePageNote = false,
                title = "Canvas $i",
                paperTemplate = PaperTemplate.BLANK.id,
                paperColor = if (i % 2 == 0) PaperColor.BLACK.id else PaperColor.CREAM.id,
                autoBeautify = false,
                createdAt = now - i * 1000L,
                updatedAt = now - i * 1000L,
            )
        }

        val allCreatedNotes = bookNotes + singles + canvases
        store.saveNotebooks(books)
        store.saveNotes(allCreatedNotes)
        allCreatedNotes.forEach { store.savePage(it.id, PageData(index = 0, paperTemplate = it.paperTemplate, paperColor = it.paperColor)) }

        try {
            EditorHarness().use { h ->
                h.launch(UserPrefs(profileId = "main"))
                h.onMain { h.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                h.settle(800)

                val screenW = h.onMain { h.activity.window.decorView.width.toFloat() }
                val screenH = h.onMain { h.activity.window.decorView.height.toFloat() }
                fun sectionHeaderRect(label: String) = h.soon({ it != null }) {
                    h.labels().firstOrNull { it.first.equals(label, true) && it.second.centerY() > screenH * 0.18f }?.second
                } ?: throw AssertionError("No section header '$label'. On screen: ${h.labels().map { "${it.first}@${it.second.centerY()}" }}")

                // 1. ALL tab: New Notebook sits on the Notebooks title line, visible even with 12 books!
                val nbHeader = sectionHeaderRect("Notebooks")
                val newNbBtn = h.placeOf("New Notebook", partial = false)
                assertTrue(
                    "New Notebook ($newNbBtn) must sit on the Notebooks title line ($nbHeader)",
                    abs(newNbBtn.centerY() - nbHeader.centerY()) < (40f * h.density),
                )
                val spHeader = sectionHeaderRect("Single-page notes")
                val newNoteBtns = h.labels().filter { it.first.equals("New Note", true) }.map { it.second }
                assertTrue(
                    "New Note must sit on the Single-page notes title line ($spHeader), found $newNoteBtns",
                    newNoteBtns.any { abs(it.centerY() - spHeader.centerY()) < (40f * h.density) },
                )
                h.screenshot("home-all-landscape")

                // Horizontal swipe on Notebooks row reveals later notebooks (Book 12).
                val book1 = h.placeOf("Book 1", partial = false)
                val rowY = book1.exactCenterY()
                repeat(2) {
                    h.drag((0..8).map { (screenW * 0.85f - screenW * 0.70f * it / 8f) to rowY }, MotionEvent.TOOL_TYPE_FINGER, stepMs = 10)
                    h.settle(350)
                }
                assertTrue("Horizontal scroll on All Notebooks must reveal Book 12", h.shows("Book 12", partial = false))

                // Horizontal swipe on Single-page notes row reveals Single 8.
                val single1 = h.placeOf("Single 1", partial = false)
                val spRowY = single1.exactCenterY()
                repeat(2) {
                    h.drag((0..8).map { (screenW * 0.85f - screenW * 0.70f * it / 8f) to spRowY }, MotionEvent.TOOL_TYPE_FINGER, stepMs = 10)
                    h.settle(350)
                }
                assertTrue("Horizontal scroll on All Single-page notes must reveal Single 8", h.shows("Single 8", partial = false))

                // Scroll All vertically slightly to see Drawing Canvas row and verify horizontal swipe reveals Canvas 8.
                h.drag((0..8).map { (screenW * 0.5f) to (screenH * 0.78f - screenH * 0.45f * it / 8f) }, MotionEvent.TOOL_TYPE_FINGER, stepMs = 12)
                h.settle(450)
                val cvHeader = sectionHeaderRect("Drawing Canvas")
                val newCvBtn = h.placeOf("New Canvas", partial = false)
                assertTrue(
                    "New Canvas ($newCvBtn) must sit on the Drawing Canvas title line ($cvHeader)",
                    abs(newCvBtn.centerY() - cvHeader.centerY()) < (40f * h.density),
                )
                val canvas1 = h.placeOf("Canvas 1", partial = false)
                val cvRowY = canvas1.exactCenterY()
                repeat(2) {
                    h.drag((0..8).map { (screenW * 0.85f - screenW * 0.70f * it / 8f) to cvRowY }, MotionEvent.TOOL_TYPE_FINGER, stepMs = 10)
                    h.settle(350)
                }
                assertTrue("Horizontal scroll on All Drawing Canvas must reveal Canvas 8", h.shows("Canvas 8", partial = false))
                h.screenshot("home-all-scrolled-landscape")

                // 2. Dedicated Notebooks tab: vertical multi-row grid with New Notebook on title line.
                val nbTab = h.labels().first { it.first.equals("Notebooks", true) && it.second.centerY() < screenH * 0.2f }.second
                h.tap(nbTab.exactCenterX(), nbTab.exactCenterY(), MotionEvent.TOOL_TYPE_FINGER)
                h.settle(500)
                val b1 = h.placeOf("Book 1", partial = false)
                val b12 = h.placeOf("Book 12", partial = false)
                assertTrue("Notebooks tab must wrap into multiple vertical rows (Book 1=${b1.centerY()}, Book 12=${b12.centerY()})", b12.centerY() > b1.bottom)
                h.screenshot("home-notebooks-landscape")

                // 3. Dedicated Single-page notes tab: vertical grid with Quick Note / New Note on title line.
                val spTab = h.labels().first { it.first.equals("Single-page notes", true) && it.second.centerY() < screenH * 0.2f }.second
                h.tap(spTab.exactCenterX(), spTab.exactCenterY(), MotionEvent.TOOL_TYPE_FINGER)
                h.settle(500)
                val s1 = h.placeOf("Single 1", partial = false)
                val s8 = h.placeOf("Single 8", partial = false)
                assertTrue("Single-page notes tab must wrap into multiple vertical rows (Single 1=${s1.centerY()}, Single 8=${s8.centerY()})", s8.centerY() > s1.bottom)
                h.screenshot("home-singles-landscape")

                // 4. Dedicated Drawing Canvas tab: vertical grid with New Canvas on title line.
                val cvTab = h.labels().first { it.first.equals("Drawing Canvas", true) && it.second.centerY() < screenH * 0.2f }.second
                h.tap(cvTab.exactCenterX(), cvTab.exactCenterY(), MotionEvent.TOOL_TYPE_FINGER)
                h.settle(500)
                val c1 = h.placeOf("Canvas 1", partial = false)
                val c8 = h.placeOf("Canvas 8", partial = false)
                assertTrue("Drawing Canvas tab must wrap into multiple vertical rows (Canvas 1=${c1.centerY()}, Canvas 8=${c8.centerY()})", c8.centerY() > c1.bottom)
                h.screenshot("home-canvases-landscape")

                // 5. Portrait check on Notebooks and All tabs.
                h.onMain { h.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                h.waitUntil("portrait finishes", timeoutMs = 12_000) {
                    val m = h.activity.resources.displayMetrics
                    m.heightPixels > m.widthPixels && h.activity.hasWindowFocus()
                }
                h.settle(900)
                val portraitH = h.onMain { h.activity.window.decorView.height.toFloat() }
                val nbTabPortrait = h.labels().first { it.first.equals("Notebooks", true) && it.second.centerY() < portraitH * 0.2f }.second
                h.tap(nbTabPortrait.exactCenterX(), nbTabPortrait.exactCenterY(), MotionEvent.TOOL_TYPE_FINGER)
                h.settle(500)
                h.screenshot("home-notebooks-portrait")
                val allTab = h.labels().first { it.first.equals("All", true) }.second
                h.tap(allTab.exactCenterX(), allTab.exactCenterY(), MotionEvent.TOOL_TYPE_FINGER)
                h.settle(500)
                assertFalse("Empty placeholder must not show when notebooks exist", h.shows("No notebooks yet", partial = true))
                h.screenshot("home-all-portrait")
            }
        } finally {
            allCreatedNotes.forEach { store.deleteNotePages(it.id) }
            store.saveNotebooks(notebooksBefore)
            store.saveNotes(notesBefore)
            store.savePrefs(prefsBefore)
        }
    }
}
