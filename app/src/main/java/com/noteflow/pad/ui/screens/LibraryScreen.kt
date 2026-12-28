package com.noteflow.pad.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.data.LocalStore
import com.noteflow.pad.data.Profile
import com.noteflow.pad.engine.PageRenderer
import com.noteflow.pad.model.AppThemeMode
import com.noteflow.pad.model.DriveSyncStatus
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookCoverIcon
import com.noteflow.pad.model.NotebookCoverStyle
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.ui.components.FittedText
import com.noteflow.pad.ui.components.InkButton
import com.noteflow.pad.ui.components.InkButtonStyle
import com.noteflow.pad.ui.components.LinenIcons
import com.noteflow.pad.ui.components.NotebookCoverDialog
import com.noteflow.pad.ui.components.NotebookCoverGraphic
import com.noteflow.pad.ui.components.PaperDialog
import com.noteflow.pad.ui.components.ProfilePicture
import com.noteflow.pad.ui.components.Segment
import com.noteflow.pad.ui.components.Segments
import com.noteflow.pad.ui.components.choice
import com.noteflow.pad.ui.theme.LinenCategoryPill
import com.noteflow.pad.ui.theme.LinenLogoBadge
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.PaperTheme
import com.noteflow.pad.ui.theme.inkShadow
import com.noteflow.pad.ui.theme.outlinedPaper
import com.noteflow.pad.ui.theme.paperSheet
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class LibrarySection(val title: String, val action: String) {
    ALL("All", "Quick Note"),
    NOTEBOOKS("Notebooks", "New Notebook"),
    SINGLE_PAGES("Single-page notes", "New Note"),
    CANVASES("Drawing Canvas", "New Canvas"),
}

