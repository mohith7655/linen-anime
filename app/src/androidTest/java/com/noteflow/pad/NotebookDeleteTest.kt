package com.noteflow.pad

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.UserPrefs
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercises deleting notebooks from the Customize Notebook Cover dialog via long-press. */
class NotebookDeleteTest {
    private fun tinyCoverBase64(): String {
        val bmp = Bitmap.createBitmap(32, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(30, 58, 138)) }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
        bmp.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    @Test
    fun longPressCustomizeDialogDeletesNotebookAndNotesWithConfirmation() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteFlowApplication
        val store = app.localStore
        val notebooksBefore = store.loadNotebooks()
        val notesBefore = store.loadNotes()
        val prefsBefore = store.loadPrefs()
        val pendingBefore = store.loadPendingDriveIds()

        val nbTargetId = "nb-del-target"
        val nbEmptyId = "nb-del-empty"
        val nbKeepId = "nb-del-keep"
        val note1Id = "note-del-1"
        val note2Id = "note-del-2"
        val keepNoteId = "note-del-keep"
        val standaloneId = "note-del-standalone"
        val createdIds = listOf(nbTargetId, nbEmptyId, nbKeepId)
        val createdNoteIds = listOf(note1Id, note2Id, keepNoteId, standaloneId)

        val now = System.currentTimeMillis()
        val targetNb = NotebookMeta(
            id = nbTargetId,
            title = "Temp Biology",
            colorHex = "#7F1D1D",
            coverStyle = "classic",
            coverIcon = "science",
            paperTemplate = PaperTemplate.GRID.id,
            paperColor = PaperColor.WHITE.id,
            createdAt = now - 10_000,
            updatedAt = now - 5_000,
        )
        val emptyNb = NotebookMeta(
            id = nbEmptyId,
            title = "Empty Drafts",
            colorHex = "#065F46",
            coverStyle = "spine",
            coverIcon = "pen",
            paperTemplate = PaperTemplate.LINED.id,
            paperColor = PaperColor.CREAM.id,
            createdAt = now - 10_000,
            updatedAt = now - 4_000,
        )
        val keepNb = NotebookMeta(
            id = nbKeepId,
            title = "Keep History",
            colorHex = "#1E3A8A",
            coverStyle = "grid",
            coverIcon = "book",
            paperTemplate = PaperTemplate.LINED.id,
            paperColor = PaperColor.WHITE.id,
            createdAt = now - 10_000,
            updatedAt = now - 3_000,
        )
        val targetNote1 = NoteMeta(
            id = note1Id,
            notebookId = nbTargetId,
            title = "Temp Biology",
            pageCount = 2,
            createdAt = now - 9_000,
            updatedAt = now - 2_000,
        )
        val targetNote2 = NoteMeta(
            id = note2Id,
            notebookId = nbTargetId,
            title = "Temp Biology Extra",
            pageCount = 1,
            createdAt = now - 8_000,
            updatedAt = now - 1_500,
        )
        val keepNote = NoteMeta(
            id = keepNoteId,
            notebookId = nbKeepId,
            title = "Keep History",
            pageCount = 1,
            createdAt = now - 7_000,
            updatedAt = now - 1_000,
        )
        val standaloneNote = NoteMeta(
            id = standaloneId,
            notebookId = null,
            singlePageNote = true,
            title = "Standalone Sheet",
            pageCount = 1,
            createdAt = now - 6_000,
            updatedAt = now - 500,
        )

        store.saveNotebooks(listOf(targetNb, emptyNb, keepNb))
        store.saveNotes(listOf(targetNote1, targetNote2, keepNote, standaloneNote))
        store.saveNotebookCoverImage(nbTargetId, tinyCoverBase64())
        store.savePage(note1Id, PageData(index = 0))
        store.savePage(note2Id, PageData(index = 0))
        store.savePage(keepNoteId, PageData(index = 0))
        store.savePage(standaloneId, PageData(index = 0))
        store.enqueueDriveBackup(note1Id)
        store.enqueueDriveBackup(note2Id)
        assertNotNull("Seeded cover photo must exist", store.loadNotebookCoverBitmap(nbTargetId))

