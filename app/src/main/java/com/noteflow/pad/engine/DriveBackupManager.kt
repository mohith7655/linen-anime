package com.noteflow.pad.engine

import android.content.Context
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.noteflow.pad.data.LocalStore
import com.noteflow.pad.model.DriveSyncStatus
import com.noteflow.pad.model.NoteMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Uploads readable PDF copies of newly written / edited notes directly to the user's
 * Google Drive folder ("NoteFlow Pad PDFs") using Google Drive REST API v3 (`drive.file`).
 * 100% free — zero paid Firebase Storage or Cloud Functions!
 */
class DriveBackupManager(
    private val context: Context,
    private val localStore: LocalStore,
    /** Whether a note was changed elsewhere and is not up to date here. The PDF in Drive may then be newer than this copy. */
    private val isBehind: suspend (noteId: String) -> Boolean = { false },
) {
    companion object {
        const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val FOLDER_NAME = "NoteFlow Pad PDFs"
        private const val DRIVE_FILES = "https://www.googleapis.com/drive/v3/files"
        private const val DRIVE_UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
        private const val TAG = "DriveBackupManager"
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedToken: String? = null

    fun setAccessToken(token: String?) {
        cachedToken = token
    }

    fun hasToken(): Boolean = !cachedToken.isNullOrBlank()

    /**
     * Attempts silent token retrieval via Play Services AuthorizationClient (no popup).
     * Returns true if ready, or false if the user needs to tap "Connect Google Drive".
     */
    suspend fun trySilentToken(): String? {
        cachedToken?.let { return it }
        return try {
            val req = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(DRIVE_SCOPE)))
                .build()
            val result = Identity.getAuthorizationClient(context).authorize(req).await()
            if (!result.hasResolution() && !result.accessToken.isNullOrBlank()) {
                cachedToken = result.accessToken
                result.accessToken
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    sealed class UploadResult {
        data class Success(val driveFileId: String, val folderId: String) : UploadResult()
        data class NeedsAuth(val message: String = "Connect Google Drive to auto-save PDF copies") : UploadResult()
        data class Failed(val message: String) : UploadResult()
    }

    suspend fun backupNotePdf(note: NoteMeta): UploadResult = withContext(Dispatchers.IO) {
        val token = trySilentToken() ?: return@withContext UploadResult.NeedsAuth()
        try {
            localStore.updateNoteDriveStatus(note.id, DriveSyncStatus.PENDING)
            if (isBehind(note.id)) {
                localStore.enqueueDriveBackup(note.id)
                return@withContext UploadResult.Failed("This note has changed elsewhere. Sync first, then its PDF is saved")
            }
            val pages = localStore.loadPages(note.id, note.paperTemplate, note.paperColor)
            val pdfFile = PdfExporter.exportToFile(context, note, pages)

            val folderId = ensureDriveFolder(token)
            val fileName = PdfExporter.sanitizedDriveFileName(note.title)

            val fileId = if (!note.driveFileId.isNullOrBlank()) {
                val updated = updateExistingFile(token, note.driveFileId, fileName, pdfFile)
                updated ?: createNewFile(token, folderId, fileName, note.id, pdfFile)
            } else {
                val existingByProp = findNoteFileById(token, note.id)
                if (existingByProp != null) {
                    updateExistingFile(token, existingByProp, fileName, pdfFile)
                        ?: createNewFile(token, folderId, fileName, note.id, pdfFile)
                } else {
                    createNewFile(token, folderId, fileName, note.id, pdfFile)
                }
            }

            pdfFile.delete()
            localStore.updateNoteDriveStatus(
                noteId = note.id,
                status = DriveSyncStatus.SYNCED,
                driveFileId = fileId,
                drivePdfUpdatedAt = System.currentTimeMillis(),
            )
            localStore.dequeueDriveBackup(note.id)
            val prefs = localStore.loadPrefs()
            if (prefs.driveFolderId != folderId) {
                localStore.savePrefs(prefs.copy(driveFolderId = folderId))
            }
            UploadResult.Success(fileId, folderId)
        } catch (e: UnauthorizedDriveException) {
            cachedToken = null
            localStore.updateNoteDriveStatus(note.id, DriveSyncStatus.PENDING)
            localStore.enqueueDriveBackup(note.id)
            UploadResult.NeedsAuth("Google Drive session expired — reconnect to resume PDF backups")
        } catch (e: Exception) {
            Log.w(TAG, "Drive PDF backup failed for ${note.id}", e)
            localStore.updateNoteDriveStatus(note.id, DriveSyncStatus.ERROR)
            localStore.enqueueDriveBackup(note.id)
            UploadResult.Failed(e.localizedMessage ?: "PDF backup failed")
        }
    }

    suspend fun trashNotePdf(driveFileId: String): Boolean = withContext(Dispatchers.IO) {
        val token = trySilentToken() ?: return@withContext false
        runCatching {
            val body = JSONObject().put("trashed", true).toString()
                .toRequestBody("application/json".toMediaType())
            val req = Request.Builder()
                .url("$DRIVE_FILES/$driveFileId")
                .header("Authorization", "Bearer $token")
                .patch(body)
                .build()
            http.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun drainPendingQueue(): Int = drainPendingQueueDetailed().first

    suspend fun drainPendingQueueDetailed(): Pair<Int, String?> {
        val pending = localStore.loadPendingDriveIds()
        if (pending.isEmpty()) return 0 to null
        var uploaded = 0
        var lastError: String? = null
        for (noteId in pending) {
            val note = localStore.getNote(noteId)
            if (note == null || note.archived) {
                localStore.dequeueDriveBackup(noteId)
                continue
            }
            when (val res = backupNotePdf(note)) {
                is UploadResult.Success -> uploaded++
                is UploadResult.NeedsAuth -> {
                    lastError = res.message
                    break
                }
                is UploadResult.Failed -> lastError = res.message
            }
        }
        return uploaded to lastError
    }

    private fun ensureDriveFolder(token: String): String {
        val savedId = localStore.loadPrefs().driveFolderId
        if (!savedId.isNullOrBlank()) {
            val checkReq = Request.Builder()
                .url("$DRIVE_FILES/$savedId?fields=id,trashed")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(checkReq).execute().use { resp ->
                if (resp.code == 401) throw UnauthorizedDriveException()
                if (resp.isSuccessful) {
                    val json = JSONObject(resp.body?.string().orEmpty())
                    if (!json.optBoolean("trashed", false)) return savedId
                }
            }
        }

        val query = URLEncoder.encode(
            "trashed = false and mimeType = 'application/vnd.google-apps.folder' and appProperties has { key='noteflowRoot' and value='true' }",
            "UTF-8",
        )
        val searchReq = Request.Builder()
            .url("$DRIVE_FILES?q=$query&fields=files(id,name)&pageSize=1")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        http.newCall(searchReq).execute().use { resp ->
            if (resp.code == 401) throw UnauthorizedDriveException()
            if (resp.isSuccessful) {
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files")
                if (arr != null && arr.length() > 0) {
                    return arr.getJSONObject(0).getString("id")
                }
            }
        }

        val meta = JSONObject()
            .put("name", FOLDER_NAME)
            .put("mimeType", "application/vnd.google-apps.folder")
            .put("appProperties", JSONObject().put("noteflowRoot", "true"))
        val createReq = Request.Builder()
            .url("$DRIVE_FILES?fields=id")
            .header("Authorization", "Bearer $token")
            .post(meta.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(createReq).execute().use { resp ->
            if (resp.code == 401) throw UnauthorizedDriveException()
            if (!resp.isSuccessful) error("Could not create Drive folder (${resp.code}${extractDriveError(resp)})")
            return JSONObject(resp.body?.string().orEmpty()).getString("id")
        }
    }

    private fun findNoteFileById(token: String, noteId: String): String? {
        val safeId = noteId.replace("'", "")
        val query = URLEncoder.encode(
            "trashed = false and appProperties has { key='noteflowNoteId' and value='$safeId' }",
            "UTF-8",
        )
        val req = Request.Builder()
            .url("$DRIVE_FILES?q=$query&fields=files(id)&pageSize=1")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 401) throw UnauthorizedDriveException()
            if (!resp.isSuccessful) return null
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files")
            return if (arr != null && arr.length() > 0) arr.getJSONObject(0).getString("id") else null
        }
    }

    private fun createNewFile(
        token: String,
        folderId: String,
        fileName: String,
        noteId: String,
        pdfFile: File,
    ): String {
        val metadata = JSONObject()
            .put("name", fileName)
            .put("parents", org.json.JSONArray().put(folderId))
            .put("mimeType", "application/pdf")
            .put("appProperties", JSONObject().put("noteflowNoteId", noteId))

        val body = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadata.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .addPart(pdfFile.asRequestBody("application/pdf".toMediaType()))
            .build()

        val req = Request.Builder()
            .url("$DRIVE_UPLOAD?uploadType=multipart&fields=id")
            .header("Authorization", "Bearer $token")
            .post(body)
            .build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 401) throw UnauthorizedDriveException()
            if (!resp.isSuccessful) error("Drive upload failed (${resp.code}${extractDriveError(resp)})")
            return JSONObject(resp.body?.string().orEmpty()).getString("id")
        }
    }

    private fun updateExistingFile(
        token: String,
        fileId: String,
        fileName: String,
        pdfFile: File,
    ): String? {
        val metadata = JSONObject()
            .put("name", fileName)
            .put("mimeType", "application/pdf")

        val body = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadata.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .addPart(pdfFile.asRequestBody("application/pdf".toMediaType()))
            .build()

        val req = Request.Builder()
            .url("$DRIVE_UPLOAD/$fileId?uploadType=multipart&fields=id")
            .header("Authorization", "Bearer $token")
            .patch(body)
            .build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 401) throw UnauthorizedDriveException()
            if (resp.code == 404) return null
            if (!resp.isSuccessful) error("Drive update failed (${resp.code}${extractDriveError(resp)})")
            return JSONObject(resp.body?.string().orEmpty()).optString("id", fileId)
        }
    }

    private fun extractDriveError(resp: okhttp3.Response): String {
        val raw = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
        if (raw.isBlank()) return ""
        val msg = runCatching {
            JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        if (msg.contains("has not been used in project", ignoreCase = true) ||
            msg.contains("Google Drive API", ignoreCase = true) && msg.contains("disabled", ignoreCase = true)
        ) {
            return ": Enable Google Drive API at console.cloud.google.com/apis/library/drive.googleapis.com?project=305205509172"
        }
        return if (msg.isNotBlank()) ": ${msg.take(140)}" else ""
    }

    private class UnauthorizedDriveException : Exception()
}
