package com.noteflow.pad.data

import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pages are written as ID to `updatedAt`. A higher number stands for later ink. */
class PageSyncTest {
    @Test fun aPushDeletesExactlyThePagesDeletedHere() {
        val record = PageSyncRecord(uid = "me", inCloud = mapOf("a" to 1, "b" to 1)).withDeleted("b", 1)
        assertEquals(setOf("b"), PageSync.deleteInCloud(record))
        assertEquals("the server has confirmed it", emptySet<String>(), PageSync.deleteInCloud(record.withGone(setOf("b"))))
    }

    @Test fun aPushLeavesAPageThatAnotherDeviceAdded() {
        val cloud = setOf("a", "b", "added elsewhere")
        val record = PageSyncRecord(uid = "me", inCloud = mapOf("a" to 1, "b" to 1)).withDeleted("b", 1)
        assertEquals(setOf("a", "added elsewhere"), cloud - PageSync.deleteInCloud(record))
    }

    @Test fun aPullTakesOverPagesAndLaterInk() {
        val plan = PageSync.pull(
            local = mapOf("a" to 1, "b" to 1),
            cloud = mapOf("a" to 1, "b" to 2, "added elsewhere" to 2),
            record = PageSyncRecord(inCloud = mapOf("a" to 1, "b" to 1)),
        )
        assertEquals(PageSync.Pull(save = setOf("a", "b", "added elsewhere"), remove = emptySet(), deleteAgain = emptySet()), plan)
    }

    @Test fun aPageDeletedOnAnotherDeviceGoesHereToo() {
        val plan = PageSync.pull(
            local = mapOf("a" to 1, "b" to 1),
            cloud = mapOf("a" to 2),
            record = PageSyncRecord(inCloud = mapOf("a" to 1, "b" to 1)),
        )
        assertEquals(PageSync.Pull(save = setOf("a"), remove = setOf("b"), deleteAgain = emptySet()), plan)
    }

    @Test fun aPageThatWasNeverUploadedStays() {
        val plan = PageSync.pull(
            local = mapOf("a" to 1, "new" to 5),
            cloud = mapOf("a" to 2),
            record = PageSyncRecord(inCloud = mapOf("a" to 1)),
        )
        assertEquals(PageSync.Pull(save = setOf("a"), remove = emptySet(), deleteAgain = emptySet()), plan)
    }

    @Test fun aPageThatIsTooLargeToUploadStays() {
        val local = mapOf("a" to 1L, "large" to 5L)
        val onlyA = PageSync.Pull(save = setOf("a"), remove = emptySet(), deleteAgain = emptySet())
        assertEquals("never uploaded", onlyA, PageSync.pull(local, mapOf("a" to 2), PageSyncRecord(inCloud = mapOf("a" to 1))))

        val uploadedWhenItWasSmall = PageSyncRecord(inCloud = mapOf("a" to 1, "large" to 3))
        assertEquals("not deleted by a push either", emptySet<String>(), PageSync.deleteInCloud(uploadedWhenItWasSmall))
        assertEquals("nor replaced by the small copy", onlyA, PageSync.pull(local, mapOf("a" to 2, "large" to 3), uploadedWhenItWasSmall))
        assertEquals("nor gone with it", onlyA, PageSync.pull(local, mapOf("a" to 2), uploadedWhenItWasSmall))
    }

    @Test fun aPageDeletedHereDoesNotComeBack() {
        val record = PageSyncRecord(uid = "me").withDeleted("b", 3).withDeleted("c", 3).withGone(setOf("b", "c"))
        val plan = PageSync.pull(local = mapOf("a" to 1), cloud = mapOf("a" to 1, "b" to 3, "c" to 2), record = record)
        assertEquals("uploaded again, as it was or older", PageSync.Pull(setOf("a"), emptySet(), deleteAgain = setOf("b", "c")), plan)
    }

    @Test fun aPageComesBackWithInkWrittenElsewhereAfterTheDeletion() {
        val record = PageSyncRecord(uid = "me").withDeleted("b", 3).withGone(setOf("b"))
        val plan = PageSync.pull(local = mapOf("a" to 1), cloud = mapOf("a" to 1, "b" to 4), record = record)
        assertEquals(PageSync.Pull(save = setOf("a", "b"), remove = emptySet(), deleteAgain = emptySet()), plan)
        assertEquals("it can be deleted once more", setOf("b"), PageSync.deleteInCloud(record.withDeleted("b", 4)))
    }