        try {
            EditorHarness().use { h ->
                h.launch(UserPrefs(profileId = "main"))
                val targetBounds = h.placeOf("Temp Biology")

                // 1. New Notebook dialog must NOT show a Delete option.
                h.click("New Notebook")
                h.placeOf("Create Notebook")
                assertFalse("New Notebook dialog must not show Delete", h.shows("Delete", partial = false))
                h.click("Cancel")
                h.soon({ !it }) { h.shows("Create Notebook") }

                // 2. Long-press on notebook opens Customize Notebook Cover with Delete option.
                h.tap(targetBounds.exactCenterX(), targetBounds.exactCenterY(), tool = MotionEvent.TOOL_TYPE_FINGER, holdMs = 900 * h.patience)
                h.placeOf("Customize Notebook Cover")
                h.placeOf("Delete", partial = false)
                h.screenshot("notebook-customize-delete-landscape")

                // 3. Tapping Delete opens confirmation dialog; Cancel preserves notebook and notes.
                h.click("Delete", partial = false)
                h.placeOf("Delete notebook?")
                assertTrue(
                    "Confirmation must explain how many notes/pages go",
                    h.shows("Temp Biology", partial = true) && h.shows("2 notes (3 pages)", partial = true),
                )
                h.screenshot("notebook-delete-confirm")
                h.click("Cancel", partial = false)
                h.soon({ !it }) { h.shows("Delete notebook?") }
                assertFalse(
                    "Cancel must not archive the notebook",
                    store.loadNotebooks().first { it.id == nbTargetId }.archived,
                )
                assertNotNull(
                    "Cancel must keep the notebook cover photo",
                    store.loadNotebookCoverBitmap(nbTargetId),
                )

                // 4. Verify narrow portrait Customize dialog layout too.
                h.onMain { h.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
                h.waitUntil("portrait layout finishes rotating", timeoutMs = 12_000) {
                    val m = h.activity.resources.displayMetrics
                    val w = h.activity.window.decorView
                    m.heightPixels > m.widthPixels && w.height > w.width && h.activity.hasWindowFocus()
                }
                h.settle(1200)
                val portraitBounds = h.soon({ it != null }) {
                    val first = h.boundsOf("Temp Biology") ?: return@soon null
                    Thread.sleep(300)
                    val second = h.boundsOf("Temp Biology") ?: return@soon null
                    if (first == second) second else null
                } ?: h.placeOf("Temp Biology")
                h.tap(portraitBounds.exactCenterX(), portraitBounds.exactCenterY(), tool = MotionEvent.TOOL_TYPE_FINGER, holdMs = 950 * h.patience)
                h.placeOf("Customize Notebook Cover")
                h.placeOf("Delete", partial = false)
                h.screenshot("notebook-customize-delete-portrait")

                // 5. Confirm deletion -> archives notebook & all its notes, removes cover, dequeues Drive backup.
                h.click("Delete", partial = false)
                h.placeOf("Delete notebook?")
                h.click("Delete", partial = false)
                h.soon({ !it }) { h.shows("Temp Biology", partial = true) }

                val archivedNb = store.loadNotebooks().first { it.id == nbTargetId }
                assertTrue("Notebook must be archived after confirm", archivedNb.archived)
                assertTrue("Notebook updatedAt must advance", archivedNb.updatedAt > targetNb.updatedAt)
                assertNull("Notebook cover photo must be removed", store.loadNotebookCoverBitmap(nbTargetId))

                val notesAfter = store.loadNotes().associateBy { it.id }
                assertTrue("Primary note in notebook must be archived", notesAfter.getValue(note1Id).archived)
                assertTrue("Extra note in notebook must be archived", notesAfter.getValue(note2Id).archived)
                assertFalse("Unrelated notebook note must stay active", notesAfter.getValue(keepNoteId).archived)
                assertFalse("Standalone note must stay active", notesAfter.getValue(standaloneId).archived)
                assertFalse("Pending Drive backups for deleted notes must be dequeued", note1Id in store.loadPendingDriveIds())
                assertFalse("Pending Drive backups for deleted extra note must be dequeued", note2Id in store.loadPendingDriveIds())

                // 6. Empty notebook can also be deleted cleanly.
                val emptyBounds = h.placeOf("Empty Drafts")
                h.tap(emptyBounds.exactCenterX(), emptyBounds.exactCenterY(), tool = MotionEvent.TOOL_TYPE_FINGER, holdMs = 900 * h.patience)
                h.placeOf("Customize Notebook Cover")
                h.click("Delete", partial = false)
                h.placeOf("Delete notebook?")
                assertTrue("Empty notebook confirmation copy must match", h.shows("and its cover will be removed", partial = true))
                h.click("Delete", partial = false)
                h.soon({ !it }) { h.shows("Empty Drafts", partial = true) }
                assertTrue("Empty notebook must be archived", store.loadNotebooks().first { it.id == nbEmptyId }.archived)
                assertTrue("Keep History must remain visible", h.shows("Keep History"))
                h.screenshot("library-after-notebook-delete")
            }

            // 7. Reopen MainActivity to verify deletion persists across restarts.
            EditorHarness().use { h ->
                h.launch(UserPrefs(profileId = "main"))
                assertTrue("Keep History must persist", h.shows("Keep History"))
                assertFalse("Temp Biology must stay deleted after restart", h.shows("Temp Biology", partial = true))
                assertFalse("Empty Drafts must stay deleted after restart", h.shows("Empty Drafts", partial = true))
                assertEquals(1, store.loadNotebooks().count { !it.archived })
            }
        } finally {
            createdIds.forEach { store.deleteNotebookCoverImage(it) }
            createdNoteIds.forEach {
                store.deleteNotePages(it)
                store.dequeueDriveBackup(it)
            }
            pendingBefore.forEach { store.enqueueDriveBackup(it) }
            store.saveNotebooks(notebooksBefore)
            store.saveNotes(notesBefore)
            store.savePrefs(prefsBefore)
        }
    }
}
