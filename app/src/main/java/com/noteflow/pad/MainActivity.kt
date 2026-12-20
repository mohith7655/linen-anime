package com.noteflow.pad

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.noteflow.pad.engine.DriveBackupManager
import com.noteflow.pad.engine.PdfExporter
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PageData
import com.noteflow.pad.ui.screens.AuthAndDriveDialog
import com.noteflow.pad.ui.screens.EditorScreen
import com.noteflow.pad.ui.screens.LibraryScreen
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

class MainActivity : ComponentActivity() {
    private val app: NoteFlowApplication get() = application as NoteFlowApplication

    private var pendingGoogleCallback: ((Result<String>) -> Unit)? = null
    private var pendingDriveCallback: ((Result<String>) -> Unit)? = null
    private var pendingImageCallback: ((String, Int, Int) -> Unit)? = null

    private val googleSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = pendingGoogleCallback
        pendingGoogleCallback = null
        try {
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            val account = task.getResult(ApiException::class.java)
            val idToken = account.idToken
            if (!idToken.isNullOrBlank()) {
                cb?.invoke(Result.success(idToken))
            } else {
                cb?.invoke(Result.failure(Exception("Google did not return an ID token.")))
            }
        } catch (e: Exception) {
            cb?.invoke(Result.failure(e))
        }
    }

    private val driveAuthLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val cb = pendingDriveCallback
        pendingDriveCallback = null
        if (result.resultCode == RESULT_OK && result.data != null) {
            runCatching {
                Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(result.data!!)
            }.onSuccess { authRes ->
                val token = authRes.accessToken
                if (!token.isNullOrBlank()) {
                    app.driveBackup.setAccessToken(token)
                    cb?.invoke(Result.success(token))
                } else {
                    cb?.invoke(Result.failure(Exception("No Drive token returned.")))
                }
            }.onFailure {
                cb?.invoke(Result.failure(it))
            }
        } else {
            cb?.invoke(Result.failure(Exception("Google Drive permission canceled.")))
        }
    }

    private val imagePickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val cb = pendingImageCallback
        pendingImageCallback = null
        if (uri == null || cb == null) return@registerForActivityResult
        runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                val orig = BitmapFactory.decodeStream(stream) ?: return@use
                val maxDim = 960
                val scale = minOf(1f, maxDim.toFloat() / maxOf(orig.width, orig.height))
                val bmp = if (scale < 1f) {
                    Bitmap.createScaledBitmap(orig, (orig.width * scale).toInt(), (orig.height * scale).toInt(), true)
                } else orig
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 76, out)
                val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                cb(b64, bmp.width, bmp.height)
                if (bmp !== orig) bmp.recycle()
                orig.recycle()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val isDark = androidx.compose.foundation.isSystemInDarkTheme()
            androidx.compose.runtime.SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }
            NoteFlowTheme(darkTheme = isDark) {
                val scope = rememberCoroutineScope()
                val notebooks = remember { mutableStateListOf<NotebookMeta>().apply { addAll(app.localStore.loadNotebooks()) } }
                val notes = remember { mutableStateListOf<NoteMeta>().apply { addAll(app.localStore.loadNotes()) } }
                var prefs by remember { mutableStateOf(app.localStore.loadPrefs()) }
                var selectedNotebookId by remember { mutableStateOf<String?>(null) }
                var openNote by remember { mutableStateOf<NoteMeta?>(null) }

                var user by remember { mutableStateOf(app.firebaseSync.currentUser) }
                var driveConnected by remember { mutableStateOf(app.driveBackup.hasToken()) }
                var showSyncDialog by remember { mutableStateOf(false) }
                var syncing by remember { mutableStateOf(false) }
                var syncMessage by remember { mutableStateOf("") }

                fun reloadLocal() {
                    notebooks.clear()
                    notebooks.addAll(app.localStore.loadNotebooks())
                    notes.clear()
                    notes.addAll(app.localStore.loadNotes())
                    prefs = app.localStore.loadPrefs()
                    driveConnected = app.driveBackup.hasToken()
                }

                fun launchGoogleSignIn() {
                    val webClientId = getString(R.string.default_web_client_id)
                    val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                        .requestIdToken(webClientId)
                        .requestEmail()
                        .requestScopes(Scope(DriveBackupManager.DRIVE_SCOPE))
                        .build()
                    val client = GoogleSignIn.getClient(this@MainActivity, gso)
                    pendingGoogleCallback = { res ->
                        res.onSuccess { idToken ->
                            scope.launch {
                                syncing = true
                                syncMessage = "Signing in..."
                                runCatching {
                                    val signedIn = app.firebaseSync.signInWithGoogleIdToken(idToken)
                                    user = signedIn
                                    prefs = prefs.copy(
                                        displayName = signedIn.displayName,
                                        email = signedIn.email,
                                        photoUrl = signedIn.photoUrl?.toString(),
                                        updatedAt = System.currentTimeMillis(),
                                    )
                                    app.localStore.savePrefs(prefs)
                                    app.firebaseSync.pushPrefs(prefs)
                                    app.firebaseSync.syncAll()
                                    reloadLocal()
                                    // Also trigger Drive consent silently or via popup
                                    val silent = app.driveBackup.trySilentToken()
                                    driveConnected = !silent.isNullOrBlank()
                                    syncMessage = if (driveConnected) "Signed in & Drive PDF connected ✓" else "Signed in! Tap Connect for Drive PDFs."
                                }.onFailure { err ->
                                    syncMessage = err.localizedMessage ?: "Sign-in failed"
                                }
                                syncing = false
                            }
                        }.onFailure { err ->
                            syncMessage = err.localizedMessage ?: "Google Sign-In canceled"
                        }
                    }
                    googleSignInLauncher.launch(client.signInIntent)
                }

                fun launchDriveConnect(onDone: ((Boolean) -> Unit)? = null) {
                    val req = AuthorizationRequest.builder()
                        .setRequestedScopes(listOf(Scope(DriveBackupManager.DRIVE_SCOPE)))
                        .build()
                    Identity.getAuthorizationClient(this@MainActivity)
                        .authorize(req)
                        .addOnSuccessListener { authResult ->
                            if (authResult.hasResolution()) {
                                pendingDriveCallback = { res ->
                                    res.onSuccess {
                                        driveConnected = true
                                        syncMessage = "Google Drive connected · PDFs auto-save to NoteFlow Pad PDFs"
                                        scope.launch {
                                            app.driveBackup.drainPendingQueue()
                                            reloadLocal()
                                        }
                                        onDone?.invoke(true)
                                    }.onFailure { err ->
                                        syncMessage = err.localizedMessage ?: "Drive connection failed"
                                        onDone?.invoke(false)
                                    }
                                }
                                val pi = authResult.pendingIntent
                                if (pi != null) {
                                    driveAuthLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                                }
                            } else if (!authResult.accessToken.isNullOrBlank()) {
                                app.driveBackup.setAccessToken(authResult.accessToken)
                                driveConnected = true
                                syncMessage = "Google Drive connected ✓"
                                onDone?.invoke(true)
                            }
                        }
                        .addOnFailureListener { e ->
                            syncMessage = e.localizedMessage ?: "Could not request Drive access"
                            onDone?.invoke(false)
                        }
                }

                fun sharePdf(note: NoteMeta, pages: List<PageData>) {
                    scope.launch {
                        val file = withContext(Dispatchers.IO) {
                            PdfExporter.exportToFile(
                                context = this@MainActivity,
                                note = note,
                                pages = pages,
                                targetDir = File(cacheDir, "exports"),
                            )
                        }
                        val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", file)
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/pdf"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, note.title)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(shareIntent, "Share Note PDF"))
                    }
                }

                val activeNote = openNote
                val topBarBg = NoteFlowColors.ToolbarDark
                val bottomBg = if (activeNote == null) NoteFlowColors.CanvasBlack else NoteFlowColors.CanvasSurround
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(bottomBg),
                ) {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsTopHeight(WindowInsets.statusBars)
                            .background(topBarBg),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .windowInsetsPadding(
                                WindowInsets.navigationBars
                                    .union(WindowInsets.displayCutout)
                                    .union(WindowInsets.ime)
                                    .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                            ),
                    ) {
                    if (activeNote == null) {
                        LibraryScreen(
                            localStore = app.localStore,
                            notebooks = notebooks,
                            notes = notes,
                            selectedNotebookId = selectedNotebookId,
                            userLabel = when {
                                user == null -> "Offline only · tap to sync"
                                user!!.isAnonymous -> "Guest session"
                                else -> user!!.email ?: user!!.displayName ?: "Signed in"
                            },
                            isSignedIn = user != null && !user!!.isAnonymous,
                            driveConnected = driveConnected,
                            syncing = syncing,
                            onSelectNotebook = { selectedNotebookId = it },
                            onOpenNote = { note -> openNote = note },
                            onOpenNotebook = { nb ->
                                val existing = notes
                                    .filter { !it.archived && it.notebookId == nb.id }
                                    .maxByOrNull { it.updatedAt }
                                if (existing != null) {
                                    // Open the notebook directly into its continuous vertical pages (1..N)
                                    openNote = existing
                                } else {
                                    // Create Page 1 with the notebook cover's chosen paper color & pattern and open!
                                    val now = System.currentTimeMillis()
                                    val firstNote = NoteMeta(
                                        notebookId = nb.id,
                                        title = nb.title,
                                        paperTemplate = nb.paperTemplate,
                                        paperColor = nb.paperColor,
                                        autoBeautify = true,
                                        createdAt = now,
                                        updatedAt = now,
                                    )
                                    val firstPage = PageData(
                                        index = 0,
                                        paperTemplate = nb.paperTemplate,
                                        paperColor = nb.paperColor,
                                        updatedAt = now,
                                    )
                                    app.localStore.upsertNote(firstNote)
                                    app.localStore.savePage(firstNote.id, firstPage)
                                    reloadLocal()
                                    openNote = firstNote
                                    scope.launch {
                                        runCatching { app.firebaseSync.pushNoteAndPages(firstNote, listOf(firstPage)) }
                                        if (prefs.autoDrivePdf) {
                                            app.localStore.enqueueDriveBackup(firstNote.id)
                                        }
                                    }
                                }
                            },
                            onCreateNote = { title, template, color, autoBeautify ->
                                val now = System.currentTimeMillis()
                                val note = NoteMeta(
                                    notebookId = selectedNotebookId ?: notebooks.firstOrNull()?.id,
                                    title = title,
                                    paperTemplate = template.id,
                                    paperColor = color.id,
                                    autoBeautify = autoBeautify,
                                    createdAt = now,
                                    updatedAt = now,
                                )
                                val firstPage = PageData(
                                    index = 0,
                                    paperTemplate = template.id,
                                    paperColor = color.id,
                                    updatedAt = now,
                                )
                                app.localStore.upsertNote(note)
                                app.localStore.savePage(note.id, firstPage)
                                reloadLocal()
                                openNote = note
                                scope.launch {
                                    runCatching { app.firebaseSync.pushNoteAndPages(note, listOf(firstPage)) }
                                    if (prefs.autoDrivePdf) {
                                        app.localStore.enqueueDriveBackup(note.id)
                                    }
                                }
                            },
                            onCreateCanvas = { title, template, color, _ ->
                                val now = System.currentTimeMillis()
                                val canvasNote = NoteMeta(
                                    notebookId = null,
                                    title = title,
                                    paperTemplate = template.id,
                                    paperColor = color.id,
                                    pageCount = 1,
                                    autoBeautify = false,
                                    createdAt = now,
                                    updatedAt = now,
                                )
                                val singlePage = PageData(
                                    index = 0,
                                    paperTemplate = template.id,
                                    paperColor = color.id,
                                    updatedAt = now,
                                )
                                app.localStore.upsertNote(canvasNote)
                                app.localStore.savePage(canvasNote.id, singlePage)
                                reloadLocal()
                                openNote = canvasNote
                                scope.launch {
                                    runCatching { app.firebaseSync.pushNoteAndPages(canvasNote, listOf(singlePage)) }
                                    if (prefs.autoDrivePdf) {
                                        app.localStore.enqueueDriveBackup(canvasNote.id)
                                    }
                                }
                            },
                            onSaveNotebook = { nb, newPhotoB64, removePhoto ->
                                if (removePhoto) {
                                    app.localStore.deleteNotebookCoverImage(nb.id)
                                } else if (newPhotoB64 != null) {
                                    app.localStore.saveNotebookCoverImage(nb.id, newPhotoB64)
                                }
                                app.localStore.upsertNotebook(nb)
                                reloadLocal()
                                scope.launch { runCatching { app.firebaseSync.pushNotebook(nb) } }
                            },
                            onPickCoverPhoto = { cb ->
                                pendingImageCallback = cb
                                imagePickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onDeleteNote = { target ->
                                val archived = target.copy(archived = true, updatedAt = System.currentTimeMillis())
                                app.localStore.upsertNote(archived)
                                reloadLocal()
                                scope.launch {
                                    val pages = app.localStore.loadPages(target.id)
                                    runCatching { app.firebaseSync.pushNoteAndPages(archived, pages) }
                                    target.driveFileId?.let { app.driveBackup.trashNotePdf(it) }
                                }
                            },
                            onOpenSyncDialog = {
                                syncMessage = ""
                                showSyncDialog = true
                            },
                        )
                    } else {
                        EditorScreen(
                            app = app,
                            initialNote = activeNote,
                            initialPrefs = prefs,
                            onBack = { latestMeta ->
                                openNote = null
                                reloadLocal()
                                // Sync latest note to Firebase + auto-save PDF copy to Google Drive!
                                scope.launch {
                                    val pages = app.localStore.loadPages(latestMeta.id, latestMeta.paperTemplate, latestMeta.paperColor)
                                    runCatching { app.firebaseSync.pushNoteAndPages(latestMeta, pages) }
                                    if (prefs.autoDrivePdf && driveConnected) {
                                        app.driveBackup.backupNotePdf(latestMeta)
                                    } else if (prefs.autoDrivePdf) {
                                        app.localStore.enqueueDriveBackup(latestMeta.id)
                                    }
                                    reloadLocal()
                                }
                            },
                            onPickImage = { cb ->
                                pendingImageCallback = cb
                                imagePickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onExportSharePdf = { meta, pages -> sharePdf(meta, pages) },
                            onSaveDrivePdf = { meta, pages, onStatus ->
                                scope.launch {
                                    pages.forEach { app.localStore.savePage(meta.id, it) }
                                    app.localStore.upsertNote(meta)
                                    if (!app.driveBackup.hasToken()) {
                                        val silent = app.driveBackup.trySilentToken()
                                        if (silent.isNullOrBlank()) {
                                            launchDriveConnect { ok ->
                                                if (ok) {
                                                    scope.launch {
                                                        when (val res = app.driveBackup.backupNotePdf(meta)) {
                                                            is DriveBackupManager.UploadResult.Success -> onStatus("PDF saved to Google Drive ✓")
                                                            is DriveBackupManager.UploadResult.NeedsAuth -> onStatus(res.message)
                                                            is DriveBackupManager.UploadResult.Failed -> onStatus(res.message)
                                                        }
                                                    }
                                                } else {
                                                    onStatus("Connect Google Drive first")
                                                }
                                            }
                                            return@launch
                                        }
                                        driveConnected = true
                                    }
                                    when (val res = app.driveBackup.backupNotePdf(meta)) {
                                        is DriveBackupManager.UploadResult.Success -> onStatus("PDF saved to Google Drive ✓")
                                        is DriveBackupManager.UploadResult.NeedsAuth -> onStatus(res.message)
                                        is DriveBackupManager.UploadResult.Failed -> onStatus(res.message)
                                    }
                                    reloadLocal()
                                }
                            },
                            onPrefsChanged = { updated ->
                                prefs = updated
                                scope.launch { runCatching { app.firebaseSync.pushPrefs(updated) } }
                            },
                        )
                    }

                    if (showSyncDialog) {
                        AuthAndDriveDialog(
                            userEmail = user?.email,
                            userDisplayName = user?.displayName,
                            isAnonymous = user?.isAnonymous == true,
                            driveConnected = driveConnected,
                            autoDrivePdf = prefs.autoDrivePdf,
                            pendingDriveCount = app.localStore.loadPendingDriveIds().size,
                            syncing = syncing,
                            statusMessage = syncMessage,
                            onDismiss = { showSyncDialog = false },
                            onGoogleSignIn = { launchGoogleSignIn() },
                            onEmailSignIn = { email, password, create ->
                                scope.launch {
                                    syncing = true
                                    runCatching {
                                        val u = if (create) app.firebaseSync.createAccountWithEmail(email, password)
                                        else app.firebaseSync.signInWithEmail(email, password)
                                        user = u
                                        prefs = prefs.copy(email = u.email, updatedAt = System.currentTimeMillis())
                                        app.localStore.savePrefs(prefs)
                                        app.firebaseSync.pushPrefs(prefs)
                                        app.firebaseSync.syncAll()
                                        reloadLocal()
                                        syncMessage = "Signed in & synced ✓"
                                    }.onFailure { err ->
                                        syncMessage = err.localizedMessage ?: "Auth failed"
                                    }
                                    syncing = false
                                }
                            },
                            onGuestContinue = {
                                scope.launch {
                                    runCatching {
                                        user = app.firebaseSync.signInAnonymously()
                                        syncMessage = "Guest cloud session ready"
                                    }.onFailure {
                                        syncMessage = "Offline mode active"
                                    }
                                }
                            },
                            onConnectDrive = { launchDriveConnect() },
                            onAutoDrivePdfChange = { enabled ->
                                prefs = prefs.copy(autoDrivePdf = enabled, updatedAt = System.currentTimeMillis())
                                app.localStore.savePrefs(prefs)
                                scope.launch { runCatching { app.firebaseSync.pushPrefs(prefs) } }
                            },
                            onSyncNow = {
                                scope.launch {
                                    syncing = true
                                    syncMessage = "Syncing notes & uploading PDFs..."
                                    val fsRes = runCatching { app.firebaseSync.syncAll() }
                                    var pdfCount = 0
                                    if (driveConnected || !app.driveBackup.trySilentToken().isNullOrBlank()) {
                                        driveConnected = true
                                        pdfCount = app.driveBackup.drainPendingQueue()
                                        // Also ensure all active notes have at least one PDF copy
                                        for (n in app.localStore.loadNotes().filter { !it.archived && it.driveFileId.isNullOrBlank() }) {
                                            if (app.driveBackup.backupNotePdf(n) is DriveBackupManager.UploadResult.Success) {
                                                pdfCount++
                                            }
                                        }
                                    }
                                    reloadLocal()
                                    syncMessage = fsRes.fold(
                                        onSuccess = { (pulled, pushed) -> "Synced ($pulled↓ $pushed↑) · $pdfCount PDF(s) saved to Drive ✓" },
                                        onFailure = { err -> err.localizedMessage ?: "Sync error" },
                                    )
                                    syncing = false
                                }
                            },
                            onSignOut = {
                                app.firebaseSync.signOut()
                                app.driveBackup.setAccessToken(null)
                                user = null
                                driveConnected = false
                                syncMessage = "Signed out"
                            },
                        )
                    }
                    }
                }
            }
        }
    }
}