    @Test fun aPushUploadsOnlyWhatIsNotInTheCloudAsItIsHere() {
        val record = PageSyncRecord(uid = "me", inCloud = mapOf("a" to 1, "b" to 1, "old" to 1)).withDeleted("old", 3)
        assertEquals(setOf("b", "new"), PageSync.toUpload(mapOf("a" to 1, "b" to 2, "new" to 2, "old" to 3), record))
        assertEquals("written on after it was deleted", setOf("old"), PageSync.toUpload(mapOf("old" to 4), record))
    }

    @Test fun onlyLookingAtANoteLeavesNothingToUpload() {
        val note = NoteMeta(id = "note", title = "Physics", createdAt = 1, updatedAt = 10)
        val record = PageSyncRecord(uid = "me", inCloud = mapOf("a" to 1), version = 10, details = note.details())
        fun isInCloud(note: NoteMeta, page: Long = 1, record: PageSyncRecord) = PageSync.isInCloud(note, mapOf("a" to page), record)
        assertTrue("its time changes", isInCloud(note.copy(updatedAt = 50, previewText = "x"), record = record))
        assertFalse("ink", isInCloud(note, page = 2, record = record))
        assertFalse("a title", isInCloud(note.copy(title = "Chemistry"), record = record))
        assertFalse("deleted", isInCloud(note.copy(archived = true), record = record))
        assertFalse("a page less", isInCloud(note, record = record.withDeleted("b", 1)))
        assertFalse("another account", isInCloud(note, record = record.forAccount("someone else")))
    }

    @Test fun aPageWrittenOnHereAndElsewhereIsWrittenOnInBothPlaces() {
        val record = PageSyncRecord(inCloud = mapOf("a" to 1))
        for (here in listOf(3L, 7L)) {
            val plan = PageSync.pull(local = mapOf("a" to here), cloud = mapOf("a" to 5), record = record)
            assertEquals("written here at $here", PageSync.Pull(setOf("a"), emptySet(), emptySet(), both = setOf("a")), plan)
        }
        assertEquals("never synced here", setOf("a"), PageSync.pull(mapOf("a" to 3), mapOf("a" to 5), PageSyncRecord()).both)
        assertEquals("only here", PageSync.Pull(emptySet(), emptySet(), emptySet()), PageSync.pull(mapOf("a" to 3), mapOf("a" to 1), record))
        assertEquals("only elsewhere", PageSync.Pull(setOf("a"), emptySet(), emptySet()), PageSync.pull(mapOf("a" to 1), mapOf("a" to 5), record))
    }

    @Test fun anOldCopyInTheCloudNeverReplacesALaterPage() {
        val nothing = PageSync.Pull(emptySet(), emptySet(), emptySet())
        val record = PageSyncRecord(inCloud = mapOf("a" to 5))
        assertEquals(nothing, PageSync.pull(local = mapOf("a" to 5), cloud = mapOf("a" to 1), record = record))
        assertEquals("written on since", nothing, PageSync.pull(local = mapOf("a" to 8), cloud = mapOf("a" to 1), record = record))
        assertEquals("it goes up again", setOf("a"), PageSync.toUpload(mapOf("a" to 5), PageSyncRecord(inCloud = mapOf("a" to 1))))
    }

    @Test fun inkThatHasBecomeTextIsStillOnThePage() {
        val ink = PageContent(strokes = listOf(InkStroke(id = "1"), InkStroke(id = "2")))
        val text = PageContent(texts = listOf(BeautifiedTextItem(id = "word", text = "hi", sourceStrokes = ink.strokes)))
        assertTrue(text.hasAllOf(ink))
        assertFalse(ink.hasAllOf(text))
        assertFalse(ink.hasAllOf(ink.copy(strokes = ink.strokes + InkStroke(id = "3"))))
    }

    @Test fun everyAccountHasItsOwnCopyInTheCloud() {
        val record = PageSyncRecord(uid = "me", inCloud = mapOf("a" to 1, "b" to 1)).withDeleted("b", 1).withGone(setOf("b"))
        val other = record.forAccount("someone else")
        assertEquals("deleted there as well", setOf("b"), PageSync.deleteInCloud(other))
        assertEquals("never uploaded there", emptySet<String>(), PageSync.pull(mapOf("a" to 1), mapOf("z" to 1), other).remove)
    }
}
