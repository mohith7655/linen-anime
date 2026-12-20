package com.noteflow.pad.data

import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import com.noteflow.pad.engine.GzipCodec
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.BeautifyFont
import com.noteflow.pad.model.DriveSyncStatus
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.RecognitionLanguage
import com.noteflow.pad.model.UserPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Spark Free-Tier Firebase Auth + Cloud Firestore Repository.
 * Strictly isolated under `users/{uid}/...` matching `firestore.rules`.
 * Uses gzip-compressed page chunks inside Firestore docs so ZERO Firebase Storage
 * or Blaze pay-as-you-go billing is ever required!
 */
class FirebaseSyncRepository(
    private val localStore: LocalStore,
) {
    val auth: FirebaseAuth get() = Firebase.auth
    val db: FirebaseFirestore get() = Firebase.firestore

    val currentUser: FirebaseUser? get() = auth.currentUser

    suspend fun signInWithGoogleIdToken(idToken: String): FirebaseUser {
        val cred = GoogleAuthProvider.getCredential(idToken, null)
        return auth.signInWithCredential(cred).await().user
            ?: error("Google Sign-In did not return a user.")
    }

    suspend fun signInWithEmail(email: String, password: String): FirebaseUser {
        return auth.signInWithEmailAndPassword(email.trim(), password).await().user
            ?: error("Sign-in failed.")
    }

    suspend fun createAccountWithEmail(email: String, password: String): FirebaseUser {
        return auth.createUserWithEmailAndPassword(email.trim(), password).await().user
            ?: error("Account creation failed.")
    }

    suspend fun signInAnonymously(): FirebaseUser {
        return auth.signInAnonymously().await().user
            ?: error("Guest sign-in failed.")
    }

    fun signOut() {
        auth.signOut()
    }

    suspend fun pushPrefs(prefs: UserPrefs) = withContext(Dispatchers.IO) {
        val uid = auth.currentUser?.uid ?: return@withContext
        val data = hashMapOf<String, Any?>(
            "displayName" to prefs.displayName?.take(120),
            "email" to prefs.email?.take(200),
            "photoUrl" to prefs.photoUrl?.take(500),
            "driveFolderId" to prefs.driveFolderId?.take(120),
            "autoDrivePdf" to prefs.autoDrivePdf,
            "preferredFont" to BeautifyFont.fromId(prefs.preferredFont).id,
            "preferredLanguage" to RecognitionLanguage.fromTag(prefs.preferredLanguage).tag,
            "pauseMs" to prefs.pauseMs.coerceIn(400, 4000),
            "updatedAt" to System.currentTimeMillis(),
        )
        db.collection("users").document(uid).set(data, SetOptions.merge()).await()
    }

    suspend fun pushNotebook(nb: NotebookMeta) = withContext(Dispatchers.IO) {
        val uid = auth.currentUser?.uid ?: return@withContext
        val data = hashMapOf<String, Any>(
            "id" to nb.id,
            "title" to nb.title.take(120).ifBlank { "Untitled Notebook" },
            "colorHex" to nb.colorHex.take(16),
            "coverStyle" to com.noteflow.pad.model.NotebookCoverStyle.fromId(nb.coverStyle).id,
            "coverIcon" to com.noteflow.pad.model.NotebookCoverIcon.fromId(nb.coverIcon).id,
            "paperTemplate" to PaperTemplate.fromId(nb.paperTemplate).id,
            "paperColor" to PaperColor.fromId(nb.paperColor).id,
            "createdAt" to nb.createdAt.coerceAtLeast(0L),
            "updatedAt" to nb.updatedAt.coerceAtLeast(0L),
            "archived" to nb.archived,
        )
        db.collection("users").document(uid)
            .collection("notebooks").document(nb.id)
            .set(data, SetOptions.merge())
            .await()
    }

    suspend fun pushNoteAndPages(note: NoteMeta, pages: List<PageData>) = withContext(Dispatchers.IO) {
        val uid = auth.currentUser?.uid ?: return@withContext
        val noteDoc = db.collection("users").document(uid).collection("notes").document(note.id)

        val metaData = hashMapOf<String, Any?>(
            "id" to note.id,
            "notebookId" to note.notebookId?.take(120),
            "title" to note.title.take(160),
            "paperTemplate" to PaperTemplate.fromId(note.paperTemplate).id,
            "paperColor" to PaperColor.fromId(note.paperColor).id,
            "aspectRatio" to AspectRatioOption.fromId(note.aspectRatio).id,
            "pageCount" to note.pageCount.coerceIn(1, 500),
            "previewText" to note.previewText.take(400),
            "autoBeautify" to note.autoBeautify,
            "driveFileId" to note.driveFileId?.take(120),
            "drivePdfUpdatedAt" to note.drivePdfUpdatedAt,
            "driveSyncStatus" to DriveSyncStatus.fromId(note.driveSyncStatus).id,
            "createdAt" to note.createdAt.coerceAtLeast(0L),
            "updatedAt" to note.updatedAt.coerceAtLeast(0L),
            "archived" to note.archived,
        )
        noteDoc.set(metaData, SetOptions.merge()).await()

        for (page in pages) {
            val contentWithRatio = page.content.copy(
                aspectRatio = page.aspectRatio ?: page.content.aspectRatio,
            )
            val encoded = GzipCodec.encodePage(contentWithRatio)
            if (encoded.length > 890_000) continue // Respect Firestore 1 MiB rule safely
            val pageData = hashMapOf<String, Any>(
                "id" to page.id,
                "index" to page.index.coerceIn(0, 500),
                "paperTemplate" to PaperTemplate.fromId(page.paperTemplate).id,
                "paperColor" to PaperColor.fromId(page.paperColor).id,
                "payloadGzipBase64" to encoded,
                "strokeCount" to page.content.strokes.size.coerceIn(0, 50000),
                "textCount" to page.content.texts.size.coerceIn(0, 10000),
                "updatedAt" to page.updatedAt.coerceAtLeast(0L),
            )
            noteDoc.collection("pages").document(page.id).set(pageData, SetOptions.merge()).await()
        }
    }

    /**
     * Two-way merge sync: pulls newer remote notebooks/notes/pages from Firestore
     * and pushes newer local items up, staying 100% Spark-friendly.
     */
    suspend fun syncAll(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val uid = auth.currentUser?.uid ?: return@withContext (0 to 0)
        var pulled = 0
        var pushed = 0

        // Notebooks
        val localNbs = localStore.loadNotebooks().associateBy { it.id }.toMutableMap()
        val remoteNbSnap = db.collection("users").document(uid).collection("notebooks").get().await()
        for (doc in remoteNbSnap.documents) {
            val rUpdated = doc.getLong("updatedAt") ?: 0L
            val local = localNbs[doc.id]
            if (local == null || rUpdated > local.updatedAt) {
                val nb = NotebookMeta(
                    id = doc.id,
                    title = doc.getString("title") ?: "Untitled",
                    colorHex = doc.getString("colorHex") ?: "#1E3A8A",
                    coverStyle = doc.getString("coverStyle") ?: com.noteflow.pad.model.NotebookCoverStyle.SPINE.id,
                    coverIcon = doc.getString("coverIcon") ?: com.noteflow.pad.model.NotebookCoverIcon.BOOK.id,
                    paperTemplate = doc.getString("paperTemplate") ?: PaperTemplate.GRID.id,
                    paperColor = doc.getString("paperColor") ?: PaperColor.BLACK.id,
                    createdAt = doc.getLong("createdAt") ?: rUpdated,
                    updatedAt = rUpdated,
                    archived = doc.getBoolean("archived") ?: false,
                )
                localStore.upsertNotebook(nb)
                localNbs[nb.id] = nb
                pulled++
            }
        }
        val remoteNbUpdated = remoteNbSnap.documents.associate { it.id to (it.getLong("updatedAt") ?: 0L) }
        for (nb in localNbs.values) {
            if (nb.updatedAt > (remoteNbUpdated[nb.id] ?: -1L)) {
                pushNotebook(nb)
                pushed++
            }
        }

        // Notes + Pages
        val localNotes = localStore.loadNotes().associateBy { it.id }.toMutableMap()
        val remoteNoteSnap = db.collection("users").document(uid).collection("notes").get().await()
        val remoteNoteUpdated = remoteNoteSnap.documents.associate { it.id to (it.getLong("updatedAt") ?: 0L) }

        for (doc in remoteNoteSnap.documents) {
            val rUpdated = doc.getLong("updatedAt") ?: 0L
            val local = localNotes[doc.id]
            if (local == null || rUpdated > local.updatedAt) {
                val note = NoteMeta(
                    id = doc.id,
                    notebookId = doc.getString("notebookId"),
                    title = doc.getString("title") ?: "Untitled Note",
                    paperTemplate = doc.getString("paperTemplate") ?: PaperTemplate.GRID.id,
                    paperColor = doc.getString("paperColor") ?: PaperColor.BLACK.id,
                    aspectRatio = doc.getString("aspectRatio") ?: AspectRatioOption.UNLIMITED.id,
                    pageCount = (doc.getLong("pageCount") ?: 1L).toInt(),
                    previewText = doc.getString("previewText") ?: "",
                    autoBeautify = doc.getBoolean("autoBeautify") ?: true,
                    driveFileId = doc.getString("driveFileId"),
                    drivePdfUpdatedAt = doc.getLong("drivePdfUpdatedAt"),
                    driveSyncStatus = doc.getString("driveSyncStatus") ?: DriveSyncStatus.IDLE.id,
                    createdAt = doc.getLong("createdAt") ?: rUpdated,
                    updatedAt = rUpdated,
                    archived = doc.getBoolean("archived") ?: false,
                )
                localStore.upsertNote(note)
                localNotes[note.id] = note

                val pageSnap = doc.reference.collection("pages").get().await()
                for (pDoc in pageSnap.documents) {
                    val encoded = pDoc.getString("payloadGzipBase64") ?: continue
                    val decoded = GzipCodec.decodePage(encoded)
                    val page = PageData(
                        id = pDoc.id,
                        index = (pDoc.getLong("index") ?: 0L).toInt(),
                        paperTemplate = pDoc.getString("paperTemplate") ?: note.paperTemplate,
                        paperColor = pDoc.getString("paperColor") ?: note.paperColor,
                        aspectRatio = decoded.aspectRatio,
                        content = decoded,
                        updatedAt = pDoc.getLong("updatedAt") ?: rUpdated,
                    )
                    localStore.savePage(note.id, page)
                }
                pulled++
            }
        }

        for (note in localNotes.values) {
            if (note.updatedAt > (remoteNoteUpdated[note.id] ?: -1L)) {
                val pages = localStore.loadPages(note.id, note.paperTemplate, note.paperColor)
                pushNoteAndPages(note, pages)
                pushed++
            }
        }

        pulled to pushed
    }
}