@Composable
fun LibraryScreen(
    localStore: LocalStore,
    profile: Profile,
    onOpenProfiles: () -> Unit,
    notebooks: List<NotebookMeta>,
    notes: List<NoteMeta>,
    section: LibrarySection,
    userLabel: String,
    isSignedIn: Boolean,
    driveConnected: Boolean,
    syncing: Boolean,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    convertsAsIWrite: Boolean,
    onConvertsAsIWriteChange: (Boolean) -> Unit,
    onSectionChange: (LibrarySection) -> Unit,
    onOpenNote: (NoteMeta) -> Unit,
    onOpenNotebook: (NotebookMeta) -> Unit,
    onCreateDocument: (NoteMeta) -> Unit,
    onSaveNotebook: (nb: NotebookMeta, newCoverPhotoBase64: String?, removeCoverPhoto: Boolean) -> Unit,
    onDeleteNotebook: (NotebookMeta) -> Unit,
    onPickCoverPhoto: ((String, Int, Int) -> Unit) -> Unit,
    onDeleteNote: (NoteMeta) -> Unit,
    onOpenSyncDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var search by remember(section) { mutableStateOf("") }
    val allListState = rememberLazyListState()
    val notebooksGridState = rememberLazyGridState()
    val singleGridState = rememberLazyGridState()
    val canvasGridState = rememberLazyGridState()
    val bookRowState = rememberLazyListState()
    val singleRowState = rememberLazyListState()
    val canvasRowState = rememberLazyListState()
    val extraRowState = rememberLazyListState()
    var showCreateNote by remember { mutableStateOf(false) }
    var showCreateCanvas by remember { mutableStateOf(false) }
    var editingNotebook by remember { mutableStateOf<NotebookMeta?>(null) }
    var showNotebookDialog by remember { mutableStateOf(false) }
    var showAccountOverflow by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<NoteMeta?>(null) }
    var deleteNotebookCandidate by remember { mutableStateOf<NotebookMeta?>(null) }

    val activeBooks = remember(notebooks, search) {
        notebooks.filter { !it.archived }
            .filter {
                search.isBlank() || it.title.contains(search, ignoreCase = true)
            }
    }

    val singlePageNotes = remember(notes, search) {
        notes.filter { !it.archived && it.notebookId == null && it.singlePageNote }
            .filter {
                search.isBlank() ||
                    it.title.contains(search, ignoreCase = true) ||
                    it.previewText.contains(search, ignoreCase = true)
            }
            .sortedByDescending { it.updatedAt }
    }

    val canvasNotes = remember(notes, search) {
        notes.filter { !it.archived && it.notebookId == null && !it.singlePageNote }
            .filter {
                search.isBlank() ||
                    it.title.contains(search, ignoreCase = true) ||
                    it.previewText.contains(search, ignoreCase = true)
            }
            .sortedByDescending { it.updatedAt }
    }

    // Preserve visibility of any extra non-primary notes inside a book (legacy multi-note safety net)
    val extraBookNotes = remember(notes, notebooks, search) {
        val activeBookIds = notebooks.filter { !it.archived }.map { it.id }.toSet()
        val extras = mutableListOf<NoteMeta>()
        activeBookIds.forEach { bId ->
            val group = notes.filter { !it.archived && it.notebookId == bId }.sortedByDescending { it.updatedAt }
            if (group.size > 1) extras.addAll(group.drop(1))
        }
        extras.filter {
            search.isBlank() ||
                it.title.contains(search, ignoreCase = true) ||
                it.previewText.contains(search, ignoreCase = true)
        }.sortedByDescending { it.updatedAt }
    }

    fun createQuickNoteNow() {
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(now))
        onCreateDocument(
            NoteMeta(
                title = "Quick Note · $stamp",
                paperTemplate = PaperTemplate.LINED.id,
                paperColor = PaperColor.WHITE.id,
                singlePageNote = true,
                autoBeautify = convertsAsIWrite,
                createdAt = now,
                updatedAt = now,
            )
        )
    }

    fun createInSection() {
        when (section) {
            LibrarySection.ALL -> createQuickNoteNow()
            LibrarySection.NOTEBOOKS -> {
                editingNotebook = null
                showNotebookDialog = true
            }
            LibrarySection.SINGLE_PAGES -> showCreateNote = true
            LibrarySection.CANVASES -> showCreateCanvas = true
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(NoteFlowColors.CanvasBlack),
    ) {
        val wideTablet = maxWidth >= 734.dp
        // Nothing is drawn around a quiet button, so its words line up with the cards.
        val toTheMargin = if (wideTablet) Modifier.offset(x = 16.dp) else Modifier
        // With a large system font, a name wider than this would leave too little room for the search.
        val nameRoom = maxWidth * 0.27f
        // A very narrow window has no room for icons in the buttons of the header, or for two buttons. The list has both too.
        val buttonIcons = maxWidth >= 454.dp
        val bothButtons = maxWidth >= 360.dp
        val profileName = maxWidth >= 1000.dp
        val rowNoteCardWidth = minOf(256.dp, (maxWidth - 64.dp).coerceAtLeast(180.dp))
        val noteRowColumns = ((maxWidth - 48.dp + 16.dp) / (236.dp + 16.dp)).toInt().coerceAtLeast(1)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = showAccountOverflow,
                ) { showAccountOverflow = false },
        ) {
            val isDark = NoteFlowColors.isDark
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NoteFlowColors.ToolbarDark)
                    .padding(horizontal = if (wideTablet) 24.dp else 14.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // One line: where the whole name does not fit, only the logo is there, and that only as a whole too.
                FlowRow(
                    modifier = if (wideTablet) Modifier.widthIn(max = nameRoom) else Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                    maxLines = 1,
                ) {
                    LinenLogoBadge(size = 40.dp, modifier = Modifier.wholeOrNot())
                    Text(
                        text = "linen anime",
                        color = NoteFlowColors.TextPrimary,
                        fontFamily = NoteFlowFonts.Title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
                        lineHeight = 32.sp,
                        letterSpacing = (-0.5).sp,
                        maxLines = 1,
                    )
                }

                ProfileButton(profile, showName = profileName, onClick = onOpenProfiles)

                if (wideTablet) {
                    // In portrait it gives way a little, so that the name and the buttons fit.
                    SearchField(
                        value = search,
                        onValueChange = { search = it },
                        hint = "Search...",
                        height = 44.dp,
                        modifier = Modifier.weight(1f).wrapContentWidth(Alignment.End).width(214.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .card(12.dp)
                        .clickable {
                            onThemeModeChange(if (isDark) AppThemeMode.LIGHT else AppThemeMode.DARK)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isDark) LinenIcons.Sun else LinenIcons.Moon,
                        contentDescription = if (isDark) "Switch to Light theme" else "Switch to Dark theme",
                        tint = NoteFlowColors.TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }

                if (bothButtons && (section == LibrarySection.ALL || section == LibrarySection.SINGLE_PAGES)) {
                    InkButton(
                        label = if (section == LibrarySection.ALL) "New Note" else "Quick Note",
                        onClick = {
                            if (section == LibrarySection.ALL) showCreateNote = true else createQuickNoteNow()
                        },
                        modifier = Modifier.inkShadow(NoteFlowColors.ShadowColor, 12.dp),
                        style = InkButtonStyle.OUTLINED,
                        icon = when {
                            !buttonIcons -> null
                            section == LibrarySection.ALL -> LinenIcons.Note
                            else -> LinenIcons.Quick
                        },
                        height = 44.dp,
                    )
                }

                InkButton(
                    label = section.action,
                    onClick = { createInSection() },
                    modifier = Modifier.inkShadow(NoteFlowColors.ShadowColor, 12.dp),
                    icon = when {
                        !buttonIcons -> null
                        section == LibrarySection.ALL -> LinenIcons.Quick
                        else -> LinenIcons.Plus
                    },
                    height = 44.dp,
                )
            }

            HorizontalDivider(thickness = 2.dp, color = NoteFlowColors.CardBorder)

            if (!wideTablet) {
                SearchField(
                    value = search,
                    onValueChange = { search = it },
                    hint = "Search notes & notebooks...",
                    height = 56.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .padding(horizontal = if (wideTablet) 24.dp else 10.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibrarySection.entries.forEach { tab ->
                    val active = section == tab
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .choice(active, cornerRadius = 12.dp)
                            .selectable(selected = active, role = Role.Tab, onClick = {
                                if (tab != section) {
                                    allListState.requestScrollToItem(0)
                                    notebooksGridState.requestScrollToItem(0)
                                    singleGridState.requestScrollToItem(0)
                                    canvasGridState.requestScrollToItem(0)
                                    onSectionChange(tab)
                                }
                            })
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val color = if (active) NoteFlowColors.TextPrimary else NoteFlowColors.TextSecondary
                        if (wideTablet) {
                            val icon = when (tab) {
                                LibrarySection.ALL -> LinenIcons.Pages
                                LibrarySection.NOTEBOOKS -> LinenIcons.Notebook
                                LibrarySection.SINGLE_PAGES -> LinenIcons.Note
                                LibrarySection.CANVASES -> LinenIcons.Drawing
                            }
                            Icon(icon, null, modifier = Modifier.size(18.dp), tint = color)
                            Spacer(Modifier.width(7.dp))
                        }
                        FittedText(
                            tab.title,
                            color = color,
                            fontSize = if (wideTablet) 14.sp else 11.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            lineHeight = 18.sp,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (section == LibrarySection.ALL) {
                // Homescreen "All" tab: every section scrolls horizontally side-by-side.
                LazyColumn(
                    state = allListState,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    item(key = "books_section") {
                        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                            Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                                SectionHeader("Notebooks", "BOOK", activeBooks.size, line = false) {
                                    InkButton(
                                        "New Notebook",
                                        onClick = {
                                            editingNotebook = null
                                            showNotebookDialog = true
                                        },
                                        modifier = toTheMargin,
                                        style = InkButtonStyle.QUIET,
                                        icon = LinenIcons.Plus,
                                        height = 44.dp,
                                    )
                                }
                            }
                            if (activeBooks.isNotEmpty()) {
                                Text(
                                    text = "Long-press or tap pencil to customize cover",
                                    color = NoteFlowColors.TextMuted,
                                    fontFamily = NoteFlowFonts.Body,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 12.dp),
                                )
                                LazyRow(
                                    state = bookRowState,
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    items(activeBooks, key = { it.id }) { nb ->
                                        NotebookCoverTile(
                                            localStore = localStore,
                                            nb = nb,
                                            notes = notes,
                                            onOpen = {
                                                showAccountOverflow = false
                                                onOpenNotebook(nb)
                                            },
                                            onCustomize = {
                                                showAccountOverflow = false
                                                editingNotebook = nb
                                                showNotebookDialog = true
                                            },
                                            modifier = Modifier.width(142.dp),
                                        )
                                    }
                                }
                            } else {
                                Spacer(Modifier.height(10.dp))
                                Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                                    EmptyCard(
                                        icon = LinenIcons.Notebook,
                                        title = if (search.isNotBlank()) "No matching notebooks" else "No notebooks yet",
                                        text = "Tap here or New Notebook to start a multi-page notebook",
                                        onClick = {
                                            editingNotebook = null
                                            showNotebookDialog = true
                                        },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "single_notes_header") {
                        Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                            SectionHeader("Single-page notes", "NOTE", singlePageNotes.size) {
                                Row(modifier = toTheMargin, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    InkButton("Quick Note", onClick = { createQuickNoteNow() }, style = InkButtonStyle.QUIET, icon = LinenIcons.Quick, height = 44.dp)
                                    InkButton("New Note", onClick = { showCreateNote = true }, style = InkButtonStyle.QUIET, icon = LinenIcons.Note, height = 44.dp)
                                }
                            }
                        }
                    }

                    if (singlePageNotes.isEmpty()) {
                        item(key = "empty_single_all") {
                            Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                                EmptyCard(
                                    icon = LinenIcons.Note,
                                    title = if (search.isNotBlank()) "No matching single-page notes" else "No single-page notes yet",
                                    text = "Tap here or Quick Note to jot a standalone sheet on the go with your stylus",
                                    onClick = { createQuickNoteNow() },
                                )
                            }
                        }
                    } else {
                        item(key = "single_notes_row") {
                            LazyRow(
                                state = singleRowState,
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                items(singlePageNotes, key = { "sp_${it.id}" }) { note ->
                                    NoteCard(
                                        localStore = localStore,
                                        note = note,
                                        onOpen = {
                                            showAccountOverflow = false
                                            onOpenNote(note)
                                        },
                                        onDelete = { deleteCandidate = note },
                                        modifier = Modifier.width(rowNoteCardWidth),
                                    )
                                }
                            }
                        }
                    }

                    item(key = "canvas_header_all") {
                        Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                            SectionHeader("Drawing Canvas", "CANVAS", canvasNotes.size) {
                                InkButton("New Canvas", onClick = { showCreateCanvas = true }, modifier = toTheMargin, style = InkButtonStyle.QUIET, icon = LinenIcons.Plus, height = 44.dp)
                            }
                        }
                    }

                    if (canvasNotes.isNotEmpty()) {
                        item(key = "canvas_row_all") {
                            LazyRow(
                                state = canvasRowState,
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                items(canvasNotes, key = { "cv_${it.id}" }) { note ->
                                    NoteCard(
                                        localStore = localStore,
                                        note = note,
                                        onOpen = {
                                            showAccountOverflow = false
                                            onOpenNote(note)
                                        },
                                        onDelete = { deleteCandidate = note },
                                        modifier = Modifier.width(rowNoteCardWidth),
                                    )
                                }
                            }
                        }
                    } else if (search.isBlank()) {
                        item(key = "empty_canvas_all") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp)
                                    .card()
                                    .clickable { showCreateCanvas = true }
                                    .padding(vertical = 22.dp, horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FramedIcon(LinenIcons.Drawing)
                                Column(modifier = Modifier.weight(1f, fill = false)) {
                                    Text("Sketch freely on a Drawing Canvas", color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Title, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp)
                                    Text("Tap here for a clean single-page sheet without Auto-Beautify", color = NoteFlowColors.TextSecondary, fontFamily = NoteFlowFonts.Body, fontSize = 13.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                    }

                    if (extraBookNotes.isNotEmpty()) {
                        item(key = "extra_notes_header") {
                            Box(modifier = Modifier.padding(horizontal = 24.dp)) {
                                SectionHeader("Other Saved Notes", "NOTEPAD", extraBookNotes.size)
                            }
                        }
                        item(key = "extra_notes_row") {
                            LazyRow(
                                state = extraRowState,
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                items(extraBookNotes, key = { "extra_${it.id}" }) { note ->
                                    NoteCard(
                                        localStore = localStore,
                                        note = note,
                                        onOpen = {
                                            showAccountOverflow = false
                                            onOpenNote(note)
                                        },
                                        onDelete = { deleteCandidate = note },
                                        modifier = Modifier.width(rowNoteCardWidth),
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (section == LibrarySection.NOTEBOOKS) {
                // Dedicated Notebooks tab: vertical scrolling grid with New Notebook pinned on the title line.
                LazyVerticalGrid(
                    state = notebooksGridState,
                    columns = GridCells.Adaptive(minSize = 152.dp),
                    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 92.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "books_header") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            SectionHeader("Notebooks", "BOOK", activeBooks.size, line = false) {
                                InkButton(
                                    "New Notebook",
                                    onClick = {
                                        editingNotebook = null
                                        showNotebookDialog = true
                                    },
                                    modifier = toTheMargin,
                                    style = InkButtonStyle.QUIET,
                                    icon = LinenIcons.Plus,
                                    height = 44.dp,
                                )
                            }
                            if (activeBooks.isNotEmpty()) {
                                Text(
                                    text = "Long-press or tap pencil to customize cover",
                                    color = NoteFlowColors.TextMuted,
                                    fontFamily = NoteFlowFonts.Body,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                    if (activeBooks.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "empty_books") {
                            EmptyCard(
                                icon = LinenIcons.Notebook,
                                title = if (search.isNotBlank()) "No matching notebooks" else "Start a notebook",
                                text = "Keep multi-page notes together under a custom cover.",
                                onClick = { createInSection() },
                            ) {
                                InkButton(section.action, onClick = { createInSection() }, height = 44.dp)
                            }
                        }
                    } else {
                        items(activeBooks, key = { it.id }) { nb ->
                            NotebookCoverTile(
                                localStore = localStore,
                                nb = nb,
                                notes = notes,
                                onOpen = {
                                    showAccountOverflow = false
                                    onOpenNotebook(nb)
                                },
                                onCustomize = {
                                    showAccountOverflow = false
                                    editingNotebook = nb
                                    showNotebookDialog = true
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (extraBookNotes.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "extra_notes_header") {
                            SectionHeader("Other Saved Notes", "NOTEPAD", extraBookNotes.size)
                        }
                        item(span = { GridItemSpan(maxLineSpan) }, key = "extra_notes_grid") {
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                extraBookNotes.chunked(noteRowColumns).forEach { rowNotes ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    ) {
                                        rowNotes.forEach { note ->
                                            NoteCard(
                                                localStore = localStore,
                                                note = note,
                                                onOpen = {
                                                    showAccountOverflow = false
                                                    onOpenNote(note)
                                                },
                                                onDelete = { deleteCandidate = note },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(noteRowColumns - rowNotes.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Dedicated Single-page notes & Drawing Canvas tabs: vertical scrolling grid with create buttons on the title line.
                val writing = section == LibrarySection.SINGLE_PAGES
                val visibleSheets = if (writing) singlePageNotes else canvasNotes
                LazyVerticalGrid(
                    state = if (writing) singleGridState else canvasGridState,
                    columns = GridCells.Adaptive(minSize = 236.dp),
                    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 92.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "header_${section.name}") {
                        if (writing) {
                            SectionHeader("Single-page notes", "NOTE", visibleSheets.size, line = false) {
                                Row(modifier = toTheMargin, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    InkButton("Quick Note", onClick = { createQuickNoteNow() }, style = InkButtonStyle.QUIET, icon = LinenIcons.Quick, height = 44.dp)
                                    InkButton("New Note", onClick = { showCreateNote = true }, style = InkButtonStyle.QUIET, icon = LinenIcons.Note, height = 44.dp)
                                }
                            }
                        } else {
                            SectionHeader("Drawing Canvas", "CANVAS", visibleSheets.size, line = false) {
                                InkButton("New Canvas", onClick = { showCreateCanvas = true }, modifier = toTheMargin, style = InkButtonStyle.QUIET, icon = LinenIcons.Plus, height = 44.dp)
                            }
                        }
                    }
                    if (visibleSheets.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "empty_${section.name}") {
                            EmptyCard(
                                icon = if (writing) LinenIcons.Note else LinenIcons.Drawing,
                                title = when {
                                    search.isNotBlank() -> "No matches"
                                    writing -> "Start a single-page note"
                                    else -> "Start a drawing"
                                },
                                text = when {
                                    !writing -> "Sketch freely on a blank canvas."
                                    convertsAsIWrite -> "Write on one sheet with your stylus. It turns into neat text when you pause."
                                    else -> "Write on one sheet with your stylus."
                                },
                                onClick = { createInSection() },
                            ) {
                                if (writing) {
                                    InkButton("Quick Note", onClick = { createQuickNoteNow() }, style = InkButtonStyle.OUTLINED, icon = LinenIcons.Quick, height = 44.dp)
                                }
                                InkButton(section.action, onClick = { createInSection() }, height = 44.dp)
                            }
                        }
                    } else {
                        items(visibleSheets, key = { it.id }) { note ->
                            NoteCard(
                                localStore = localStore,
                                note = note,
                                onOpen = {
                                    showAccountOverflow = false
                                    onOpenNote(note)
                                },
                                onDelete = { deleteCandidate = note },
                            )
                        }
                    }
                }
            }
        }

        // The account button and its sheet float over the notes.
        PaperTheme {
            val statusDotColor = when {
                isSignedIn && driveConnected -> NoteFlowColors.AccentGreen
                isSignedIn -> NoteFlowColors.AccentBlue
                else -> NoteFlowColors.AccentAmber
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 20.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AnimatedVisibility(
                    visible = showAccountOverflow,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Surface(
                        modifier = Modifier
                            .width(276.dp)
                            .paperSheet(18.dp),
                        color = Color.Transparent,
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(
                                    imageVector = when {
                                        syncing -> LinenIcons.CloudSync
                                        isSignedIn && driveConnected -> LinenIcons.CloudDone
                                        isSignedIn -> LinenIcons.File
                                        else -> LinenIcons.CloudOff
                                    },
                                    contentDescription = null,
                                    tint = statusDotColor,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isSignedIn) "Cloud Connected" else "Offline Mode",
                                        color = NoteFlowColors.TextPrimary,
                                        fontFamily = NoteFlowFonts.Title,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp,
                                        lineHeight = 23.sp,
                                    )
                                    Text(
                                        text = userLabel,
                                        color = NoteFlowColors.TextSecondary,
                                        fontFamily = NoteFlowFonts.Body,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Text(
                                text = if (driveConnected) "Google Drive PDF auto-backup: ON"
                                else "Drive PDF backup not connected",
                                color = if (driveConnected) NoteFlowColors.AccentGreen else NoteFlowColors.TextMuted,
                                fontFamily = NoteFlowFonts.Body,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                            )
                            Segments {
                                AppThemeMode.entries.forEach { mode ->
                                    Segment(mode.label, selected = mode == themeMode) { onThemeModeChange(mode) }
                                }
                            }
                            InkButton(
                                label = if (isSignedIn) "Manage Cloud & Drive PDF" else "Sign In / Connect Drive",
                                onClick = {
                                    showAccountOverflow = false
                                    onOpenSyncDialog()
                                },
                                modifier = Modifier.fillMaxWidth(),
                                height = 44.dp,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .paperSheet(23.dp)
                        .clickable { showAccountOverflow = !showAccountOverflow },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = LinenIcons.Person,
                        contentDescription = "Account & Cloud Sync",
                        tint = NoteFlowColors.TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(10.dp)
                            .background(statusDotColor, CircleShape)
                            .border(1.5.dp, NoteFlowColors.CardBorder, CircleShape),
                    )
                }
            }
        }
    }

    if (showCreateNote) {
        CreateNoteDialog(
            notebookTitle = null,
            defaultPaperColor = PaperColor.WHITE,
            defaultPaperTemplate = PaperTemplate.LINED,
            isDrawingCanvas = false,
            convertsAsIWrite = convertsAsIWrite,
            onDismiss = { showCreateNote = false },
            onCreate = { title, template, color, autoBeautify ->
                showCreateNote = false
                if (autoBeautify != convertsAsIWrite) onConvertsAsIWriteChange(autoBeautify)
                onCreateDocument(
                    NoteMeta(
                        title = title,
                        paperTemplate = template.id,
                        paperColor = color.id,
                        singlePageNote = true,
                        autoBeautify = autoBeautify,
                    )
                )
            },
        )
    }

    if (showCreateCanvas) {
        CreateNoteDialog(
            notebookTitle = null,
            defaultPaperColor = PaperColor.WHITE,
            defaultPaperTemplate = PaperTemplate.BLANK,
            isDrawingCanvas = true,
            onDismiss = { showCreateCanvas = false },
            onCreate = { title, template, color, _ ->
                showCreateCanvas = false
                onCreateDocument(
                    NoteMeta(
                        title = title,
                        paperTemplate = template.id,
                        paperColor = color.id,
                        autoBeautify = false,
                    )
                )
            },
        )
    }

    if (showNotebookDialog) {
        val currentCoverPhoto by produceState<Bitmap?>(null, editingNotebook?.id, editingNotebook?.updatedAt) {
            value = editingNotebook?.id?.let { id ->
                withContext(Dispatchers.IO) { localStore.loadNotebookCoverBitmap(id) }
            }
        }
        NotebookCoverDialog(
            existing = editingNotebook,
            existingCoverPhoto = currentCoverPhoto,
            onPickCoverPhoto = onPickCoverPhoto,
            onDismiss = { showNotebookDialog = false },
            onDelete = editingNotebook?.let { target ->
                {
                    showNotebookDialog = false
                    deleteNotebookCandidate = target
                }
            },
            onSave = { title, colorHex, coverStyle, coverIcon, paperColor, paperTemplate, newPhotoB64, removePhoto ->
                showNotebookDialog = false
                val now = System.currentTimeMillis()
                val base = editingNotebook
                val saved = if (base != null) {
                    base.copy(
                        title = title,
                        colorHex = colorHex,
                        coverStyle = coverStyle.id,
                        coverIcon = coverIcon.id,
                        paperColor = paperColor.id,
                        paperTemplate = paperTemplate.id,
                        updatedAt = now,
                    )
                } else {
                    NotebookMeta(
                        title = title,
                        colorHex = colorHex,
                        coverStyle = coverStyle.id,
                        coverIcon = coverIcon.id,
                        paperColor = paperColor.id,
                        paperTemplate = paperTemplate.id,
                        createdAt = now,
                        updatedAt = now,
                    )
                }
                onSaveNotebook(saved, newPhotoB64, removePhoto)
                if (base == null) {
                    search = ""
                    allListState.requestScrollToItem(0)
                    notebooksGridState.requestScrollToItem(0)
                    bookRowState.requestScrollToItem(0)
                }
            },
        )
    }

    deleteNotebookCandidate?.let { target ->
        val targetNotes = notes.filter { !it.archived && it.notebookId == target.id }
        val totalPages = targetNotes.sumOf { it.pageCount }.coerceAtLeast(targetNotes.size)
        val message = when (targetNotes.size) {
            0 -> "\"${target.title}\" and its cover will be removed from this tablet and archived in Firebase."
            1 -> "\"${target.title}\" and its ${if (totalPages == 1) "1 page" else "$totalPages pages"} will be removed from this tablet, archived in Firebase, and moved to Google Drive Trash if backed up."
            else -> "\"${target.title}\" and its ${targetNotes.size} notes ($totalPages pages) will be removed from this tablet, archived in Firebase, and moved to Google Drive Trash if backed up."
        }
        PaperDialog(
            title = "Delete notebook?",
            onDismiss = { deleteNotebookCandidate = null },
            confirm = {
                InkButton(
                    "Delete",
                    onClick = {
                        deleteNotebookCandidate = null
                        onDeleteNotebook(target)
                    },
                    style = InkButtonStyle.DANGER,
                )
            },
            dismiss = { InkButton("Cancel", onClick = { deleteNotebookCandidate = null }, style = InkButtonStyle.QUIET) },
        ) {
            Text(
                message,
                color = NoteFlowColors.TextSecondary,
                fontFamily = NoteFlowFonts.Body,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }
    }

    deleteCandidate?.let { target ->
        PaperDialog(
            title = "Delete note?",
            onDismiss = { deleteCandidate = null },
            confirm = {
                InkButton(
                    "Delete",
                    onClick = {
                        deleteCandidate = null
                        onDeleteNote(target)
                    },
                    style = InkButtonStyle.DANGER,
                )
            },
            dismiss = { InkButton("Cancel", onClick = { deleteCandidate = null }, style = InkButtonStyle.QUIET) },
        ) {
            Text(
                "\"${target.title}\" will be removed from this tablet, archived in Firebase, and moved to Google Drive Trash if backed up.",
                color = NoteFlowColors.TextSecondary,
                fontFamily = NoteFlowFonts.Body,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }
    }
}

/** A sheet that follows light and dark: cards, and the controls in the header. */
@Composable
private fun Modifier.card(cornerRadius: Dp = 16.dp, outline: Color = NoteFlowColors.CardBorder): Modifier =
    paperSheet(cornerRadius, NoteFlowColors.CardBg, outline)

/** Shows whose notes these are, and opens the page to switch or add a profile. */
@Composable
private fun ProfileButton(profile: Profile, showName: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .height(44.dp)
            .then(if (showName) Modifier.card(12.dp) else Modifier.clip(RoundedCornerShape(11.dp)))
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = "Profile ${profile.name}, switch or add"
                role = Role.Button
            }
            .padding(horizontal = if (showName) 6.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProfilePicture(profile.face, size = if (showName) 32.dp else 44.dp, line = if (showName) 1.5.dp else 2.dp)
        if (showName) {
            Text(
                profile.name,
                color = NoteFlowColors.TextPrimary,
                fontFamily = NoteFlowFonts.Body,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp),
            )
            Icon(LinenIcons.ChevronDown, null, tint = NoteFlowColors.TextSecondary, modifier = Modifier.padding(end = 4.dp).size(16.dp))
        }
    }
}

/** A search field with round ends. The outline turns cocoa while it is in use. */
@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit, hint: String, height: Dp, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val style = LocalTextStyle.current.copy(
        color = NoteFlowColors.TextPrimary,
        fontFamily = NoteFlowFonts.Body,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .height(height)
            .card(height / 2, outline = if (focused) NoteFlowColors.AccentBlue else NoteFlowColors.CardBorder),
        textStyle = style,
        singleLine = true,
        interactionSource = interaction,
        cursorBrush = SolidColor(NoteFlowColors.AccentBlue),
        decorationBox = { input ->
            Row(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(LinenIcons.Search, null, tint = NoteFlowColors.TextSecondary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(hint, color = NoteFlowColors.TextSecondary, maxLines = 1, style = style)
                    input()
                }
            }
        },
    )
}

/** The name of a part of the library, and what can be done there. In a narrow window that goes below the name. */
@Composable
private fun SectionHeader(title: String, tag: String, count: Int? = null, line: Boolean = true, actions: @Composable () -> Unit = {}) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (line) {
            HorizontalDivider(modifier = Modifier.padding(top = 8.dp, bottom = 12.dp), thickness = 1.5.dp, color = NoteFlowColors.Divider)
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = title,
                    color = NoteFlowColors.TextPrimary,
                    fontFamily = NoteFlowFonts.Title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    lineHeight = 28.sp,
                )
                LinenCategoryPill(tag)
                if (count != null) {
                    Text(
                        text = "$count",
                        color = NoteFlowColors.TextMuted,
                        fontFamily = NoteFlowFonts.Label,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                    )
                }
            }
            actions()
        }
    }
}

/** An icon in a small frame, where something new can be started. */
@Composable
private fun FramedIcon(icon: ImageVector) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(42.dp)
            .background(NoteFlowColors.CanvasBlack, shape)
            .border(1.5.dp, NoteFlowColors.CardBorder, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(20.dp))
    }
}

/** Stands where notes will be. */
@Composable
private fun EmptyCard(
    icon: ImageVector,
    title: String,
    text: String,
    onClick: () -> Unit,
    buttons: @Composable (RowScope.() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .card()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FramedIcon(icon)
        Text(
            title,
            color = NoteFlowColors.TextPrimary,
            fontFamily = NoteFlowFonts.Title,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 25.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
        )
        Text(
            text,
            color = NoteFlowColors.TextSecondary,
            fontFamily = NoteFlowFonts.Body,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        if (buttons != null) {
            Row(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), content = buttons)
        }
    }
}

@Composable
private fun NotebookCoverTile(
    localStore: LocalStore,
    nb: NotebookMeta,
    notes: List<NoteMeta>,
    onOpen: () -> Unit,
    onCustomize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val nbNotes = notes.filter { !it.archived && it.notebookId == nb.id }
    val totalPages = nbNotes.sumOf { it.pageCount }.coerceAtLeast(1)
    val countLabel = if (nbNotes.isEmpty()) "1 page" else "$totalPages page${if (totalPages == 1) "" else "s"}"
    val coverPhoto by produceState<Bitmap?>(null, nb.id, nb.updatedAt) {
        value = withContext(Dispatchers.IO) { localStore.loadNotebookCoverBitmap(nb.id) }
    }
    Box(modifier = modifier) {
        NotebookCoverGraphic(
            title = nb.title,
            colorHex = nb.colorHex,
            coverStyle = NotebookCoverStyle.fromId(nb.coverStyle),
            coverIcon = NotebookCoverIcon.fromId(nb.coverIcon),
            paperColor = PaperColor.fromId(nb.paperColor),
            paperTemplate = PaperTemplate.fromId(nb.paperTemplate),
            coverPhoto = coverPhoto,
            noteCountLabel = countLabel,
            selected = false,
            onClick = onOpen,
            onLongClick = onCustomize,
            modifier = Modifier.fillMaxWidth(),
        )
        // The circle is small, but there is room around it to tap.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 1.dp, end = 7.dp)
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onCustomize),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .outlinedPaper(NoteFlowColors.CardBg, NoteFlowColors.CardBorder, 15.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(LinenIcons.Edit, "Customize cover", tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

private object LibraryThumbCache {
    private val memory = LruCache<String, Bitmap>(48)

    private fun safeName(key: String): String =
        key.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    fun getMemory(key: String): Bitmap? =
        memory.get(key)?.takeIf { !it.isRecycled }

    fun loadOrRender(context: Context, localStore: LocalStore, note: NoteMeta, key: String): Bitmap? {
        getMemory(key)?.let { return it }
        val thumbsDir = File(context.cacheDir, "thumbs").apply { mkdirs() }
        val fileName = "${safeName(key)}.png"
        val file = File(thumbsDir, fileName)
        if (file.exists()) {
            val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            if (decoded != null) {
                memory.put(key, decoded)
                return decoded
            }
        }
        val rendered = runCatching {
            val firstPage = localStore.loadFirstPageForPreview(note.id, note.paperTemplate, note.paperColor)
            PageRenderer.renderThumbnail(
                context = context,
                page = firstPage,
                aspectRatio = firstPage.effectiveAspectRatio(note.aspectRatio),
            )
        }.getOrNull() ?: return null
        memory.put(key, rendered)
        runCatching {
            val prefix = "${safeName(note.id)}_"
            thumbsDir.listFiles()?.forEach { old ->
                if (old.name.startsWith(prefix) && old.name != fileName) old.delete()
            }
            val tmp = File(thumbsDir, "$fileName.tmp")
            FileOutputStream(tmp).use { out -> rendered.compress(Bitmap.CompressFormat.PNG, 90, out) }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
        return rendered
    }
}

@Composable
private fun NoteCard(
    localStore: LocalStore,
    note: NoteMeta,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val thumbKey = "${note.id}_${note.updatedAt}_${note.paperColor}_${note.paperTemplate}_${note.aspectRatio}"
    var thumb by remember(thumbKey) { mutableStateOf(LibraryThumbCache.getMemory(thumbKey)) }
    val isCanvas = note.notebookId == null && !note.singlePageNote
    LaunchedEffect(thumbKey) {
        if (thumb == null) {
            thumb = withContext(Dispatchers.IO) {
                LibraryThumbCache.loadOrRender(context, localStore, note, thumbKey)
            }
        }
    }

    val dateStr = remember(note.updatedAt) {
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(note.updatedAt))
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .card()
            .clickable(onClick = onOpen),
        color = NoteFlowColors.CardBg,
    ) {
        Column {
            // Empty paper until the picture of the page is there
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.75f)
                    .background(Color(PaperColor.fromId(note.paperColor).bgArgb)),
            ) {
                thumb?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = note.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                val tag = @Composable {
                    LinenCategoryPill(
                        label = when {
                            note.singlePageNote -> "NOTE"
                            isCanvas -> "CANVAS"
                            else -> "NOTEPAD"
                        },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                    )
                }
                // On light paper only an ink outline can be seen, in the dark theme too.
                if (PaperColor.fromId(note.paperColor) == PaperColor.BLACK) tag() else PaperTheme(tag)

                val status = DriveSyncStatus.fromId(note.driveSyncStatus)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(NoteFlowColors.CardBg)
                        .border(1.5.dp, NoteFlowColors.CardBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (status == DriveSyncStatus.PENDING) LinenIcons.Clock else LinenIcons.Pdf,
                        contentDescription = null,
                        tint = when (status) {
                            DriveSyncStatus.SYNCED -> NoteFlowColors.AccentGreen
                            DriveSyncStatus.PENDING -> NoteFlowColors.AccentAmber
                            DriveSyncStatus.ERROR -> NoteFlowColors.DangerRed
                            else -> NoteFlowColors.TextPrimary
                        },
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (status == DriveSyncStatus.PENDING) "Sync" else "PDF",
                        color = if (status == DriveSyncStatus.SYNCED) NoteFlowColors.AccentGreen else NoteFlowColors.TextPrimary,
                        fontFamily = NoteFlowFonts.Label,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                    )
                }
            }

            HorizontalDivider(thickness = 1.5.dp, color = NoteFlowColors.CardBorder)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = note.title,
                        color = NoteFlowColors.TextPrimary,
                        fontFamily = NoteFlowFonts.Body,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.5.sp,
                        lineHeight = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            note.singlePageNote -> "$dateStr · Single page"
                            isCanvas && note.pageCount <= 1 -> "$dateStr · Canvas"
                            else -> "$dateStr · ${note.pageCount} pg"
                        },
                        color = NoteFlowColors.TextMuted,
                        fontFamily = NoteFlowFonts.Label,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!isCanvas && note.previewText.isNotBlank()) {
                        Text(
                            text = note.previewText,
                            color = NoteFlowColors.TextSecondary,
                            fontFamily = NoteFlowFonts.Body,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(44.dp)) {
                    Icon(LinenIcons.Delete, "Delete note", tint = NoteFlowColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Leaves something out where there is no room for all of it, instead of squeezing it. */
private fun Modifier.wholeOrNot() = layout { measurable, room ->
    val whole = measurable.measure(Constraints())
    if (whole.width > room.maxWidth) layout(0, 0) { } else layout(whole.width, whole.height) { whole.place(0, 0) }
}
