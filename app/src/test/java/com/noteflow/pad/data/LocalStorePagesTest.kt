package com.noteflow.pad.data

import android.content.ContextWrapper
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.UserPrefs
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalStorePagesTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var store: LocalStore
    private val note = NoteMeta(id = "note", createdAt = 1, updatedAt = 10)

    /** As after a start of the app. */
    private fun openStore() = LocalStore(object : ContextWrapper(null) {
        override fun getFilesDir(): File = folder.root
    })

    @Before fun open() {
        store = openStore()
        store.upsertNote(note)
    }

    private fun page(id: String, updatedAt: Long, index: Int = 0, ink: List<String> = emptyList()) =
        PageData(id = id, index = index, content = PageContent(strokes = ink.map { InkStroke(id = it) }), updatedAt = updatedAt)

    /** The ink on every page. */
    private fun inks() = store.loadPages(note.id).map { page -> page.content.strokes.map { it.id } }

    private fun toUpload() = PageSync.toUpload(store.pageVersions(note.id), store.pageSync(note.id, "me"))

    private fun pageIds(noteId: String = note.id) = store.loadPages(noteId).map { it.id }

    /** What a sync does with a [note] that is newer in the cloud, where the server has these [pages]. */
    private fun pull(
        note: NoteMeta, vararg pages: PageData, uid: String = "me", cached: Map<String, Long> = emptyMap(), meanwhile: () -> Unit = {},
    ): NoteMeta {
        val cloud = pages.associate { it.id to it.updatedAt }
        val plan = store.planPull(note.id, uid, cloud, cached)
        meanwhile()
        pages.filter { it.id in plan.save }.forEach { store.savePulledPage(note.id, uid, it, plan) }
        return checkNotNull(store.finishPull(note, uid, plan, inCloud = cloud))
    }

    @Test fun aDeletionIsStillKnownAfterARestart() {
        store.savePage(note.id, page("a", 1))
        store.savePage(note.id, page("b", 2, index = 1))
        store.deletePage(note.id, "b", 2)
        store = openStore()
        assertEquals("the record is no page", listOf("a"), pageIds())
        assertEquals(setOf("b"), PageSync.deleteInCloud(store.pageSync(note.id, "me")))

        store.updatePageSync(note.id, "me") { it.withGone(setOf("b")) }
        store = openStore()
        assertEquals(emptySet<String>(), PageSync.deleteInCloud(store.pageSync(note.id, "me")))
        assertTrue(store.pageSync(note.id, "me").isDeleted("b", 2))
    }

    @Test fun aPullRemovesWhatWasDeletedElsewhereAndKeepsWhatWasNeverUploaded() {
        listOf(page("a", 1), page("b", 1, index = 1), page("new", 5, index = 2)).forEach { store.savePage(note.id, it) }
        store.updatePageSync(note.id, "me") { it.withUploaded("a", 1).withUploaded("b", 1) }
        val pulled = pull(note.copy(updatedAt = 20, pageCount = 1), page("a", 15))
        assertEquals(listOf("a", "new"), pageIds())
        assertEquals("the later ink", 15L, store.loadPages(note.id).first().updatedAt)
        assertEquals(2, pulled.pageCount)
        assertEquals("nothing to tell the cloud", 20L, pulled.updatedAt)
        assertEquals(pulled, store.getNote(note.id))
    }

    @Test fun pagesSyncedBeforeThereWasARecordAreKnownFromFirestore() {
        listOf(page("a", 1), page("b", 1, index = 1)).forEach { store.savePage(note.id, it) }
        pull(note.copy(updatedAt = 20), page("a", 1), cached = mapOf("a" to 1, "b" to 1))
        assertEquals(listOf("a"), pageIds())
    }

    @Test fun whatThisAccountNeverHadIsNotTakenForDeleted() {
        listOf(page("a", 1), page("b", 1, index = 1)).forEach { store.savePage(note.id, it) }
        store.updatePageSync(note.id, "guest") { it.withUploaded("a", 1).withUploaded("b", 1) }
        pull(note.copy(updatedAt = 20), page("a", 1))
        assertEquals(listOf("a", "b"), pageIds())
    }

    @Test fun aPageDeletedHereIsDeletedInTheCloudOnceMoreIfItIsThereAgain() {
        listOf(page("a", 1), page("b", 1, index = 1)).forEach { store.savePage(note.id, it) }
        store.deletePage(note.id, "b", 1)
        store.updatePageSync(note.id, "me") { it.withGone(setOf("b")) }
        val pulled = pull(note.copy(updatedAt = 20, pageCount = 2), page("a", 1), page("b", 1, index = 1))
        assertEquals(listOf("a"), pageIds())
        assertEquals(1, pulled.pageCount)
        assertEquals(setOf("b"), PageSync.deleteInCloud(store.pageSync(note.id, "me")))
        assertFalse("so that it is pushed", PageSync.isInCloud(pulled, store.pageVersions(note.id), store.pageSync(note.id, "me")))
    }

    @Test fun aPageDeletedWhileThePullIsRunningIsNotStoredAgain() {
        listOf(page("a", 1), page("b", 1, index = 1)).forEach { store.savePage(note.id, it) }
        pull(note.copy(updatedAt = 20), page("a", 15), page("b", 1, index = 1)) { store.deletePage(note.id, "b", 1) }
        assertEquals(listOf("a"), pageIds())
    }

    @Test fun aPageThatCameBackWithNewInkIsNotDeletedByTheNextPush() {
        listOf(page("a", 1), page("b", 1, index = 1)).forEach { store.savePage(note.id, it) }
        store.deletePage(note.id, "b", 1)
        val pulled = pull(note.copy(updatedAt = 20), page("a", 1), page("b", 15, index = 1))
        assertEquals(listOf("a", "b"), pageIds())
        assertEquals(20L, pulled.updatedAt)
        assertEquals(emptySet<String>(), PageSync.deleteInCloud(store.pageSync(note.id, "me")))
        assertFalse(store.pageSync(note.id, "me").isDeleted("b", 15))
    }

    @Test fun theWelcomePageOfANewInstallDoesNotReturnToANoteWithoutIt() {
        store.saveNotes(emptyList())
        store.ensureSeedData()
        val welcome = store.loadNotes().single()
        pull(welcome.copy(updatedAt = welcome.updatedAt + 9), page("mine", 15))
        assertEquals(listOf("mine"), pageIds(welcome.id))
    }

    @Test fun theSampleOfANewInstallMakesRoomForWhatIsInTheCloud() {
        store.saveNotes(emptyList())
        store.ensureSeedData()
        val sample = store.loadNotes().single()
        val pageId = store.loadPages(sample.id).single().id
        val theirs = sample.copy(title = "Welcome to Linen", createdAt = 1, updatedAt = 9)
        assertEquals(theirs, pull(theirs, page(pageId, 5, ink = listOf("mine"))))
        assertEquals("although it is older", listOf("mine"), store.loadPages(sample.id).single().content.strokes.map { it.id })
    }

    @Test fun whatWasWrittenHereAndElsewhereStaysOnTwoPages() {
        store.updatePageSync(note.id, "me") { it.withUploaded("a", 1).withUploaded("z", 1) }
        store.savePage(note.id, page("a", 5, ink = listOf("old", "here")))
        store.savePage(note.id, page("z", 1, index = 1))
        val theirs = arrayOf(page("a", 7, ink = listOf("old", "there")), page("z", 1, index = 1))
        val pulled = pull(note.copy(updatedAt = 20), *theirs)
        assertEquals(setOf(listOf("old", "here"), listOf("old", "there")), inks().take(2).toSet())
        assertEquals("next to each other", "z", pageIds().last())
        assertEquals(3, pulled.pageCount)
        assertEquals("the one from elsewhere keeps its id", 7L, store.pageVersions(note.id)["a"])
        assertEquals("the other one is uploaded", pageIds() - setOf("a", "z"), toUpload().toList())

        pull(note.copy(updatedAt = 21), *theirs)
        assertEquals("once only", 3, pageIds().size)
    }

    @Test fun aSyncThatWasCutShortMakesNoSecondCopy() {
        store.updatePageSync(note.id, "me") { it.withUploaded("a", 1) }
        val here = page("a", 5, ink = listOf("here"))
        val there = page("a", 7, ink = listOf("there"))
        repeat(2) {
            store.savePage(note.id, here)
            store.updatePageSync(note.id, "me") { it.copy(inCloud = mapOf("a" to 1)) }
            store.savePulledPage(note.id, "me", there, store.planPull(note.id, "me", mapOf("a" to 7), emptyMap()))
        }
        assertEquals(2, pageIds().size)
    }

    @Test fun aPageThatHasEverythingNeedsNoCopy() {
        store.updatePageSync(note.id, "me") { it.withUploaded("a", 1) }
        store.savePage(note.id, page("a", 5, ink = listOf("1", "2")))
        pull(note.copy(updatedAt = 20), page("a", 7, ink = listOf("1")))
        assertEquals("all of it is here", listOf(listOf("1", "2")), inks())
        assertEquals(setOf("a"), toUpload())

        pull(note.copy(updatedAt = 30), page("a", 9, ink = listOf("1", "2", "3")))
        assertEquals("all of it is there", listOf(listOf("1", "2", "3")), inks())
        assertEquals(emptySet<String>(), toUpload())
    }

    @Test fun aNoteThatIsOpenIsLeftAlone() {
        store.savePage(note.id, page("a", 1))
        store.updatePageSync(note.id, "me") { it.withUploaded("a", 1).copy(version = 10) }
        val later = note.copy(title = "Later", updatedAt = 20)
        val plan = store.planPull(note.id, "me", mapOf("a" to 15), emptyMap())
        store.openPages(note.id, "grid", "white")
        store.savePulledPage(note.id, "me", page("a", 15), plan)
        assertEquals(null, store.finishPull(later, "me", plan, mapOf("a" to 15)))
        assertEquals(1L, store.pageVersions(note.id)["a"])
        assertEquals("the next sync does it", 10L, store.pageSync(note.id, "me").version)
        assertEquals(note, store.getNote(note.id))

        store.closePages("another note")
        assertTrue(store.isOpen(note.id))
        store.closePages(note.id)
        assertEquals("Later", pull(later, page("a", 15)).title)
        assertEquals(15L, store.pageVersions(note.id)["a"])
    }

    @Test fun theLaterTitleCounts() {
        store.savePage(note.id, page("a", 1))
        pull(note.copy(title = "First", updatedAt = 20), page("a", 1))
        store.upsertNote(store.getNote(note.id)!!.copy(title = "From here", updatedAt = 30))
        assertEquals("From here", pull(note.copy(title = "From there", updatedAt = 25), page("a", 1)).title)
        assertEquals("From there", pull(note.copy(title = "From there", updatedAt = 40), page("a", 1)).title)

        store.upsertNote(store.getNote(note.id)!!.copy(updatedAt = 90))
        assertEquals("only looked at here", "Another", pull(note.copy(title = "Another", updatedAt = 50), page("a", 1)).title)
    }

    @Test fun aNoteDeletedElsewhereComesBackOnlyWithInkWrittenLater() {
        store.savePage(note.id, page("a", 1))
        pull(note.copy(updatedAt = 20), page("a", 1))
        store.savePage(note.id, page("a", 30, ink = listOf("new")))
        store.upsertNote(store.getNote(note.id)!!.copy(updatedAt = 30))
        assertFalse(pull(note.copy(archived = true, updatedAt = 25), page("a", 1)).archived)

        val back = store.getNote(note.id)!!
        store.updatePageSync(note.id, "me") { it.withUploaded("a", 30).copy(version = 30, details = back.details()) }
        store.upsertNote(back.copy(updatedAt = 60))
        assertTrue("only looked at here", pull(note.copy(archived = true, updatedAt = 50), page("a", 30, ink = listOf("new"))).archived)
    }

    @Test fun theAccountsOfThisInstallAreRemembered() {
        assertFalse(store.hasSyncedWith("me"))
        store.setSyncedWith("someone else")
        store.setSyncedWith("me")
        store = openStore()
        assertTrue(store.hasSyncedWith("me"))
        assertFalse(store.hasSyncedWith("m"))
    }

    @Test fun fullScreenPagesAreRememberedAndOffForEveryoneWhoNeverChose() {
        assertFalse(store.loadPrefs().fullScreenPage)
        store.savePrefs(UserPrefs(fullScreenPage = true))
        assertTrue(openStore().loadPrefs().fullScreenPage)

        val file = File(folder.root, "noteflow/prefs.json")
        val before = file.readText()
        file.writeText(before.replace("\"fullScreenPage\":true", "\"autoBeautify\":true"))
        assertFalse("as saved by an earlier version", file.readText().contains("fullScreenPage"))
        assertFalse(openStore().loadPrefs().fullScreenPage)
    }

    @Test fun stagedPageAndNoteSavesAreImmediatelyVisibleAndPersistOnFlush() {
        store.savePage(note.id, page("p1", 10, ink = listOf("s1")))
        val updatedPage = page("p1", 25, ink = listOf("s1", "s2", "s3"))
        val updatedMeta = note.copy(title = "Fast Writing", previewText = "3 ink strokes", updatedAt = 25)

        store.stagePageAndNote(note.id, updatedPage, updatedMeta)
        // Must be visible immediately in memory before background flush hits disk
        assertEquals(listOf(listOf("s1", "s2", "s3")), inks())
        assertEquals(25L, store.pageVersions(note.id)["p1"])
        assertEquals("Fast Writing", store.getNote(note.id)?.title)
        assertEquals("3 ink strokes", store.loadNotes().first { it.id == note.id }.previewText)

        // After flushStagedSaves(), reopening from disk preserves everything
        store.flushStagedSaves()
        store = openStore()
        assertEquals(listOf(listOf("s1", "s2", "s3")), inks())
        assertEquals(25L, store.pageVersions(note.id)["p1"])
        assertEquals("Fast Writing", store.getNote(note.id)?.title)
    }

    @Test fun recentPagesCacheUpdatesOnSaveAndInvalidatesOnDeleteAndPull() {
        store.savePage(note.id, page("p1", 10, index = 0, ink = listOf("s1")))
        store.savePage(note.id, page("p2", 11, index = 1, ink = listOf("s2")))
        // Warm cache
        assertEquals(listOf("p1", "p2"), pageIds())
        // Update via savePage and stagePageAndNote
        store.savePage(note.id, page("p2", 12, index = 1, ink = listOf("s2", "s3")))
        assertEquals(listOf(listOf("s1"), listOf("s2", "s3")), inks())
        store.stagePageAndNote(note.id, page("p1", 15, index = 0, ink = listOf("s1", "s4")), note.copy(updatedAt = 15))
        assertEquals(listOf(listOf("s1", "s4"), listOf("s2", "s3")), inks())
        // Delete invalidates cache
        store.deletePage(note.id, "p1", 16)
        assertEquals(listOf("p2"), pageIds())
        // Pull removing a cloud-deleted page invalidates cache
        store.updatePageSync(note.id, "me") { it.withUploaded("p2", 12) }
        pull(note.copy(updatedAt = 25), page("p3", 20, index = 0, ink = listOf("s9")))
        assertEquals(listOf("p3"), pageIds())
        // Delete all note pages invalidates cache
        store.deleteNotePages(note.id)
        assertEquals(1, store.loadPages(note.id).size)
        assertTrue(store.loadPages(note.id).first().content.strokes.isEmpty())
    }

    @Test fun loadFirstPageForPreviewReturnsLowestIndexAndReflectsStagedChanges() {
        store.savePage(note.id, page("p-late", 10, index = 2, ink = listOf("late")))
        store.savePage(note.id, page("p-mid", 11, index = 1, ink = listOf("mid")))
        store.savePage(note.id, page("p-first", 12, index = 0, ink = listOf("first")))

        val coldStore = openStore()
        val first = coldStore.loadFirstPageForPreview(note.id)
        assertEquals("p-first", first.id)
        assertEquals(listOf("first"), first.content.strokes.map { it.id })

        // Reflects staged update to Page 1 immediately without loading all pages
        coldStore.stagePageAndNote(
            note.id,
            page("p-first", 30, index = 0, ink = listOf("first", "staged")),
            note.copy(updatedAt = 30),
        )
        val updated = coldStore.loadFirstPageForPreview(note.id)
        assertEquals("p-first", updated.id)
        assertEquals(listOf("first", "staged"), updated.content.strokes.map { it.id })
    }
}
