package com.noteflow.pad.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.data.LocalStore
import com.noteflow.pad.engine.PageRenderer
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.DriveSyncStatus
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookCoverIcon
import com.noteflow.pad.model.NotebookCoverStyle
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import androidx.compose.material3.MaterialTheme
import com.noteflow.pad.ui.components.NotebookCoverDialog
import com.noteflow.pad.ui.components.NotebookCoverGraphic
import com.noteflow.pad.ui.theme.LinenBrand
import com.noteflow.pad.ui.theme.LinenCategoryPill
import com.noteflow.pad.ui.theme.LinenLogoBadge
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.brutalistShadow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryScreen(
    localStore: LocalStore,
    notebooks: List<NotebookMeta>,
    notes: List<NoteMeta>,
    selectedNotebookId: String?,
    userLabel: String,
    isSignedIn: Boolean,
    driveConnected: Boolean,
    syncing: Boolean,
    onSelectNotebook: (String?) -> Unit,
    onOpenNote: (NoteMeta) -> Unit,
    onOpenNotebook: (NotebookMeta) -> Unit,
    onCreateNote: (title: String, template: PaperTemplate, color: PaperColor, autoBeautify: Boolean) -> Unit,
    onCreateCanvas: (title: String, template: PaperTemplate, color: PaperColor, autoBeautify: Boolean) -> Unit,
    onSaveNotebook: (nb: NotebookMeta, newCoverPhotoBase64: String?, removeCoverPhoto: Boolean) -> Unit,
    onPickCoverPhoto: ((String, Int, Int) -> Unit) -> Unit,
    onDeleteNote: (NoteMeta) -> Unit,
    onOpenSyncDialog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var search by remember { mutableStateOf("") }
    var showCreateCanvas by remember { mutableStateOf(false) }
    var editingNotebook by remember { mutableStateOf<NotebookMeta?>(null) }
    var showNotebookDialog by remember { mutableStateOf(false) }
    var showAccountOverflow by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<NoteMeta?>(null) }

    val activeBooks = remember(notebooks, search) {
        notebooks.filter { !it.archived }
            .filter {
                search.isBlank() || it.title.contains(search, ignoreCase = true)
            }
    }

    val canvasNotes = remember(notes, search) {
        notes.filter { !it.archived && it.notebookId == null }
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

    val selectedNotebook = notebooks.firstOrNull { it.id == selectedNotebookId }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(NoteFlowColors.CanvasBlack),
    ) {
        val wideTablet = maxWidth >= 680.dp

        // Full-width clean Home layout (no full-height side panel taking over the screen!)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    enabled = showAccountOverflow,
                ) { showAccountOverflow = false },
        ) {
            // === LINEN NEO-BRUTALIST HEADER BAR (Marigold Light / Night Charcoal Dark) ===
            val isDark = NoteFlowColors.isDark
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NoteFlowColors.ToolbarDark)
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    LinenLogoBadge(
                        size = 40.dp,
                        borderColor = if (isDark) LinenBrand.WarmPaper else LinenBrand.JetInk,
                    )
                    Text(
                        text = selectedNotebook?.title ?: "linen",
                        color = if (isDark) LinenBrand.WarmPaper else LinenBrand.JetInk,
                        fontFamily = NoteFlowFonts.Bricolage,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.9).sp,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (wideTablet) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = {
                                Text(
                                    "Search...",
                                    fontFamily = NoteFlowFonts.Inter,
                                    fontSize = 13.sp,
                                    color = NoteFlowColors.TextMuted,
                                )
                            },
                            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = NoteFlowColors.TextSecondary, modifier = Modifier.size(18.dp)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .width(214.dp)
                                .height(48.dp)
                                .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 2.5.dp, offsetY = 2.5.dp, cornerRadius = 14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = NoteFlowColors.CardBorder,
                                unfocusedBorderColor = NoteFlowColors.CardBorder,
                                focusedContainerColor = NoteFlowColors.CardBg,
                                unfocusedContainerColor = NoteFlowColors.CardBg,
                                focusedTextColor = NoteFlowColors.TextPrimary,
                                unfocusedTextColor = NoteFlowColors.TextPrimary,
                            ),
                        )
                    }

                    androidx.compose.material3.OutlinedButton(
                        onClick = { showCreateCanvas = true },
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(2.dp, NoteFlowColors.CardBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = NoteFlowColors.CardBg,
                            contentColor = NoteFlowColors.TextPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 11.dp),
                        modifier = Modifier.brutalistShadow(
                            color = NoteFlowColors.ShadowColor,
                            offsetX = 3.dp,
                            offsetY = 3.dp,
                            cornerRadius = 14.dp,
                        ),
                    ) {
                        Icon(Icons.Outlined.Draw, null, tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "New Canvas",
                            color = NoteFlowColors.TextPrimary,
                            fontFamily = NoteFlowFonts.Inter,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Button(
                        onClick = {
                            editingNotebook = null
                            showNotebookDialog = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(2.dp, LinenBrand.JetInk),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 11.dp),
                        modifier = Modifier.brutalistShadow(
                            color = if (isDark) LinenBrand.Vermilion else LinenBrand.JetInk,
                            offsetX = 3.dp,
                            offsetY = 3.dp,
                            cornerRadius = 14.dp,
                        ),
                    ) {
                        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "New Notebook",
                            fontFamily = NoteFlowFonts.Inter,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 2.dp, color = NoteFlowColors.CardBorder)

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 236.dp),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 92.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.weight(1f),
            ) {
                // === SECTION 1: NOTEBOOKS (customizable covers, stacked pages inside each notebook!) ===
                item(span = { GridItemSpan(maxLineSpan) }, key = "books_section") {
                    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Notebooks",
                                    color = NoteFlowColors.TextPrimary,
                                    fontFamily = NoteFlowFonts.Bricolage,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                LinenCategoryPill(
                                    label = "BOOK",
                                    backgroundColor = LinenBrand.Marigold,
                                    contentColor = LinenBrand.JetInk,
                                    borderColor = if (NoteFlowColors.isDark) LinenBrand.WarmPaper else LinenBrand.JetInk,
                                )
                                Text(
                                    text = "${activeBooks.size}",
                                    color = NoteFlowColors.TextMuted,
                                    fontFamily = NoteFlowFonts.JetBrainsMono,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Text(
                                text = "Long-press or tap pencil to customize cover",
                                color = NoteFlowColors.TextMuted,
                                fontFamily = NoteFlowFonts.JetBrainsMono,
                                fontSize = 10.5.sp,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            activeBooks.forEach { nb ->
                                val nbNotes = notes.filter { !it.archived && it.notebookId == nb.id }
                                val totalPages = nbNotes.sumOf { it.pageCount }.coerceAtLeast(1)
                                val countLabel = if (nbNotes.isEmpty()) "1 page" else "$totalPages page${if (totalPages == 1) "" else "s"}"
                                val coverPhoto = remember(nb.id, nb.updatedAt) {
                                    localStore.loadNotebookCoverBitmap(nb.id)
                                }
                                Box(modifier = Modifier.width(142.dp)) {
                                    NotebookCoverGraphic(
                                        title = nb.title,
                                        colorHex = nb.colorHex,
                                        coverStyle = NotebookCoverStyle.fromId(nb.coverStyle),
                                        coverIcon = NotebookCoverIcon.fromId(nb.coverIcon),
                                        paperColor = PaperColor.fromId(nb.paperColor),
                                        paperTemplate = PaperTemplate.fromId(nb.paperTemplate),
                                        coverPhoto = coverPhoto,
                                        noteCountLabel = countLabel,
                                        selected = selectedNotebookId == nb.id,
                                        onClick = {
                                            showAccountOverflow = false
                                            onOpenNotebook(nb)
                                        },
                                        onLongClick = {
                                            showAccountOverflow = false
                                            editingNotebook = nb
                                            showNotebookDialog = true
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 8.dp, end = 14.dp)
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(LinenBrand.Marigold)
                                            .border(1.8.dp, LinenBrand.JetInk, CircleShape)
                                            .clickable {
                                                editingNotebook = nb
                                                showNotebookDialog = true
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Outlined.Edit, "Customize cover", tint = LinenBrand.JetInk, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .width(142.dp)
                                    .aspectRatio(0.76f)
                                    .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 3.dp, offsetY = 3.dp, cornerRadius = 14.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(NoteFlowColors.CardBg)
                                    .border(2.dp, NoteFlowColors.CardBorder, RoundedCornerShape(14.dp))
                                    .clickable {
                                        editingNotebook = null
                                        showNotebookDialog = true
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(LinenBrand.MarigoldSoft)
                                            .border(1.5.dp, LinenBrand.JetInk, RoundedCornerShape(10.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Outlined.Add, null, tint = LinenBrand.JetInk, modifier = Modifier.size(22.dp))
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "New Notebook",
                                        color = NoteFlowColors.TextPrimary,
                                        fontFamily = NoteFlowFonts.Bricolage,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        HorizontalDivider(thickness = 1.5.dp, color = NoteFlowColors.Divider)
                        Spacer(Modifier.height(12.dp))

                        // === SECTION 2: DRAWING CANVAS (dedicated single-page section) ===
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Drawing Canvas",
                                    color = NoteFlowColors.TextPrimary,
                                    fontFamily = NoteFlowFonts.Bricolage,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                LinenCategoryPill(
                                    label = "CANVAS",
                                    backgroundColor = LinenBrand.Vermilion,
                                    contentColor = LinenBrand.PureWhite,
                                    borderColor = if (NoteFlowColors.isDark) LinenBrand.WarmPaper else LinenBrand.JetInk,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(NoteFlowColors.ToolbarPill)
                                        .border(1.5.dp, NoteFlowColors.CardBorder, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        "Single page",
                                        color = NoteFlowColors.TextSecondary,
                                        fontFamily = NoteFlowFonts.JetBrainsMono,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            TextButton(onClick = { showCreateCanvas = true }) {
                                Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "New Canvas",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontFamily = NoteFlowFonts.Inter,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                )
                            }
                        }
                    }
                }

                if (canvasNotes.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "empty_canvas") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 3.dp, offsetY = 3.dp, cornerRadius = 14.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(NoteFlowColors.CardBg)
                                .border(2.dp, NoteFlowColors.CardBorder, RoundedCornerShape(14.dp))
                                .clickable { showCreateCanvas = true }
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Outlined.Draw, null, tint = LinenBrand.Vermilion, modifier = Modifier.size(34.dp))
                                Spacer(Modifier.height(8.dp))
                                Text("No drawing canvases yet", color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Bricolage, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(4.dp))
                                Text("Tap New Canvas for a clean single-page sketching sheet", color = NoteFlowColors.TextSecondary, fontFamily = NoteFlowFonts.Inter, fontSize = 12.5.sp)
                            }
                        }
                    }
                } else {
                    items(canvasNotes, key = { it.id }) { note ->
                        NoteCard(
                            localStore = localStore,
                            note = note,
                            singlePageLabel = true,
                            onOpen = {
                                showAccountOverflow = false
                                onOpenNote(note)
                            },
                            onDelete = { deleteCandidate = note },
                        )
                    }
                }

                if (extraBookNotes.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "extra_notes_header") {
                        Column(modifier = Modifier.fillMaxWidth().padding(top = 18.dp)) {
                            HorizontalDivider(thickness = 1.5.dp, color = NoteFlowColors.Divider)
                            Spacer(Modifier.height(12.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Other Saved Notes",
                                    color = NoteFlowColors.TextPrimary,
                                    fontFamily = NoteFlowFonts.Bricolage,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                LinenCategoryPill(
                                    label = "NOTEPAD",
                                    backgroundColor = LinenBrand.JetInk,
                                    contentColor = LinenBrand.PureWhite,
                                    borderColor = if (NoteFlowColors.isDark) LinenBrand.WarmPaper else LinenBrand.JetInk,
                                )
                            }
                        }
                    }
                    items(extraBookNotes, key = { "extra_${it.id}" }) { note ->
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

        // === COMPACT BOTTOM-LEFT ACCOUNT ICON + FLOATING CLOUD OVERFLOW POPOVER ===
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
                        .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 4.dp, offsetY = 4.dp, cornerRadius = 14.dp)
                        .border(2.dp, NoteFlowColors.PopoverBorder, RoundedCornerShape(14.dp)),
                    color = NoteFlowColors.PopoverBg,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(
                                imageVector = when {
                                    syncing -> Icons.Outlined.CloudSync
                                    isSignedIn && driveConnected -> Icons.Outlined.CloudDone
                                    isSignedIn -> Icons.Outlined.Description
                                    else -> Icons.Outlined.CloudOff
                                },
                                contentDescription = null,
                                tint = statusDotColor,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isSignedIn) "Cloud Connected" else "Offline Mode",
                                    color = NoteFlowColors.TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = userLabel,
                                    color = NoteFlowColors.TextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            text = if (driveConnected) "Google Drive PDF auto-backup: ON" else "Drive PDF backup not connected",
                            color = if (driveConnected) NoteFlowColors.AccentGreen else NoteFlowColors.TextMuted,
                            fontSize = 11.sp,
                        )
                        Button(
                            onClick = {
                                showAccountOverflow = false
                                onOpenSyncDialog()
                            },
                            modifier = Modifier.fillMaxWidth().height(40.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(2.dp, LinenBrand.JetInk),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            Text(
                                if (isSignedIn) "Manage Cloud & Drive PDF" else "Sign In / Connect Drive",
                                fontFamily = NoteFlowFonts.Inter,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }

            // Small circular Account icon button with crisp neo-brutalist border & shadow
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 2.5.dp, offsetY = 2.5.dp, cornerRadius = 23.dp)
                    .clip(CircleShape)
                    .background(NoteFlowColors.ToolbarPill)
                    .border(2.dp, NoteFlowColors.CardBorder, CircleShape)
                    .clickable { showAccountOverflow = !showAccountOverflow },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.PersonOutline,
                    contentDescription = "Account & Cloud Sync",
                    tint = NoteFlowColors.TextPrimary,
                    modifier = Modifier.size(21.dp),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(statusDotColor)
                        .border(1.5.dp, LinenBrand.JetInk, CircleShape),
                )
            }
        }
    }

    if (showCreateCanvas) {
        CreateNoteDialog(
            notebookTitle = null,
            defaultPaperColor = PaperColor.WHITE,
            defaultPaperTemplate = PaperTemplate.BLANK,
            isDrawingCanvas = true,
            onDismiss = { showCreateCanvas = false },
            onCreate = { title, template, color, autoBeautify ->
                showCreateCanvas = false
                onCreateCanvas(title, template, color, autoBeautify)
            },
        )
    }

    if (showNotebookDialog) {
        val currentCoverPhoto = remember(editingNotebook?.id, editingNotebook?.updatedAt) {
            editingNotebook?.id?.let { localStore.loadNotebookCoverBitmap(it) }
        }
        NotebookCoverDialog(
            existing = editingNotebook,
            existingCoverPhoto = currentCoverPhoto,
            onPickCoverPhoto = onPickCoverPhoto,
            onDismiss = { showNotebookDialog = false },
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
            },
        )
    }

    deleteCandidate?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            containerColor = NoteFlowColors.PopoverBg,
            title = { Text("Delete note?", color = NoteFlowColors.TextPrimary) },
            text = {
                Text(
                    "\"${target.title}\" will be removed from this tablet, archived in Firebase, and moved to Google Drive Trash if backed up.",
                    color = NoteFlowColors.TextSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        deleteCandidate = null
                        onDeleteNote(target)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.DangerRed),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("Cancel", color = NoteFlowColors.TextPrimary) }
            },
        )
    }
}

