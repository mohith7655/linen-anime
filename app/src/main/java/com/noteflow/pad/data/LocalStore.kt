package com.noteflow.pad.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.noteflow.pad.model.DriveSyncStatus
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.UserPrefs
import java.io.File
import java.util.UUID

/**
 * Fast offline-first local storage (files/noteflow/) so notes open instantaneously
 * on Xiaomi Pad 8 even with zero internet connection, and sync seamlessly with
 * Firebase Firestore + Google Drive PDF backup whenever online.
 */
class LocalStore(context: Context) {
    private val gson = Gson()
    private val rootDir = File(context.filesDir, "noteflow").apply { mkdirs() }
    private val pagesDir = File(rootDir, "pages").apply { mkdirs() }
    private val coversDir = File(rootDir, "covers").apply { mkdirs() }
    private val notesFile = File(rootDir, "notes.json")
    private val notebooksFile = File(rootDir, "notebooks.json")
    private val prefsFile = File(rootDir, "prefs.json")
    private val pendingDriveFile = File(rootDir, "pending_drive.json")
    private val syncedAccountsFile = File(rootDir, "synced_accounts")
    private val lock = Any()
    private var cachedNotes: MutableList<NoteMeta>? = null
    // Staged in-memory writes during fast stylus strokes so ACTION_UP never blocks the UI thread on Gson/disk I/O,
    // while every read (loadPages / loadNotes / getNote / pageVersions) sees the latest state immediately.
    private val stagedPages = LinkedHashMap<Pair<String, String>, PageData>()
    private val stagedNotes = LinkedHashMap<String, NoteMeta>()
    // Pure-Kotlin LRU cache (JVM unit-test safe) so opening a recent note hits RAM in <0.01ms without disk I/O or lock stalls.
    private val recentPagesCache = LinkedHashMap<String, List<PageData>>(32, 0.75f, true)
    private val noteCacheGen = HashMap<String, Long>()
    private val maxCachedNotes = 24

    private fun putPagesCacheLocked(noteId: String, pages: List<PageData>) {
        recentPagesCache[noteId] = pages
        val iter = recentPagesCache.entries.iterator()
        while (recentPagesCache.size > maxCachedNotes && iter.hasNext()) {
            iter.next()
            iter.remove()
        }
    }

    private fun invalidatePagesCacheLocked(noteId: String) {
        recentPagesCache.remove(noteId)
        noteCacheGen[noteId] = (noteCacheGen[noteId] ?: 0L) + 1L
    }

    private fun updateCachedPageLocked(noteId: String, page: PageData) {
        noteCacheGen[noteId] = (noteCacheGen[noteId] ?: 0L) + 1L
        val existing = recentPagesCache[noteId] ?: return
        val updated = ArrayList<PageData>(existing.size + 1)
        var replaced = false
        for (p in existing) {
            if (p.id == page.id) {
                updated.add(page)
                replaced = true
            } else {
                updated.add(p)
            }
        }
        if (!replaced) updated.add(page)
        updated.sortBy { it.index }
        putPagesCacheLocked(noteId, updated)
    }

    fun loadPrefs(): UserPrefs = synchronized(lock) {
        if (!prefsFile.exists()) return UserPrefs()
        return runCatching {
            gson.fromJson(prefsFile.readText(), UserPrefs::class.java) ?: UserPrefs()
        }.getOrElse { UserPrefs() }
    }

    fun savePrefs(prefs: UserPrefs) = synchronized(lock) {
        prefsFile.writeText(gson.toJson(prefs))
    }

    fun loadNotebooks(): List<NotebookMeta> = synchronized(lock) {
        if (!notebooksFile.exists()) return emptyList()
        val type = object : TypeToken<List<NotebookMeta>>() {}.type
        return runCatching {
            gson.fromJson<List<NotebookMeta>>(notebooksFile.readText(), type) ?: emptyList()
        }.getOrElse { emptyList() }
    }

    fun saveNotebooks(notebooks: List<NotebookMeta>) = synchronized(lock) {
        notebooksFile.writeText(gson.toJson(notebooks))
    }

    fun upsertNotebook(nb: NotebookMeta) = synchronized(lock) {
        val current = loadNotebooks().toMutableList()
        val idx = current.indexOfFirst { it.id == nb.id }
        if (idx >= 0) current[idx] = nb else current.add(0, nb)
        saveNotebooks(current)
    }

