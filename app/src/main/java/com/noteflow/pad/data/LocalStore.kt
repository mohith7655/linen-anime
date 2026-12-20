package com.noteflow.pad.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.noteflow.pad.model.DriveSyncStatus
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.UserPrefs
import java.io.File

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
    private val lock = Any()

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

    fun loadNotes(): List<NoteMeta> = synchronized(lock) {
        if (!notesFile.exists()) return emptyList()
        val type = object : TypeToken<List<NoteMeta>>() {}.type
        return runCatching {
            gson.fromJson<List<NoteMeta>>(notesFile.readText(), type) ?: emptyList()
        }.getOrElse { emptyList() }
    }

    fun saveNotes(notes: List<NoteMeta>) = synchronized(lock) {
        notesFile.writeText(gson.toJson(notes))
    }

    fun getNote(noteId: String): NoteMeta? = synchronized(lock) {
        loadNotes().firstOrNull { it.id == noteId }
    }

    fun upsertNote(note: NoteMeta) = synchronized(lock) {
        val current = loadNotes().toMutableList()
        val idx = current.indexOfFirst { it.id == note.id }
        if (idx >= 0) current[idx] = note else current.add(0, note)
        saveNotes(current)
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

    fun loadPages(noteId: String, fallbackTemplate: String = PaperTemplate.GRID.id, fallbackColor: String = PaperColor.BLACK.id): List<PageData> = synchronized(lock) {
        val dir = File(pagesDir, noteId)
        if (!dir.exists()) {
            return listOf(PageData(index = 0, paperTemplate = fallbackTemplate, paperColor = fallbackColor))
        }
        val files = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        if (files.isEmpty()) {
            return listOf(PageData(index = 0, paperTemplate = fallbackTemplate, paperColor = fallbackColor))
        }
        return files.mapNotNull { file ->
            runCatching { gson.fromJson(file.readText(), PageData::class.java) }.getOrNull()
        }.sortedBy { it.index }.ifEmpty {
            listOf(PageData(index = 0, paperTemplate = fallbackTemplate, paperColor = fallbackColor))
        }
    }

    fun savePage(noteId: String, page: PageData) = synchronized(lock) {
        val file = File(notePagesDir(noteId), "${page.id}.json")
        val tmp = File(file.parentFile, "${page.id}.tmp")
        tmp.writeText(gson.toJson(page))
        if (!tmp.renameTo(file)) {
            file.writeText(gson.toJson(page))
            tmp.delete()
        }
    }

    fun deletePage(noteId: String, pageId: String) = synchronized(lock) {
        File(notePagesDir(noteId), "$pageId.json").delete()
    }

    fun deleteNotePages(noteId: String) = synchronized(lock) {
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
        val now = System.currentTimeMillis()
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
            title = "Welcome to NoteFlow Pad",
            paperTemplate = PaperTemplate.GRID.id,
            paperColor = PaperColor.BLACK.id,
            aspectRatio = "unlimited",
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
