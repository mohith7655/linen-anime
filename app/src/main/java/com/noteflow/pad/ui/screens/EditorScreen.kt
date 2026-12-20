package com.noteflow.pad.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.noteflow.pad.NoteFlowApplication
import com.noteflow.pad.engine.BeautifyEngine
import com.noteflow.pad.engine.DiagramLogic
import com.noteflow.pad.engine.ModelStatus
import com.noteflow.pad.engine.PageRenderer
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.BeautifyFont
import com.noteflow.pad.model.CanvasClipboard
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.EraserMode
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.RecognitionLanguage
import com.noteflow.pad.model.RulerState
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.model.UndoHistory
import com.noteflow.pad.model.UserPrefs
import com.noteflow.pad.ui.components.BrushSettingsPopover
import com.noteflow.pad.ui.components.ColorPickerPopover
import com.noteflow.pad.ui.components.MiniPaperPreview
import com.noteflow.pad.ui.components.MoreOptionsPopover
import com.noteflow.pad.ui.components.RadialHit
import com.noteflow.pad.ui.components.RadialPaletteGeometry
import com.noteflow.pad.ui.components.RadialToolPalette
import com.noteflow.pad.ui.components.RainbowRingColorDot
import com.noteflow.pad.ui.components.StylusCanvasView
import com.noteflow.pad.ui.components.VerticalBrushToolButton
import androidx.compose.material3.MaterialTheme
import com.noteflow.pad.ui.theme.LinenBrand
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.brutalistShadow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class ActivePopover { NONE, BRUSH, COLOR, MORE, PAGES, EXPORT, RADIAL }

