package com.noteflow.pad.data

import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.app
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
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
import com.noteflow.pad.model.UserPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val firebaseApp: () -> FirebaseApp = { Firebase.app },
) {
    val auth: FirebaseAuth get() = Firebase.auth(firebaseApp())
    val db: FirebaseFirestore get() = Firebase.firestore(firebaseApp())

    val currentUser: FirebaseUser? get() = auth.currentUser

    /** One upload or sync at a time, so that each one knows what the one before has left in the cloud. */
    private val turn = Mutex()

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

    private fun wrapFirestoreError(path: String, e: Exception): Exception {
        if ((e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.UNAVAILABLE) return Exception("No connection to the cloud", e)
        val msg = e.localizedMessage ?: e.message ?: "Firestore error"
        return Exception("[$path] $msg", e)
    }

    /** The deployed Firestore rules know these ids only, and reject the whole document for any other. */
    private fun cloudFontId(id: String): String = when (val font = BeautifyFont.fromId(id)) {
        BeautifyFont.CAVEAT, BeautifyFont.KALAM, BeautifyFont.PATRICK_HAND, BeautifyFont.DM_SANS -> font.id
        BeautifyFont.DANCING_SCRIPT -> BeautifyFont.CAVEAT.id
        BeautifyFont.INTER, BeautifyFont.BRICOLAGE, BeautifyFont.NOTO_SERIF, BeautifyFont.JETBRAINS_MONO -> BeautifyFont.DM_SANS.id
    }

    suspend fun pushPrefs(prefs: UserPrefs) = withContext(Dispatchers.IO) {
        val uid = currentUser?.uid ?: return@withContext
        val data = hashMapOf<String, Any?>(
            "displayName" to prefs.displayName?.take(120),
            "email" to prefs.email?.trim()?.take(200),
            "photoUrl" to prefs.photoUrl?.take(500),
            "driveFolderId" to prefs.driveFolderId?.take(120),
            "autoDrivePdf" to prefs.autoDrivePdf,
            "preferredFont" to cloudFontId(prefs.preferredFont),
            "preferredLanguage" to "en-US",
            "pauseMs" to prefs.pauseMs.coerceIn(400, 4000),
            "updatedAt" to System.currentTimeMillis(),
        )
        try {
            db.collection("users").document(uid).set(data, SetOptions.merge()).await()
        } catch (e: Exception) {
            throw wrapFirestoreError("users/$uid", e)
        }
    }

    suspend fun pushNotebook(nb: NotebookMeta, remoteCreatedAt: Long? = null) = withContext(Dispatchers.IO) {
        val uid = currentUser?.uid ?: return@withContext
        // Preserve existing remote createdAt so immutable-field rules never reject reinstall/multi-device updates
        val safeCreatedAt = (remoteCreatedAt ?: nb.createdAt).coerceAtLeast(0L)
        val data = hashMapOf<String, Any>(
            "id" to nb.id,
            "title" to nb.title.take(120).ifBlank { "Untitled Notebook" },
            "colorHex" to nb.colorHex.take(16),
            "coverStyle" to com.noteflow.pad.model.NotebookCoverStyle.fromId(nb.coverStyle).id,
            "coverIcon" to com.noteflow.pad.model.NotebookCoverIcon.fromId(nb.coverIcon).id,
            "paperTemplate" to PaperTemplate.fromId(nb.paperTemplate).id,
            "paperColor" to PaperColor.fromId(nb.paperColor).id,
            "createdAt" to safeCreatedAt,
            "updatedAt" to nb.updatedAt.coerceAtLeast(0L),
            "archived" to nb.archived,
        )
        try {
            db.collection("users").document(uid)
                .collection("notebooks").document(nb.id)
                .set(data, SetOptions.merge())
                .await()
        } catch (e: Exception) {
            throw wrapFirestoreError("notebooks/${nb.id}", e)
        }
    }

    /**
     * Uploads what was changed here in a note since the last time. A page that was written on elsewhere in the meantime
     * stays as it is in the cloud, until [syncAll] brings both together.
     *
     * An upload that has begun always gets to its end, because otherwise nobody here would know what is in the cloud now.
     */
    suspend fun pushNoteAndPages(note: NoteMeta, pages: List<PageData>) {
        val uid = currentUser?.uid ?: return
        turn.withLock { withContext(NonCancellable + Dispatchers.IO) { upload(uid, note, pages) } }
    }

    /** Returns false if there was nothing to upload. Without internet it fails and leaves nothing behind that is sent later. */
    private suspend fun upload(uid: String, note: NoteMeta, pages: List<PageData>): Boolean {
        val versions = pages.associate { it.id to it.updatedAt }
        if (PageSync.isInCloud(note, versions, localStore.pageSync(note.id, uid))) return false
        val noteDoc = db.collection("users").document(uid).collection("notes").document(note.id)
        val pagesRef = noteDoc.collection("pages")

        val found = try {
            noteDoc.get(Source.SERVER).await()
        } catch (e: Exception) {
            throw wrapFirestoreError("notes/${note.id}", e)
        }
        if (!found.exists()) localStore.updatePageSync(note.id, uid) { it.withoutCloud() }
        val record = localStore.pageSync(note.id, uid)
        // Nobody else has changed the note since this device was level with it.
        val isLevel = (found.getLong("updatedAt") ?: 0L) == record.version
        var stored = 0
        var hasAll = true

        val toUpload = PageSync.toUpload(versions, record)
        for (page in pages.filter { it.id in toUpload }) {
            val contentWithRatio = page.content.copy(
                aspectRatio = page.aspectRatio ?: page.content.aspectRatio,
            )
            val encoded = GzipCodec.encodePage(contentWithRatio)
            if (encoded.length > 890_000) continue // Respect Firestore 1 MiB rule safely
            // It can have been deleted since this push began
            if (localStore.pageSync(note.id, uid).isDeleted(page.id, page.updatedAt)) continue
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
            val pageDoc = pagesRef.document(page.id)
            val isStored = try {
                db.runTransaction { transaction ->
                    val there = if (isLevel) null else transaction.get(pageDoc).takeIf { it.exists() }
                    val hasNews = there != null && PageSync.isNews(there.getLong("updatedAt") ?: 0L, record.inCloud[page.id]) &&
                        !page.content.hasAllOf(GzipCodec.decodePage(there.getString("payloadGzipBase64").orEmpty()))
                    if (!hasNews) transaction.set(pageDoc, pageData, SetOptions.merge())
                    !hasNews
                }.await()
            } catch (e: Exception) {
                throw wrapFirestoreError("notes/${note.id}/pages/${page.id}", e)
            }
            if (isStored) {
                localStore.updatePageSync(note.id, uid) { it.withUploaded(page.id, page.updatedAt) }
                stored++
            } else {
                hasAll = false
            }
        }

        // The note comes last, so that a device that finds this version of it also finds these pages, and the deleted ones gone.
        val deletions = PageSync.deleteInCloud(localStore.pageSync(note.id, uid))
        if (stored == 0 && deletions.isEmpty() && record.version != 0L && record.details == note.details()) return false
        val version = try {
            db.runTransaction { transaction ->
                val there = transaction.get(noteDoc)
                val before = there.getLong("updatedAt") ?: 0L
                val next = maxOf(note.updatedAt, before + 1)
                // What was changed later counts. The title from here may be the old one.
                val isOurs = !there.exists() || before == record.version || (note.details() != record.details && note.updatedAt > before)
                val metaData = if (isOurs) detailsForCloud(note, there.getLong("createdAt")) else hashMapOf()
                metaData["updatedAt"] = next
                transaction.set(noteDoc, metaData, SetOptions.merge())
                for (pageId in deletions) transaction.delete(pagesRef.document(pageId))
                next.takeIf { before == record.version }
            }.await()
        } catch (e: Exception) {
            throw wrapFirestoreError("notes/${note.id}", e)
        }
        localStore.updatePageSync(note.id, uid) {
            val done = it.withGone(deletions)
            if (version != null && hasAll) done.copy(version = version, details = note.details()) else done
        }

        // A device that had not synced since a deletion can have uploaded its copy of that page again
        if (!isLevel) runCatching {
            val now = localStore.pageSync(note.id, uid)
            for (pageIds in now.deleted.keys.chunked(30)) { // More are not allowed in one query
                val again = pagesRef.whereIn(FieldPath.documentId(), pageIds).get(Source.SERVER).await().documents.versions()
                for ((pageId, updatedAt) in again) {
                    if (now.isDeleted(pageId, updatedAt)) pagesRef.document(pageId).delete().await()
                }
            }
        }
        return true
    }

    /** Whether a note was changed elsewhere and this device has not fetched that yet. False as well if nobody can tell. */
    suspend fun isBehind(noteId: String): Boolean = withContext(Dispatchers.IO) {
        val uid = currentUser?.uid ?: return@withContext false
        val found = runCatching { db.collection("users").document(uid).collection("notes").document(noteId).get(Source.SERVER).await() }.getOrNull()
        found != null && found.exists() && found.getLong("updatedAt") != localStore.pageSync(noteId, uid).version
    }

    /** The rules do not let anyone change [createdAt] once it is in the cloud. */
    private fun detailsForCloud(note: NoteMeta, createdAt: Long?): HashMap<String, Any?> {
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
            "createdAt" to (createdAt ?: note.createdAt).coerceAtLeast(0L),
            "archived" to note.archived,
        )
        if (note.singlePageNote) metaData["singlePageNote"] = true
        return metaData
    }

    /** Each page with the time it was last written on. */
    private fun List<DocumentSnapshot>.versions(): Map<String, Long> = associate { it.id to (it.getLong("updatedAt") ?: 0L) }

    /** Without the pages whose upload from here the server has not confirmed yet. */
    private fun QuerySnapshot.confirmed(): Map<String, Long> = documents.filterNot { it.metadata.hasPendingWrites() }.versions()

    /**
     * Two-way merge sync: pulls what has changed in the cloud and pushes what has changed here, staying 100%
     * Spark-friendly. Leaves the note alone that is open in the editor.
     */
    suspend fun syncAll(): Pair<Int, Int> = turn.withLock { withContext(Dispatchers.IO) { sync() } }

    private suspend fun sync(): Pair<Int, Int> {
        val uid = currentUser?.uid ?: return 0 to 0
        // The first notebook has the same id in every install. A new one does not rename what is in the cloud.
        val isNewHere = !localStore.hasSyncedWith(uid)
        var pulled = 0
        var pushed = 0

        // Notebooks
        val localNbs = localStore.loadNotebooks().associateBy { it.id }.toMutableMap()
        val remoteNbSnap = try {
            db.collection("users").document(uid).collection("notebooks").get(Source.SERVER).await()
        } catch (e: Exception) {
            throw wrapFirestoreError("read notebooks", e)
        }
        val remoteNbCreated = remoteNbSnap.documents.associate { it.id to it.getLong("createdAt") }
        for (doc in remoteNbSnap.documents) {
            val rUpdated = doc.getLong("updatedAt") ?: 0L
            val local = localNbs[doc.id]
            if (local == null || rUpdated > local.updatedAt || isNewHere) {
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
            val existingRemoteCreated = remoteNbCreated[nb.id]
            // Avoid pushing untouched seeded notebook over an existing cloud copy from an older install
            if (nb.id == "nb-quick" && existingRemoteCreated != null && nb.createdAt == nb.updatedAt) {
                continue
            }
            if (nb.updatedAt > (remoteNbUpdated[nb.id] ?: -1L)) {
                pushNotebook(nb, remoteCreatedAt = existingRemoteCreated)
                pushed++
            }
        }

        // Notes + Pages
        val remoteNoteSnap = try {
            db.collection("users").document(uid).collection("notes").get(Source.SERVER).await()
        } catch (e: Exception) {
            throw wrapFirestoreError("read notes", e)
        }
        val localIds = localStore.loadNotes().mapTo(mutableSetOf()) { it.id }

        for (doc in remoteNoteSnap.documents) {
            val rUpdated = doc.getLong("updatedAt") ?: 0L
            if (localStore.isOpen(doc.id) || doc.id in localIds && rUpdated == localStore.pageSync(doc.id, uid).version) continue
            val note = NoteMeta(
                id = doc.id,
                notebookId = doc.getString("notebookId"),
                title = doc.getString("title") ?: "Untitled Note",
                paperTemplate = doc.getString("paperTemplate") ?: PaperTemplate.GRID.id,
                paperColor = doc.getString("paperColor") ?: PaperColor.BLACK.id,
                aspectRatio = doc.getString("aspectRatio") ?: AspectRatioOption.A4.id,
                pageCount = (doc.getLong("pageCount") ?: 1L).toInt(),
                previewText = doc.getString("previewText") ?: "",
                autoBeautify = doc.getBoolean("autoBeautify") ?: true,
                singlePageNote = doc.getBoolean("singlePageNote") ?: false,
                driveFileId = doc.getString("driveFileId"),
                drivePdfUpdatedAt = doc.getLong("drivePdfUpdatedAt"),
                driveSyncStatus = doc.getString("driveSyncStatus") ?: DriveSyncStatus.IDLE.id,
                createdAt = doc.getLong("createdAt") ?: rUpdated,
                updatedAt = rUpdated,
                archived = doc.getBoolean("archived") ?: false,
            )
            val pagesRef = doc.reference.collection("pages")
            val cached: Map<String, Long>
            val pageSnap: QuerySnapshot
            try {
                cached = pagesRef.get(Source.CACHE).await().confirmed()
                // Never from the cache: a page that is missing in that list was not necessarily deleted
                pageSnap = pagesRef.get(Source.SERVER).await()
            } catch (e: Exception) {
                throw wrapFirestoreError("read notes/${doc.id}/pages", e)
            }
            val plan = localStore.planPull(note.id, uid, cloud = pageSnap.documents.versions(), cached = cached)
            for (pDoc in pageSnap.documents) {
                if (pDoc.id !in plan.save) continue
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
                localStore.savePulledPage(note.id, uid, page, plan)
            }
            if (localStore.finishPull(note, uid, plan, inCloud = pageSnap.confirmed()) != null) pulled++
        }

        val remoteIds = remoteNoteSnap.documents.mapTo(mutableSetOf()) { it.id }
        for (note in localStore.loadNotes()) {
            if (localStore.isOpen(note.id)) continue
            if (note.id !in remoteIds) localStore.updatePageSync(note.id, uid) { it.withoutCloud() }
            val record = localStore.pageSync(note.id, uid)
            val versions = localStore.pageVersions(note.id)
            if (PageSync.isInCloud(note, versions, record)) continue
            val toUpload = PageSync.toUpload(versions, record)
            val pages = if (toUpload.isEmpty()) emptyList() else localStore.loadPages(note.id).filter { it.id in toUpload }
            if (upload(uid, note, pages)) pushed++
        }

        localStore.setSyncedWith(uid)
        return pulled to pushed
    }
}
