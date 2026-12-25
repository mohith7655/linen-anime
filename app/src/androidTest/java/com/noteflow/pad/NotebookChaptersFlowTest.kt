package com.noteflow.pad

import android.content.pm.ActivityInfo
import android.view.MotionEvent
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookChapters
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.UserPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** End-to-end test for creating, populating, collapsing, renaming, assigning, and deleting notebook chapters. */
class NotebookChaptersFlowTest {
    @Test
    fun chaptersLifecycleWorksAndPersistsInNotebook() {
        val note = NoteMeta(
            id = "chapter-flow-note",
            notebookId = "chapter-flow-nb",
            title = "Polity Book",
            paperTemplate = PaperTemplate.LINED.id,
            paperColor = PaperColor.WHITE.id,
            pageCount = 1,
            autoBeautify = false,
        )
        val firstPage = PageData(
            id = "ch-p1",
            index = 0,
            paperTemplate = PaperTemplate.LINED.id,
            paperColor = PaperColor.WHITE.id,
            content = PageContent(),
            updatedAt = 1000L,
        )

        EditorHarness().use { h ->
            h.open(note, listOf(firstPage), prefs = UserPrefs(autoBeautify = false, fullScreenPage = false), portrait = false)

            // 1. Create Chapter 1 from the second bar's Add page dialog's Chapter tab.
            h.showSecondBar()
            h.click("Add page")
            h.click("Chapter")
            h.type("Fundamental Rights")
            h.screenshot("chapter-create-dialog")
            h.click("Create Chapter")
            h.settle(500)
            // Canvas is strictly scoped to the selected chapter ("Fundamental Rights"), while all 2 pages persist in LocalStore.
            assertEquals(1, h.onMain { h.canvas.pages.size })
            assertEquals("Fundamental Rights", h.onMain { h.canvas.pages[0].content.chapterTitle })
            assertEquals(2, h.app.localStore.loadPages(note.id, note.paperTemplate, note.paperColor).size)

            // 2. Open Thumbnails sidebar and add a page directly under Fundamental Rights.
            h.click("Manage pages")
            h.settle(400)
            assertTrue("Sidebar must show Fundamental Rights chapter", h.shows("Fundamental Rights", partial = true))
            // The list opens at the current page. On a low screen the section above it is scrolled away.
            scrollSidebarTo(h, "General", down = false)
            if (!h.shows("General", partial = true)) h.screenshot("chapter-no-general")
            assertTrue("Sidebar must show General section for Page 1", h.shows("General", partial = true))
            scrollSidebarTo(h, "Add page to Fundamental Rights", down = true)
            h.click("Add page to Fundamental Rights")
            h.screenshot("chapter-add-page-dialog")
            h.click("Add Page")
            h.settle(500)
            assertEquals(2, h.onMain { h.canvas.pages.size })
            assertTrue(h.onMain { h.canvas.pages.all { it.content.chapterTitle == "Fundamental Rights" } })
            assertEquals(
                listOf(null, "Fundamental Rights", "Fundamental Rights"),
                h.app.localStore.loadPages(note.id, note.paperTemplate, note.paperColor).map { it.content.chapterTitle },
            )

            // 3. Create a second chapter directly from the sidebar toolbar's New chapter button.
            h.click("Manage pages")
            h.settle(400)
            h.click("New chapter")
            h.type("Parliament")
            h.click("Create Chapter")
            h.settle(500)
            assertEquals(1, h.onMain { h.canvas.pages.size })
            assertEquals("Parliament", h.onMain { h.canvas.pages.single().content.chapterTitle })
            assertEquals(4, h.app.localStore.loadPages(note.id, note.paperTemplate, note.paperColor).size)

            // 4. Rename "Parliament" -> "Union Parliament" via chapter options menu (sidebar auto-scrolls to Page 4).
            h.click("Manage pages")
            h.settle(400)
            scrollSidebarTo(h, "Parliament options", down = true)
            h.click("Parliament options")
            h.click("Rename chapter")
            h.type("Union Parliament")
            h.click("Save")
            h.settle(500)
            assertTrue(
                "Renamed chapter title must persist on page",
                h.onMain { h.canvas.pages.any { it.content.chapterTitle == "Union Parliament" } },
            )
            h.screenshot("chapter-sidebar-landscape")

            // 5. Collapse and re-expand Fundamental Rights.
            scrollSidebarTo(h, "Collapse Fundamental Rights", down = false)
            h.click("Collapse Fundamental Rights")
            h.settle(250)
            assertFalse("Collapsed chapter hides its pages", h.shows("Page 2", partial = false))
            h.click("Expand Fundamental Rights")
            h.settle(250)
            assertTrue("Expanded chapter shows its pages again", h.shows("Page 2", partial = false))

            // 6. Portrait sidebar check.
            h.onMain { h.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            h.waitUntil("portrait rotates", timeoutMs = 12_000) {
                val m = h.activity.resources.displayMetrics
                m.heightPixels > m.widthPixels && h.activity.hasWindowFocus()
            }
            h.settle(800)
            h.screenshot("chapter-sidebar-portrait")

            // 7. Assign ungrouped Page 1 to Fundamental Rights via Edit page dialog.
            scrollSidebarTo(h, "Edit page 1", down = false)
            h.click("Edit page 1")
            h.click("Fundamental Rights")
            h.click("Apply")
            h.settle(500)
            assertEquals(3, h.onMain { h.canvas.pages.size })
            val chaptersAfterMove = NotebookChapters.chaptersOf(h.app.localStore.loadPages(note.id, note.paperTemplate, note.paperColor))
            assertEquals(2, chaptersAfterMove.size)
            assertEquals("Fundamental Rights", chaptersAfterMove[0].title)
            assertEquals(3, chaptersAfterMove[0].pageIndices.size)
            assertEquals("Union Parliament", chaptersAfterMove[1].title)
            assertEquals(1, chaptersAfterMove[1].pageIndices.size)

            // 8. Clear page preserves chapter metadata.
            h.click("Manage pages") // close sidebar
            h.settle(250)
            h.click("More options")
            h.click("Clear page content")
            h.click("Clear")
            h.settle(350)
            assertTrue(
                "Clearing a page inside a chapter must keep it in that chapter",
                h.onMain { h.canvas.pages[h.canvas.pages.indexOfFirst { it.id == "ch-p1" }].content.chapterTitle == "Fundamental Rights" },
            )

            // 9. Delete "Union Parliament" with Keep pages -> page stays, becomes ungrouped.
            h.click("Manage pages")
            h.settle(400)
            scrollSidebarTo(h, "Union Parliament options", down = true)
            h.click("Union Parliament options")
            h.click("Delete chapter")
            h.screenshot("chapter-delete-dialog")
            h.click("Keep pages")
            h.settle(500)
            val afterKeep = h.app.localStore.loadPages(note.id, note.paperTemplate, note.paperColor)
            assertEquals(4, afterKeep.size)
            assertEquals(
                listOf("Fundamental Rights"),
                NotebookChapters.chaptersOf(afterKeep).map { it.title },
            )

            // 10. Verify chapters persist when reloaded from LocalStore.
            val savedPages = h.app.localStore.loadPages(note.id, note.paperTemplate, note.paperColor)
            assertEquals(4, savedPages.size)
            assertEquals(3, savedPages.count { it.content.chapterTitle == "Fundamental Rights" })
            assertEquals(1, savedPages.count { it.content.chapterId == null })

            // 11. Reopen notebook inside the same harness (before close() cleans up the test note)
            // and verify Delete pages removes the chapter and its pages cleanly.
            h.onMain { h.activity.finish() }
            h.settle(300)
            h.open(note, savedPages, prefs = UserPrefs(autoBeautify = false, fullScreenPage = false), portrait = false)
            h.showSecondBar()
            h.click("Manage pages")
            h.settle(400)
            scrollSidebarTo(h, "Fundamental Rights options", down = true)
            assertTrue("Chapter must persist after reopening", h.shows("Fundamental Rights", partial = true))
            h.click("Fundamental Rights options")
            h.click("Delete chapter")
            h.click("Delete pages")
            h.settle(500)
            assertEquals(1, h.onMain { h.canvas.pages.size })
            assertTrue(NotebookChapters.chaptersOf(h.onMain { h.canvas.pages }).isEmpty())
            val finalSaved = h.app.localStore.loadPages(note.id, note.paperTemplate, note.paperColor)
            assertEquals(1, finalSaved.size)
            assertEquals(null, finalSaved.single().content.chapterId)
        }
    }

    private fun scrollSidebarTo(h: EditorHarness, label: String, down: Boolean, maxSwipes: Int = 5) {
        if (h.shows(label, partial = false)) return
        val metrics = h.activity.resources.displayMetrics
        val x = (h.boundsOf("Thumbnails", partial = true)?.exactCenterX() ?: (metrics.widthPixels * 0.08f))
        val topY = metrics.heightPixels * 0.30f
        val botY = metrics.heightPixels * 0.78f
        val pts = (0..10).map { step ->
            val t = step / 10f
            val y = if (down) botY + (topY - botY) * t else topY + (botY - topY) * t
            x to y
        }
        repeat(maxSwipes) {
            h.drag(pts, tool = MotionEvent.TOOL_TYPE_FINGER, stepMs = 14)
            h.settle(350)
            if (h.shows(label, partial = false)) return
        }
    }
}