@Composable
fun EditorScreen(
    app: NoteFlowApplication,
    initialNote: NoteMeta,
    initialPrefs: UserPrefs,
    onBack: (NoteMeta) -> Unit,
    onPickImage: ((onBase64Ready: (String, Int, Int) -> Unit) -> Unit),
    onExportSharePdf: (NoteMeta, List<PageData>) -> Unit,
    onSaveDrivePdf: (NoteMeta, List<PageData>, (String) -> Unit) -> Unit,
    onPrefsChanged: (UserPrefs) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val beautifyEngine: BeautifyEngine = app.beautifyEngine
    val modelStatuses by beautifyEngine.modelStatuses.collectAsState()

    var noteMeta by remember(initialNote.id) { mutableStateOf(initialNote) }
    val pages = remember(initialNote.id) {
        mutableStateListOf<PageData>().apply {
            addAll(app.localStore.loadPages(initialNote.id, initialNote.paperTemplate, initialNote.paperColor))
        }
    }
    var currentPageIndex by remember(initialNote.id) { mutableIntStateOf(0) }
    val currentPage = pages.getOrElse(currentPageIndex) { pages.first() }
    val isDrawingCanvas = noteMeta.notebookId == null && pages.size == 1

    // Per-page undo history stacks so Undo/Redo always targets the active visible page accurately
    val undoStacks = remember(initialNote.id) { mutableMapOf<String, UndoHistory>() }
    fun historyFor(pageId: String): UndoHistory = undoStacks.getOrPut(pageId) { UndoHistory() }

    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    fun refreshUndoFlags(pageId: String = currentPage.id) {
        val h = historyFor(pageId)
        canUndo = h.canUndo
        canRedo = h.canRedo
    }

    // Tool, width & opacity state (remembered independently per pen/brush!)
    var activeTool by remember { mutableStateOf(EditorTool.BALLPOINT) }
    val presetColors = remember {
        mutableStateListOf(0xFFF0F0F2L, 0xFFB5B5BAL, 0xFFFF4D4FL)
    }
    var selectedPresetIdx by remember { mutableIntStateOf(0) }
    val toolWidths = remember {
        mutableMapOf<EditorTool, Float>().apply {
            EditorTool.entries.forEach { put(it, it.defaultWidth) }
        }
    }
    val toolOpacities = remember {
        mutableMapOf<EditorTool, Float>().apply {
            EditorTool.entries.forEach { put(it, it.defaultAlpha) }
        }
    }
    val toolSensitivities = remember {
        mutableMapOf<EditorTool, Float>().apply {
            EditorTool.entries.forEach { put(it, 0.65f) }
        }
    }
    var activeWidth by remember { mutableFloatStateOf(EditorTool.BALLPOINT.defaultWidth) }
    var activeOpacity by remember { mutableFloatStateOf(EditorTool.BALLPOINT.defaultAlpha) }
    var activeSensitivity by remember { mutableFloatStateOf(0.65f) }
    var eraserMode by remember { mutableStateOf(EraserMode.PIXEL) }
    var rulerState by remember { mutableStateOf(RulerState()) }
    var canvasClipboard by remember { mutableStateOf<CanvasClipboard?>(null) }
    val androidClipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    // Auto-Beautify settings (Notebooks only — disabled completely on single-page Drawing Canvas!)
    var autoBeautify by remember(initialNote.id) {
        mutableStateOf(if (initialNote.notebookId == null) false else initialNote.autoBeautify)
    }
    var beautifyFont by remember { mutableStateOf(BeautifyFont.fromId(initialPrefs.preferredFont)) }
    var recLanguage by remember { mutableStateOf(RecognitionLanguage.fromTag(initialPrefs.preferredLanguage)) }
    var pauseMs by remember { mutableIntStateOf(initialPrefs.pauseMs) }
    var drawWithFingers by remember { mutableStateOf(initialPrefs.drawWithFingers) }
    var twoFingerUndo by remember { mutableStateOf(initialPrefs.twoFingerUndo) }
    var zoomLocked by remember { mutableStateOf(false) }
    var currentZoom by remember { mutableFloatStateOf(1f) }

    var popover by remember { mutableStateOf(ActivePopover.NONE) }
    var selectionPageId by remember { mutableStateOf<String?>(null) }
    var selectedStrokeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedTextId by remember { mutableStateOf<String?>(null) }
    var selectedTextIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedShapeId by remember { mutableStateOf<String?>(null) }
    var selectedShapeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedGroupId by remember { mutableStateOf<String?>(null) }
    var connectingFromShapeId by remember { mutableStateOf<String?>(null) }
    var drawingShapeKind by remember { mutableStateOf<ShapeKind?>(null) }
    var recognizingPageId by remember { mutableStateOf<String?>(null) }
    var recognizingBoxes by remember { mutableStateOf<List<FloatRect>>(emptyList()) }
    var statusBanner by remember { mutableStateOf("") }
    var bannerJob by remember { mutableStateOf<Job?>(null) }
    var altSuggestion by remember { mutableStateOf<Triple<String, String, List<String>>?>(null) } // pageId, textId, alts

    var editingTextTarget by remember { mutableStateOf<Triple<String, BeautifiedTextItem, Boolean>?>(null) } // pageId, item, isNew
    var showClearConfirm by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showAddPageDialog by remember { mutableStateOf(false) }
    var pagesPopoverFromTop by remember { mutableStateOf(true) }
    var deletePageCandidateIdx by remember { mutableStateOf<Int?>(null) }
    var radialAnchorX by remember { mutableFloatStateOf(0f) }
    var radialAnchorY by remember { mutableFloatStateOf(0f) }
    var radialBoxLeftPx by remember { mutableFloatStateOf(0f) }
    var radialBoxTopPx by remember { mutableFloatStateOf(0f) }
    var radialBoxSizePx by remember { mutableFloatStateOf(0f) }
    var radialHoveredHit by remember { mutableStateOf<RadialHit>(RadialHit.None) }
    var canvasRef by remember { mutableStateOf<StylusCanvasView?>(null) }

    // Pending strokes queue scoped per pageId for Auto-Beautify pause detection
    var pendingPageId by remember { mutableStateOf<String?>(null) }
    val pendingStrokeIds = remember { mutableStateListOf<String>() }
    var penTouching by remember { mutableStateOf(false) }
    var autoBeautifyJob by remember { mutableStateOf<Job?>(null) }
    var saveJob by remember { mutableStateOf<Job?>(null) }
    var preDragSnapshot by remember { mutableStateOf<Pair<String, PageContent>?>(null) }

    fun showBanner(msg: String, durationMs: Long = 2600L) {
        statusBanner = msg
        bannerJob?.cancel()
        bannerJob = scope.launch {
            delay(durationMs)
            if (statusBanner == msg) statusBanner = ""
        }
    }

    fun persistPrefs() {
        val updated = initialPrefs.copy(
            preferredFont = beautifyFont.id,
            preferredLanguage = recLanguage.tag,
            pauseMs = pauseMs,
            drawWithFingers = drawWithFingers,
            twoFingerUndo = twoFingerUndo,
            updatedAt = System.currentTimeMillis(),
        )
        app.localStore.savePrefs(updated)
        onPrefsChanged(updated)
    }

    fun pageIndexById(pageId: String): Int = pages.indexOfFirst { it.id == pageId }

    fun flushAllPagesAndGetMeta(syncMeta: NoteMeta = noteMeta): NoteMeta {
        val normalized = pages.mapIndexed { idx, pg ->
            val ratioId = pg.aspectRatio ?: pg.content.aspectRatio ?: syncMeta.aspectRatio
            val next = pg.copy(
                index = idx,
                aspectRatio = ratioId,
                content = pg.content.copy(aspectRatio = ratioId),
            )
            app.localStore.savePage(syncMeta.id, next)
            next
        }
        val first = normalized.firstOrNull()
        val preview = first?.content?.texts?.joinToString(" ") { it.text }?.take(180).orEmpty()
            .ifBlank {
                val sc = first?.content?.strokes?.size ?: 0
                if (sc > 0) "$sc ink strokes" else ""
            }
        val nextMeta = syncMeta.copy(
            pageCount = normalized.size.coerceAtLeast(1),
            previewText = preview,
            autoBeautify = autoBeautify,
            updatedAt = System.currentTimeMillis(),
        )
        noteMeta = nextMeta
        app.localStore.upsertNote(nextMeta)
        return nextMeta
    }

    fun scheduleSave(page: PageData, syncMeta: NoteMeta = noteMeta) {
        val ratioId = page.aspectRatio ?: page.content.aspectRatio ?: syncMeta.aspectRatio
        val pageToSave = page.copy(
            aspectRatio = ratioId,
            content = page.content.copy(aspectRatio = ratioId),
        )
        app.localStore.savePage(syncMeta.id, pageToSave)
        val first = pages.firstOrNull() ?: pageToSave
        val preview = first.content.texts.joinToString(" ") { it.text }.take(180)
            .ifBlank { if (first.content.strokes.isNotEmpty()) "${first.content.strokes.size} ink strokes" else "" }
        val nextMeta = syncMeta.copy(
            pageCount = pages.size,
            previewText = preview,
            autoBeautify = autoBeautify,
            updatedAt = System.currentTimeMillis(),
        )
        noteMeta = nextMeta
        app.localStore.upsertNote(nextMeta)

        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1800L)
            runCatching { app.firebaseSync.pushNoteAndPages(nextMeta, pages.toList()) }
            if (app.localStore.loadPrefs().autoDrivePdf) {
                app.localStore.enqueueDriveBackup(nextMeta.id)
            }
        }
    }

    fun updatePageContent(pageId: String, newContent: PageContent, recordUndo: Boolean = true) {
        val idx = pageIndexById(pageId)
        if (idx < 0) return
        val existing = pages[idx]
        if (recordUndo) {
            historyFor(pageId).record(existing.content)
            refreshUndoFlags(pageId)
        }
        val updated = existing.copy(content = newContent, updatedAt = System.currentTimeMillis())
        pages[idx] = updated
        scheduleSave(updated)
    }

    fun clearSelection() {
        selectionPageId = null
        selectedStrokeIds = emptySet()
        selectedTextId = null
        selectedTextIds = emptySet()
        selectedShapeId = null
        selectedShapeIds = emptySet()
        selectedGroupId = null
        connectingFromShapeId = null
    }

    fun syncContrastSwatchForPage(page: PageData) {
        val visibleColor = PaperColor.fromId(page.paperColor)
        if (visibleColor == PaperColor.BLACK && presetColors[0] == 0xFF1A1A1FL) {
            presetColors[0] = 0xFFF0F0F2L
        } else if (visibleColor != PaperColor.BLACK && presetColors[0] == 0xFFF0F0F2L) {
            presetColors[0] = 0xFF1A1A1FL
        }
    }

    fun startFreeShapeDraw(kind: ShapeKind) {
        clearSelection()
        popover = ActivePopover.NONE
        drawingShapeKind = kind
        activeTool = EditorTool.LASSO
    }

    fun createDrawnShape(pgId: String, kind: ShapeKind, x0: Float, y0: Float, x1: Float, y1: Float) {
        val pgIdx = pageIndexById(pgId)
        if (pgIdx < 0) return
        val pg = pages[pgIdx]
        val dist = kotlin.math.hypot(x1 - x0, y1 - y0)
        val rawShape = if (dist < 22f) {
            val halfW = if (kind == ShapeKind.CIRCLE) 105f else 135f
            val halfH = when (kind) {
                ShapeKind.CIRCLE -> 105f
                ShapeKind.LINE, ShapeKind.ARROW -> 0f
                else -> 88f
            }
            ShapeItem(
                kind = kind.id,
                left = x0 - halfW,
                top = y0 - halfH,
                right = x0 + halfW,
                bottom = y0 + halfH,
                strokeColorArgb = presetColors[selectedPresetIdx],
                strokeWidth = 4f,
                alpha = activeOpacity,
            )
        } else if (kind == ShapeKind.LINE || kind == ShapeKind.ARROW) {
            var fromId: String? = null
            var toId: String? = null
            var sl = x0; var st = y0; var sr = x1; var sb = y1
            if (kind == ShapeKind.ARROW) {
                val fromShape = DiagramLogic.findShapeAtPoint(pg.content.shapes, x0, y0, pad = 44f)
                val toShape = DiagramLogic.findShapeAtPoint(pg.content.shapes, x1, y1, pad = 44f, excludeId = fromShape?.id)
                if (fromShape != null && toShape != null) {
                    val (a, b) = DiagramLogic.nearestEdgeAnchors(DiagramLogic.shapeRect(fromShape), DiagramLogic.shapeRect(toShape))
                    sl = a.first; st = a.second; sr = b.first; sb = b.second
                    fromId = fromShape.id; toId = toShape.id
                }
            }
            ShapeItem(
                kind = kind.id,
                left = sl,
                top = st,
                right = sr,
                bottom = sb,
                strokeColorArgb = presetColors[selectedPresetIdx],
                strokeWidth = 4f,
                alpha = activeOpacity,
                fromShapeId = fromId,
                toShapeId = toId,
            )
        } else {
            ShapeItem(
                kind = kind.id,
                left = minOf(x0, x1),
                top = minOf(y0, y1),
                right = maxOf(x0, x1).coerceAtLeast(minOf(x0, x1) + 24f),
                bottom = maxOf(y0, y1).coerceAtLeast(minOf(y0, y1) + 24f),
                strokeColorArgb = presetColors[selectedPresetIdx],
                strokeWidth = 4f,
                alpha = activeOpacity,
            )
        }
        drawingShapeKind = null
        val wrappedTexts = if (DiagramLogic.isContainerShape(rawShape)) {
            DiagramLogic.findAllWrappedTextsForShape(rawShape, pg.content.texts)
        } else emptyList()
        val wrappedStrokes = if (DiagramLogic.isContainerShape(rawShape)) {
            DiagramLogic.findWrappedStrokesForShape(rawShape, pg.content.strokes)
        } else emptyList()
        if (wrappedTexts.isNotEmpty() || wrappedStrokes.isNotEmpty()) {
            val gId = wrappedTexts.firstNotNullOfOrNull { it.groupId }
                ?: wrappedStrokes.firstNotNullOfOrNull { it.groupId }
                ?: DiagramLogic.newGroupId()
            val wrappedTextIds = wrappedTexts.map { it.id }.toSet()
            val wrappedStrokeIds = wrappedStrokes.map { it.id }.toSet()
            val attachedShape = rawShape.copy(groupId = gId)
            val nextTexts = pg.content.texts.map { if (it.id in wrappedTextIds) it.copy(groupId = gId) else it }
            val nextStrokes = pg.content.strokes.map { if (it.id in wrappedStrokeIds) it.copy(groupId = gId) else it }
            updatePageContent(
                pgId,
                pg.content.copy(
                    strokes = nextStrokes,
                    texts = nextTexts,
                    shapes = DiagramLogic.updateConnectedArrows(pg.content.shapes + attachedShape),
                ),
            )
            selectionPageId = pgId
            selectedGroupId = gId
            selectedShapeId = attachedShape.id
            selectedShapeIds = setOf(attachedShape.id)
            selectedTextId = wrappedTexts.firstOrNull()?.id
            selectedTextIds = wrappedTextIds
            selectedStrokeIds = wrappedStrokeIds
            connectingFromShapeId = null
            val bannerMsg = if (wrappedTexts.isNotEmpty()) {
                "Attached ${kind.label.lowercase()} to \"${wrappedTexts.first().text.take(16)}\""
            } else {
                "Attached ${kind.label.lowercase()} to ${wrappedStrokes.size} stroke(s)"
            }
            showBanner(bannerMsg, 2200L)
        } else {
            updatePageContent(
                pgId,
                pg.content.copy(shapes = DiagramLogic.updateConnectedArrows(pg.content.shapes + rawShape)),
            )
            selectionPageId = pgId
            selectedGroupId = null
            selectedShapeId = rawShape.id
            selectedShapeIds = setOf(rawShape.id)
            selectedStrokeIds = emptySet()
            selectedTextId = null
            selectedTextIds = emptySet()
            connectingFromShapeId = null
            val msg = if (rawShape.fromShapeId != null && rawShape.toShapeId != null) {
                "Arrow connected · move either shape!"
            } else {
                "${kind.label} created · drag corners to resize"
            }
            showBanner(msg, 1800L)
        }
    }

    fun reindexAndPersistPages(targetActiveId: String?) {
        for (i in pages.indices) {
            val ratioId = pages[i].aspectRatio ?: pages[i].content.aspectRatio ?: noteMeta.aspectRatio
            val fixed = pages[i].copy(
                index = i,
                aspectRatio = ratioId,
                content = pages[i].content.copy(aspectRatio = ratioId),
            )
            pages[i] = fixed
            app.localStore.savePage(noteMeta.id, fixed)
        }
        val activeIdx = targetActiveId?.let { id -> pages.indexOfFirst { it.id == id } }
            ?.takeIf { it >= 0 }
            ?: currentPageIndex.coerceIn(0, pages.lastIndex)
        currentPageIndex = activeIdx
        canvasRef?.pages = pages.toList()
        refreshUndoFlags(pages[activeIdx].id)
        scheduleSave(pages[activeIdx])
    }

    fun movePage(fromIdx: Int, toIdx: Int) {
        if (fromIdx !in pages.indices || toIdx !in pages.indices || fromIdx == toIdx) return
        val activeIdBefore = pages.getOrNull(currentPageIndex)?.id
        val item = pages.removeAt(fromIdx)
        pages.add(toIdx, item)
        reindexAndPersistPages(item.id)
        canvasRef?.scrollToPageId(item.id)
        if (activeIdBefore != item.id) {
            showBanner("Moved to Page ${toIdx + 1}", 1300L)
        } else {
            showBanner("Page moved to position ${toIdx + 1}", 1300L)
        }
    }

    fun duplicatePageAt(idx: Int) {
        val src = pages.getOrNull(idx) ?: return
        val ratioId = src.aspectRatio ?: src.content.aspectRatio ?: noteMeta.aspectRatio
        val groupMap = mutableMapOf<String, String>()
        fun remapGroup(g: String?): String? = g?.let { groupMap.getOrPut(it) { DiagramLogic.newGroupId() } }
        val shapeIdMap = mutableMapOf<String, String>()
        src.content.shapes.forEach { shapeIdMap[it.id] = java.util.UUID.randomUUID().toString() }
        val copy = src.copy(
            id = java.util.UUID.randomUUID().toString(),
            index = idx + 1,
            aspectRatio = ratioId,
            content = src.content.copy(
                strokes = src.content.strokes.map {
                    it.copy(id = java.util.UUID.randomUUID().toString(), groupId = remapGroup(it.groupId))
                },
                texts = src.content.texts.map {
                    it.copy(id = java.util.UUID.randomUUID().toString(), groupId = remapGroup(it.groupId))
                },
                shapes = src.content.shapes.map {
                    it.copy(
                        id = shapeIdMap[it.id] ?: java.util.UUID.randomUUID().toString(),
                        groupId = remapGroup(it.groupId),
                        fromShapeId = it.fromShapeId?.let { oldId -> shapeIdMap[oldId] },
                        toShapeId = it.toShapeId?.let { oldId -> shapeIdMap[oldId] },
                    )
                },
                images = src.content.images.map { it.copy(id = java.util.UUID.randomUUID().toString()) },
                aspectRatio = ratioId,
            ),
            updatedAt = System.currentTimeMillis(),
        )
        pages.add(idx + 1, copy)
        reindexAndPersistPages(copy.id)
        syncContrastSwatchForPage(copy)
        canvasRef?.scrollToPageId(copy.id)
        showBanner("Duplicated as Page ${idx + 2}", 1500L)
    }

    fun deletePageAt(idx: Int) {
        if (pages.size <= 1 || idx !in pages.indices) return
        val removed = pages.removeAt(idx)
        app.localStore.deletePage(noteMeta.id, removed.id)
        undoStacks.remove(removed.id)
        if (selectionPageId == removed.id) clearSelection()
        if (pendingPageId == removed.id) {
            pendingPageId = null
            pendingStrokeIds.clear()
        }
        val nextIdx = currentPageIndex.coerceAtMost(pages.lastIndex)
        reindexAndPersistPages(pages[nextIdx].id)
        canvasRef?.scrollToPageId(pages[nextIdx].id)
        showBanner("Deleted Page ${idx + 1}", 1400L)
    }

    fun performUndo() {
        val targetPage = pages.getOrNull(currentPageIndex) ?: return
        val prev = historyFor(targetPage.id).undo(targetPage.content) ?: return
        refreshUndoFlags(targetPage.id)
        val updated = targetPage.copy(content = prev, updatedAt = System.currentTimeMillis())
        pages[currentPageIndex] = updated
        clearSelection()
        scheduleSave(updated)
        showBanner("Undone", 1200L)
    }

    fun performRedo() {
        val targetPage = pages.getOrNull(currentPageIndex) ?: return
        val next = historyFor(targetPage.id).redo(targetPage.content) ?: return
        refreshUndoFlags(targetPage.id)
        val updated = targetPage.copy(content = next, updatedAt = System.currentTimeMillis())
        pages[currentPageIndex] = updated
        scheduleSave(updated)
        showBanner("Redone", 1200L)
    }

    suspend fun runBeautifyOnIds(pageId: String, ids: Set<String>, manualToast: Boolean = false) {
        if (ids.isEmpty()) {
            if (manualToast) showBanner("Write with stylus first to beautify")
            return
        }
        val idx = pageIndexById(pageId)
        if (idx < 0) return
        val targetPage = pages[idx]
        val strokesToRead = targetPage.content.strokes.filter { it.id in ids }
        if (strokesToRead.isEmpty()) return

        recognizingPageId = pageId
        recognizingBoxes = listOf(FloatRect.unionAll(strokesToRead.map { it.rawBounds() }))
        if (beautifyEngine.statusFor(recLanguage.tag) != ModelStatus.READY) {
            showBanner("Preparing ${recLanguage.label} offline reader...", 5000L)
        }

        try {
            val smart = beautifyEngine.recognizeAndBuildSmartContent(
                pendingStrokes = strokesToRead,
                existingTexts = targetPage.content.texts,
                existingShapes = targetPage.content.shapes,
                languageTag = recLanguage.tag,
                fontId = beautifyFont.id,
                template = PaperTemplate.fromId(targetPage.paperTemplate),
                existingCanvasStrokes = targetPage.content.strokes.filterNot { it.id in ids },
            )
            val results = smart.textReplacements
            val attachments = smart.attachments
            if (results.isEmpty() && attachments.isEmpty()) {
                if (manualToast) showBanner("No text recognized (drawings kept as ink)")
                return
            }

            // Re-read latest page snapshot in case user continued writing
            val latestIdx = pageIndexById(pageId)
            if (latestIdx < 0) return
            val latestPage = pages[latestIdx]
            val currentIdsNow = latestPage.content.strokes.map { it.id }.toSet()
            val consumedAll = (results.flatMap { it.consumedStrokeIds } + attachments.flatMap { it.consumedStrokeIds })
                .filter { it in currentIdsNow }
                .toSet()
            if (consumedAll.isEmpty()) return

            val updatedStrokeMap = mutableMapOf<String, InkStroke>()
            for (att in attachments) {
                att.updatedStrokes.forEach { us -> updatedStrokeMap[us.id] = us }
            }
            val newStrokes = latestPage.content.strokes
                .filterNot { it.id in consumedAll }
                .map { updatedStrokeMap[it.id] ?: it }
            val nextTexts = latestPage.content.texts.toMutableList()
            val nextShapes = latestPage.content.shapes.toMutableList()
            for (att in attachments) {
                att.updatedText?.let { ut ->
                    val tIdx = nextTexts.indexOfFirst { it.id == ut.id }
                    if (tIdx >= 0) nextTexts[tIdx] = ut
                }
                nextShapes.add(att.addedShape)
            }
            for (res in results) {
                if (res.replacedTextId != null) {
                    val tIdx = nextTexts.indexOfFirst { it.id == res.replacedTextId }
                    if (tIdx >= 0) nextTexts[tIdx] = res.textItem else nextTexts.add(res.textItem)
                } else {
                    nextTexts.add(res.textItem)
                }
            }

            updatePageContent(
                pageId = pageId,
                newContent = latestPage.content.copy(
                    strokes = newStrokes,
                    texts = nextTexts,
                    shapes = DiagramLogic.updateConnectedArrows(nextShapes),
                ),
                recordUndo = true,
            )
            if (selectionPageId == pageId && selectedGroupId != null) {
                val gId = selectedGroupId!!
                selectedStrokeIds = newStrokes.filter { it.groupId == gId }.map { it.id }.toSet()
                selectedTextIds = nextTexts.filter { it.groupId == gId }.map { it.id }.toSet()
                selectedTextId = nextTexts.firstOrNull { it.groupId == gId }?.id
                selectedShapeIds = nextShapes.filter { it.groupId == gId }.map { it.id }.toSet()
                selectedShapeId = nextShapes.firstOrNull { it.groupId == gId && DiagramLogic.isContainerShape(it) }?.id
            } else if (results.isEmpty()) {
                val linkedGroupId = attachments.lastOrNull { it.addedShape.groupId != null }?.addedShape?.groupId
                if (linkedGroupId != null) {
                    selectionPageId = pageId
                    selectedGroupId = linkedGroupId
                    selectedStrokeIds = newStrokes.filter { it.groupId == linkedGroupId }.map { it.id }.toSet()
                    selectedTextIds = nextTexts.filter { it.groupId == linkedGroupId }.map { it.id }.toSet()
                    selectedTextId = nextTexts.firstOrNull { it.groupId == linkedGroupId }?.id
                    selectedShapeIds = nextShapes.filter { it.groupId == linkedGroupId }.map { it.id }.toSet()
                    selectedShapeId = nextShapes.firstOrNull { it.groupId == linkedGroupId && DiagramLogic.isContainerShape(it) }?.id
                }
            }
            if (results.isNotEmpty()) {
                val lastRes = results.last()
                val preview = lastRes.textItem.text.take(28)
                if (lastRes.alternatives.isNotEmpty()) {
                    altSuggestion = Triple(pageId, lastRes.textItem.id, lastRes.alternatives.take(3))
                    showBanner("Beautified: \"$preview\"", 5500L)
                } else {
                    altSuggestion = null
                    showBanner("Beautified: \"$preview\" · Undo anytime", 2200L)
                }
            } else {
                altSuggestion = null
                showBanner(attachments.last().banner, 2600L)
            }
        } finally {
            recognizingBoxes = emptyList()
            recognizingPageId = null
        }
    }

    LaunchedEffect(initialNote.id) {
        pages.firstOrNull()?.let { syncContrastSwatchForPage(it) }
    }

    LaunchedEffect(autoBeautify, recLanguage, isDrawingCanvas) {
        if (!isDrawingCanvas && autoBeautify) {
            val ready = beautifyEngine.ensureModelReady(recLanguage.tag)
            if (!ready && beautifyEngine.statusFor(recLanguage.tag) == ModelStatus.ERROR) {
                showBanner("Offline reader needs internet once to download ${recLanguage.label}", 4000L)
            }
        }
    }

    BackHandler {
        if (popover != ActivePopover.NONE) {
            popover = ActivePopover.NONE
        } else if (drawingShapeKind != null) {
            drawingShapeKind = null
        } else if (connectingFromShapeId != null) {
            connectingFromShapeId = null
        } else {
            saveJob?.cancel()
            val finalMeta = flushAllPagesAndGetMeta()
            onBack(finalMeta)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            autoBeautifyJob?.cancel()
            saveJob?.cancel()
        }
    }

    // Tapping an ALREADY-selected drawing tool / eraser toggles the Brush Settings Popup!
    // Tapping RULER toggles the floating Mi Canvas straightedge overlay while keeping your pen active!
    fun onToolTapped(tool: EditorTool) {
        if (tool == EditorTool.RULER) {
            val nextVisible = !rulerState.visible
            val (cx, cy) = canvasRef?.viewportCenterDoc() ?: (640f to 620f)
            rulerState = if (nextVisible) {
                rulerState.copy(visible = true, centerX = cx, centerY = cy)
            } else {
                rulerState.copy(visible = false)
            }
            popover = ActivePopover.NONE
            showBanner(if (nextVisible) "Ruler on · drag body to move, knobs to rotate" else "Ruler hidden", 1800L)
            return
        }
        drawingShapeKind = null
        connectingFromShapeId = null
        val supportsPopup = tool.isDrawingTool || tool == EditorTool.ERASER
        if (activeTool == tool && supportsPopup) {
            popover = if (popover == ActivePopover.BRUSH) ActivePopover.NONE else ActivePopover.BRUSH
        } else {
            activeTool = tool
            activeWidth = toolWidths[tool] ?: tool.defaultWidth
            activeOpacity = toolOpacities[tool] ?: tool.defaultAlpha
            activeSensitivity = toolSensitivities[tool] ?: 0.65f
            popover = ActivePopover.NONE
        }
    }

    val activeColorArgb = presetColors[selectedPresetIdx]
    val activeColor = Color(activeColorArgb.toInt())
    val paperTemplate = PaperTemplate.fromId(currentPage.paperTemplate)
    val paperColor = PaperColor.fromId(currentPage.paperColor)
    val aspectRatio = currentPage.effectiveAspectRatio(noteMeta.aspectRatio)
    val currentModelStatus = modelStatuses[recLanguage.tag] ?: ModelStatus.UNKNOWN

    // Exact 9 Mi Canvas tools on Notebooks; pure 8 drawing tools (no AI_PEN) on Drawing Canvas!
    val toolbarTools = remember(isDrawingCanvas) {
        if (isDrawingCanvas) {
            listOf(
                EditorTool.BALLPOINT,
                EditorTool.PENCIL,
                EditorTool.FOUNTAIN,
                EditorTool.HIGHLIGHTER,
                EditorTool.BRUSH,
                EditorTool.LASSO,
                EditorTool.ERASER,
                EditorTool.RULER,
            )
        } else {
            listOf(
                EditorTool.BALLPOINT,
                EditorTool.PENCIL,
                EditorTool.FOUNTAIN,
                EditorTool.HIGHLIGHTER,
                EditorTool.BRUSH,
                EditorTool.AI_PEN,
                EditorTool.LASSO,
                EditorTool.ERASER,
                EditorTool.RULER,
            )
        }
    }

    fun copySelectionToClipboard(pg: PageData, sIds: Set<String>, tIds: Set<String>, shIds: Set<String>, cut: Boolean) {
        val gId = selectedGroupId
        val strokes = pg.content.strokes.filter { (gId != null && it.groupId == gId) || it.id in sIds }
        val texts = pg.content.texts.filter { (gId != null && it.groupId == gId) || it.id in tIds }
        val shapes = pg.content.shapes.filter { (gId != null && it.groupId == gId) || it.id in shIds }
        if (strokes.isEmpty() && texts.isEmpty() && shapes.isEmpty()) return
        canvasClipboard = CanvasClipboard(strokes = strokes, texts = texts, shapes = shapes)
        if (cut) {
            val rmS = strokes.map { it.id }.toSet()
            val rmT = texts.map { it.id }.toSet()
            val rmSh = shapes.map { it.id }.toSet()
            clearSelection()
            updatePageContent(
                pg.id,
                pg.content.copy(
                    strokes = pg.content.strokes.filterNot { it.id in rmS },
                    texts = pg.content.texts.filterNot { it.id in rmT },
                    shapes = DiagramLogic.updateConnectedArrows(pg.content.shapes.filterNot { it.id in rmSh }),
                ),
            )
            showBanner("Cut to clipboard · tap Paste", 1500L)
        } else {
            showBanner("Copied · tap Paste", 1400L)
        }
    }

    fun pasteClipboardOntoPage(pg: PageData, clip: CanvasClipboard, dx: Float = 38f, dy: Float = 38f) {
        val grpMap = mutableMapOf<String, String>()
        fun remapG(g: String?): String? = g?.let { grpMap.getOrPut(it) { DiagramLogic.newGroupId() } }
        val shMap = mutableMapOf<String, String>()
        clip.shapes.forEach { shMap[it.id] = java.util.UUID.randomUUID().toString() }
        val newStrokes = clip.strokes.map { s ->
            s.copy(
                id = java.util.UUID.randomUUID().toString(),
                groupId = remapG(s.groupId),
                points = s.points.map { p -> p.copy(x = p.x + dx, y = p.y + dy) },
            )
        }
        val newTexts = clip.texts.map { t ->
            t.copy(
                id = java.util.UUID.randomUUID().toString(),
                groupId = remapG(t.groupId),
                x = t.x + dx,
                baselineY = t.baselineY + dy,
                inkRightX = t.inkRightX + dx,
                eraserPaths = t.eraserPaths.map { ep ->
                    ep.copy(xs = ep.xs.map { it + dx }, ys = ep.ys.map { it + dy })
                },
            )
        }
        val newShapes = clip.shapes.map { sh ->
            sh.copy(
                id = shMap[sh.id] ?: java.util.UUID.randomUUID().toString(),
                groupId = remapG(sh.groupId),
                fromShapeId = sh.fromShapeId?.let { shMap[it] },
                toShapeId = sh.toShapeId?.let { shMap[it] },
                left = sh.left + dx,
                right = sh.right + dx,
                top = sh.top + dy,
                bottom = sh.bottom + dy,
            )
        }
        updatePageContent(
            pg.id,
            pg.content.copy(
                strokes = pg.content.strokes + newStrokes,
                texts = pg.content.texts + newTexts,
                shapes = DiagramLogic.updateConnectedArrows(pg.content.shapes + newShapes),
            ),
        )
        selectionPageId = pg.id
        selectedStrokeIds = newStrokes.map { it.id }.toSet()
        selectedTextIds = newTexts.map { it.id }.toSet()
        selectedShapeIds = newShapes.map { it.id }.toSet()
        selectedTextId = if (newTexts.size == 1) newTexts.first().id else null
        selectedShapeId = if (newShapes.size == 1) newShapes.first().id else null
        val allG = (newStrokes.mapNotNull { it.groupId } + newTexts.mapNotNull { it.groupId } + newShapes.mapNotNull { it.groupId }).toSet()
        selectedGroupId = if (allG.size == 1 && newStrokes.all { it.groupId == allG.first() } && newTexts.all { it.groupId == allG.first() } && newShapes.all { it.groupId == allG.first() }) allG.first() else null
        activeTool = EditorTool.LASSO
        showBanner("Pasted", 1200L)
    }

    val isDark = NoteFlowColors.isDark
    val canvasSurroundArgb = NoteFlowColors.CanvasSurround.toArgb()
    Box(modifier = Modifier.fillMaxSize().background(NoteFlowColors.CanvasSurround)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // === LINEN NEO-BRUTALIST TOP BAR + FLOATING TOOL DOCK ===
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .zIndex(2f)
                    .background(NoteFlowColors.ToolbarDark)
                    .border(width = 0.dp, color = Color.Transparent)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(NoteFlowColors.ToolbarPill)
                        .border(2.dp, NoteFlowColors.CardBorder, RoundedCornerShape(10.dp))
                        .clickable {
                            saveJob?.cancel()
                            val finalMeta = flushAllPagesAndGetMeta()
                            onBack(finalMeta)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = NoteFlowColors.TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }

                // Pages Manager button right beside Back (shown for Notebooks & multi-page notes; hidden for single-page Drawing Canvas!)
                if (!isDrawingCanvas) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (popover == ActivePopover.PAGES) LinenBrand.Vermilion else NoteFlowColors.ToolbarPill)
                            .border(2.dp, NoteFlowColors.CardBorder, RoundedCornerShape(10.dp))
                            .clickable {
                                pagesPopoverFromTop = true
                                popover = if (popover == ActivePopover.PAGES) ActivePopover.NONE else ActivePopover.PAGES
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GridView,
                            contentDescription = "Manage pages",
                            tint = if (popover == ActivePopover.PAGES) LinenBrand.PureWhite else NoteFlowColors.TextPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Floating Neo-Brutalist Tool Dock (14dp rounded, 2dp outline border, hard offset shadow!)
                    Row(
                        modifier = Modifier
                            .height(58.dp)
                            .brutalistShadow(
                                color = if (isDark) LinenBrand.Vermilion else LinenBrand.JetInk,
                                offsetX = 2.5.dp,
                                offsetY = 2.5.dp,
                                cornerRadius = 14.dp,
                            )
                            .clip(RoundedCornerShape(14.dp))
                            .background(NoteFlowColors.ToolbarPill)
                            .border(2.dp, NoteFlowColors.CardBorder, RoundedCornerShape(14.dp))
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        toolbarTools.forEach { tool ->
                            val isSelected = if (tool == EditorTool.RULER) rulerState.visible else activeTool == tool
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) LinenBrand.Vermilion else Color.Transparent)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 0.dp,
                                        color = if (isSelected) LinenBrand.JetInk else Color.Transparent,
                                        shape = RoundedCornerShape(10.dp),
                                    ),
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                VerticalBrushToolButton(
                                    tool = tool,
                                    selected = isSelected,
                                    activeInkColor = if (isSelected) Color.White else activeColor,
                                    onClick = { onToolTapped(tool) },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(14.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        presetColors.forEachIndexed { idx, argb ->
                            RainbowRingColorDot(
                                color = Color(argb.toInt()),
                                selected = idx == selectedPresetIdx,
                                onClick = {
                                    if (idx == selectedPresetIdx) {
                                        popover = if (popover == ActivePopover.COLOR) ActivePopover.NONE else ActivePopover.COLOR
                                    } else {
                                        selectedPresetIdx = idx
                                        popover = ActivePopover.NONE
                                    }
                                },
                            )
                        }

                        if (!isDrawingCanvas) {
                            Spacer(Modifier.width(4.dp))

                            // One-tap Auto-Beautify toggle: Vermilion active badge with hard ink border!
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .brutalistShadow(
                                        color = if (autoBeautify) NoteFlowColors.ShadowColor else Color.Transparent,
                                        offsetX = 2.dp,
                                        offsetY = 2.dp,
                                        cornerRadius = 19.dp,
                                    )
                                    .clip(CircleShape)
                                    .background(if (autoBeautify) LinenBrand.Vermilion else NoteFlowColors.ToolbarPill)
                                    .border(
                                        width = 2.dp,
                                        color = if (autoBeautify) LinenBrand.JetInk else NoteFlowColors.CardBorder.copy(alpha = 0.65f),
                                        shape = CircleShape,
                                    )
                                    .clickable {
                                        val next = !autoBeautify
                                        autoBeautify = next
                                        noteMeta = noteMeta.copy(autoBeautify = next)
                                        app.localStore.upsertNote(noteMeta)
                                        showBanner(if (next) "Auto-Beautify ON" else "Auto-Beautify OFF", 1400L)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoFixHigh,
                                    contentDescription = if (autoBeautify) "Auto-Beautify active" else "Auto-Beautify inactive",
                                    tint = if (autoBeautify) LinenBrand.PureWhite else NoteFlowColors.TextMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = { performUndo() }, enabled = canUndo, modifier = Modifier.size(38.dp)) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Undo,
                            contentDescription = "Undo",
                            tint = if (canUndo) NoteFlowColors.TextPrimary else NoteFlowColors.TextPrimary.copy(alpha = 0.35f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = { performRedo() }, enabled = canRedo, modifier = Modifier.size(38.dp)) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Redo,
                            contentDescription = "Redo",
                            tint = if (canRedo) NoteFlowColors.TextPrimary else NoteFlowColors.TextPrimary.copy(alpha = 0.35f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { popover = if (popover == ActivePopover.EXPORT) ActivePopover.NONE else ActivePopover.EXPORT },
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(Icons.Outlined.IosShare, contentDescription = "Export & Save PDF to Drive", tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(
                            expanded = popover == ActivePopover.EXPORT,
                            onDismissRequest = { popover = ActivePopover.NONE },
                            containerColor = NoteFlowColors.PopoverBg,
                        ) {
                            DropdownMenuItem(
                                text = { Text("Save PDF to Google Drive", color = NoteFlowColors.TextPrimary) },
                                leadingIcon = { Icon(Icons.Outlined.CloudUpload, null, tint = Color(0xFF60A5FA)) },
                                onClick = {
                                    popover = ActivePopover.NONE
                                    showBanner("Uploading PDF copy to Google Drive...", 4000L)
                                    onSaveDrivePdf(noteMeta, pages.toList()) { msg -> showBanner(msg, 3200L) }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Share / Export PDF file", color = NoteFlowColors.TextPrimary) },
                                leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, null, tint = NoteFlowColors.TextSecondary) },
                                onClick = {
                                    popover = ActivePopover.NONE
                                    onExportSharePdf(noteMeta, pages.toList())
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Rename note", color = NoteFlowColors.TextPrimary) },
                                leadingIcon = { Icon(Icons.Outlined.Edit, null, tint = NoteFlowColors.TextSecondary) },
                                onClick = {
                                    popover = ActivePopover.NONE
                                    showRenameDialog = true
                                },
                            )
                        }
                    }
                    IconButton(
                        onClick = { popover = if (popover == ActivePopover.MORE) ActivePopover.NONE else ActivePopover.MORE },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "More options", tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(21.dp))
                    }
                }
            }
            HorizontalDivider(thickness = 2.dp, color = NoteFlowColors.CardBorder)

            // === CONTINUOUS VERTICAL MULTI-PAGE STYLUS CANVAS ===
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().clipToBounds(),
                    factory = { ctx -> StylusCanvasView(ctx).also { canvasRef = it } },
                    update = { view ->
                        view.pages = pages.toList()
                        view.aspectRatio = AspectRatioOption.fromId(noteMeta.aspectRatio)
                        view.activeTool = activeTool
                        view.inkColorArgb = activeColorArgb
                        view.inkAlpha = activeOpacity
                        view.strokeWidth = activeWidth
                        view.drawWithFingers = drawWithFingers
                        view.twoFingerUndo = twoFingerUndo
                        view.zoomLocked = zoomLocked
                        view.isPopoverOpen = popover != ActivePopover.NONE
                        view.canvasSurroundColor = canvasSurroundArgb
                        view.selectionPageId = selectionPageId
                        view.selectedStrokeIds = selectedStrokeIds
                        view.selectedTextId = selectedTextId
                        view.selectedTextIds = selectedTextIds
                        view.selectedShapeId = selectedShapeId
                        view.selectedShapeIds = selectedShapeIds
                        view.selectedGroupId = selectedGroupId
                        view.connectingFromShapeId = connectingFromShapeId
                        view.drawingShapeKind = drawingShapeKind
                        view.eraserMode = eraserMode
                        view.brushSensitivity = activeSensitivity
                        view.rulerState = rulerState
                        view.onRulerChanged = { next -> rulerState = next }
                        view.recognizingPageId = recognizingPageId
                        view.recognizingBoxes = recognizingBoxes

                        view.onViewportChanged = { z -> currentZoom = z }
                        view.onVisiblePageChanged = { idx ->
                            if (idx in pages.indices && idx != currentPageIndex) {
                                currentPageIndex = idx
                                refreshUndoFlags(pages[idx].id)
                                syncContrastSwatchForPage(pages[idx])
                            }
                        }
                        view.onDismissPopovers = { if (popover != ActivePopover.NONE) popover = ActivePopover.NONE }
                        view.onRadialMenuRequested = { sx, sy ->
                            radialAnchorX = sx
                            radialAnchorY = sy
                            radialHoveredHit = RadialHit.Center
                            popover = ActivePopover.RADIAL
                        }
                        view.onRadialDragChanged = { sx, sy ->
                            if (popover == ActivePopover.RADIAL && radialBoxSizePx > 0f) {
                                val next = RadialPaletteGeometry.hitTest(
                                    localX = sx - radialBoxLeftPx,
                                    localY = sy - radialBoxTopPx,
                                    boxSizePx = radialBoxSizePx,
                                    presetCount = presetColors.size,
                                    allowOuterCapture = true,
                                )
                                if (next != radialHoveredHit) {
                                    radialHoveredHit = next
                                    if (next !is RadialHit.None && next !is RadialHit.Center) {
                                        view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                    }
                                }
                            }
                        }
                        view.onRadialDragRelease = { sx, sy ->
                            if (popover == ActivePopover.RADIAL && radialBoxSizePx > 0f) {
                                when (val hit = RadialPaletteGeometry.hitTest(
                                    localX = sx - radialBoxLeftPx,
                                    localY = sy - radialBoxTopPx,
                                    boxSizePx = radialBoxSizePx,
                                    presetCount = presetColors.size,
                                    allowOuterCapture = true,
                                )) {
                                    is RadialHit.ToolWedge -> {
                                        drawingShapeKind = null
                                        connectingFromShapeId = null
                                        activeTool = hit.tool
                                        activeWidth = toolWidths[hit.tool] ?: hit.tool.defaultWidth
                                        activeOpacity = toolOpacities[hit.tool] ?: hit.tool.defaultAlpha
                                        radialHoveredHit = RadialHit.None
                                        popover = ActivePopover.NONE
                                    }
                                    is RadialHit.UndoWedge -> {
                                        radialHoveredHit = RadialHit.None
                                        popover = ActivePopover.NONE
                                        performUndo()
                                    }
                                    is RadialHit.FixedColor -> {
                                        presetColors[selectedPresetIdx] = hit.argb
                                        radialHoveredHit = RadialHit.None
                                        popover = ActivePopover.NONE
                                    }
                                    is RadialHit.CustomPreset -> {
                                        if (hit.index in presetColors.indices) {
                                            selectedPresetIdx = hit.index
                                        }
                                        radialHoveredHit = RadialHit.None
                                        popover = ActivePopover.NONE
                                    }
                                    is RadialHit.ShapeChoice -> {
                                        startFreeShapeDraw(hit.kind)
                                        radialHoveredHit = RadialHit.None
                                        popover = ActivePopover.NONE
                                    }
                                    RadialHit.Center -> {
                                        // Lifted right in the center -> keep ring open so user can tap normally!
                                        radialHoveredHit = RadialHit.None
                                    }
                                    RadialHit.None -> {
                                        radialHoveredHit = RadialHit.None
                                        popover = ActivePopover.NONE
                                    }
                                }
                            }
                        }
                        view.onRadialDragCancel = {
                            radialHoveredHit = RadialHit.None
                        }
                        view.onPenTouchingChanged = { down ->
                            penTouching = down
                            if (down) {
                                autoBeautifyJob?.cancel()
                            } else if (pendingStrokeIds.isNotEmpty() && pendingPageId != null) {
                                val targetPgId = pendingPageId!!
                                val pgIdx = pageIndexById(targetPgId)
                                val hasAiStroke = pgIdx >= 0 && pages[pgIdx].content.strokes.any {
                                    it.id in pendingStrokeIds && it.tool == EditorTool.AI_PEN.name
                                }
                                if (!isDrawingCanvas && (autoBeautify || hasAiStroke)) {
                                    val waitMs = if (hasAiStroke) minOf(pauseMs.toLong(), 900L) else pauseMs.toLong()
                                    autoBeautifyJob?.cancel()
                                    autoBeautifyJob = scope.launch {
                                        delay(waitMs)
                                        if (!penTouching && pendingStrokeIds.isNotEmpty() && pendingPageId == targetPgId) {
                                            val batch = pendingStrokeIds.toSet()
                                            pendingStrokeIds.clear()
                                            runBeautifyOnIds(targetPgId, batch)
                                        }
                                    }
                                }
                            }
                        }
                        view.onStrokeFinished = { pageId, stroke ->
                            val idx = pageIndexById(pageId)
                            if (idx >= 0) {
                                currentPageIndex = idx
                                updatePageContent(
                                    pageId = pageId,
                                    newContent = pages[idx].content.copy(strokes = pages[idx].content.strokes + stroke),
                                    recordUndo = true,
                                )
                                val isAiStroke = stroke.tool == EditorTool.AI_PEN.name
                                if (!isDrawingCanvas && (autoBeautify || isAiStroke) && stroke.tool != EditorTool.HIGHLIGHTER.name) {
                                    if (pendingPageId != pageId) {
                                        pendingStrokeIds.clear()
                                        pendingPageId = pageId
                                    }
                                    pendingStrokeIds.add(stroke.id)
                                    val waitMs = if (isAiStroke) minOf(pauseMs.toLong(), 900L) else pauseMs.toLong()
                                    autoBeautifyJob?.cancel()
                                    autoBeautifyJob = scope.launch {
                                        delay(waitMs)
                                        if (!penTouching && pendingStrokeIds.isNotEmpty() && pendingPageId == pageId) {
                                            val batch = pendingStrokeIds.toSet()
                                            pendingStrokeIds.clear()
                                            runBeautifyOnIds(pageId, batch)
                                        }
                                    }
                                }
                            }
                        }
                        view.onBeforeEraseMutation = { pageId ->
                            val idx = pageIndexById(pageId)
                            if (idx >= 0) {
                                historyFor(pageId).record(pages[idx].content)
                                refreshUndoFlags(pageId)
                            }
                        }
                        view.onStrokesErased = { pageId, hitIds ->
                            if (pendingPageId == pageId) pendingStrokeIds.removeAll(hitIds)
                            val idx = pageIndexById(pageId)
                            if (idx >= 0) {
                                val updated = pages[idx].content.copy(
                                    strokes = pages[idx].content.strokes.filterNot { it.id in hitIds }
                                )
                                updatePageContent(pageId, updated, recordUndo = false)
                            }
                        }
                        view.onEraseContentUpdated = { pageId, newContent, removedStrokeIds, removedTextIds ->
                            if (pendingPageId == pageId) pendingStrokeIds.removeAll(removedStrokeIds)
                            if (selectionPageId == pageId) {
                                selectedStrokeIds = selectedStrokeIds - removedStrokeIds
                                selectedTextIds = selectedTextIds - removedTextIds
                                if (selectedTextId in removedTextIds) selectedTextId = null
                            }
                            updatePageContent(pageId, newContent, recordUndo = false)
                        }
                        view.onTwoFingerUndo = { performUndo() }
                        view.onLassoFinished = { pageId, ids ->
                            selectionPageId = if (ids.isNotEmpty()) pageId else null
                            selectedStrokeIds = ids
                            selectedTextId = null
                            selectedTextIds = emptySet()
                            selectedShapeId = null
                            selectedShapeIds = emptySet()
                            selectedGroupId = null
                            connectingFromShapeId = null
                        }
                        view.onLassoMultiFinished = { pageId, sIds, tIds, shIds ->
                            val hasAny = sIds.isNotEmpty() || tIds.isNotEmpty() || shIds.isNotEmpty()
                            selectionPageId = if (hasAny) pageId else null
                            selectedStrokeIds = sIds
                            selectedTextIds = tIds
                            selectedShapeIds = shIds
                            selectedTextId = if (tIds.size == 1) tIds.first() else null
                            selectedShapeId = if (shIds.size == 1) shIds.first() else null
                            connectingFromShapeId = null
                            val pg = pages.getOrNull(pageIndexById(pageId))
                            if (hasAny && pg != null) {
                                val groups = mutableSetOf<String?>()
                                pg.content.strokes.filter { it.id in sIds }.forEach { groups.add(it.groupId) }
                                pg.content.texts.filter { it.id in tIds }.forEach { groups.add(it.groupId) }
                                pg.content.shapes.filter { it.id in shIds }.forEach { groups.add(it.groupId) }
                                selectedGroupId = if (groups.size == 1) groups.first() else null
                            } else {
                                selectedGroupId = null
                            }
                        }
                        view.onShapeDrawn = { pgId, kind, x0, y0, x1, y1 ->
                            createDrawnShape(pgId, kind, x0, y0, x1, y1)
                        }
                        view.onResizeShape = { pageId, shapeId, nl, nt, nr, nb, commit ->
                            val idx = pageIndexById(pageId)
                            if (idx >= 0) {
                                val pg = pages[idx]
                                if (preDragSnapshot == null) {
                                    preDragSnapshot = pageId to pg.content
                                }
                                val updatedShapes = pg.content.shapes.map { sh ->
                                    if (sh.id != shapeId) sh
                                    else {
                                        val resized = sh.copy(left = nl, top = nt, right = nr, bottom = nb)
                                        if (commit && sh.kind == ShapeKind.ARROW.id) {
                                            val f = DiagramLogic.findShapeAtPoint(pg.content.shapes, nl, nt, pad = 40f, excludeId = shapeId)
                                            val t = DiagramLogic.findShapeAtPoint(pg.content.shapes, nr, nb, pad = 40f, excludeId = f?.id ?: shapeId)
                                            resized.copy(fromShapeId = f?.id, toShapeId = t?.id)
                                        } else resized
                                    }
                                }
                                updatePageContent(
                                    pageId,
                                    pg.content.copy(shapes = DiagramLogic.updateConnectedArrows(updatedShapes)),
                                    recordUndo = false,
                                )
                                if (commit) {
                                    preDragSnapshot?.let { (snapPgId, snap) ->
                                        historyFor(snapPgId).record(snap)
                                        refreshUndoFlags(snapPgId)
                                        preDragSnapshot = null
                                    }
                                }
                            }
                        }
                        view.onSelectTextItem = { pageId, id ->
                            connectingFromShapeId = null
                            selectionPageId = if (id != null) pageId else null
                            selectedTextId = id
                            if (id != null) {
                                selectedStrokeIds = emptySet()
                                val pg = pages.getOrNull(pageIndexById(pageId))
                                val textItem = pg?.content?.texts?.firstOrNull { it.id == id }
                                val gId = textItem?.groupId
                                selectedGroupId = gId
                                if (gId != null && pg != null) {
                                    selectedStrokeIds = pg.content.strokes.filter { it.groupId == gId }.map { it.id }.toSet()
                                    selectedTextIds = pg.content.texts.filter { it.groupId == gId }.map { it.id }.toSet()
                                    selectedShapeIds = pg.content.shapes.filter { it.groupId == gId }.map { it.id }.toSet()
                                    selectedShapeId = pg.content.shapes.firstOrNull { it.groupId == gId && DiagramLogic.isContainerShape(it) }?.id
                                } else {
                                    selectedStrokeIds = emptySet()
                                    selectedTextIds = setOf(id)
                                    selectedShapeIds = emptySet()
                                    selectedShapeId = null
                                }
                            } else {
                                selectedTextIds = emptySet()
                                selectedShapeIds = emptySet()
                                selectedGroupId = null
                            }
                        }
                        view.onTextDoubleTapped = { pageId, item -> editingTextTarget = Triple(pageId, item, false) }
                        view.onSelectShapeItem = { pageId, id ->
                            connectingFromShapeId = null
                            selectionPageId = if (id != null) pageId else null
                            selectedShapeId = id
                            if (id != null) {
                                selectedStrokeIds = emptySet()
                                val pg = pages.getOrNull(pageIndexById(pageId))
                                val sh = pg?.content?.shapes?.firstOrNull { it.id == id }
                                val gId = sh?.groupId
                                selectedGroupId = gId
                                if (gId != null && pg != null) {
                                    selectedStrokeIds = pg.content.strokes.filter { it.groupId == gId }.map { it.id }.toSet()
                                    selectedShapeIds = pg.content.shapes.filter { it.groupId == gId }.map { it.id }.toSet()
                                    selectedTextIds = pg.content.texts.filter { it.groupId == gId }.map { it.id }.toSet()
                                    selectedTextId = pg.content.texts.firstOrNull { it.groupId == gId }?.id
                                } else {
                                    selectedStrokeIds = emptySet()
                                    selectedShapeIds = setOf(id)
                                    selectedTextIds = emptySet()
                                    selectedTextId = null
                                }
                            } else {
                                selectedShapeIds = emptySet()
                                selectedTextIds = emptySet()
                                selectedGroupId = null
                            }
                        }
                        view.onShapeConnectTargetPicked = { pageId, targetId ->
                            val srcId = connectingFromShapeId
                            connectingFromShapeId = null
                            if (srcId != null && targetId != null) {
                                val pgIdx = pageIndexById(pageId)
                                val pg = pages.getOrNull(pgIdx)
                                val fromShape = pg?.content?.shapes?.firstOrNull { it.id == srcId }
                                val toShape = pg?.content?.shapes?.firstOrNull { it.id == targetId }
                                if (pg != null && fromShape != null && toShape != null) {
                                    val arrow = DiagramLogic.makeConnectorArrow(
                                        fromShape = fromShape,
                                        toShape = toShape,
                                        colorArgb = activeColorArgb,
                                        strokeWidth = 4f,
                                        alpha = activeOpacity,
                                    )
                                    updatePageContent(
                                        pageId,
                                        pg.content.copy(shapes = DiagramLogic.updateConnectedArrows(pg.content.shapes + arrow)),
                                    )
                                    selectionPageId = pageId
                                    selectedShapeId = arrow.id
                                    selectedShapeIds = setOf(arrow.id)
                                    selectedTextId = null
                                    selectedTextIds = emptySet()
                                    selectedGroupId = null
                                    selectedStrokeIds = emptySet()
                                    showBanner("Arrow connected · move either shape!", 2200L)
                                }
                            } else if (srcId != null) {
                                showBanner("Connect cancelled", 1200L)
                            }
                        }
                        view.onCanvasTapForNewText = { pageId, px, py ->
                            val newItem = BeautifiedTextItem(
                                text = "",
                                x = px,
                                baselineY = py,
                                fontSize = 46f,
                                colorArgb = activeColorArgb,
                                alpha = 1f,
                                fontId = beautifyFont.id,
                            )
                            editingTextTarget = Triple(pageId, newItem, true)
                        }
                        view.onColorPicked = { argb ->
                            presetColors[selectedPresetIdx] = argb
                            activeTool = EditorTool.BALLPOINT
                            activeWidth = toolWidths[EditorTool.BALLPOINT] ?: EditorTool.BALLPOINT.defaultWidth
                            activeOpacity = toolOpacities[EditorTool.BALLPOINT] ?: 1f
                            showBanner("Color picked", 1200L)
                        }
                        view.onMoveSelection = { pageId, dx, dy, commit ->
                            val idx = pageIndexById(pageId)
                            if (idx >= 0) {
                                val pg = pages[idx]
                                if (preDragSnapshot == null && (dx != 0f || dy != 0f)) {
                                    preDragSnapshot = pageId to pg.content
                                }
                                if (dx != 0f || dy != 0f) {
                                    val gId = selectedGroupId
                                    val moveT = if (selectedTextId != null) selectedTextIds + selectedTextId!! else selectedTextIds
                                    val moveSh = if (selectedShapeId != null) selectedShapeIds + selectedShapeId!! else selectedShapeIds
                                    val nextStrokes = pg.content.strokes.map { s ->
                                        if ((gId != null && s.groupId == gId) || s.id in selectedStrokeIds) {
                                            s.copy(points = s.points.map { p -> p.copy(x = p.x + dx, y = p.y + dy) })
                                        } else s
                                    }
                                    val nextTexts = pg.content.texts.map { t ->
                                        if ((gId != null && t.groupId == gId) || t.id in moveT) {
                                            t.copy(
                                                x = t.x + dx,
                                                baselineY = t.baselineY + dy,
                                                inkRightX = t.inkRightX + dx,
                                                eraserPaths = t.eraserPaths.map { ep ->
                                                    ep.copy(xs = ep.xs.map { it + dx }, ys = ep.ys.map { it + dy })
                                                },
                                            )
                                        } else t
                                    }
                                    val movedShapes = pg.content.shapes.map { sh ->
                                        if ((gId != null && sh.groupId == gId) || sh.id in moveSh) {
                                            sh.copy(left = sh.left + dx, right = sh.right + dx, top = sh.top + dy, bottom = sh.bottom + dy)
                                        } else sh
                                    }
                                    val routedShapes = DiagramLogic.updateConnectedArrows(movedShapes)
                                    updatePageContent(pageId, pg.content.copy(strokes = nextStrokes, texts = nextTexts, shapes = routedShapes), recordUndo = false)
                                }
                                if (commit) {
                                    preDragSnapshot?.let { (snapPgId, snap) ->
                                        historyFor(snapPgId).record(snap)
                                        refreshUndoFlags(snapPgId)
                                        preDragSnapshot = null
                                    }
                                }
                            }
                        }
                    },
                )

                // Floating Zoom Control Pill (top-left, Linen Neo-Brutalist)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 18.dp, top = 14.dp)
                        .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 2.5.dp, offsetY = 2.5.dp, cornerRadius = 14.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (zoomLocked) LinenBrand.Marigold else NoteFlowColors.ToolbarPill)
                        .border(2.dp, NoteFlowColors.CardBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (zoomLocked) LinenBrand.Vermilion else Color.Transparent)
                            .clickable {
                                zoomLocked = !zoomLocked
                                showBanner(
                                    if (zoomLocked) "Locked · Palm-safe writing" else "Unlocked · 1-finger move & 2-finger zoom",
                                    1800L,
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (zoomLocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                            contentDescription = if (zoomLocked) "Unlock zoom" else "Lock zoom",
                            tint = if (zoomLocked) LinenBrand.PureWhite else NoteFlowColors.TextPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (!zoomLocked) {
                        Icon(Icons.Outlined.Remove, "Zoom out", tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(16.dp).clickable { canvasRef?.stepZoom(0.85f) })
                    }
                    Text(
                        "${(currentZoom * 100f).roundToInt()}%",
                        color = if (zoomLocked) LinenBrand.JetInk else NoteFlowColors.TextPrimary,
                        fontFamily = NoteFlowFonts.JetBrainsMono,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!zoomLocked) {
                        Icon(Icons.Outlined.Add, "Zoom in", tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(16.dp).clickable { canvasRef?.stepZoom(1.18f) })
                    }
                    Icon(Icons.Outlined.Refresh, "Reset zoom", tint = if (zoomLocked) LinenBrand.JetInk else NoteFlowColors.TextSecondary, modifier = Modifier.size(16.dp).clickable { canvasRef?.resetView() })
                }

                // Floating live status + 1-tap Alternative Guesses pill
                androidx.compose.animation.AnimatedVisibility(
                    visible = statusBanner.isNotBlank() || recognizingBoxes.isNotEmpty(),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 2.5.dp, offsetY = 2.5.dp, cornerRadius = 14.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(LinenBrand.Marigold)
                            .border(2.dp, LinenBrand.JetInk, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (recognizingBoxes.isNotEmpty()) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = LinenBrand.Vermilion)
                            Text("Reading handwriting...", color = LinenBrand.JetInk, fontFamily = NoteFlowFonts.JetBrainsMono, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                        } else {
                            Text(statusBanner, color = LinenBrand.JetInk, fontFamily = NoteFlowFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            val alt = altSuggestion
                            if (alt != null && statusBanner.startsWith("Beautified:")) {
                                val (altPageId, targetId, guesses) = alt
                                guesses.forEach { guess ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(LinenBrand.PureWhite)
                                            .border(1.5.dp, LinenBrand.JetInk, RoundedCornerShape(8.dp))
                                            .clickable {
                                                val pIdx = pageIndexById(altPageId)
                                                if (pIdx >= 0) {
                                                    val nextTexts = pages[pIdx].content.texts.map {
                                                        if (it.id == targetId) it.copy(text = guess) else it
                                                    }
                                                    updatePageContent(altPageId, pages[pIdx].content.copy(texts = nextTexts), recordUndo = false)
                                                }
                                                altSuggestion = null
                                                showBanner("Updated: \"$guess\"", 1500L)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    ) {
                                        Text(guess.take(20), color = LinenBrand.JetInk, fontFamily = NoteFlowFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom-left Page Strip + "+ Page" for Notebooks (or compact single-page indicator for Drawing Canvas!)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 18.dp, bottom = 14.dp)
                        .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 2.5.dp, offsetY = 2.5.dp, cornerRadius = 14.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(NoteFlowColors.ToolbarPill)
                        .border(2.dp, NoteFlowColors.CardBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = if (isDrawingCanvas) 12.dp else 6.dp, vertical = if (isDrawingCanvas) 7.dp else 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (isDrawingCanvas) {
                        Text(
                            text = "Canvas · Single page",
                            color = NoteFlowColors.TextPrimary,
                            fontFamily = NoteFlowFonts.JetBrainsMono,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        IconButton(
                            onClick = {
                                if (currentPageIndex > 0) {
                                    currentPageIndex--
                                    refreshUndoFlags(pages[currentPageIndex].id)
                                    syncContrastSwatchForPage(pages[currentPageIndex])
                                    canvasRef?.scrollToPage(currentPageIndex)
                                }
                            },
                            enabled = currentPageIndex > 0,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Outlined.ChevronLeft,
                                contentDescription = "Previous page",
                                tint = if (currentPageIndex > 0) NoteFlowColors.TextPrimary else NoteFlowColors.TextMuted.copy(alpha = 0.4f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = "${currentPageIndex + 1} / ${pages.size}",
                            color = NoteFlowColors.TextPrimary,
                            fontFamily = NoteFlowFonts.JetBrainsMono,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    pagesPopoverFromTop = false
                                    popover = if (popover == ActivePopover.PAGES) ActivePopover.NONE else ActivePopover.PAGES
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                        IconButton(
                            onClick = {
                                if (currentPageIndex < pages.lastIndex) {
                                    currentPageIndex++
                                    refreshUndoFlags(pages[currentPageIndex].id)
                                    syncContrastSwatchForPage(pages[currentPageIndex])
                                    canvasRef?.scrollToPage(currentPageIndex)
                                }
                            },
                            enabled = currentPageIndex < pages.lastIndex,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Outlined.ChevronRight,
                                contentDescription = "Next page",
                                tint = if (currentPageIndex < pages.lastIndex) NoteFlowColors.TextPrimary else NoteFlowColors.TextMuted.copy(alpha = 0.4f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(LinenBrand.Vermilion)
                                .border(1.5.dp, LinenBrand.JetInk, RoundedCornerShape(10.dp))
                                .clickable {
                                    popover = ActivePopover.NONE
                                    showAddPageDialog = true
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Outlined.Add, null, tint = Color.White, modifier = Modifier.size(15.dp))
                            Text("Page", color = Color.White, fontFamily = NoteFlowFonts.Inter, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Contextual selection bar for Free Shape Draw / Lasso Multi-Select / Beautified Text / Shape / Group / Connect
                val totalSelectedCount = selectedStrokeIds.size +
                    (if (selectedTextId != null) selectedTextIds + selectedTextId!! else selectedTextIds).size +
                    (if (selectedShapeId != null) selectedShapeIds + selectedShapeId!! else selectedShapeIds).size
                androidx.compose.animation.AnimatedVisibility(
                    visible = drawingShapeKind != null || connectingFromShapeId != null ||
                        (selectionPageId != null && (totalSelectedCount > 0 || selectedGroupId != null)),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
                ) {
                    val selPgId = selectionPageId ?: currentPage.id
                    val selIdx = pageIndexById(selPgId)
                    val selPage = pages.getOrNull(selIdx)
                    val allSelTextIdsNow = if (selectedTextId != null) selectedTextIds + selectedTextId!! else selectedTextIds
                    val allSelShapeIdsNow = if (selectedShapeId != null) selectedShapeIds + selectedShapeId!! else selectedShapeIds
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(NoteFlowColors.PopoverBg)
                            .border(
                                1.dp,
                                if (drawingShapeKind != null || connectingFromShapeId != null) Color(0xFF60A5FA) else NoteFlowColors.PopoverBorder,
                                RoundedCornerShape(16.dp),
                            )
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (drawingShapeKind != null) {
                            val dk = drawingShapeKind!!
                            Text("Drag to draw ${dk.label} · Tap to place", color = Color(0xFFBFDBFE), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            TextButton(onClick = { drawingShapeKind = null }) {
                                Text("Cancel", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                            }
                        } else if (connectingFromShapeId != null) {
                            Text("Tap another shape to connect", color = Color(0xFFBFDBFE), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            TextButton(onClick = { connectingFromShapeId = null }) {
                                Text("Cancel", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                            }
                        } else if (selectedGroupId != null && selPage != null) {
                            val gId = selectedGroupId!!
                            val groupStrokes = selPage.content.strokes.filter { it.groupId == gId }
                            val groupText = selPage.content.texts.firstOrNull { it.groupId == gId }
                            val groupShape = selPage.content.shapes.firstOrNull { it.groupId == gId && DiagramLogic.isContainerShape(it) }
                            if (!isDrawingCanvas && groupStrokes.isNotEmpty()) {
                                TextButton(onClick = {
                                    val ids = groupStrokes.map { it.id }.toSet()
                                    scope.launch { runBeautifyOnIds(selPgId, ids, manualToast = true) }
                                }) {
                                    Icon(Icons.Outlined.AutoFixHigh, null, modifier = Modifier.size(16.dp), tint = Color(0xFF60A5FA))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Recognize text", color = Color(0xFF93C5FD), fontSize = 12.sp)
                                }
                            }
                            if (groupText != null) {
                                TextButton(onClick = { editingTextTarget = Triple(selPgId, groupText, false) }) {
                                    Text("Edit Text", color = Color(0xFF93C5FD), fontSize = 12.sp)
                                }
                            }
                            if (groupShape != null) {
                                TextButton(onClick = {
                                    connectingFromShapeId = groupShape.id
                                    activeTool = EditorTool.LASSO
                                }) {
                                    Text("Connect →", color = Color(0xFFFDE68A), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                            TextButton(onClick = {
                                selectedGroupId = null
                                updatePageContent(
                                    selPgId,
                                    selPage.content.copy(
                                        strokes = selPage.content.strokes.map { if (it.groupId == gId) it.copy(groupId = null) else it },
                                        texts = selPage.content.texts.map { if (it.groupId == gId) it.copy(groupId = null) else it },
                                        shapes = selPage.content.shapes.map { if (it.groupId == gId) it.copy(groupId = null) else it },
                                    ),
                                )
                                showBanner("Ungrouped component", 1400L)
                            }) {
                                Text("Ungroup", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                            }
                            TextButton(onClick = {
                                clearSelection()
                                val remainingShapes = selPage.content.shapes.filterNot { it.groupId == gId }
                                updatePageContent(
                                    selPgId,
                                    selPage.content.copy(
                                        strokes = selPage.content.strokes.filterNot { it.groupId == gId },
                                        texts = selPage.content.texts.filterNot { it.groupId == gId },
                                        shapes = DiagramLogic.updateConnectedArrows(remainingShapes),
                                    ),
                                )
                            }) {
                                Text("Delete", color = NoteFlowColors.DangerRed, fontSize = 12.sp)
                            }
                        } else if (selPage != null && (allSelTextIdsNow.size > 1 || (allSelTextIdsNow.isNotEmpty() && (selectedStrokeIds.isNotEmpty() || allSelShapeIdsNow.isNotEmpty())) || (selectedStrokeIds.isNotEmpty() && allSelShapeIdsNow.isNotEmpty()) || allSelShapeIdsNow.size > 1)) {
                            Text("$totalSelectedCount items", color = NoteFlowColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
                            if (selectedStrokeIds.isNotEmpty()) {
                                if (!isDrawingCanvas) {
                                    TextButton(onClick = {
                                        val ids = selectedStrokeIds
                                        clearSelection()
                                        scope.launch { runBeautifyOnIds(selPgId, ids, manualToast = true) }
                                    }) {
                                        Icon(Icons.Outlined.AutoFixHigh, null, modifier = Modifier.size(16.dp), tint = Color(0xFF60A5FA))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Recognize text", color = Color(0xFF93C5FD), fontSize = 12.sp)
                                    }
                                }
                                TextButton(onClick = {
                                    copySelectionToClipboard(selPage, selectedStrokeIds, emptySet(), emptySet(), cut = false)
                                }) {
                                    Text("Copy", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                                }
                                TextButton(onClick = {
                                    copySelectionToClipboard(selPage, selectedStrokeIds, emptySet(), emptySet(), cut = true)
                                }) {
                                    Text("Cut", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                                }
                                TextButton(onClick = {
                                    val dup = CanvasClipboard(strokes = selPage.content.strokes.filter { it.id in selectedStrokeIds })
                                    pasteClipboardOntoPage(selPage, dup)
                                }) {
                                    Text("Duplicate", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                                }
                            }
                            if (allSelTextIdsNow.size == 1) {
                                val onlyText = selPage.content.texts.firstOrNull { it.id == allSelTextIdsNow.first() }
                                if (onlyText != null) {
                                    TextButton(onClick = { editingTextTarget = Triple(selPgId, onlyText, false) }) {
                                        Text("Edit Text", color = Color(0xFF93C5FD), fontSize = 12.sp)
                                    }
                                }
                            }
                            val revertible = selPage.content.texts.filter { it.id in allSelTextIdsNow && it.sourceStrokes.isNotEmpty() }
                            if (revertible.isNotEmpty()) {
                                TextButton(onClick = {
                                    val revIds = revertible.map { it.id }.toSet()
                                    val restoredStrokes = revertible.flatMap { it.sourceStrokes }
                                    clearSelection()
                                    updatePageContent(
                                        selPgId,
                                        selPage.content.copy(
                                            strokes = selPage.content.strokes + restoredStrokes,
                                            texts = selPage.content.texts.filterNot { it.id in revIds },
                                        ),
                                    )
                                    showBanner("Reverted ${revertible.size} text item(s) to ink", 1600L)
                                }) {
                                    Text("Revert", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                                }
                            }
                            if ((allSelTextIdsNow.isNotEmpty() || selectedStrokeIds.isNotEmpty()) && allSelShapeIdsNow.isNotEmpty()) {
                                TextButton(onClick = {
                                    val gId = DiagramLogic.newGroupId()
                                    val sIds = selectedStrokeIds
                                    selectedGroupId = gId
                                    updatePageContent(
                                        selPgId,
                                        selPage.content.copy(
                                            strokes = selPage.content.strokes.map { if (it.id in sIds) it.copy(groupId = gId) else it },
                                            texts = selPage.content.texts.map { if (it.id in allSelTextIdsNow) it.copy(groupId = gId) else it },
                                            shapes = selPage.content.shapes.map { if (it.id in allSelShapeIdsNow) it.copy(groupId = gId) else it },
                                        ),
                                    )
                                    showBanner("Grouped as one component", 1500L)
                                }) {
                                    Text("Group", color = Color(0xFFFDE68A), fontSize = 12.sp)
                                }
                            }
                            TextButton(onClick = {
                                val sIds = selectedStrokeIds
                                clearSelection()
                                val remainingShapes = selPage.content.shapes.filterNot { it.id in allSelShapeIdsNow }
                                updatePageContent(
                                    selPgId,
                                    selPage.content.copy(
                                        strokes = selPage.content.strokes.filterNot { it.id in sIds },
                                        texts = selPage.content.texts.filterNot { it.id in allSelTextIdsNow },
                                        shapes = DiagramLogic.updateConnectedArrows(remainingShapes),
                                    ),
                                )
                            }) {
                                Text("Delete", color = NoteFlowColors.DangerRed, fontSize = 12.sp)
                            }
                        } else {
                            if (selectedStrokeIds.isNotEmpty() && selPage != null) {
                                if (!isDrawingCanvas) {
                                    TextButton(onClick = {
                                        val ids = selectedStrokeIds
                                        clearSelection()
                                        scope.launch { runBeautifyOnIds(selPgId, ids, manualToast = true) }
                                    }) {
                                        Icon(Icons.Outlined.AutoFixHigh, null, modifier = Modifier.size(16.dp), tint = Color(0xFF60A5FA))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Recognize text", color = Color(0xFF93C5FD), fontSize = 12.sp)
                                    }
                                }
                                TextButton(onClick = {
                                    copySelectionToClipboard(selPage, selectedStrokeIds, emptySet(), emptySet(), cut = false)
                                }) {
                                    Text("Copy", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                                }
                                TextButton(onClick = {
                                    copySelectionToClipboard(selPage, selectedStrokeIds, emptySet(), emptySet(), cut = true)
                                }) {
                                    Text("Cut", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                                }
                                TextButton(onClick = {
                                    val dup = CanvasClipboard(strokes = selPage.content.strokes.filter { it.id in selectedStrokeIds })
                                    pasteClipboardOntoPage(selPage, dup)
                                }) {
                                    Text("Duplicate", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                                }
                                TextButton(onClick = {
                                    val ids = selectedStrokeIds
                                    clearSelection()
                                    updatePageContent(selPgId, selPage.content.copy(strokes = selPage.content.strokes.filterNot { it.id in ids }))
                                }) {
                                    Icon(Icons.Outlined.DeleteOutline, null, modifier = Modifier.size(16.dp), tint = NoteFlowColors.DangerRed)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Delete", color = NoteFlowColors.DangerRed, fontSize = 12.sp)
                                }
                            }
                            if (allSelTextIdsNow.size == 1 && selPage != null) {
                                val item = selPage.content.texts.firstOrNull { it.id == allSelTextIdsNow.first() }
                                if (item != null) {
                                    TextButton(onClick = { editingTextTarget = Triple(selPgId, item, false) }) {
                                        Text("Edit Text", color = Color(0xFF93C5FD), fontSize = 12.sp)
                                    }
                                    TextButton(onClick = {
                                        androidClipboard.setText(androidx.compose.ui.text.AnnotatedString(item.text))
                                        showBanner("Copied as text", 1400L)
                                    }) {
                                        Text("Copy text", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                                    }
                                    TextButton(onClick = {
                                        val dup = CanvasClipboard(texts = listOf(item))
                                        pasteClipboardOntoPage(selPage, dup)
                                    }) {
                                        Text("Duplicate", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                                    }
                                    if (item.sourceStrokes.isNotEmpty()) {
                                        TextButton(onClick = {
                                            val id = item.id
                                            clearSelection()
                                            updatePageContent(
                                                selPgId,
                                                selPage.content.copy(
                                                    strokes = selPage.content.strokes + item.sourceStrokes,
                                                    texts = selPage.content.texts.filterNot { it.id == id },
                                                ),
                                            )
                                            showBanner("Reverted to ink", 1500L)
                                        }) {
                                            Text("Revert to Ink", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                                        }
                                    }
                                    TextButton(onClick = {
                                        val id = item.id
                                        clearSelection()
                                        updatePageContent(selPgId, selPage.content.copy(texts = selPage.content.texts.filterNot { it.id == id }))
                                    }) {
                                        Text("Delete", color = NoteFlowColors.DangerRed, fontSize = 12.sp)
                                    }
                                }
                            }
                            if (allSelShapeIdsNow.size == 1 && selPage != null) {
                                val sId = allSelShapeIdsNow.first()
                                val sh = selPage.content.shapes.firstOrNull { it.id == sId }
                                if (sh != null && DiagramLogic.isContainerShape(sh)) {
                                    TextButton(onClick = {
                                        connectingFromShapeId = sh.id
                                        activeTool = EditorTool.LASSO
                                    }) {
                                        Text("Connect →", color = Color(0xFFFDE68A), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                                TextButton(onClick = {
                                    clearSelection()
                                    val remaining = selPage.content.shapes.filterNot { it.id == sId }
                                    updatePageContent(
                                        selPgId,
                                        selPage.content.copy(shapes = DiagramLogic.updateConnectedArrows(remaining)),
                                    )
                                }) {
                                    Text("Delete Shape", color = NoteFlowColors.DangerRed, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Floating Paste button when clipboard has copied/cut items (Mi Canvas workflow!)
                if (canvasClipboard != null && !canvasClipboard!!.isEmpty && drawingShapeKind == null && connectingFromShapeId == null) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 18.dp, bottom = 14.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xEE1D222D))
                            .border(1.dp, Color(0xFF3B82F6).copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                            .clickable {
                                val clip = canvasClipboard ?: return@clickable
                                pasteClipboardOntoPage(currentPage, clip)
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, null, tint = Color(0xFF93C5FD), modifier = Modifier.size(16.dp))
                        Text("Paste", color = Color(0xFFBFDBFE), fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }

                // === BRUSH WIDTH, OPACITY, SENSITIVITY & ERASER MODE POPUP ===
                if (popover == ActivePopover.BRUSH) {
                    BrushSettingsPopover(
                        tool = activeTool,
                        strokeWidth = activeWidth,
                        opacity = activeOpacity,
                        colorArgb = activeColorArgb,
                        eraserMode = eraserMode,
                        onEraserModeChange = { m -> eraserMode = m },
                        sensitivity = activeSensitivity,
                        onSensitivityChange = { s ->
                            activeSensitivity = s
                            toolSensitivities[activeTool] = s
                        },
                        onStrokeWidthChange = { w ->
                            activeWidth = w
                            toolWidths[activeTool] = w
                        },
                        onOpacityChange = { op ->
                            activeOpacity = op
                            toolOpacities[activeTool] = op
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp),
                    )
                }

                if (popover == ActivePopover.COLOR) {
                    ColorPickerPopover(
                        colorArgb = activeColorArgb,
                        opacity = activeOpacity,
                        strokeWidth = activeWidth,
                        onColorChange = { presetColors[selectedPresetIdx] = it },
                        onOpacityChange = {
                            activeOpacity = it
                            toolOpacities[activeTool] = it
                        },
                        onStrokeWidthChange = {
                            activeWidth = it
                            toolWidths[activeTool] = it
                        },
                        onPickEyedropper = {
                            activeTool = EditorTool.EYEDROPPER
                            popover = ActivePopover.NONE
                            showBanner("Tap anywhere on a page to pick a color")
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 8.dp, end = 120.dp),
                    )
                }

                if (popover == ActivePopover.MORE) {
                    MoreOptionsPopover(
                        paperColor = paperColor,
                        paperTemplate = paperTemplate,
                        aspectRatio = aspectRatio,
                        drawWithFingers = drawWithFingers,
                        twoFingerUndo = twoFingerUndo,
                        autoBeautify = autoBeautify,
                        showAutoBeautify = !isDrawingCanvas,
                        beautifyFont = beautifyFont,
                        recLanguage = recLanguage,
                        pauseMs = pauseMs,
                        modelStatus = currentModelStatus,
                        onAutoBeautifyChange = {
                            autoBeautify = it
                            noteMeta = noteMeta.copy(autoBeautify = it)
                            app.localStore.upsertNote(noteMeta)
                            showBanner(if (it) "Auto-Beautify ON ✨" else "Auto-Beautify OFF", 1500L)
                        },
                        onBeautifyFontChange = {
                            beautifyFont = it
                            persistPrefs()
                        },
                        onRecLanguageChange = {
                            recLanguage = it
                            persistPrefs()
                            scope.launch { beautifyEngine.ensureModelReady(it.tag) }
                        },
                        onPauseMsChange = {
                            pauseMs = it
                            persistPrefs()
                        },
                        onDownloadModel = {
                            scope.launch {
                                showBanner("Downloading ${recLanguage.label} offline reader...", 4000L)
                                val ok = beautifyEngine.ensureModelReady(recLanguage.tag)
                                showBanner(if (ok) "${recLanguage.label} ready offline ✓" else "Download failed — check connection")
                            }
                        },
                        onPaperColorChange = { pc ->
                            val updatedPage = currentPage.copy(paperColor = pc.id, updatedAt = System.currentTimeMillis())
                            pages[currentPageIndex] = updatedPage
                            if (pc == PaperColor.BLACK && presetColors[0] == 0xFF1A1A1FL) presetColors[0] = 0xFFF0F0F2L
                            else if (pc != PaperColor.BLACK && presetColors[0] == 0xFFF0F0F2L) presetColors[0] = 0xFF1A1A1FL
                            scheduleSave(updatedPage)
                            showBanner("Page ${currentPageIndex + 1}: ${pc.label} paper", 1400L)
                        },
                        onPaperTemplateChange = { tmpl ->
                            val updatedPage = currentPage.copy(paperTemplate = tmpl.id, updatedAt = System.currentTimeMillis())
                            pages[currentPageIndex] = updatedPage
                            scheduleSave(updatedPage)
                            showBanner("Page ${currentPageIndex + 1}: ${tmpl.label}", 1400L)
                        },
                        onAspectRatioChange = { ar ->
                            // Apply paper size/orientation ONLY to the current page — never overwrite other pages!
                            val idx = currentPageIndex.coerceIn(0, pages.lastIndex)
                            val updatedPage = pages[idx].copy(
                                aspectRatio = ar.id,
                                content = pages[idx].content.copy(aspectRatio = ar.id),
                                updatedAt = System.currentTimeMillis(),
                            )
                            pages[idx] = updatedPage
                            canvasRef?.pages = pages.toList()
                            canvasRef?.refitPage(idx)
                            scheduleSave(updatedPage)
                            showBanner("Page ${idx + 1}: ${ar.label}", 1500L)
                        },
                        onInsertImage = {
                            popover = ActivePopover.NONE
                            val pg = currentPage
                            onPickImage { b64, w, h ->
                                val maxW = 560f
                                val ratio = if (w > 0) h.toFloat() / w.toFloat() else 0.75f
                                val targetW = minOf(maxW, w.toFloat().coerceAtLeast(220f))
                                val img = com.noteflow.pad.model.EmbeddedImageItem(
                                    x = 120f,
                                    y = 140f,
                                    width = targetW,
                                    height = targetW * ratio,
                                    jpegBase64 = b64,
                                )
                                updatePageContent(pg.id, pg.content.copy(images = pg.content.images + img))
                                showBanner("Image inserted on Page ${currentPageIndex + 1}")
                            }
                        },
                        onInsertText = {
                            popover = ActivePopover.NONE
                            val item = BeautifiedTextItem(
                                text = "",
                                x = 140f,
                                baselineY = 240f,
                                fontSize = 48f,
                                colorArgb = activeColorArgb,
                                alpha = 1f,
                                fontId = beautifyFont.id,
                            )
                            editingTextTarget = Triple(currentPage.id, item, true)
                        },
                        onInsertShape = { kind ->
                            startFreeShapeDraw(kind)
                        },
                        onBeautifyAll = {
                            popover = ActivePopover.NONE
                            val pg = currentPage
                            val ids = pg.content.strokes.map { it.id }.toSet()
                            scope.launch { runBeautifyOnIds(pg.id, ids, manualToast = true) }
                        },
                        onClearContent = {
                            popover = ActivePopover.NONE
                            showClearConfirm = true
                        },
                        onDrawWithFingersChange = {
                            drawWithFingers = it
                            persistPrefs()
                        },
                        onTwoFingerUndoChange = {
                            twoFingerUndo = it
                            persistPrefs()
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 8.dp, end = 12.dp),
                    )
                }

                if (popover == ActivePopover.PAGES) {
                    Surface(
                        modifier = Modifier
                            .align(if (pagesPopoverFromTop) Alignment.TopStart else Alignment.BottomStart)
                            .padding(
                                start = 14.dp,
                                top = if (pagesPopoverFromTop) 8.dp else 0.dp,
                                bottom = if (pagesPopoverFromTop) 0.dp else 60.dp,
                            )
                            .width(376.dp)
                            .border(1.dp, Color(0xFF4F4F4C), RoundedCornerShape(18.dp)),
                        color = Color(0xFF3B3B38),
                        shape = RoundedCornerShape(18.dp),
                        shadowElevation = 22.dp,
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Pages (${pages.size})", color = Color(0xFFF3F3F0), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Button(
                                    onClick = {
                                        popover = ActivePopover.NONE
                                        showAddPageDialog = true
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.AccentBlue),
                                ) {
                                    Icon(Icons.Outlined.Add, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Page", fontSize = 12.sp)
                                }
                            }
                            HorizontalDivider(color = Color(0xFF53534F), modifier = Modifier.padding(vertical = 8.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 420.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                pages.forEachIndexed { idx, pg ->
                                    val pc = PaperColor.fromId(pg.paperColor)
                                    val tmpl = PaperTemplate.fromId(pg.paperTemplate)
                                    val pgRatio = pg.effectiveAspectRatio(noteMeta.aspectRatio)
                                    val shortSize = pgRatio.label
                                        .replace("Default (Vertical)", "Default")
                                        .replace(" Portrait", " V")
                                        .replace(" Landscape", " H")
                                    val isActive = idx == currentPageIndex
                                    val hasContent = pg.content.strokes.isNotEmpty() ||
                                        pg.content.texts.isNotEmpty() ||
                                        pg.content.shapes.isNotEmpty() ||
                                        pg.content.images.isNotEmpty()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(if (isActive) NoteFlowColors.AccentBlueSoft else Color(0xFF2E2E2B))
                                            .border(
                                                1.dp,
                                                if (isActive) NoteFlowColors.AccentBlue.copy(alpha = 0.7f) else Color.Transparent,
                                                RoundedCornerShape(11.dp),
                                            )
                                            .clickable {
                                                currentPageIndex = idx
                                                refreshUndoFlags(pg.id)
                                                syncContrastSwatchForPage(pg)
                                                canvasRef?.scrollToPageId(pg.id)
                                                popover = ActivePopover.NONE
                                            }
                                            .padding(horizontal = 8.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            val isLand = pgRatio.pageWidth > pgRatio.pageHeight
                                            MiniPaperPreview(
                                                paperColor = pc,
                                                template = tmpl,
                                                modifier = Modifier.size(
                                                    width = if (isLand) 36.dp else 28.dp,
                                                    height = if (isLand) 26.dp else 36.dp,
                                                ),
                                            )
                                            Column {
                                                Text("Page ${idx + 1}", color = Color(0xFFF3F3F0), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                                Text("${pc.label} · ${tmpl.label} · $shortSize", color = Color(0xFFBDBDB7), fontSize = 10.5.sp, maxLines = 1)
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = { movePage(idx, idx - 1) },
                                                enabled = idx > 0,
                                                modifier = Modifier.size(30.dp),
                                            ) {
                                                Icon(
                                                    Icons.Outlined.ArrowUpward,
                                                    contentDescription = "Move page up",
                                                    tint = if (idx > 0) Color(0xFFE5E5E2) else Color(0xFF6B6B66),
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                            IconButton(
                                                onClick = { movePage(idx, idx + 1) },
                                                enabled = idx < pages.lastIndex,
                                                modifier = Modifier.size(30.dp),
                                            ) {
                                                Icon(
                                                    Icons.Outlined.ArrowDownward,
                                                    contentDescription = "Move page down",
                                                    tint = if (idx < pages.lastIndex) Color(0xFFE5E5E2) else Color(0xFF6B6B66),
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                            IconButton(
                                                onClick = { duplicatePageAt(idx) },
                                                modifier = Modifier.size(30.dp),
                                            ) {
                                                Icon(
                                                    Icons.Outlined.ContentCopy,
                                                    contentDescription = "Duplicate page",
                                                    tint = Color(0xFFD4D4CE),
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                            if (pages.size > 1) {
                                                IconButton(
                                                    onClick = {
                                                        if (hasContent) {
                                                            deletePageCandidateIdx = idx
                                                        } else {
                                                            deletePageAt(idx)
                                                        }
                                                    },
                                                    modifier = Modifier.size(30.dp),
                                                ) {
                                                    Icon(
                                                        Icons.Outlined.DeleteOutline,
                                                        contentDescription = "Delete page",
                                                        tint = Color(0xFFFCA5A5),
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // === CONCEPT 2 FLOATING TWO-RING RADIAL STYLUS PALETTE ===
                if (popover == ActivePopover.RADIAL) {
                    val density = LocalDensity.current
                    val palettePx = with(density) { RadialPaletteGeometry.BOX_SIZE_DP.toPx() }
                    val canvasW = constraints.maxWidth.toFloat()
                    val canvasH = constraints.maxHeight.toFloat()
                    val centerOffsetX = palettePx * RadialPaletteGeometry.CENTER_OFFSET_X
                    val centerOffsetY = palettePx * RadialPaletteGeometry.CENTER_OFFSET_Y
                    val clampedLeft = (radialAnchorX - centerOffsetX).coerceIn(8f, (canvasW - palettePx - 8f).coerceAtLeast(8f))
                    val clampedTop = (radialAnchorY - centerOffsetY).coerceIn(8f, (canvasH - palettePx - 8f).coerceAtLeast(8f))
                    radialBoxLeftPx = clampedLeft
                    radialBoxTopPx = clampedTop
                    radialBoxSizePx = palettePx

                    RadialToolPalette(
                        activeTool = activeTool,
                        presetColors = presetColors.toList(),
                        selectedPresetIdx = selectedPresetIdx,
                        hoveredHit = radialHoveredHit,
                        onSelectTool = { tool ->
                            drawingShapeKind = null
                            connectingFromShapeId = null
                            activeTool = tool
                            activeWidth = toolWidths[tool] ?: tool.defaultWidth
                            activeOpacity = toolOpacities[tool] ?: tool.defaultAlpha
                            radialHoveredHit = RadialHit.None
                            popover = ActivePopover.NONE
                        },
                        onUndo = {
                            radialHoveredHit = RadialHit.None
                            popover = ActivePopover.NONE
                            performUndo()
                        },
                        onSelectFixedColor = { argb ->
                            presetColors[selectedPresetIdx] = argb
                            radialHoveredHit = RadialHit.None
                            popover = ActivePopover.NONE
                        },
                        onSelectPresetIndex = { idx ->
                            if (idx in presetColors.indices) {
                                selectedPresetIdx = idx
                            }
                            radialHoveredHit = RadialHit.None
                            popover = ActivePopover.NONE
                        },
                        onInsertShape = { kind ->
                            startFreeShapeDraw(kind)
                            radialHoveredHit = RadialHit.None
                            popover = ActivePopover.NONE
                        },
                        onDismiss = {
                            radialHoveredHit = RadialHit.None
                            popover = ActivePopover.NONE
                        },
                        modifier = Modifier.offset {
                            IntOffset(clampedLeft.roundToInt(), clampedTop.roundToInt())
                        },
                    )
                }
            }
        }
    }

    editingTextTarget?.let { (pgId, item, isNew) ->
        EditTextItemDialog(
            item = item,
            isNew = isNew,
            onDismiss = { editingTextTarget = null },
            onSave = { newText, fontId, fontSize, bold ->
                editingTextTarget = null
                val pIdx = pageIndexById(pgId)
                if (newText.isBlank() || pIdx < 0) return@EditTextItemDialog
                val pg = pages[pIdx]
                if (isNew) {
                    val created = item.copy(text = newText, fontId = fontId, fontSize = fontSize, bold = bold)
                    updatePageContent(pgId, pg.content.copy(texts = pg.content.texts + created))
                } else {
                    val updatedItem = item.copy(text = newText, fontId = fontId, fontSize = fontSize, bold = bold)
                    val updatedList = pg.content.texts.map {
                        if (it.id == item.id) updatedItem else it
                    }
                    val nextShapes = if (updatedItem.groupId != null) {
                        val newBounds = PageRenderer.textBounds(app, updatedItem)
                        DiagramLogic.resizeAttachedFramesForText(pg.content.shapes, updatedItem, newBounds)
                    } else pg.content.shapes
                    updatePageContent(pgId, pg.content.copy(texts = updatedList, shapes = nextShapes))
                }
            },
            onDelete = {
                editingTextTarget = null
                val pIdx = pageIndexById(pgId)
                if (pIdx >= 0) {
                    clearSelection()
                    updatePageContent(pgId, pages[pIdx].content.copy(texts = pages[pIdx].content.texts.filterNot { it.id == item.id }))
                }
            },
            onRevertToInk = if (!isNew && item.sourceStrokes.isNotEmpty()) {
                {
                    editingTextTarget = null
                    val pIdx = pageIndexById(pgId)
                    if (pIdx >= 0) {
                        clearSelection()
                        updatePageContent(
                            pgId,
                            pages[pIdx].content.copy(
                                strokes = pages[pIdx].content.strokes + item.sourceStrokes,
                                texts = pages[pIdx].content.texts.filterNot { it.id == item.id },
                            ),
                        )
                        showBanner("Restored original handwriting")
                    }
                }
            } else null,
        )
    }

    if (showAddPageDialog) {
        var newPageColor by remember { mutableStateOf(paperColor) }
        var newPageTemplate by remember { mutableStateOf(paperTemplate) }
        var newPageRatio by remember { mutableStateOf(aspectRatio) }
        AlertDialog(
            onDismissRequest = { showAddPageDialog = false },
            containerColor = NoteFlowColors.PopoverBg,
            title = { Text("Add Page ${pages.size + 1} Below Page ${pages.size}", color = NoteFlowColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Only the new page uses these settings — existing pages stay unchanged.", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PaperColor.entries.forEach { pc ->
                            val selected = pc == newPageColor
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) NoteFlowColors.AccentBlueSoft else Color(0xFF232327))
                                    .border(1.2.dp, if (selected) NoteFlowColors.AccentBlue else Color(0xFF333339), RoundedCornerShape(10.dp))
                                    .clickable { newPageColor = pc }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(modifier = Modifier.size(16.dp).clip(CircleShape).background(Color(pc.bgArgb)).border(1.dp, Color(0xFF5A5A62), CircleShape))
                                Spacer(Modifier.width(6.dp))
                                Text(pc.label, color = NoteFlowColors.TextPrimary, fontSize = 11.sp)
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PaperTemplate.entries.forEach { tmpl ->
                            val selected = tmpl == newPageTemplate
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) NoteFlowColors.AccentBlueSoft else Color(0xFF232327))
                                    .border(1.2.dp, if (selected) NoteFlowColors.AccentBlue else Color(0xFF333339), RoundedCornerShape(10.dp))
                                    .clickable { newPageTemplate = tmpl }
                                    .padding(vertical = 7.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val isLand = newPageRatio.pageWidth > newPageRatio.pageHeight
                                MiniPaperPreview(
                                    paperColor = newPageColor,
                                    template = tmpl,
                                    modifier = Modifier.size(
                                        width = if (isLand) 46.dp else 34.dp,
                                        height = if (isLand) 32.dp else 44.dp,
                                    ),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(tmpl.label, color = if (selected) Color(0xFF93C5FD) else NoteFlowColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                    Text("Paper size & orientation", color = NoteFlowColors.TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF1E1E22))
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        AspectRatioOption.entries.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                pair.forEach { opt ->
                                    val selected = opt == newPageRatio
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) NoteFlowColors.AccentBlueSoft else Color(0xFF2B2B30))
                                            .border(1.dp, if (selected) NoteFlowColors.AccentBlue else Color.Transparent, RoundedCornerShape(8.dp))
                                            .clickable { newPageRatio = opt }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        val wDp = if (opt.pageWidth > opt.pageHeight) 14.dp else if (opt.pageWidth == opt.pageHeight) 11.dp else 9.dp
                                        val hDp = if (opt.pageHeight > opt.pageWidth) 13.dp else if (opt.pageWidth == opt.pageHeight) 11.dp else 9.dp
                                        Box(
                                            modifier = Modifier
                                                .size(width = wDp, height = hDp)
                                                .border(1.2.dp, if (selected) Color(0xFF93C5FD) else Color(0xFFC4C4BF), RoundedCornerShape(2.dp)),
                                        )
                                        Text(
                                            text = opt.label
                                                .replace("Default (Vertical)", "Default")
                                                .replace(" Portrait", " V")
                                                .replace(" Landscape", " H"),
                                            color = if (selected) Color(0xFFBFDBFE) else NoteFlowColors.TextPrimary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAddPageDialog = false
                        val newPage = PageData(
                            index = pages.size,
                            paperTemplate = newPageTemplate.id,
                            paperColor = newPageColor.id,
                            aspectRatio = newPageRatio.id,
                            content = PageContent(aspectRatio = newPageRatio.id),
                        )
                        pages.add(newPage)
                        val newIdx = pages.lastIndex
                        currentPageIndex = newIdx
                        refreshUndoFlags(newPage.id)
                        if (newPageColor == PaperColor.BLACK && presetColors[0] == 0xFF1A1A1FL) presetColors[0] = 0xFFF0F0F2L
                        else if (newPageColor != PaperColor.BLACK && presetColors[0] == 0xFFF0F0F2L) presetColors[0] = 0xFF1A1A1FL
                        scheduleSave(newPage)
                        // Sync immediately to the live canvas so we never clamp back to Page 1!
                        canvasRef?.pages = pages.toList()
                        canvasRef?.scrollToPageId(newPage.id)
                        showBanner("Added Page ${pages.size}: ${newPageColor.label} · ${newPageTemplate.label} · ${newPageRatio.label}", 1800L)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.AccentBlue),
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Add Page") }
            },
            dismissButton = {
                TextButton(onClick = { showAddPageDialog = false }) { Text("Cancel", color = NoteFlowColors.TextSecondary) }
            },
        )
    }

    deletePageCandidateIdx?.let { targetIdx ->
        if (targetIdx in pages.indices && pages.size > 1) {
            AlertDialog(
                onDismissRequest = { deletePageCandidateIdx = null },
                containerColor = Color(0xFF3B3B38),
                title = { Text("Delete Page ${targetIdx + 1}?", color = Color(0xFFF3F3F0)) },
                text = {
                    Text(
                        "Page ${targetIdx + 1} and its notes will be removed permanently. Other pages will stay intact and renumber cleanly.",
                        color = Color(0xFFC4C4BF),
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            deletePageCandidateIdx = null
                            deletePageAt(targetIdx)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.DangerRed),
                    ) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { deletePageCandidateIdx = null }) {
                        Text("Cancel", color = Color(0xFFF3F3F0))
                    }
                },
            )
        } else {
            deletePageCandidateIdx = null
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = NoteFlowColors.PopoverBg,
            title = { Text("Clear Page ${currentPageIndex + 1}?", color = NoteFlowColors.TextPrimary) },
            text = { Text("All ink, text, shapes, and images on Page ${currentPageIndex + 1} will be cleared (other pages stay untouched; Undo still works).", color = NoteFlowColors.TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        val pgId = currentPage.id
                        if (pendingPageId == pgId) pendingStrokeIds.clear()
                        clearSelection()
                        updatePageContent(pgId, PageContent())
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.DangerRed),
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel", color = NoteFlowColors.TextPrimary) }
            },
        )
    }

    if (showRenameDialog) {
        var newTitle by remember(noteMeta.title) { mutableStateOf(noteMeta.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = NoteFlowColors.PopoverBg,
            title = { Text("Rename Note", color = NoteFlowColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NoteFlowColors.AccentBlue,
                        unfocusedBorderColor = NoteFlowColors.PopoverBorder,
                        focusedTextColor = NoteFlowColors.TextPrimary,
                        unfocusedTextColor = NoteFlowColors.TextPrimary,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRenameDialog = false
                        val trimmed = newTitle.trim()
                        if (trimmed.isNotEmpty()) scheduleSave(currentPage, noteMeta.copy(title = trimmed))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.AccentBlue),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel", color = NoteFlowColors.TextSecondary) }
            },
        )
    }
}
