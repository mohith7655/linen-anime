package com.noteflow.pad

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.WindowManager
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.noteflow.pad.data.Profiles
import com.noteflow.pad.data.Profiles.ownerOf
import com.noteflow.pad.engine.DriveBackupManager
import com.noteflow.pad.engine.HighRefreshRate
import com.noteflow.pad.engine.PdfExporter
import com.noteflow.pad.model.AppThemeMode
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.ui.screens.AuthAndDriveDialog
import com.noteflow.pad.ui.screens.EditorScreen
import com.noteflow.pad.ui.screens.LibraryScreen
import com.noteflow.pad.ui.screens.LibrarySection
import com.noteflow.pad.ui.screens.ProfilesPage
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

    /** While the canvas is locked, the clock and the battery at the top and the navigation bar at the bottom are hidden too. */
    private var systemBarsHidden = false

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
        lifecycleScope.launch {
            val encoded = withContext(Dispatchers.IO) {
                runCatching {
                    val maxDim = 960
                    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, boundsOpts)
                    }
                    var sample = 1
                    val srcMax = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
                    if (srcMax > maxDim) {
                        while (srcMax / (sample * 2) >= maxDim) sample *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    val orig = contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, decodeOpts)
                    } ?: return@runCatching null
                    val scale = minOf(1f, maxDim.toFloat() / maxOf(orig.width, orig.height))
                    val bmp = if (scale < 1f) {
                        Bitmap.createScaledBitmap(orig, (orig.width * scale).toInt().coerceAtLeast(1), (orig.height * scale).toInt().coerceAtLeast(1), true)
                    } else orig
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 76, out)
                    val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    val w = bmp.width
                    val h = bmp.height
                    if (bmp !== orig) bmp.recycle()
                    orig.recycle()
                    Triple(b64, w, h)
                }.getOrNull()
            }
            encoded?.let { (b64, w, h) -> cb(b64, w, h) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        HighRefreshRate.configureWindow(this)
        // Reading or thinking over a page is not being away: the screen neither dims nor turns off while the app is open.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            var prefs by remember { mutableStateOf(app.localStore.loadPrefs()) }
            val themeMode = AppThemeMode.fromId(prefs.themeMode)
            val isDark = themeMode == AppThemeMode.DARK
            fun updateThemeMode(mode: AppThemeMode) {
                val updated = prefs.copy(themeMode = mode.id, updatedAt = System.currentTimeMillis())
                prefs = updated
                app.localStore.savePrefs(updated)
            }
            // The paper that lies behind the navigation bar, if a full-screen page does. Before Android 10 a band covers it anyway.
            val paperBehindBar = remember { mutableStateOf<PaperColor?>(null) }
            val behindBar = paperBehindBar.value.takeIf { Build.VERSION.SDK_INT >= 29 }
            androidx.compose.runtime.SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightNavigationBars = behindBar?.let { it != PaperColor.BLACK } ?: !isDark
                // Behind three navigation buttons Android puts a band of its own, which would hide the end of that page.
                if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = behindBar == null
            }
            NoteFlowTheme(darkTheme = isDark) {
                val scope = rememberCoroutineScope()
                val notebooks = remember { mutableStateListOf<NotebookMeta>().apply { addAll(app.localStore.loadNotebooks()) } }
                val notes = remember { mutableStateListOf<NoteMeta>().apply { addAll(app.localStore.loadNotes()) } }
                var librarySection by rememberSaveable { mutableStateOf(LibrarySection.ALL) }
                var openNote by remember { mutableStateOf<NoteMeta?>(null) }
                // Warm the 12 most recent notes' pages into RAM right after frame 1 so opening any canvas is instantaneous.
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(80L)
                    val ids = notes.filter { !it.archived }.sortedByDescending { it.updatedAt }.take(12).map { it.id }
                    withContext(Dispatchers.IO) {
                        app.localStore.warmPagesCache(ids)
                    }
                }

                // The main profile has the first name of the account until someone gives it another one.
                val profiles = Profiles.from(notebooks, mainName = prefs.displayName.orEmpty().trim().substringBefore(' ').ifEmpty { "Me" })
                val profile = profiles.firstOrNull { it.id == prefs.profileId } ?: profiles.first()
                // Where several people write, the app asks who it is each time it starts.
                var choosesProfile by rememberSaveable { mutableStateOf(profiles.size > 1) }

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

                fun storeProfile(stored: NotebookMeta) {
                    app.localStore.upsertNotebook(stored)
                    reloadLocal()
                    scope.launch { runCatching { app.firebaseSync.pushNotebook(stored) } }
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
                                    val syncErr = runCatching {
                                        app.firebaseSync.pushPrefs(prefs)
                                        app.firebaseSync.syncAll()
                                    }.exceptionOrNull()
                                    reloadLocal()
                                    // Always check Drive token even if Firestore sync reported an error
                                    val silent = app.driveBackup.trySilentToken()
                                    driveConnected = !silent.isNullOrBlank()
                                    syncMessage = when {
                                        syncErr != null && driveConnected ->
                                            "Drive connected ✓ · Cloud sync error: ${syncErr.localizedMessage ?: "error"}"
                                        syncErr != null ->
                                            "Cloud sync error: ${syncErr.localizedMessage ?: "error"}"
                                        driveConnected -> "Signed in & Drive PDF connected ✓"
                                        else -> "Signed in! Tap Connect for Drive PDFs."
                                    }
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
                                        syncMessage = "Google Drive connected · syncing queued PDFs..."
                                        scope.launch {
                                            val (uploaded, err) = app.driveBackup.drainPendingQueueDetailed()
                                            reloadLocal()
                                            syncMessage = if (err != null) {
                                                "Drive connected · PDF backup error: $err"
                                            } else if (uploaded > 0) {
                                                "Google Drive connected · $uploaded PDF(s) saved ✓"
                                            } else {
                                                "Google Drive connected · PDFs auto-save to NoteFlow Pad PDFs"
                                            }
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
                // The strip with the clock belongs to the bar below it, above a note as in the library. The strip at the bottom looks
                // like the space around the page.
                val topBarBg = if (activeNote == null && choosesProfile) NoteFlowColors.CanvasSurround else NoteFlowColors.ToolbarDark
                androidx.compose.runtime.SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !isDark
                }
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
                                // The editor leaves room for the navigation bar itself, because a full-screen page goes behind it.
                                WindowInsets.navigationBars
                                    .only(if (activeNote == null) WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom else WindowInsetsSides.Horizontal)
                                    .union(WindowInsets.displayCutout.union(WindowInsets.ime).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
                            ),
                    ) {
                    if (activeNote == null && choosesProfile) {
                        ProfilesPage(
                            profiles = profiles,
                            current = profile,
                            onPick = {
                                prefs = prefs.copy(profileId = it.id)
                                app.localStore.savePrefs(prefs)
                                choosesProfile = false
                            },
                            onSave = { storeProfile(Profiles.toStore(it)) },
                            onRemove = { storeProfile(Profiles.toStore(it, removed = true)) },
                            onClose = { choosesProfile = false },
                        )
                    } else if (activeNote == null) {
                        LibraryScreen(
                            localStore = app.localStore,
                            profile = profile,
                            onOpenProfiles = { choosesProfile = true },
                            // Library filters use these immutable snapshots as remember keys.
                            notebooks = notebooks.filter { profiles.ownerOf(it) == profile },
                            notes = notes.filter { profiles.ownerOf(it) == profile },
                            section = librarySection,
                            userLabel = when {
                                user == null -> "Offline only · tap to sync"
                                user!!.isAnonymous -> "Guest session"
                                else -> user!!.email ?: user!!.displayName ?: "Signed in"
                            },
                            isSignedIn = user != null && !user!!.isAnonymous,
                            driveConnected = driveConnected,
                            syncing = syncing,
                            themeMode = themeMode,
                            onThemeModeChange = ::updateThemeMode,
                            convertsAsIWrite = prefs.autoBeautify,
                            onConvertsAsIWriteChange = {
                                prefs = prefs.copy(autoBeautify = it, updatedAt = System.currentTimeMillis())
                                app.localStore.savePrefs(prefs)
                            },
                            onSectionChange = { librarySection = it },
                            // A sync can have changed it since the list was loaded.
                            onOpenNote = { note -> openNote = app.localStore.getNote(note.id) ?: note },
                            onOpenNotebook = { nb ->
                                val existing = notes
                                    .filter { !it.archived && it.notebookId == nb.id }
                                    .maxByOrNull { it.updatedAt }
                                if (existing != null) {
                                    // Open the notebook directly into its continuous vertical pages (1..N)
                                    openNote = app.localStore.getNote(existing.id) ?: existing
                                } else {
                                    // Create Page 1 with the notebook cover's chosen paper color & pattern and open!
                                    val now = System.currentTimeMillis()
                                    val firstNote = NoteMeta(
                                        notebookId = nb.id,
                                        title = nb.title,
                                        paperTemplate = nb.paperTemplate,
                                        paperColor = nb.paperColor,
                                        autoBeautify = prefs.autoBeautify,
                                        createdAt = now,
                                        updatedAt = now,
                                    ).let { profile.own(it) }
                                    val firstPage = PageData(
                                        index = 0,
                                        paperTemplate = nb.paperTemplate,
                                        paperColor = nb.paperColor,
                                        updatedAt = now,
                                    )
                                    app.localStore.upsertNote(firstNote)
                                    app.localStore.savePage(firstNote.id, firstPage)
                                    notes.add(0, firstNote)
                                    openNote = firstNote
                                    scope.launch {
                                        runCatching { app.firebaseSync.pushNoteAndPages(firstNote, listOf(firstPage)) }
                                        if (prefs.autoDrivePdf) {
                                            app.localStore.enqueueDriveBackup(firstNote.id)
                                        }
                                    }
                                }
                            },
                            onCreateDocument = { created ->
                                val note = profile.own(created)
                                val firstPage = PageData(
                                    index = 0,
                                    paperTemplate = note.paperTemplate,
                                    paperColor = note.paperColor,
                                    updatedAt = note.updatedAt,
                                )
                                app.localStore.upsertNote(note)
                                app.localStore.savePage(note.id, firstPage)
                                notes.add(0, note)
                                openNote = note
                                scope.launch {
                                    runCatching { app.firebaseSync.pushNoteAndPages(note, listOf(firstPage)) }
                                    if (prefs.autoDrivePdf) {
                                        app.localStore.enqueueDriveBackup(note.id)
                                    }
                                }
                            },
                            onSaveNotebook = { saved, newPhotoB64, removePhoto ->
                                val nb = if (notebooks.any { it.id == saved.id }) saved else profile.own(saved)
                                val hasCoverDiskOp = removePhoto || newPhotoB64 != null
                                if (!hasCoverDiskOp) {
                                    // Instant 0ms UI update when no cover photo bytes need writing
                                    val index = notebooks.indexOfFirst { it.id == nb.id }
                                    if (index < 0) notebooks.add(0, nb) else notebooks[index] = nb
                                }
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        if (removePhoto) {
                                            app.localStore.deleteNotebookCoverImage(nb.id)
                                        } else if (newPhotoB64 != null) {
                                            app.localStore.saveNotebookCoverImage(nb.id, newPhotoB64)
                                        }
                                        app.localStore.upsertNotebook(nb)
                                    }
                                    if (hasCoverDiskOp) {
                                        val index = notebooks.indexOfFirst { it.id == nb.id }
                                        if (index < 0) notebooks.add(0, nb) else notebooks[index] = nb
                                    }
                                    runCatching { app.firebaseSync.pushNotebook(nb) }
                                }
                            },
                            onDeleteNotebook = { target ->
                                val now = System.currentTimeMillis()
                                val current = app.localStore.loadNotebooks().firstOrNull { it.id == target.id } ?: target
                                val archivedNb = current.copy(archived = true, updatedAt = maxOf(now, current.updatedAt + 1))
                                val nbNotes = app.localStore.loadNotes()
                                    .filter { !it.archived && it.notebookId == target.id }
                                    .map { it.copy(archived = true, updatedAt = maxOf(now, it.updatedAt + 1)) }
                                app.localStore.upsertNotebook(archivedNb)
                                app.localStore.deleteNotebookCoverImage(target.id)
                                nbNotes.forEach {
                                    app.localStore.upsertNote(it)
                                    app.localStore.dequeueDriveBackup(it.id)
                                }
                                reloadLocal()
                                scope.launch {
                                    runCatching { app.firebaseSync.pushNotebook(archivedNb) }
                                    nbNotes.forEach { archivedNote ->
                                        val pages = withContext(Dispatchers.IO) { app.localStore.loadPages(archivedNote.id) }
                                        runCatching { app.firebaseSync.pushNoteAndPages(archivedNote, pages) }
                                        archivedNote.driveFileId?.let { runCatching { app.driveBackup.trashNotePdf(it) } }
                                    }
                                }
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
                            themeMode = themeMode,
                            onThemeModeChange = ::updateThemeMode,
                            onPaperBehindNavigationBar = { paperBehindBar.value = it },
                            onHideSystemBars = ::hideSystemBars,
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
                            themeMode = themeMode,
                            onThemeModeChange = ::updateThemeMode,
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
                                    var driveError: String? = null
                                    if (driveConnected || !app.driveBackup.trySilentToken().isNullOrBlank()) {
                                        driveConnected = true
                                        val attempted = app.localStore.loadPendingDriveIds().toSet()
                                        val (drained, drainErr) = app.driveBackup.drainPendingQueueDetailed()
                                        pdfCount += drained
                                        driveError = drainErr
                                        // Only upload un-backed-up notes not already attempted in the pending queue
                                        if (driveError == null) {
                                            for (n in app.localStore.loadNotes().filter { !it.archived && it.driveFileId.isNullOrBlank() && it.id !in attempted }) {
                                                when (val res = app.driveBackup.backupNotePdf(n)) {
                                                    is DriveBackupManager.UploadResult.Success -> pdfCount++
                                                    is DriveBackupManager.UploadResult.NeedsAuth -> {
                                                        driveError = res.message
                                                        break
                                                    }
                                                    is DriveBackupManager.UploadResult.Failed -> driveError = res.message
                                                }
                                            }
                                        }
                                    }
                                    reloadLocal()
                                    val driveSummary = when {
                                        driveError != null -> "Drive: $driveError"
                                        driveConnected -> "$pdfCount PDF(s) saved to Drive ✓"
                                        else -> "Drive not connected"
                                    }
                                    syncMessage = fsRes.fold(
                                        onSuccess = { (pulled, pushed) -> "Cloud synced ($pulled↓ $pushed↑) · $driveSummary" },
                                        onFailure = { err -> "Cloud sync error: ${err.localizedMessage ?: "Sync error"} · $driveSummary" },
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

    override fun onResume() {
        super.onResume()
        HighRefreshRate.requestWindowMode(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) HighRefreshRate.requestWindowMode(this)
        // A dialog or another app may have brought them back.
        if (hasFocus && systemBarsHidden) applySystemBars()
    }

    internal fun hideSystemBars(hide: Boolean) {
        if (hide == systemBarsHidden) return
        systemBarsHidden = hide
        applySystemBars()
    }

    private fun applySystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (systemBarsHidden) {
            // A swipe from the edge, as a resting hand makes one, only shows them for a moment. It takes a second one to leave the app.
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