    fun notebookCoverFile(notebookId: String): File = File(coversDir, "$notebookId.jpg")

    fun saveNotebookCoverImage(notebookId: String, base64Jpeg: String) = synchronized(lock) {
        runCatching {
            val bytes = Base64.decode(base64Jpeg, Base64.DEFAULT)
            notebookCoverFile(notebookId).writeBytes(bytes)
        }
    }

    fun deleteNotebookCoverImage(notebookId: String) = synchronized(lock) {
        notebookCoverFile(notebookId).delete()
    }

    fun loadNotebookCoverBitmap(notebookId: String): Bitmap? = synchronized(lock) {
        val f = notebookCoverFile(notebookId)
        if (!f.exists()) return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    private fun readNotesFromDiskLocked(): MutableList<NoteMeta> {
        cachedNotes?.let { return it }
        val loaded = if (!notesFile.exists()) {
            mutableListOf()
        } else {
            val type = object : TypeToken<List<NoteMeta>>() {}.type
            runCatching {
                gson.fromJson<List<NoteMeta>>(notesFile.readText(), type)?.toMutableList() ?: mutableListOf()
            }.getOrElse { mutableListOf() }
        }
        cachedNotes = loaded
        return loaded
    }

    fun loadNotes(): List<NoteMeta> = synchronized(lock) {
        val base = readNotesFromDiskLocked()
        if (stagedNotes.isEmpty()) return base.toList()
        val merged = base.toMutableList()
        for ((_, staged) in stagedNotes) {
            val idx = merged.indexOfFirst { it.id == staged.id }
            if (idx >= 0) merged[idx] = staged else merged.add(0, staged)
        }
        merged
    }

    fun saveNotes(notes: List<NoteMeta>) = synchronized(lock) {
        stagedNotes.clear()
        cachedNotes = notes.toMutableList()
        notesFile.writeText(gson.toJson(notes))
    }

    fun getNote(noteId: String): NoteMeta? = synchronized(lock) {
        stagedNotes[noteId] ?: readNotesFromDiskLocked().firstOrNull { it.id == noteId }
    }

    fun upsertNote(note: NoteMeta) = synchronized(lock) {
        stagedNotes.remove(note.id)
        val current = readNotesFromDiskLocked()
        val idx = current.indexOfFirst { it.id == note.id }
        if (idx >= 0) current[idx] = note else current.add(0, note)
        notesFile.writeText(gson.toJson(current))
    }

    /**
     * Non-blocking O(1) main-thread staging during rapid stylus strokes.
     * Call [flushStagedSaves] from a background IO coroutine (and on lifecycle pause/close).
     */
    fun stagePageAndNote(noteId: String, page: PageData, note: NoteMeta) = synchronized(lock) {
        stagedPages[noteId to page.id] = page
        stagedNotes[note.id] = note
        updateCachedPageLocked(noteId, page)
    }

    /** Writes all staged pages and note metadata to disk safely off the UI hot path. */
    fun flushStagedSaves() = synchronized(lock) {
        if (stagedPages.isNotEmpty()) {
            val pagesSnapshot = stagedPages.entries.toList()
            stagedPages.clear()
            for ((key, pg) in pagesSnapshot) {
                replaceFile(File(notePagesDir(key.first), "${pg.id}.json"), gson.toJson(pg))
            }
        }
        if (stagedNotes.isNotEmpty()) {
            val notesSnapshot = stagedNotes.values.toList()
            stagedNotes.clear()
            val current = readNotesFromDiskLocked()
            for (meta in notesSnapshot) {
                val idx = current.indexOfFirst { it.id == meta.id }
                if (idx >= 0) current[idx] = meta else current.add(0, meta)
            }
            notesFile.writeText(gson.toJson(current))
        }
    }

    fun updateNoteDriveStatus(
        noteId: String,
        status: DriveSyncStatus,
        driveFileId: String? = null,
        drivePdfUpdatedAt: Long? = null,
    ) = synchronized(lock) {
        val existing = getNote(noteId) ?: return
        upsertNote(
            existing.copy(
                driveSyncStatus = status.id,
                driveFileId = driveFileId ?: existing.driveFileId,
                drivePdfUpdatedAt = drivePdfUpdatedAt ?: existing.drivePdfUpdatedAt,
            )
        )
    }

    private fun notePagesDir(noteId: String): File = File(pagesDir, noteId).apply { mkdirs() }

    private fun readPagesFromFiles(files: Array<out File>): LinkedHashMap<String, PageData> {
        val byId = LinkedHashMap<String, PageData>(files.size.coerceAtLeast(1))
        for (file in files) {
            runCatching { gson.fromJson(file.readText(), PageData::class.java) }.getOrNull()?.let { pg ->
                byId[pg.id] = pg
            }
        }
        return byId
    }

    fun loadPages(noteId: String, fallbackTemplate: String = PaperTemplate.GRID.id, fallbackColor: String = PaperColor.BLACK.id): List<PageData> {
        repeat(2) {
            val gen: Long
            val files: Array<out File>
            synchronized(lock) {
                recentPagesCache[noteId]?.let { return it }
                gen = noteCacheGen[noteId] ?: 0L
                val dir = File(pagesDir, noteId)
                files = if (dir.exists()) dir.listFiles { f -> f.extension == "json" }.orEmpty() else emptyArray()
            }
            // Disk reads and Gson parsing run outside synchronized(lock) so UI openPages never stalls behind thumbnails.
            val byId = readPagesFromFiles(files)
            synchronized(lock) {
                recentPagesCache[noteId]?.let { return it }
                if ((noteCacheGen[noteId] ?: 0L) == gen) {
                    for ((key, pg) in stagedPages) {
                        if (key.first == noteId) byId[pg.id] = pg
                    }
                    if (byId.isEmpty()) {
                        return listOf(PageData(index = 0, paperTemplate = fallbackTemplate, paperColor = fallbackColor))
                    }
                    val sorted = byId.values.sortedBy { it.index }
                    putPagesCacheLocked(noteId, sorted)
                    return sorted
                }
            }
        }
        return synchronized(lock) {
            recentPagesCache[noteId]?.let { return it }
            val dir = File(pagesDir, noteId)
            val files = if (dir.exists()) dir.listFiles { f -> f.extension == "json" }.orEmpty() else emptyArray()
            val byId = readPagesFromFiles(files)
            for ((key, pg) in stagedPages) {
                if (key.first == noteId) byId[pg.id] = pg
            }
            if (byId.isEmpty()) {
                return listOf(PageData(index = 0, paperTemplate = fallbackTemplate, paperColor = fallbackColor))
            }
            val sorted = byId.values.sortedBy { it.index }
            putPagesCacheLocked(noteId, sorted)
            sorted
        }
    }

    /**
     * Loads only the lowest-index page of [noteId] for library thumbnail rendering.
     * Avoids holding [lock] during disk I/O and skips parsing ink on all other pages via JsonReader.
     */
    fun loadFirstPageForPreview(
        noteId: String,
        fallbackTemplate: String = PaperTemplate.GRID.id,
        fallbackColor: String = PaperColor.BLACK.id,
    ): PageData {
        val files = synchronized(lock) {
            recentPagesCache[noteId]?.firstOrNull()?.let { return it }
            val dir = File(pagesDir, noteId)
            if (dir.exists()) dir.listFiles { f -> f.extension == "json" }.orEmpty() else emptyArray()
        }
        val firstFromDisk: PageData? = when (files.size) {
            0 -> null
            1 -> runCatching { gson.fromJson(files[0].readText(), PageData::class.java) }.getOrNull()
            else -> {
                var bestFile: File? = null
                var bestIndex = Int.MAX_VALUE
                for (file in files) {
                    val idx = runCatching {
                        var found = Int.MAX_VALUE
                        JsonReader(file.bufferedReader()).use { json ->
                            json.beginObject()
                            while (json.hasNext()) {
                                if (json.nextName() == "index") {
                                    found = json.nextInt()
                                } else {
                                    json.skipValue()
                                }
                            }
                        }
                        found
                    }.getOrDefault(Int.MAX_VALUE)
                    if (bestFile == null || idx < bestIndex) {
                        bestFile = file
                        bestIndex = idx
                    }
                }
                bestFile?.let { f -> runCatching { gson.fromJson(f.readText(), PageData::class.java) }.getOrNull() }
            }
        }
        return synchronized(lock) {
            recentPagesCache[noteId]?.firstOrNull()?.let { return it }
            var best = firstFromDisk
            for ((key, pg) in stagedPages) {
                if (key.first != noteId) continue
                if (best == null || pg.id == best.id || pg.index < best.index) {
                    best = pg
                }
            }
            best ?: PageData(index = 0, paperTemplate = fallbackTemplate, paperColor = fallbackColor)
        }
    }

    /** Preloads recent notes' pages into RAM on a background IO thread so opening a canvas hits cache instantly. */
    fun warmPagesCache(noteIds: List<String>) {
        for (noteId in noteIds.take(12)) {
            val cached = synchronized(lock) { recentPagesCache.containsKey(noteId) }
            if (!cached) {
                loadPages(noteId)
            }
        }
    }

    /** The note in the editor. Its pages are in memory there and would replace what a sync brings, so a sync leaves it alone. */
    private var openNoteId: String? = null

    fun openPages(noteId: String, fallbackTemplate: String, fallbackColor: String): List<PageData> {
        synchronized(lock) { openNoteId = noteId }
        return loadPages(noteId, fallbackTemplate, fallbackColor)
    }

    fun closePages(noteId: String) = synchronized(lock) {
        flushStagedSaves()
        if (openNoteId == noteId) openNoteId = null
    }

    fun isOpen(noteId: String): Boolean = synchronized(lock) { openNoteId == noteId }

    fun savePage(noteId: String, page: PageData) = synchronized(lock) {
        stagedPages.remove(noteId to page.id)
        replaceFile(File(notePagesDir(noteId), "${page.id}.json"), gson.toJson(page))
        updateCachedPageLocked(noteId, page)
    }

    private fun replaceFile(file: File, text: String) {
        val tmp = File(file.parentFile, "${file.nameWithoutExtension}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.writeText(text)
            tmp.delete()
        }
    }

    /** Remembers the deletion as well, for the cloud and so that no pull brings the page back. */
    fun deletePage(noteId: String, pageId: String, updatedAt: Long = System.currentTimeMillis()) = synchronized(lock) {
        stagedPages.remove(noteId to pageId)
        replaceFile(pageSyncFile(noteId), gson.toJson(loadPageSync(noteId).withDeleted(pageId, updatedAt)))
        File(notePagesDir(noteId), "$pageId.json").delete()
        invalidatePagesCacheLocked(noteId)
    }

    /** Next to the pages, but not a .json file, because every one of those is a page. */
    private fun pageSyncFile(noteId: String): File = File(notePagesDir(noteId), "page_sync")

    private fun loadPageSync(noteId: String): PageSyncRecord = runCatching {
        gson.fromJson(pageSyncFile(noteId).readText(), PageSyncRecord::class.java)
    }.getOrNull() ?: PageSyncRecord()

    /** What is known about a note in the cloud of the account [uid]. */
    fun pageSync(noteId: String, uid: String): PageSyncRecord = synchronized(lock) { loadPageSync(noteId).forAccount(uid) }

    fun updatePageSync(noteId: String, uid: String, change: (PageSyncRecord) -> PageSyncRecord) = synchronized(lock) {
        val record = pageSync(noteId, uid)
        val changed = change(record)
        if (changed != record) replaceFile(pageSyncFile(noteId), gson.toJson(changed))
    }

    private fun pageFiles(noteId: String) = File(pagesDir, noteId).listFiles { f -> f.extension == "json" }.orEmpty()

    /** The pages of a note with their `updatedAt`. Skips the ink, because reading all of it takes a while. */
    fun pageVersions(noteId: String): Map<String, Long> {
        val fromDisk = pageFiles(noteId).mapNotNull { file ->
            // Not under the lock: a page file is always replaced as a whole.
            runCatching {
                var id: String? = null
                var updatedAt = 0L
                JsonReader(file.bufferedReader()).use { json ->
                    json.beginObject()
                    while (json.hasNext()) when (json.nextName()) {
                        "id" -> id = json.nextString()
                        "updatedAt" -> updatedAt = json.nextLong()
                        else -> json.skipValue()
                    }
                }
                id?.let { it to updatedAt }
            }.getOrNull()
        }.toMap()
        val stagedForNote = synchronized(lock) {
            if (stagedPages.isEmpty()) emptyMap()
            else stagedPages.entries.filter { it.key.first == noteId }.associate { it.value.id to it.value.updatedAt }
        }
        return if (stagedForNote.isEmpty()) fromDisk else fromDisk + stagedForNote
    }

    /**
     * What to do with the pages of a note that has changed in the cloud. [cloud] is what the server has now. [cached] is
     * what Firestore still knew on this device from before, which covers the time when no record was kept yet.
     */
    fun planPull(noteId: String, uid: String, cloud: Map<String, Long>, cached: Map<String, Long>): PageSync.Pull {
        // Every install starts with the same welcome page. Untouched, it is older than anything and not one that was never uploaded.
        val versions = pageVersions(noteId)
        val samples = versions.filterValues { it == SEED_TIMESTAMP }.mapValues { 0L }
        val record = pageSync(noteId, uid)
        return PageSync.pull(versions + samples, cloud, record.copy(inCloud = cached + record.inCloud + samples))
    }

    /**
     * Stores a page from the cloud, unless it was deleted here after the pull was planned or its note was opened. Someone
     * can have written on the page here and elsewhere since the last sync. Then both stay, on pages next to each other.
     */
    fun savePulledPage(noteId: String, uid: String, page: PageData, plan: PageSync.Pull): Unit = synchronized(lock) {
        if (openNoteId == noteId || loadPageSync(noteId).isDeleted(page.id, page.updatedAt)) return
        if (page.id in plan.both) {
            val here = runCatching { gson.fromJson(File(notePagesDir(noteId), "${page.id}.json").readText(), PageData::class.java) }.getOrNull()
            val hasOurs = here == null || page.content.hasAllOf(here.content)
            if (here != null && here.content.hasAllOf(page.content) && (!hasOurs || here.updatedAt > page.updatedAt)) {
                updatePageSync(noteId, uid) { it.withUploaded(page.id, page.updatedAt) }
                return
            }
            if (here != null && !hasOurs) {
                // The same id each time, in case this does not get to the end and has to be done again
                val copyId = UUID.nameUUIDFromBytes("${here.id} ${here.updatedAt}".toByteArray()).toString()
                savePage(noteId, here.copy(id = copyId))
            }
        }
        savePage(noteId, page)
        invalidatePagesCacheLocked(noteId)
        updatePageSync(noteId, uid) { it.withUploaded(page.id, page.updatedAt) }
    }

    /**
     * Ends a pull of a [note] from the cloud after its pages were stored. [inCloud] are the pages that the server has
     * confirmed to have. Returns the note as it is here now, or null if it was opened in the meantime.
     */
    fun finishPull(note: NoteMeta, uid: String, plan: PageSync.Pull, inCloud: Map<String, Long>): NoteMeta? = synchronized(lock) {
        if (openNoteId == note.id) return null
        for (pageId in plan.remove) File(notePagesDir(note.id), "$pageId.json").delete()
        if (plan.remove.isNotEmpty()) invalidatePagesCacheLocked(note.id)
        val here = getNote(note.id)
        val before = pageSync(note.id, uid)
        updatePageSync(note.id, uid) {
            it.copy(inCloud = inCloud, gone = it.deleted.keys - plan.deleteAgain, version = note.updatedAt, details = note.details())
        }
        // Whoever changed the title last is right. A note also comes back if someone wrote in it after it was deleted elsewhere.
        // Before the first sync, all that can be here under the same id is the sample.
        val isLater = here != null && before.version != 0L && here.updatedAt > note.updatedAt
        val keepsOwn = isLater && (before.details != here.details() || note.archived && PageSync.toUpload(pageVersions(note.id), pageSync(note.id, uid)).isNotEmpty())
        val merged = (if (here != null && keepsOwn) here.copy(driveFileId = here.driveFileId ?: note.driveFileId) else note)
            .copy(pageCount = pageFiles(note.id).size.coerceAtLeast(1), updatedAt = if (isLater) here.updatedAt else note.updatedAt)
        upsertNote(merged)
        merged
    }

    /** Whether this install has ever been level with the cloud of an account. */
    fun hasSyncedWith(uid: String): Boolean = synchronized(lock) { syncedAccountsFile.exists() && uid in syncedAccountsFile.readLines() }

    fun setSyncedWith(uid: String) = synchronized(lock) {
        if (!hasSyncedWith(uid)) syncedAccountsFile.appendText("$uid\n")
    }

    fun deleteNotePages(noteId: String) = synchronized(lock) {
        stagedPages.keys.removeAll { it.first == noteId }
        invalidatePagesCacheLocked(noteId)
        File(pagesDir, noteId).deleteRecursively()
    }

    fun enqueueDriveBackup(noteId: String) = synchronized(lock) {
        val set = loadPendingDriveIds().toMutableSet()
        set.add(noteId)
        pendingDriveFile.writeText(gson.toJson(set.toList()))
    }

    fun dequeueDriveBackup(noteId: String) = synchronized(lock) {
        val set = loadPendingDriveIds().toMutableSet()
        if (set.remove(noteId)) {
            pendingDriveFile.writeText(gson.toJson(set.toList()))
        }
    }

    fun loadPendingDriveIds(): List<String> = synchronized(lock) {
        if (!pendingDriveFile.exists()) return emptyList()
        val type = object : TypeToken<List<String>>() {}.type
        return runCatching {
            gson.fromJson<List<String>>(pendingDriveFile.readText(), type) ?: emptyList()
        }.getOrElse { emptyList() }
    }

    companion object {
        // Constant seed timestamp so reinstalling/clearing data never clashes with immutable cloud createdAt
        const val SEED_TIMESTAMP = 1766000000000L
    }

    /** Seeds a clean sample notebook and note on first launch, and tidies unused empty demo notebook. */
    fun ensureSeedData() = synchronized(lock) {
        // Remove the old unused empty "Study & Exam Prep" demo tile if user has no notes inside it
        val existingNbs = loadNotebooks()
        val existingNotes = loadNotes()
        if (existingNbs.isNotEmpty() || existingNotes.isNotEmpty()) {
            val hasStudyNotes = existingNotes.any { !it.archived && it.notebookId == "nb-study" }
            if (!hasStudyNotes && existingNbs.any { it.id == "nb-study" }) {
                saveNotebooks(existingNbs.filterNot { it.id == "nb-study" })
            }
            return
        }
        val now = SEED_TIMESTAMP
        val quickNb = NotebookMeta(
            id = "nb-quick",
            title = "Quick Notes",
            colorHex = "#065F46",
            coverStyle = "spine",
            coverIcon = "pen",
            paperTemplate = PaperTemplate.GRID.id,
            paperColor = PaperColor.BLACK.id,
            createdAt = now,
            updatedAt = now,
        )
        saveNotebooks(listOf(quickNb))

        val welcomeNote = NoteMeta(
            id = "note-welcome",
            notebookId = "nb-quick",
            title = "Welcome to Linen Anime",
            paperTemplate = PaperTemplate.GRID.id,
            paperColor = PaperColor.BLACK.id,
            aspectRatio = "a4",
            pageCount = 1,
            previewText = "Write with stylus — pause 1s to auto-beautify!",
            autoBeautify = true,
            createdAt = now,
            updatedAt = now,
        )
        saveNotes(listOf(welcomeNote))
        val welcomePage = PageData(
            id = "page-welcome-1",
            index = 0,
            paperTemplate = PaperTemplate.GRID.id,
            paperColor = PaperColor.BLACK.id,
            content = com.noteflow.pad.model.PageContent(
                texts = listOf(
                    com.noteflow.pad.model.BeautifiedTextItem(
                        id = "txt-welcome-1",
                        text = "Write naturally with your stylus",
                        x = 96f,
                        baselineY = 220f,
                        fontSize = 58f,
                        colorArgb = 0xFFE8E6E3,
                        fontId = "caveat",
                    ),
                    com.noteflow.pad.model.BeautifiedTextItem(
                        id = "txt-welcome-2",
                        text = "Pause 1 second and watch Auto-Beautify straighten & polish it ✨",
                        x = 96f,
                        baselineY = 320f,
                        fontSize = 38f,
                        colorArgb = 0xFF93C5FD,
                        fontId = "kalam",
                    ),
                ),
            ),
            updatedAt = now,
        )
        savePage(welcomeNote.id, welcomePage)
    }
}