@Composable
private fun NoteCard(
    localStore: LocalStore,
    note: NoteMeta,
    singlePageLabel: Boolean = false,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var thumb by remember(note.id, note.updatedAt) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(note.id, note.updatedAt) {
        thumb = withContext(Dispatchers.Default) {
            runCatching {
                val pages = localStore.loadPages(note.id, note.paperTemplate, note.paperColor)
                val firstPage = pages.first()
                PageRenderer.renderThumbnail(
                    context = context,
                    page = firstPage,
                    aspectRatio = firstPage.effectiveAspectRatio(note.aspectRatio),
                )
            }.getOrNull()
        }
    }

    val dateStr = remember(note.updatedAt) {
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(note.updatedAt))
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 3.dp, offsetY = 3.dp, cornerRadius = 14.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(2.dp, NoteFlowColors.CardBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen),
        color = NoteFlowColors.CardBg,
        shape = RoundedCornerShape(14.dp),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.75f)
                    .background(if (NoteFlowColors.isDark) LinenBrand.NightCharcoal else LinenBrand.WarmCanvasLight),
            ) {
                thumb?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = note.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                // Compact bordered category pill (CANVAS vs NOTEPAD)
                LinenCategoryPill(
                    label = if (singlePageLabel) "CANVAS" else "NOTEPAD",
                    backgroundColor = if (singlePageLabel) LinenBrand.Vermilion else LinenBrand.JetInk,
                    contentColor = LinenBrand.PureWhite,
                    borderColor = LinenBrand.JetInk,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                )

                val status = DriveSyncStatus.fromId(note.driveSyncStatus)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(LinenBrand.PureWhite)
                        .border(1.5.dp, LinenBrand.JetInk, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(
                            imageVector = when (status) {
                                DriveSyncStatus.SYNCED -> Icons.Outlined.PictureAsPdf
                                DriveSyncStatus.PENDING -> Icons.Outlined.Schedule
                                else -> Icons.Outlined.PictureAsPdf
                            },
                            contentDescription = null,
                            tint = when (status) {
                                DriveSyncStatus.SYNCED -> LinenBrand.SuccessGreen
                                DriveSyncStatus.PENDING -> Color(0xFFB45309)
                                DriveSyncStatus.ERROR -> LinenBrand.DangerRed
                                else -> LinenBrand.JetInk
                            },
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (status == DriveSyncStatus.PENDING) "Sync" else "PDF",
                            color = if (status == DriveSyncStatus.SYNCED) LinenBrand.SuccessGreen else LinenBrand.JetInk,
                            fontFamily = NoteFlowFonts.JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 1.5.dp, color = NoteFlowColors.CardBorder)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = note.title,
                        color = NoteFlowColors.TextPrimary,
                        fontFamily = NoteFlowFonts.Bricolage,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (singlePageLabel && note.pageCount <= 1) "$dateStr · Canvas" else "$dateStr · ${note.pageCount} pg",
                        color = NoteFlowColors.TextSecondary,
                        fontFamily = NoteFlowFonts.JetBrainsMono,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, "Delete note", tint = NoteFlowColors.TextMuted, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
