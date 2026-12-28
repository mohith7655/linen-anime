package com.noteflow.pad.ui.screens

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.noteflow.pad.BuildConfig
import com.noteflow.pad.NoteFlowApplication
import com.noteflow.pad.engine.BeautifyEngine
import com.noteflow.pad.engine.DiagramLogic
import com.noteflow.pad.engine.InkContrast
import com.noteflow.pad.engine.LinenInks
import com.noteflow.pad.engine.ModelStatus
import com.noteflow.pad.engine.Moving
import com.noteflow.pad.engine.PageRenderer
import com.noteflow.pad.engine.PageScaling
import com.noteflow.pad.engine.Pick
import com.noteflow.pad.engine.Picking
import com.noteflow.pad.engine.SelectionScaling
import com.noteflow.pad.engine.TextSizing
import com.noteflow.pad.engine.Touched
import com.noteflow.pad.engine.certainty
import com.noteflow.pad.engine.corrected
import com.noteflow.pad.engine.isDoubtful
import com.noteflow.pad.engine.linesOf
import com.noteflow.pad.engine.moved
import com.noteflow.pad.engine.otherReadings
import com.noteflow.pad.engine.strokesInBeautifyBox
import com.noteflow.pad.engine.withInkMoved
import com.noteflow.pad.engine.without
import com.noteflow.pad.model.AppThemeMode
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.BeautifyFont
import com.noteflow.pad.model.CanvasClipboard
import com.noteflow.pad.model.ChapterInfo
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.EraserMode
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookChapters
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.RulerState
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.model.TextSizeChoice
import com.noteflow.pad.model.UndoHistory
import com.noteflow.pad.model.UserPrefs
import com.noteflow.pad.ui.components.AutoBeautifyPopover
import com.noteflow.pad.ui.components.BarButton
import com.noteflow.pad.ui.components.BeautifyButton
import com.noteflow.pad.ui.components.BrushSettingsPopover
import com.noteflow.pad.ui.components.ChapterChoices
import com.noteflow.pad.ui.components.ColorPickerPopover
import com.noteflow.pad.ui.components.DialogLabel
import com.noteflow.pad.ui.components.EditPageFormatDialog
import com.noteflow.pad.ui.components.EditorBars
import com.noteflow.pad.ui.components.FloatingPill
import com.noteflow.pad.ui.components.InkButton
import com.noteflow.pad.ui.components.InkButtonStyle
import com.noteflow.pad.ui.components.InkOrbButton
import com.noteflow.pad.ui.components.InkTextField
import com.noteflow.pad.ui.components.LinenIcons
import com.noteflow.pad.ui.components.MoreOptionsPopover
import com.noteflow.pad.ui.components.PaperColorChoices
import com.noteflow.pad.ui.components.PaperDialog
import com.noteflow.pad.ui.components.PaperMenu
import com.noteflow.pad.ui.components.PaperMenuItem
import com.noteflow.pad.ui.components.PaperSizeChoices
import com.noteflow.pad.ui.components.PaperTemplateChoices
import com.noteflow.pad.ui.components.RadialHit
import com.noteflow.pad.ui.components.RadialPaletteGeometry
import com.noteflow.pad.ui.components.RadialToolPalette
import com.noteflow.pad.ui.components.ScrollingPanel
import com.noteflow.pad.ui.components.SecondBarToggleButton
import com.noteflow.pad.ui.components.Segment
import com.noteflow.pad.ui.components.Segments
import com.noteflow.pad.ui.components.SizeBar
import com.noteflow.pad.ui.components.SmallBarButton
import com.noteflow.pad.ui.components.StylusCanvasView
import com.noteflow.pad.ui.components.ThumbnailsSidebar
import com.noteflow.pad.ui.components.ThumbnailsSidebarWidth
import com.noteflow.pad.ui.components.ToolButton
import com.noteflow.pad.ui.components.TopBar
import com.noteflow.pad.ui.components.TopBarButton
import com.noteflow.pad.ui.components.TopBarSizes
import com.noteflow.pad.ui.components.onDoubleTap
import com.noteflow.pad.ui.components.overPage
import com.noteflow.pad.ui.components.points
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.NoteFlowTheme
import com.noteflow.pad.ui.theme.PaperTheme
import com.noteflow.pad.ui.theme.paperSheet
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private enum class ActivePopover { NONE, BRUSH, COLOR, BEAUTIFY, MORE, PAGES, EXPORT, RADIAL }
private enum class AddNotebookItemMode { PAGE, UNLIMITED_CANVAS, CHAPTER }

/** The button of the second bar that opens the same panel as the last one in the bar across the top. */
private const val MORE_IN_SECOND_BAR = "More in the second bar"

/** Lightweight format key so root EditorScreen UI never recomposes when strokes are added to a page. */
private data class ActivePageFormat(
    val id: String,
    val paperTemplate: String,
    val paperColor: String,
    val aspectRatio: AspectRatioOption,
    val isUnlimitedCanvas: Boolean,
)

/** Words that were just converted, for the banner to show. As a question it goes through them [at] one after the other. */
private data class ReadWords(val pageId: String, val textIds: List<String>, val isQuestion: Boolean, val at: Int = 0) {
    val textId: String get() = textIds[at]
}

/** A page whose text follows the size bar: how to scale it, and what that has made of the page so far. */
private class PageSizing(val pageId: String, val scaling: PageScaling, val shown: PageContent)

/** Something is being moved or resized on a page. It is saved when that ends, and all of it is one step to undo. */
private class Drag(val pageId: String, val before: PageContent) {
    /** What it has made of the page so far. */
    var shown = before
    var moving: Moving? = null
    var scaling: SelectionScaling? = null
}

/** Another reading, with its chance if that is known. */
private fun readingLabel(text: String, percent: Int?) = text.take(20) + if (percent == null) "" else " · $percent%"

/** A small thing to tap, in the banner at the top or in the selection bar. */
@Composable
private fun ChipButton(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = NoteFlowColors.TextPrimary,
        fontFamily = NoteFlowFonts.Body,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(NoteFlowColors.AccentBlueSoft)
            .border(1.5.dp, NoteFlowColors.AccentBlue, RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/** Something to do with what is selected on the page. */
@Composable
private fun SelectionAction(
    label: String,
    icon: ImageVector? = null,
    color: Color = NoteFlowColors.TextPrimary,
    strong: Boolean = false,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick) {
        if (icon != null) {
            Icon(icon, null, modifier = Modifier.size(16.dp), tint = color)
            Spacer(Modifier.width(5.dp))
        }
        Text(label, color = color, fontFamily = NoteFlowFonts.Body, fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium, fontSize = 13.sp)
    }
}

/** Lets a row that scrolls sideways fade out where it goes on. */
private fun Modifier.fadingEnds(scroll: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val wide = 28.dp.toPx()
        fun fade(more: Int, end: Float, inside: Float) {
            if (more <= 0) return
            val left = Color.Black.copy(alpha = 1f - (more / wide).coerceAtMost(1f))
            drawRect(Brush.horizontalGradient(0f to left, 1f to Color.Black, startX = end, endX = inside), blendMode = BlendMode.DstIn)
        }
        fade(scroll.value, 0f, wide)
        fade(scroll.maxValue - scroll.value, size.width, size.width - wide)
    }

/** How large the selected text is. The buttons and the bar between them change only that text. */
@Composable
private fun SelectedTextSize(texts: List<BeautifiedTextItem>, onStep: (Float) -> Unit, onDrag: (Float) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    // While the text is moved, its size stays the same.
    val sizes = texts.map { it.fontId to it.fontSize }
    val capHeight = remember(sizes) { TextSizing.usualCapHeight(context, texts) }
    val points = remember(sizes) { sizes.distinct().map { (font, size) -> points(size * TextSizing.capitals(context, font)) } }
    IconButton(onClick = { onStep(-TextSizing.STEP) }, enabled = texts.maxOf { it.fontSize } > TextSizing.MIN) {
        Icon(LinenIcons.TextSmaller, "Decrease text size", modifier = Modifier.size(20.dp), tint = NoteFlowColors.TextPrimary)
    }
    SizeBar(capHeight, isSet = true, onDrag, onDone, Modifier.width(132.dp), name = "Size of the selected text")
    IconButton(onClick = { onStep(TextSizing.STEP) }, enabled = texts.minOf { it.fontSize } < TextSizing.MAX) {
        Icon(LinenIcons.TextLarger, "Increase text size", modifier = Modifier.size(20.dp), tint = NoteFlowColors.TextPrimary)
    }
    Text(
        (if (points.min() == points.max()) "${points.min()}" else "${points.min()}–${points.max()}") + " pt",
        color = NoteFlowColors.TextPrimary, fontSize = 13.sp, fontFamily = NoteFlowFonts.Label, fontWeight = FontWeight.Bold, maxLines = 1,
        // As wide as three digits, so the bar stays under the finger
        modifier = Modifier.widthIn(min = 50.dp),
    )
}

@Composable
fun EditorScreen(
    app: NoteFlowApplication,
    initialNote: NoteMeta,
    initialPrefs: UserPrefs,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    /** The paper of the page behind the navigation bar, or null while nothing is behind it. */
    onPaperBehindNavigationBar: (PaperColor?) -> Unit = {},
    /** True while the canvas is locked. Then the clock, the battery and the navigation bar go away too. */
    onHideSystemBars: (Boolean) -> Unit = {},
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
            addAll(app.localStore.openPages(initialNote.id, initialNote.paperTemplate, initialNote.paperColor))
        }
    }
    DisposableEffect(initialNote.id) {
        onDispose { app.localStore.closePages(initialNote.id) }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, initialNote.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                app.localStore.flushStagedSaves()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var currentPageIndex by remember(initialNote.id) { mutableIntStateOf(0) }
    fun currentPage(): PageData = pages.getOrElse(currentPageIndex) { pages.first() }
    val pageCount by remember(initialNote.id) { derivedStateOf { pages.size } }
    val activePageFormat by remember(initialNote.id, noteMeta.aspectRatio) {
        derivedStateOf {
            val pg = pages.getOrElse(currentPageIndex) { pages.first() }
            ActivePageFormat(
                id = pg.id,
                paperTemplate = pg.paperTemplate,
                paperColor = pg.paperColor,
                aspectRatio = pg.effectiveAspectRatio(noteMeta.aspectRatio),
                isUnlimitedCanvas = pg.isUnlimitedCanvas,
            )
        }
    }
    val isSinglePage = noteMeta.notebookId == null && pageCount == 1
    val isDrawingCanvas = isSinglePage && !noteMeta.singlePageNote

    // Per-page undo history stacks so Undo/Redo always targets the active visible page accurately
    val undoStacks = remember(initialNote.id) { mutableMapOf<String, UndoHistory>() }
    fun historyFor(pageId: String): UndoHistory = undoStacks.getOrPut(pageId) { UndoHistory() }

    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    fun refreshUndoFlags(pageId: String = currentPage().id) {
        val h = historyFor(pageId)
        canUndo = h.canUndo
        canRedo = h.canRedo
    }

    // Tool, width & opacity state (remembered independently per pen/brush, with 3 default colors per paper color!)
    var activeTool by remember { mutableStateOf(EditorTool.BALLPOINT) }
    val paperPalettes = remember(initialNote.id) {
        mutableMapOf(
            PaperColor.WHITE to (initialPrefs.whiteInkPresets?.takeIf { it.size == 3 } ?: LinenInks.defaultsFor(PaperColor.WHITE)).toMutableList(),
            PaperColor.BLACK to (initialPrefs.blackInkPresets?.takeIf { it.size == 3 } ?: LinenInks.defaultsFor(PaperColor.BLACK)).toMutableList(),
            PaperColor.CREAM to (initialPrefs.creamInkPresets?.takeIf { it.size == 3 } ?: LinenInks.defaultsFor(PaperColor.CREAM)).toMutableList(),
        )
    }
    val presetColors = remember(initialNote.id) {
        val paper = PaperColor.fromId(pages.firstOrNull()?.paperColor ?: initialNote.paperColor)
        (paperPalettes[paper] ?: LinenInks.defaultsFor(paper)).toMutableStateList()
    }
    var selectedPresetIdx by remember { mutableIntStateOf(0) }
    var showSecondBar by remember(initialNote.id) { mutableStateOf(false) }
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
    var toolBeforeEyedropper by remember { mutableStateOf(EditorTool.BALLPOINT) }
    var eraserMode by remember { mutableStateOf(EraserMode.PIXEL) }
    var rulerState by remember { mutableStateOf(RulerState()) }
    var canvasClipboard by remember { mutableStateOf<CanvasClipboard?>(null) }
    val androidClipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    // One switch for every note, so that off stays off. A drawing canvas never reads anything.
    var convertsAsIWrite by remember { mutableStateOf(initialPrefs.autoBeautify) }
    val autoBeautify by remember(initialNote.id, isDrawingCanvas) { derivedStateOf { convertsAsIWrite && !isDrawingCanvas } }
    var beautifyFont by remember { mutableStateOf(BeautifyFont.choiceFor(initialPrefs.preferredFont)) }
    var textSize by remember { mutableStateOf(TextSizeChoice.fromId(initialPrefs.textSize)) }
    var pauseMs by remember { mutableIntStateOf(initialPrefs.pauseMs) }
    var detectShapes by remember { mutableStateOf(initialPrefs.detectShapes) }
    var drawWithFingers by remember { mutableStateOf(initialPrefs.drawWithFingers) }
    var twoFingerUndo by remember { mutableStateOf(initialPrefs.twoFingerUndo) }
    var fullScreenPage by remember { mutableStateOf(initialPrefs.fullScreenPage) }
    // Locked, only the page and what writes on it are on the screen: the tools, the colors, undo and redo. The page still moves and zooms.
    var canvasLocked by remember(initialNote.id) { mutableStateOf(false) }
    val zoomReadout = remember { ZoomReadoutState(100) }

    var popover by remember { mutableStateOf(ActivePopover.NONE) }
    // "Share" and "More" are in both bars. What they open belongs to the one that was tapped.
    var openedInSecondBar by remember { mutableStateOf(false) }
    // The middle of each button that a panel opens below, in pixels: by tool, by the number of a color, or by its name
    val panelMiddles = remember { mutableStateMapOf<Any, Float>() }
    var selectionPageId by remember { mutableStateOf<String?>(null) }
    var selectedStrokeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedTextId by remember { mutableStateOf<String?>(null) }
    var selectedTextIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedShapeId by remember { mutableStateOf<String?>(null) }
    var selectedShapeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedGroupId by remember { mutableStateOf<String?>(null) }
    var connectingFromShapeId by remember { mutableStateOf<String?>(null) }
    var drawingShapeKind by remember { mutableStateOf<ShapeKind?>(null) }
    var selectingBeautifyBox by remember { mutableStateOf(false) }
    var selectingTextToBeautify by remember { mutableStateOf(false) }
    var lastTappedInkCoord by remember { mutableStateOf<Triple<String, Float, Float>?>(null) }
    var maximizedCanvasPageId by remember(initialNote.id) { mutableStateOf<String?>(null) }
    var recognizingPageId by remember { mutableStateOf<String?>(null) }
    var recognizingBoxes by remember { mutableStateOf<List<FloatRect>>(emptyList()) }
    var statusBanner by remember { mutableStateOf("") }
    var bannerAction by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var bannerJob by remember { mutableStateOf<Job?>(null) }
    var bannerWords by remember { mutableStateOf<ReadWords?>(null) }
    var pageSizing by remember { mutableStateOf<PageSizing?>(null) }

    var editingTextTarget by remember { mutableStateOf<Triple<String, BeautifiedTextItem, Boolean>?>(null) } // pageId, item, isNew
    var menuTextId by remember { mutableStateOf<String?>(null) } // The text that comes from "Insert text"
    var showClearConfirm by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showAddPageDialog by remember { mutableStateOf(false) }
    var addDialogInitialMode by remember { mutableStateOf(AddNotebookItemMode.PAGE) }
    var addDialogTargetChapterId by remember { mutableStateOf<String?>(null) }
    var renamingChapter by remember { mutableStateOf<ChapterInfo?>(null) }
    var deletingChapter by remember { mutableStateOf<ChapterInfo?>(null) }
    var editingPageIdx by remember { mutableStateOf<Int?>(null) }
    var thumbnailsDockRight by remember { mutableStateOf(false) }
    var bookmarkedPageIds by remember(initialNote.id) { mutableStateOf<Set<String>>(emptySet()) }
    var deletePageId by remember { mutableStateOf<String?>(null) }
    var radialAnchorX by remember { mutableFloatStateOf(0f) }
    var radialAnchorY by remember { mutableFloatStateOf(0f) }
    // The room for what floats over the page, in pixels
    var overlaySize by remember { mutableStateOf(IntSize.Zero) }
    var radialHoveredHit by remember { mutableStateOf<RadialHit>(RadialHit.None) }
    var canvasRef by remember { mutableStateOf<StylusCanvasView?>(null) }

    val pendingInk = remember(initialNote.id) { PendingHandwriting() }
    val recognitionMutex = remember(initialNote.id) { Mutex() }
    var inkRevision by remember(initialNote.id) { mutableIntStateOf(0) }
    val penTouchingFlow = remember(initialNote.id) { MutableStateFlow(false) }
    var localDiskSaveJob by remember { mutableStateOf<Job?>(null) }
    var saveJob by remember { mutableStateOf<Job?>(null) }
    var drag by remember { mutableStateOf<Drag?>(null) }

    fun hideBanner() {
        bannerJob?.cancel()
        statusBanner = ""
        bannerWords = null
    }

    fun showBanner(msg: String, durationMs: Long = 2600L, action: Pair<String, () -> Unit>? = null, words: ReadWords? = null) {
        statusBanner = msg
        bannerAction = action
        bannerWords = words
        bannerJob?.cancel()
        bannerJob = scope.launch {
            delay(durationMs)
            hideBanner()
        }
    }

    fun persistPrefs() {
        val updated = initialPrefs.copy(
            preferredFont = beautifyFont.id,
            textSize = textSize.id,
            autoBeautify = convertsAsIWrite,
            pauseMs = pauseMs,
            detectShapes = detectShapes,
            drawWithFingers = drawWithFingers,
            twoFingerUndo = twoFingerUndo,
            fullScreenPage = fullScreenPage,
            themeMode = themeMode.id,
            whiteInkPresets = paperPalettes[PaperColor.WHITE]?.toList(),
            blackInkPresets = paperPalettes[PaperColor.BLACK]?.toList(),
            creamInkPresets = paperPalettes[PaperColor.CREAM]?.toList(),
            updatedAt = System.currentTimeMillis(),
        )
        app.localStore.savePrefs(updated)
        onPrefsChanged(updated)
    }

    fun pageIndexById(pageId: String): Int = pages.indexOfFirst { it.id == pageId }

    fun scheduleSave(page: PageData, syncMeta: NoteMeta = noteMeta) {
        val ratioId = page.aspectRatio ?: page.content.aspectRatio ?: syncMeta.aspectRatio
        val pageToSave = if (page.aspectRatio == ratioId && page.content.aspectRatio == ratioId) {
            page
        } else {
            page.copy(
                aspectRatio = ratioId,
                content = page.content.copy(aspectRatio = ratioId),
            )
        }
        val first = pages.firstOrNull() ?: pageToSave
        val preview = if (first.content.texts.isNotEmpty()) {
            first.content.texts.joinToString(" ") { it.text }.take(180)
        } else if (first.content.strokes.isNotEmpty()) {
            "${first.content.strokes.size} ink strokes"
        } else ""
        val nextMeta = syncMeta.copy(
            pageCount = pages.size,
            previewText = preview,
            autoBeautify = autoBeautify,
            updatedAt = System.currentTimeMillis(),
        )
        if (noteMeta.title != nextMeta.title ||
            noteMeta.pageCount != nextMeta.pageCount ||
            noteMeta.autoBeautify != nextMeta.autoBeautify ||
            noteMeta.aspectRatio != nextMeta.aspectRatio
        ) {
            noteMeta = nextMeta
        }
        // Stage in O(1) memory (~2 microseconds) so ACTION_UP never stalls on Gson or disk I/O!
        app.localStore.stagePageAndNote(syncMeta.id, pageToSave, nextMeta)

        localDiskSaveJob?.cancel()
        localDiskSaveJob = scope.launch(Dispatchers.IO) {
            delay(240L)
            runCatching { app.localStore.flushStagedSaves() }
        }

        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1800L)
            withContext(Dispatchers.IO) {
                runCatching { app.localStore.flushStagedSaves() }
            }
            runCatching { app.firebaseSync.pushNoteAndPages(nextMeta, pages.toList()) }
            if (app.localStore.loadPrefs().autoDrivePdf) {
                app.localStore.enqueueDriveBackup(nextMeta.id)
            }
        }
    }

    /** Shows how far a drag has come. Saving takes a moment, so that waits until the pen lifts. */
    fun showDrag(going: Drag, content: PageContent) {
        val idx = pageIndexById(going.pageId)
        if (idx < 0) return
        pages[idx] = pages[idx].copy(content = content)
        going.shown = content
    }

    fun finishDrag() {
        val done = drag ?: return
        drag = null
        val idx = pageIndexById(done.pageId)
        val page = pages.getOrNull(idx) ?: return
        val content = done.moving?.let { page.content.withInkMoved(it.what.texts, it.x, it.y) } ?: page.content
        if (content == done.before) return
        historyFor(page.id).record(done.before)
        refreshUndoFlags(page.id)
        pages[idx] = page.copy(content = content, updatedAt = System.currentTimeMillis())
        scheduleSave(pages[idx])
    }

    /** Puts what was being dragged back to where it was. */
    fun takeBackDrag() {
        val undone = drag ?: return
        drag = null
        val idx = pageIndexById(undone.pageId)
        if (idx >= 0 && pages[idx].content === undone.shown) pages[idx] = pages[idx].copy(content = undone.before)
    }

    /** The drag that is going on. If something else has changed the page since, a new one begins. */
    fun dragOn(page: PageData): Drag {
        drag?.takeIf { it.pageId == page.id && it.shown === page.content }?.let { return it }
        finishDrag()
        return Drag(page.id, pages.firstOrNull { it.id == page.id }?.content ?: page.content).also { drag = it }
    }

    fun flushAllPagesAndGetMeta(syncMeta: NoteMeta = noteMeta): NoteMeta {
        finishDrag()
        localDiskSaveJob?.cancel()
        app.localStore.flushStagedSaves()
        val normalized = pages.mapIndexed { idx, pg ->
            val ratioId = pg.aspectRatio ?: pg.content.aspectRatio ?: syncMeta.aspectRatio
            val next = pg.copy(
                index = idx,
                aspectRatio = ratioId,
                content = pg.content.copy(aspectRatio = ratioId),
                updatedAt = if (pg.index == idx) pg.updatedAt else System.currentTimeMillis(),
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

    fun updatePageContent(pageId: String, newContent: PageContent, recordUndo: Boolean = true) {
        finishDrag()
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

    /** Asks about the next of [words] that the reader was not sure of. After the last one the banner goes away. */
    fun askAbout(words: ReadWords) {
        val texts = pages.firstOrNull { it.id == words.pageId }?.content?.texts.orEmpty().associateBy { it.id }
        val at = (words.at until words.textIds.size).firstOrNull { texts[words.textIds[it]]?.isDoubtful == true } ?: return hideBanner()
        val item = texts.getValue(words.textIds[at])
        val count = if (words.textIds.size > 1) " · ${at + 1} of ${words.textIds.size}" else ""
        showBanner("Did you write \"${item.text.take(28)}\"? ${item.certainty}% sure$count", 7000L, words = words.copy(at = at))
    }

    /** Tells what was read and how sure that is. What may well be wrong becomes a question. */
    fun showReadings(pageId: String, items: List<BeautifiedTextItem>) {
        val doubtful = items.filter { it.isDoubtful }.sortedBy { it.certainty }
        if (doubtful.isNotEmpty()) return askAbout(ReadWords(pageId, doubtful.map { it.id }, isQuestion = true))
        val text = items.joinToString(" ") { it.text }
        val sure = items.mapNotNull { it.certainty }
        showBanner(
            "Beautified: \"${if (text.length > 28) text.take(27) + "…" else text}\"" + if (sure.isEmpty()) "" else " · ${sure.average().roundToInt()}% sure",
            if (items.size == 1) 5500L else 2600L,
            words = items.singleOrNull()?.let { ReadWords(pageId, listOf(it.id), isQuestion = false) },
        )
    }

    /** Puts the reading that the user picked in the place of [item]. The one it has now can be picked as well. */
    fun pickReading(pageId: String, item: BeautifiedTextItem, text: String) {
        val content = pages.firstOrNull { it.id == pageId }?.content ?: return
        val next = item.corrected(text)
        updatePageContent(
            pageId,
            content.copy(
                texts = content.texts.map { if (it.id == item.id) next else it },
                shapes = if (next.groupId == null) content.shapes else DiagramLogic.resizeAttachedFramesForText(content.shapes, next, PageRenderer.textBounds(app, next)),
            ),
            recordUndo = text != item.text,
        )
    }

    /** The distance between the lines on ruled paper. */
    fun ruleOf(page: PageData): Float? = PageRenderer.RULED_SPACING.takeIf { PaperTemplate.fromId(page.paperTemplate) == PaperTemplate.LINED }

    fun scalingOf(page: PageData, content: PageContent): PageScaling {
        if (page.isUnlimitedCanvas) {
            return PageScaling(app, content, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, ruleOf(page))
        }
        val paper = page.effectiveAspectRatio(noteMeta.aspectRatio)
        return PageScaling(app, content, paper.pageWidth, paper.pageHeight, ruleOf(page))
    }

    /** Sets the size for all text to come, and changes that on the page along with it. A whole drag is one step to undo. */
    fun resizePageText(capHeight: Float) {
        textSize = TextSizeChoice(capHeight)
        // The finger may be ahead of what is on the screen.
        val page = pages.getOrNull(pageIndexById(currentPage().id)) ?: return
        val going = pageSizing?.takeIf { it.pageId == page.id && it.shown === page.content }
        val scaling = going?.scaling ?: scalingOf(page, page.content)
        val next = scaling.at(capHeight)
        if (next == page.content) return
        updatePageContent(page.id, next, recordUndo = going == null)
        pageSizing = PageSizing(page.id, scaling, next)
    }

    /**
     * Selects things on a page.
     *
     * @param textId the word that was tapped, which can be edited although its whole line is selected.
     * @param shapeId the box that was tapped, which has handles although what is in it is selected as well.
     */
    fun select(pageId: String, what: Pick, textId: String? = null, shapeId: String? = null, groupId: String? = null) {
        finishDrag()
        selectionPageId = pageId.takeIf { !what.isEmpty }
        selectedStrokeIds = what.strokes
        selectedTextIds = what.texts
        selectedTextId = textId ?: what.texts.singleOrNull().takeIf { what.size == 1 }
        selectedShapeIds = what.shapes
        selectedShapeId = shapeId ?: what.shapes.singleOrNull().takeIf { what.size == 1 }
        selectedGroupId = groupId
        connectingFromShapeId = null
        if (what.strokes.isEmpty()) lastTappedInkCoord = null
    }

    fun clearSelection() = select("", Pick())

    fun picking(content: PageContent) = Picking(content, isDrawingCanvas) { PageRenderer.textBounds(app, it) }

    /** What is selected, with all that belongs to its group by now. */
    fun selectedOn(content: PageContent): Pick {
        val picked = Pick(selectedStrokeIds, selectedTextIds, selectedShapeIds)
        return selectedGroupId?.let { picked + picking(content).group(it) } ?: picked
    }

    /** Selects a word with its whole line, or a box with what is in it. [alone] leaves the rest out. A group always stays together. */
    fun selectTouched(pageId: String, what: Touched, alone: Boolean = false) {
        val content = pages.firstOrNull { it.id == pageId }?.content ?: return
        when (what) {
            is Touched.Text -> {
                val groupId = content.texts.firstOrNull { it.id == what.id }?.groupId
                val all = when {
                    groupId != null -> picking(content).group(groupId)
                    alone -> Pick(texts = setOf(what.id))
                    else -> Pick(texts = picking(content).lineOf(what.id).mapTo(mutableSetOf()) { it.id })
                }
                select(pageId, all, textId = what.id, groupId = groupId)
            }
            is Touched.Shape -> {
                val shape = content.shapes.firstOrNull { it.id == what.id } ?: return
                val all = when {
                    shape.groupId != null -> picking(content).group(shape.groupId)
                    alone -> Pick(shapes = setOf(shape.id))
                    else -> picking(content).withContents(shape)
                }
                select(pageId, all, shapeId = shape.id, groupId = shape.groupId)
            }
            is Touched.Sketch -> select(pageId, what.all)
        }
    }

    /** Another tap goes from a line to the word that was tapped, or from a box and what is in it to the box alone, and back. */
    fun tapSelected(pageId: String, what: Touched) {
        if (selectedGroupId != null) return
        fun picked() = Pick(selectedStrokeIds, selectedTextIds, selectedShapeIds)
        val before = picked()
        selectTouched(pageId, what)
        if (picked() == before) selectTouched(pageId, what, alone = true)
    }

    /** Moves what is selected along with the pen. */
    fun moveSelected(pageId: String, dx: Float, dy: Float) {
        val page = pages.firstOrNull { it.id == pageId } ?: return
        val going = dragOn(page)
        val moving = going.moving ?: run {
            val paper = page.effectiveAspectRatio(noteMeta.aspectRatio)
            val what = selectedOn(page.content)
            val box = FloatRect.unionAll(
                page.content.strokes.filter { it.id in what.strokes }.map { it.bounds() } +
                    page.content.texts.filter { it.id in what.texts }.map { PageRenderer.textBounds(app, it) } +
                    page.content.shapes.filter { it.id in what.shapes }.map { DiagramLogic.shapeRect(it) },
            )
            Moving(what, box, paper.pageWidth, paper.pageHeight, unlimited = page.isUnlimitedCanvas).also { going.moving = it }
        }
        val (x, y) = moving.step(dx, dy)
        if (x != 0f || y != 0f) showDrag(going, going.shown.moved(moving.what, x, y, withInk = false))
    }

    /** Resizes only the text that is selected. While a drag goes on, [resize] always starts from how the page was before it. */
    fun resizeSelectedText(resize: SelectionScaling.() -> PageContent) {
        val page = pages.firstOrNull { it.id == selectionPageId } ?: return
        val going = dragOn(page)
        val scaling = going.scaling ?: run {
            val paper = page.effectiveAspectRatio(noteMeta.aspectRatio)
            val w = if (page.isUnlimitedCanvas) Float.POSITIVE_INFINITY else paper.pageWidth
            val h = if (page.isUnlimitedCanvas) Float.POSITIVE_INFINITY else paper.pageHeight
            SelectionScaling(app, page.content, selectedOn(page.content).texts, w, h, ruleOf(page))
        }.also { going.scaling = it }
        val next = scaling.resize()
        if (next != going.shown) showDrag(going, next)
    }

    /** Moves the handle of a shape. The end of an arrow comes loose from its box until it is let go. */
    fun resizeShape(pageId: String, shapeId: String, left: Float, top: Float, right: Float, bottom: Float, commit: Boolean) {
        val going = dragOn(pages.firstOrNull { it.id == pageId } ?: return)
        val shapes = going.shown.shapes
        val resized = shapes.map { shape ->
            if (shape.id != shapeId) return@map shape
            val next = shape.copy(left = left, top = top, right = right, bottom = bottom)
            if (shape.kind != ShapeKind.ARROW.id) return@map next
            val from = if (commit) DiagramLogic.findShapeAtPoint(shapes, left, top, pad = 40f, excludeId = shapeId) else null
            val to = if (commit) DiagramLogic.findShapeAtPoint(shapes, right, bottom, pad = 40f, excludeId = from?.id ?: shapeId) else null
            next.copy(fromShapeId = from?.id, toShapeId = to?.id)
        }
        showDrag(going, going.shown.copy(shapes = DiagramLogic.updateConnectedArrows(resized)))
    }

    /** Syncs the 3 color circles to [paper]'s palette (either the table defaults or user-customized colors for [paper]). */
    fun syncInksForPaper(paper: PaperColor) {
        val palette = paperPalettes[paper] ?: LinenInks.defaultsFor(paper)
        for (i in presetColors.indices) {
            val target = palette.getOrElse(i) { presetColors[i] }
            if (presetColors[i] != target) presetColors[i] = target
        }
    }

    fun syncContrastSwatchForPage(page: PageData) = syncInksForPaper(PaperColor.fromId(page.paperColor))

    fun setActivePresetColor(newArgb: Long) {
        presetColors[selectedPresetIdx] = newArgb
        val activePaper = PaperColor.fromId(currentPage().paperColor)
        val slotList = paperPalettes.getOrPut(activePaper) { LinenInks.defaultsFor(activePaper).toMutableList() }
        if (selectedPresetIdx in slotList.indices) {
            slotList[selectedPresetIdx] = newArgb
        }
        persistPrefs()
    }

    fun startFreeShapeDraw(kind: ShapeKind) {
        clearSelection()
        popover = ActivePopover.NONE
        selectingBeautifyBox = false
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
                // A page in another place has to be uploaded again.
                updatedAt = if (pages[i].index == i) pages[i].updatedAt else System.currentTimeMillis(),
            )
            pages[i] = fixed
            app.localStore.savePage(noteMeta.id, fixed)
        }
        val activeIdx = targetActiveId?.let { id -> pages.indexOfFirst { it.id == id } }
            ?.takeIf { it >= 0 }
            ?: currentPageIndex.coerceIn(0, pages.lastIndex)
        currentPageIndex = activeIdx
        canvasRef?.pages = NotebookChapters.visiblePagesFor(pages, activeIdx)
        refreshUndoFlags(pages[activeIdx].id)
        scheduleSave(pages[activeIdx])
    }

    fun movePage(fromIdx: Int, toIdx: Int) {
        if (fromIdx !in pages.indices || toIdx !in pages.indices || fromIdx == toIdx) return
        val activeIdBefore = pages.getOrNull(currentPageIndex)?.id
        val item = pages.removeAt(fromIdx)
        pages.add(toIdx, item)
        reindexAndPersistPages(item.id)
        syncContrastSwatchForPage(item)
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

    /** Asks what the new page is to look like. It is meant for the chapter that is open. */
    fun askForNewPage() {
        popover = ActivePopover.NONE
        addDialogInitialMode = AddNotebookItemMode.PAGE
        addDialogTargetChapterId = pages.getOrNull(currentPageIndex)?.content?.chapterId?.takeIf { it.isNotBlank() }
        showAddPageDialog = true
    }

    fun deletePageAt(idx: Int) {
        if (pages.size <= 1 || idx !in pages.indices) return
        val activeId = pages.getOrNull(currentPageIndex)?.id
        val removed = pages.removeAt(idx)
        app.localStore.deletePage(noteMeta.id, removed.id, removed.updatedAt)
        undoStacks.remove(removed.id)
        bookmarkedPageIds = bookmarkedPageIds - removed.id
        if (selectionPageId == removed.id) clearSelection()
        pendingInk.clear(removed.id)
        // The page in use stays open. If it was the one deleted, the page that took its place does.
        val nextPage = pages.firstOrNull { it.id == activeId } ?: pages[idx.coerceAtMost(pages.lastIndex)]
        reindexAndPersistPages(nextPage.id)
        syncContrastSwatchForPage(nextPage)
        if (removed.id == activeId || idx <= currentPageIndex) canvasRef?.scrollToPageId(nextPage.id)
        // The last page of a loose note has no page panel.
        if (popover == ActivePopover.PAGES && noteMeta.notebookId == null && pages.size == 1) popover = ActivePopover.NONE
        showBanner("Deleted Page ${idx + 1}", 1400L)
    }

    fun performUndo() {
        finishDrag()
        val targetPage = pages.getOrNull(currentPageIndex) ?: return
        val prev = historyFor(targetPage.id).undo(targetPage.content) ?: return
        refreshUndoFlags(targetPage.id)
        val restored = NotebookChapters.preserveMetadata(prev, targetPage)
        val updated = targetPage.copy(content = restored, updatedAt = System.currentTimeMillis())
        pages[currentPageIndex] = updated
        clearSelection()
        scheduleSave(updated)
        showBanner("Undone", 1200L)
    }

    fun performRedo() {
        finishDrag()
        val targetPage = pages.getOrNull(currentPageIndex) ?: return
        val next = historyFor(targetPage.id).redo(targetPage.content) ?: return
        refreshUndoFlags(targetPage.id)
        val restored = NotebookChapters.preserveMetadata(next, targetPage)
        val updated = targetPage.copy(content = restored, updatedAt = System.currentTimeMillis())
        pages[currentPageIndex] = updated
        scheduleSave(updated)
        showBanner("Redone", 1200L)
    }

    /**
     * Without [keepDrawings], everything in [ids] is taken for handwriting because someone picked it as such.
     * Ink that is still [unread] is only used if the new ink goes on from it.
     */
    suspend fun runBeautifyOnIds(
        pageId: String, ids: Set<String>, manualToast: Boolean = false, selectResult: Boolean = false, keepDrawings: Boolean = !manualToast,
        unread: Set<String> = emptySet(),
    ): Boolean = recognitionMutex.withLock {
        if (ids.isEmpty()) {
            if (manualToast) showBanner("Write with stylus first to beautify")
            return@withLock true
        }
        val idx = pageIndexById(pageId)
        if (idx < 0) return@withLock true
        val targetPage = pages[idx]
        val strokesToRead = targetPage.content.strokes.filter { it.id in ids }
        if (strokesToRead.isEmpty()) return@withLock true
        if (BuildConfig.DEBUG) Log.d("LinenBeautify", "start manual=$manualToast strokes=${strokesToRead.size}")

        recognizingPageId = pageId
        recognizingBoxes = listOf(FloatRect.unionAll(strokesToRead.map { it.rawBounds() }))
        if (beautifyEngine.statusFor(BeautifyEngine.ENGLISH) != ModelStatus.READY) {
            showBanner("Getting the handwriting reader ready...", 5000L)
        }

        try {
            // A full page takes a while to read, and the pen has to keep up in the meantime.
            val smart = withContext(Dispatchers.Default) {
                beautifyEngine.recognizeAndBuildSmartContent(
                    pendingStrokes = strokesToRead,
                    existingTexts = targetPage.content.texts,
                    existingShapes = targetPage.content.shapes,
                    languageTag = BeautifyEngine.ENGLISH,
                    fontId = beautifyFont.id,
                    template = PaperTemplate.fromId(targetPage.paperTemplate),
                    // Explicit "Recognize text" actions always stay in text mode.
                    detectShapes = detectShapes && !manualToast,
                    existingCanvasStrokes = if (detectShapes && !manualToast) {
                        targetPage.content.strokes.filterNot { it.id in ids }
                    } else emptyList(),
                    textSize = textSize,
                    pageWidth = if (targetPage.isUnlimitedCanvas) Float.POSITIVE_INFINITY else targetPage.effectiveAspectRatio(noteMeta.aspectRatio).pageWidth,
                    keepDrawings = keepDrawings,
                    unread = targetPage.content.strokes.filter { it.id in unread && it.id !in ids },
                )
            }
            currentCoroutineContext().ensureActive()
            // A matching ID alone cannot detect moved ink, undo or an edited continuation target.
            val latestIdx = pageIndexById(pageId)
            if (latestIdx < 0) return@withLock true
            val latestPage = pages[latestIdx]
            if (latestPage.content != targetPage.content || (!manualToast && penTouchingFlow.value)) {
                if (BuildConfig.DEBUG) Log.d("LinenBeautify", "stale manual=$manualToast strokes=${strokesToRead.size}")
                if (manualToast) showBanner("Page changed while reading. Try beautifying again.")
                return@withLock false
            }
            val results = smart.textReplacements
            val attachments = smart.attachments
            if (smart.modelUnavailable && results.isEmpty() && attachments.isEmpty()) {
                showBanner("The handwriting reader needs internet once. Connect, then tap Beautify.", 4200L)
                return@withLock true
            }
            if (results.isEmpty() && attachments.isEmpty()) {
                if (manualToast) {
                    pendingInk.remove(pageId, ids)
                    showBanner("No text recognized (drawings kept as ink)")
                }
                return@withLock true
            }

            val consumedAll = (results.flatMap { it.consumedStrokeIds } + attachments.flatMap { it.consumedStrokeIds })
                .toSet()
            if (consumedAll.isEmpty()) return@withLock true
            if (manualToast) pendingInk.remove(pageId, ids) else pendingInk.remove(pageId, consumedAll)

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
            } else if (selectResult && results.isNotEmpty() && selectionPageId == null && currentPage().id == pageId) {
                selectionPageId = pageId
                selectedTextIds = results.filter { it.consumedStrokeIds.isNotEmpty() }.map { it.textItem.id }.toSet()
                selectedTextId = selectedTextIds.singleOrNull()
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
                // Other words on the page may only have moved or changed their size.
                showReadings(pageId, results.filter { it.consumedStrokeIds.isNotEmpty() }.ifEmpty { results }.map { it.textItem })
            } else {
                showBanner(attachments.last().banner, 2600L)
            }
            if (BuildConfig.DEBUG) Log.d("LinenBeautify", "applied strokes=${consumedAll.size} texts=${results.size} shapes=${attachments.size}")
            true
        } catch (e: CancellationException) {
            if (BuildConfig.DEBUG) Log.d("LinenBeautify", "cancel manual=$manualToast strokes=${strokesToRead.size}")
            throw e
        } finally {
            recognizingBoxes = emptyList()
            recognizingPageId = null
        }
    }

    /** Off means that ink stays ink, with every pen and in every note, until this is on again. */
    fun switchAutoBeautify(on: Boolean) {
        convertsAsIWrite = on
        noteMeta = noteMeta.copy(autoBeautify = on)
        app.localStore.upsertNote(noteMeta)
        persistPrefs()
    }

    /** Pages fill the screen from edge to edge, or show as a whole with room around them. For every note, like the other switches. */
    fun switchFullScreenPage(on: Boolean) {
        fullScreenPage = on
        persistPrefs()
        showBanner(if (on) "Full screen · Drag up or down to move the page" else "Full screen off", 2000L)
    }

    /** Leaves only the page and the tools on the screen, or brings everything back. */
    fun lockCanvas(on: Boolean) {
        canvasLocked = on
        popover = ActivePopover.NONE
        showSecondBar = false
        if (on) {
            clearSelection()
            showBanner("Locked · Tap the lock to unlock", 3500L)
        } else {
            hideBanner()
        }
    }
    DisposableEffect(canvasLocked) {
        onHideSystemBars(canvasLocked)
        onDispose { onHideSystemBars(false) }
    }

    /** Converts now, switched on or off. Reads the selected ink, or all handwriting on the current page. */
    fun beautifyPage() {
        popover = ActivePopover.NONE
        selectingBeautifyBox = false
        val page = currentPage()
        val picked = if (selectionPageId == page.id) selectedStrokeIds else emptySet()
        val ids = picked.ifEmpty { page.content.strokes.filter { it.tool != EditorTool.HIGHLIGHTER.name }.map { it.id }.toSet() }
        if (ids.isEmpty()) {
            showBanner(if (page.content.texts.isEmpty()) "Write something first, then tap Beautify" else "The writing on this page is already text")
            return
        }
        clearSelection()
        scope.launch {
            runBeautifyOnIds(page.id, ids, manualToast = true, selectResult = picked.isNotEmpty(), keepDrawings = picked.isEmpty())
        }
    }

    /** Converts ONLY the currently selected raw handwriting strokes on the active page. */
    fun beautifySelectedStrokes() {
        popover = ActivePopover.NONE
        selectingBeautifyBox = false
        selectingTextToBeautify = false
        val pageId = selectionPageId ?: currentPage().id
        val page = pages.firstOrNull { it.id == pageId } ?: return
        val gId = selectedGroupId
        val ids = page.content.strokes
            .filter { (it.id in selectedStrokeIds || (gId != null && it.groupId == gId)) && it.tool != EditorTool.HIGHLIGHTER.name }
            .map { it.id }
            .toSet()
        if (ids.isEmpty()) {
            showBanner("Select handwritten ink first to beautify")
            return
        }
        if (gId == null) clearSelection()
        scope.launch {
            runBeautifyOnIds(pageId, ids, manualToast = true, selectResult = gId == null, keepDrawings = false)
        }
    }

    /** Every tool keeps its own width, opacity and sensitivity. */
    fun selectTool(tool: EditorTool) {
        activeTool = tool
        activeWidth = toolWidths[tool] ?: tool.defaultWidth
        activeOpacity = toolOpacities[tool] ?: tool.defaultAlpha
        activeSensitivity = toolSensitivities[tool] ?: 0.65f
    }

    /** Enters freehand/tap selection mode so the user can circle or tap specific handwriting and tap "Beautify selected". */
    fun startSelectTextToBeautifyMode() {
        popover = ActivePopover.NONE
        clearSelection()
        drawingShapeKind = null
        connectingFromShapeId = null
        selectingBeautifyBox = false
        selectingTextToBeautify = true
        selectTool(EditorTool.LASSO)
    }

    /** Enters box-selection mode so the user can drag a box around specific handwritten text and convert it immediately. */
    fun startBeautifyBoxMode() {
        popover = ActivePopover.NONE
        clearSelection()
        drawingShapeKind = null
        connectingFromShapeId = null
        selectingTextToBeautify = false
        selectingBeautifyBox = true
    }

    fun convertBeautifyBox(pageId: String, left: Float, top: Float, right: Float, bottom: Float) {
        val box = FloatRect(left, top, right, bottom)
        if (box.width < 14f && box.height < 14f) {
            showBanner("Drag a box around handwriting to beautify", 2200L)
            return
        }
        selectingBeautifyBox = false
        val page = pages.firstOrNull { it.id == pageId } ?: return
        val hitIds = strokesInBeautifyBox(page.content.strokes, box)
        if (hitIds.isEmpty()) {
            val hasAlreadyConverted = page.content.texts.any { box.expand(6f).intersects(PageRenderer.textBounds(app, it)) }
            if (hasAlreadyConverted) {
                showBanner("The writing inside that box is already beautified text", 2400L)
            } else {
                showBanner("No handwriting found inside that box", 3200L, action = "Try again" to { selectingBeautifyBox = true })
            }
            return
        }
        clearSelection()
        scope.launch {
            runBeautifyOnIds(
                pageId = pageId,
                ids = hitIds,
                manualToast = true,
                selectResult = true,
                keepDrawings = false,
            )
        }
    }

    // A quick tap can begin and end within one frame. Its revision still resets the pause.
    LaunchedEffect(pendingInk, inkRevision, autoBeautify, detectShapes, beautifyFont, textSize, pauseMs, isDrawingCanvas) {
        if (!autoBeautify) {
            pendingInk.clear()
            return@LaunchedEffect
        }
        penTouchingFlow.collectLatest { touching ->
            if (!touching) {
                pendingInk.drain(pauseMs.toLong()) { pageId, ids, unread ->
                    runBeautifyOnIds(pageId, ids, unread = unread)
                }
            }
        }
    }

    LaunchedEffect(initialNote.id) {
        pages.firstOrNull()?.let { syncContrastSwatchForPage(it) }
    }

    LaunchedEffect(autoBeautify, isDrawingCanvas) {
        if (!isDrawingCanvas) {
            val ready = beautifyEngine.ensureModelReady(BeautifyEngine.ENGLISH, download = autoBeautify)
            if (!ready && beautifyEngine.statusFor(BeautifyEngine.ENGLISH) == ModelStatus.ERROR) {
                showBanner("The handwriting reader needs internet once to download", 4000L)
            }
        }
    }

    BackHandler {
        if (popover != ActivePopover.NONE) {
            popover = ActivePopover.NONE
        } else if (selectingBeautifyBox) {
            selectingBeautifyBox = false
        } else if (selectingTextToBeautify) {
            selectingTextToBeautify = false
        } else if (drawingShapeKind != null) {
            drawingShapeKind = null
        } else if (connectingFromShapeId != null) {
            connectingFromShapeId = null
        } else if (canvasLocked) {
            lockCanvas(false)
        } else if (maximizedCanvasPageId != null) {
            maximizedCanvasPageId = null
        } else {
            saveJob?.cancel()
            val finalMeta = flushAllPagesAndGetMeta()
            onBack(finalMeta)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            localDiskSaveJob?.cancel()
            saveJob?.cancel()
            app.localStore.flushStagedSaves()
        }
    }

    /** The rainbow pen has its own colors, so choosing one goes back to the plain pen. */
    fun leaveRainbowPen() {
        if (activeTool != EditorTool.AI_PEN) return
        selectTool(EditorTool.BALLPOINT)
        showBanner("Pen selected. The rainbow pen has its own colors.", 1800L)
    }

    // Tapping an ALREADY-selected drawing tool / eraser toggles the Brush Settings Popup!
    // Tapping RULER toggles the floating Mi Canvas straightedge overlay while keeping your pen active!
    fun onToolTapped(tool: EditorTool) {
        if (tool == EditorTool.RULER) {
            val nextVisible = !rulerState.visible
            rulerState = if (nextVisible) {
                canvasRef?.switchedOn(rulerState) ?: rulerState.copy(visible = true)
            } else {
                rulerState.copy(visible = false)
            }
            popover = ActivePopover.NONE
            if (nextVisible) {
                showBanner("Ruler on · tap an end for full screen, drag it to extend", 3500L)
            } else {
                showBanner("Ruler hidden", 1500L)
            }
            return
        }
        drawingShapeKind = null
        connectingFromShapeId = null
        selectingBeautifyBox = false
        if (tool != EditorTool.LASSO) selectingTextToBeautify = false
        val supportsPopup = tool.isDrawingTool || tool == EditorTool.ERASER
        if (activeTool == tool && supportsPopup) {
            popover = if (popover == ActivePopover.BRUSH) ActivePopover.NONE else ActivePopover.BRUSH
        } else {
            selectTool(tool)
            popover = ActivePopover.NONE
        }
    }

    val density = LocalDensity.current
    val ringRadius = with(density) { RadialPaletteGeometry.RADIUS.toPx() }

    fun ringPlace() =
        RadialPaletteGeometry.place(radialAnchorX, radialAnchorY, overlaySize.width.toFloat(), overlaySize.height.toFloat(), ringRadius)

    /** What is under a pen that slides over the ring. Until it has moved from where it was held, that is the middle. */
    fun ringHitAt(x: Float, y: Float): RadialHit {
        if (kotlin.math.hypot(x - radialAnchorX, y - radialAnchorY) < ringRadius * RadialPaletteGeometry.STILL) return RadialHit.Center
        val center = ringPlace()
        return RadialPaletteGeometry.hitTest(x - center.x, y - center.y, ringRadius, presetColors.size, sliding = true)
    }

    /** The pen slid to something on the ring, or tapped it. */
    fun pickFromRing(hit: RadialHit) {
        radialHoveredHit = RadialHit.None
        // Lifted in the middle: the ring stays open, to tap what is on it.
        if (hit == RadialHit.Center) return
        popover = ActivePopover.NONE
        when (hit) {
            is RadialHit.ToolWedge -> {
                drawingShapeKind = null
                connectingFromShapeId = null
                selectingBeautifyBox = false
                selectTool(hit.tool)
            }
            is RadialHit.CustomPreset -> if (hit.index in presetColors.indices) {
                selectedPresetIdx = hit.index
                leaveRainbowPen()
            }
            is RadialHit.ShapeChoice -> startFreeShapeDraw(hit.kind)
            RadialHit.Center, RadialHit.None -> Unit
        }
    }

    val activeColorArgb = presetColors[selectedPresetIdx]
    val activeColor = Color(activeColorArgb.toInt())
    val paperTemplate = PaperTemplate.fromId(activePageFormat.paperTemplate)
    val paperColor = PaperColor.fromId(activePageFormat.paperColor)
    val aspectRatio = activePageFormat.aspectRatio

    // A drawing canvas has no rainbow pen.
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
            updatePageContent(pg.id, pg.content.without(Pick(rmS, rmT, rmSh)))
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
                sourceStrokes = t.sourceStrokes.map { st ->
                    st.copy(
                        id = java.util.UUID.randomUUID().toString(),
                        points = st.points.map { p -> p.copy(x = p.x + dx, y = p.y + dy) },
                    )
                },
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
        val groups = (newStrokes.map { it.groupId } + newTexts.map { it.groupId } + newShapes.map { it.groupId }).distinct()
        select(
            pg.id, Pick(newStrokes.map { it.id }.toSet(), newTexts.map { it.id }.toSet(), newShapes.map { it.id }.toSet()),
            groupId = groups.singleOrNull(),
        )
        activeTool = EditorTool.LASSO
        showBanner("Pasted", 1200L)
    }

    fun deleteFrom(pageId: String, what: Pick) {
        clearSelection()
        val content = pages.firstOrNull { it.id == pageId }?.content ?: return
        updatePageContent(pageId, content.without(what))
    }

    fun revertToInk(pageId: String, texts: List<BeautifiedTextItem>) {
        clearSelection()
        val content = pages.firstOrNull { it.id == pageId }?.content ?: return
        val rest = content.without(Pick(texts = texts.map { it.id }.toSet()))
        updatePageContent(pageId, rest.copy(strokes = rest.strokes + texts.flatMap { it.sourceStrokes }))
        showBanner("Reverted to ink", 1500L)
    }

    val isDark = NoteFlowColors.isDark
    val canvasSurroundArgb = NoteFlowColors.CanvasSurround.toArgb()
    val dialogOpen = editingTextTarget != null || editingPageIdx != null || deletePageId != null ||
        renamingChapter != null || deletingChapter != null ||
        showClearConfirm || showRenameDialog || (showAddPageDialog && !isSinglePage)

    // A tap outside the open panel closes it. Whatever was tapped does its own job first and may open another panel.
    // The canvas closes panels itself, because there the tap must not do anything else.
    val touchInPanel = remember { booleanArrayOf(false) }
    val panel = remember {
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) touchInPanel[0] = true
                }
            }
        }
    }
    val closePanelOnOutsideTap = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val open = popover
            touchInPanel[0] = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
            if (open != ActivePopover.NONE && popover == open && !touchInPanel[0]) popover = ActivePopover.NONE
        }
    }
    val showThumbnails = !isSinglePage && popover == ActivePopover.PAGES
    val isMaximizedCanvas by remember(initialNote.id) {
        derivedStateOf {
            maximizedCanvasPageId?.let { id -> pages.any { it.id == id && it.isUnlimitedCanvas } } == true
        }
    }
    LaunchedEffect(maximizedCanvasPageId, isMaximizedCanvas) {
        if (maximizedCanvasPageId != null && !isMaximizedCanvas) {
            maximizedCanvasPageId = null
        }
    }
    fun computeVisiblePages(): List<PageData> {
        val maxPg = maximizedCanvasPageId?.let { id -> pages.firstOrNull { it.id == id && it.isUnlimitedCanvas } }
        return if (maxPg != null) listOf(maxPg) else NotebookChapters.visiblePagesFor(pages, currentPageIndex)
    }
    val visiblePageIds by remember(initialNote.id) {
        derivedStateOf { computeVisiblePages().map { it.id } }
    }
    val visiblePageIndex = visiblePageIds.indexOf(activePageFormat.id).coerceAtLeast(0)
    LaunchedEffect(selectionPageId, visiblePageIds) {
        if (selectionPageId != null && selectionPageId !in visiblePageIds) {
            clearSelection()
        }
    }

    // Behind a navigation bar at the bottom lies a full-screen page or the space around it, and beside it perhaps the
    // thumbnails, which go by the theme. Where light and dark meet, the bar looks as everywhere else.
    var pageBehindBarId by remember { mutableStateOf<String?>(null) }
    val barAtBottom = WindowInsets.navigationBars.getBottom(density) > 0
    val themePaper = if (isDark) PaperColor.BLACK else PaperColor.WHITE
    val paperColorBehindBar by remember(initialNote.id) {
        derivedStateOf {
            pageBehindBarId?.let { id -> pages.firstOrNull { it.id == id }?.paperColor }?.let { PaperColor.fromId(it) }
        }
    }
    val paperBehindBar = (paperColorBehindBar ?: themePaper)
        .takeIf { (fullScreenPage || isMaximizedCanvas) && barAtBottom && (!showThumbnails || (it == PaperColor.BLACK) == isDark) }
    DisposableEffect(paperBehindBar) {
        onPaperBehindNavigationBar(paperBehindBar)
        onDispose { onPaperBehindNavigationBar(null) }
    }
    val takenLeft = if (showThumbnails && !thumbnailsDockRight) ThumbnailsSidebarWidth else 0.dp
    val takenRight = if (showThumbnails && thumbnailsDockRight) ThumbnailsSidebarWidth else 0.dp
    // The page knows only left and right. Everything else changes sides where writing goes from right to left.
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl

    // Only a page that is full screen (or a maximized unlimited canvas), and the thumbnails beside it, go behind the navigation bar.
    val aboveNavigationBar = Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NoteFlowColors.CanvasSurround)
            .then(closePanelOnOutsideTap)
            .then(if (fullScreenPage || isMaximizedCanvas) Modifier else aboveNavigationBar)
            .clipToBounds(),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize().clipToBounds(),
            factory = { ctx -> StylusCanvasView(ctx).also { canvasRef = it } },
            update = { view ->
                // Before the pages, so that they are laid out for it right away.
                with(density) {
                    view.setFrame(
                        top = EditorBars.TOP_BAR_HEIGHT.toPx(),
                        left = if (fullScreenPage || isMaximizedCanvas) (if (mirrored) takenRight else takenLeft).toPx() else 0f,
                        right = if (fullScreenPage || isMaximizedCanvas) (if (mirrored) takenLeft else takenRight).toPx() else 0f,
                        fillWidth = fullScreenPage,
                        corners = if (showSecondBar) (EditorBars.BELOW_SECOND_BAR - EditorBars.TOP_BAR_HEIGHT).toPx() else 0f,
                    )
                }
                view.canAddPageAtEnd = !isSinglePage
                view.pages = computeVisiblePages()
                view.maximizedUnlimitedMode = isMaximizedCanvas
                view.aspectRatio = AspectRatioOption.fromId(noteMeta.aspectRatio)
                view.activeTool = activeTool
                view.inkColorArgb = activeColorArgb
                view.inkAlpha = activeOpacity
                view.strokeWidth = activeWidth
                view.drawWithFingers = drawWithFingers
                view.twoFingerUndo = twoFingerUndo
                view.isPopoverOpen = popover != ActivePopover.NONE || dialogOpen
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
                view.selectingBeautifyBox = selectingBeautifyBox
                view.isDrawing = isDrawingCanvas
                view.eraserMode = eraserMode
                view.brushSensitivity = activeSensitivity
                view.rulerState = rulerState
                view.onRulerChanged = { next -> rulerState = next }
                view.onToggleSecondBar = { if (!canvasLocked) showSecondBar = !showSecondBar }
                view.recognizingPageId = recognizingPageId
                view.recognizingBoxes = recognizingBoxes
                view.askedTextId = bannerWords?.takeIf { it.isQuestion }?.textId

                view.onViewportChanged = { z ->
                    val pct = (z * 100f).roundToInt()
                    if (zoomReadout.percent != pct) zoomReadout.percent = pct
                }
                view.onPageBehindBar = { visIdx -> pageBehindBarId = visIdx?.let { view.pages.getOrNull(it)?.id } }
                view.onVisiblePageChanged = { visIdx ->
                    val pageId = view.pages.getOrNull(visIdx)?.id
                    val idx = if (pageId != null) pageIndexById(pageId) else -1
                    if (idx in pages.indices && idx != currentPageIndex) {
                        currentPageIndex = idx
                        refreshUndoFlags(pages[idx].id)
                        syncContrastSwatchForPage(pages[idx])
                        // The stroke that begins here is for this paper already.
                        view.inkColorArgb = presetColors[selectedPresetIdx]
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
                    if (popover == ActivePopover.RADIAL) {
                        val next = ringHitAt(sx, sy)
                        if (next != radialHoveredHit) {
                            radialHoveredHit = next
                            if (next !is RadialHit.None && next !is RadialHit.Center) {
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                            }
                        }
                    }
                }
                view.onRadialDragRelease = { sx, sy ->
                    if (popover == ActivePopover.RADIAL) {
                        pickFromRing(ringHitAt(sx, sy))
                        if (popover == ActivePopover.NONE) view.ringClosedByLifting()
                    }
                }
                view.onRadialDragCancel = {
                    radialHoveredHit = RadialHit.None
                }
                view.onPenTouchingChanged = { down -> penTouchingFlow.value = down }
                view.onStrokeCommittedWithPage = { pageId, stroke, committedPage ->
                    val idx = pageIndexById(pageId)
                    if (idx >= 0) {
                        if (currentPageIndex != idx) currentPageIndex = idx
                        finishDrag()
                        val existing = pages[idx]
                        historyFor(pageId).record(existing.content)
                        refreshUndoFlags(pageId)
                        pages[idx] = committedPage
                        scheduleSave(committedPage)
                        if (autoBeautify && pendingInk.add(pageId, stroke)) inkRevision++
                    }
                }
                view.onStrokeFinished = { pageId, stroke ->
                    val idx = pageIndexById(pageId)
                    if (idx >= 0) {
                        if (currentPageIndex != idx) currentPageIndex = idx
                        updatePageContent(
                            pageId = pageId,
                            newContent = pages[idx].content.copy(strokes = pages[idx].content.strokes + stroke),
                            recordUndo = true,
                        )
                        if (autoBeautify && pendingInk.add(pageId, stroke)) inkRevision++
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
                    pendingInk.remove(pageId, hitIds)
                    val idx = pageIndexById(pageId)
                    if (idx >= 0) {
                        val updated = pages[idx].content.copy(
                            strokes = pages[idx].content.strokes.filterNot { it.id in hitIds }
                        )
                        updatePageContent(pageId, updated, recordUndo = false)
                    }
                }
                view.onEraseContentUpdated = { pageId, newContent, removedStrokeIds, removedTextIds ->
                    pendingInk.remove(pageId, removedStrokeIds)
                    if (selectionPageId == pageId) {
                        selectedStrokeIds = selectedStrokeIds - removedStrokeIds
                        selectedTextIds = selectedTextIds - removedTextIds
                        if (selectedTextId in removedTextIds) selectedTextId = null
                    }
                    updatePageContent(pageId, newContent, recordUndo = false)
                }
                view.onTwoFingerUndo = { performUndo() }
                view.onLassoFinished = { pageId, ids -> select(pageId, Pick(strokes = ids)) }
                view.onLassoMultiFinished = { pageId, sIds, tIds, shIds ->
                    val content = pages.firstOrNull { it.id == pageId }?.content
                    val groups = if (content == null) emptyList() else {
                        content.strokes.filter { it.id in sIds }.map { it.groupId } + content.texts.filter { it.id in tIds }.map { it.groupId } +
                            content.shapes.filter { it.id in shIds }.map { it.groupId }
                    }
                    select(pageId, Pick(sIds, tIds, shIds), groupId = groups.distinct().singleOrNull())
                }
                view.onShapeDrawn = { pgId, kind, x0, y0, x1, y1 ->
                    createDrawnShape(pgId, kind, x0, y0, x1, y1)
                }
                view.onBeautifyBoxDrawn = { pgId, left, top, right, bottom ->
                    convertBeautifyBox(pgId, left, top, right, bottom)
                }
                view.onAddPageAtEnd = { askForNewPage() }
                view.onMaximizeUnlimitedCanvas = { pgId ->
                    val idx = pageIndexById(pgId)
                    if (idx >= 0) {
                        currentPageIndex = idx
                        refreshUndoFlags(pgId)
                        syncContrastSwatchForPage(pages[idx])
                        maximizedCanvasPageId = pgId
                        showBanner("Unlimited Canvas · Pan freely in all directions", 2200L)
                    }
                }
                view.onRawInkTappedAt = { pgId, px, py, reach ->
                    lastTappedInkCoord = Triple(pgId, px, py)
                }
                view.onResizeShape = { pageId, shapeId, left, top, right, bottom, commit ->
                    resizeShape(pageId, shapeId, left, top, right, bottom, commit)
                    if (commit) finishDrag()
                }
                view.onScaleTexts = { _, by, commit ->
                    resizeSelectedText { by(by) }
                    if (commit) finishDrag()
                }
                view.onMoveSelection = { pageId, dx, dy, commit ->
                    if (dx != 0f || dy != 0f) moveSelected(pageId, dx, dy)
                    if (commit) finishDrag()
                }
                view.onTakenBack = { takeBackDrag() }
                view.onSelectTextItem = { pageId, id -> if (id == null) clearSelection() else selectTouched(pageId, Touched.Text(id)) }
                view.onSelectShapeItem = { pageId, id -> if (id == null) clearSelection() else selectTouched(pageId, Touched.Shape(id, isOnLine = true)) }
                view.onSelectedTapped = { pageId, what -> tapSelected(pageId, what) }
                view.onTextDoubleTapped = { pageId, item -> editingTextTarget = Triple(pageId, item, false) }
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
                            select(pageId, Pick(shapes = setOf(arrow.id)))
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
                        fontSize = TextSizing.defaultSize(app, beautifyFont.id),
                        colorArgb = activeColorArgb,
                        alpha = 1f,
                        fontId = beautifyFont.id,
                    )
                    editingTextTarget = Triple(pageId, newItem, true)
                }
                view.onColorPicked = { argb ->
                    setActivePresetColor(argb)
                    selectTool(toolBeforeEyedropper)
                    showBanner("Color picked", 1200L)
                }
            },
        )

        // The page has all the room. The bar across the top, the second bar, panels and the tool ring lie over it.
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val fullWidth = maxWidth
            val wideBar = fullWidth >= 920.dp
            val topBarSizes = remember(fullWidth, toolbarTools, presetColors.size) { TopBarSizes(fullWidth, toolbarTools, presetColors.size) }
            val freeStart by animateDpAsState(takenLeft, tween(170), label = "free_start")
            val freeEnd by animateDpAsState(takenRight, tween(170), label = "free_end")
            val smallSide = EditorBars.smallSide(fullWidth - ThumbnailsSidebarWidth)
            val smallStart = freeStart + smallSide
            val smallEnd = freeEnd + smallSide

            if (showThumbnails) {
                ThumbnailsSidebar(
                    pages = pages,
                    fallbackAspectRatio = noteMeta.aspectRatio,
                    currentPageIndex = currentPageIndex,
                    bookmarkedPageIds = bookmarkedPageIds,
                    dockRight = thumbnailsDockRight,
                    onToggleDock = { thumbnailsDockRight = !thumbnailsDockRight },
                    onClose = { popover = ActivePopover.NONE },
                    onSelectPage = { idx ->
                        val pg = pages[idx]
                        if (maximizedCanvasPageId != null && maximizedCanvasPageId != pg.id) {
                            maximizedCanvasPageId = null
                        }
                        currentPageIndex = idx
                        refreshUndoFlags(pg.id)
                        syncContrastSwatchForPage(pg)
                        canvasRef?.pages = if (maximizedCanvasPageId == pg.id) listOf(pg) else NotebookChapters.visiblePagesFor(pages, idx)
                        canvasRef?.scrollToPageId(pg.id)
                    },
                    onEditPage = { idx ->
                        editingPageIdx = idx
                    },
                    onAddPage = { chapterId ->
                        popover = ActivePopover.NONE
                        addDialogInitialMode = AddNotebookItemMode.PAGE
                        addDialogTargetChapterId = chapterId
                        showAddPageDialog = true
                    },
                    onAddUnlimitedCanvas = { chapterId ->
                        popover = ActivePopover.NONE
                        addDialogInitialMode = AddNotebookItemMode.UNLIMITED_CANVAS
                        addDialogTargetChapterId = chapterId
                        showAddPageDialog = true
                    },
                    onAddChapter = {
                        popover = ActivePopover.NONE
                        addDialogInitialMode = AddNotebookItemMode.CHAPTER
                        addDialogTargetChapterId = null
                        showAddPageDialog = true
                    },
                    onRenameChapter = { chapter ->
                        renamingChapter = chapter
                    },
                    onDeleteChapter = { chapter ->
                        deletingChapter = chapter
                    },
                    onMovePage = { from, to -> movePage(from, to) },
                    onDuplicatePage = { idx -> duplicatePageAt(idx) },
                    onDeletePage = { idx ->
                        // Always ask for confirmation before deleting a page (whether it has content or is blank).
                        if (pages.size > 1 && idx in pages.indices) {
                            deletePageId = pages[idx].id
                        }
                    },
                    onToggleBookmark = { pgId ->
                        bookmarkedPageIds = if (pgId in bookmarkedPageIds) {
                            bookmarkedPageIds - pgId
                        } else {
                            bookmarkedPageIds + pgId
                        }
                    },
                    topInset = EditorBars.TOP_BAR_HEIGHT,
                    modifier = Modifier.align(if (thumbnailsDockRight) Alignment.CenterEnd else Alignment.CenterStart).then(panel),
                )
            }

            var overlayLeft by remember { mutableFloatStateOf(0f) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(aboveNavigationBar)
                    .onSizeChanged { overlaySize = it }
                    .onGloballyPositioned { overlayLeft = it.positionInRoot().x },
            ) {
                PaperTheme {
                    val bigRoom = fullWidth - takenLeft - takenRight - EditorBars.SIDE * 2
                    val smallRoom = fullWidth - takenLeft - takenRight - smallSide * 2
                    var bigBarWidth by remember { mutableStateOf(340.dp) }
                    var pageBarWidth by remember { mutableStateOf(116.dp) }

                    /** Marks a button that a panel opens below. */
                    fun Modifier.opensPanel(name: Any) = onGloballyPositioned { button ->
                        val middle = button.boundsInRoot().center.x
                        if (panelMiddles[name] != middle) panelMiddles[name] = middle
                    }

                    fun switchPanel(panel: ActivePopover, inSecondBar: Boolean = false) {
                        popover = if (popover == panel && openedInSecondBar == inSecondBar) ActivePopover.NONE else panel
                        openedInSecondBar = inSecondBar
                    }

                    fun leaveMaximizedCanvas() {
                        maximizedCanvasPageId = null
                        showBanner("Returned to page view", 1500L)
                    }

                    fun goBack() {
                        if (isMaximizedCanvas) {
                            leaveMaximizedCanvas()
                        } else {
                            saveJob?.cancel()
                            val finalMeta = flushAllPagesAndGetMeta()
                            onBack(finalMeta)
                        }
                    }

                    @Composable
                    fun ShareMenu(inSecondBar: Boolean) = PaperMenu(
                        expanded = popover == ActivePopover.EXPORT && openedInSecondBar == inSecondBar,
                        onDismiss = { popover = ActivePopover.NONE },
                        offset = DpOffset(0.dp, EditorBars.GAP),
                    ) {
                        PaperMenuItem(
                            "Save PDF to Google Drive", LinenIcons.CloudUpload,
                            onClick = {
                                popover = ActivePopover.NONE
                                showBanner("Uploading PDF copy to Google Drive...", 4000L)
                                onSaveDrivePdf(noteMeta, pages.toList()) { msg -> showBanner(msg, 3200L) }
                            },
                        )
                        PaperMenuItem(
                            "Share / Export PDF file", LinenIcons.Pdf,
                            onClick = {
                                popover = ActivePopover.NONE
                                onExportSharePdf(noteMeta, pages.toList())
                            },
                        )
                        PaperMenuItem(
                            "Rename note", LinenIcons.Edit,
                            onClick = {
                                popover = ActivePopover.NONE
                                showRenameDialog = true
                            },
                        )
                    }

                    // The second bar floats over the page. A double tap shows and hides it, and so does the small button behind the colors.
                    AnimatedVisibility(
                        visible = showSecondBar,
                        enter = fadeIn(tween(150)),
                        exit = fadeOut(tween(130)),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .padding(top = EditorBars.SECOND_ROW),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            val places = 5 + (if (isSinglePage) 0 else 2) + (if (isDrawingCanvas) 0 else 2) + (if (wideBar) 1 else 0)
                            val slot = EditorBars.slot(bigRoom, places)
                            FloatingPill(
                                modifier = Modifier
                                    .padding(start = freeStart + EditorBars.SIDE)
                                    .widthIn(max = bigRoom)
                                    .onSizeChanged { bigBarWidth = with(density) { it.width.toDp() } },
                                scrolls = slot * places + EditorBars.PADDING * 2 > bigRoom,
                            ) {
                                BarButton(LinenIcons.Back, "Back", width = slot, onClick = { goBack() })
                                if (!isSinglePage) {
                                    BarButton(
                                        LinenIcons.Pages,
                                        "Manage pages",
                                        width = slot,
                                        open = showThumbnails,
                                        onClick = { popover = if (showThumbnails) ActivePopover.NONE else ActivePopover.PAGES },
                                    )
                                }
                                BarButton(LinenIcons.Undo, "Undo", width = slot, enabled = canUndo, onClick = { performUndo() })
                                BarButton(LinenIcons.Redo, "Redo", width = slot, enabled = canRedo, onClick = { performRedo() })
                                if (!isSinglePage) {
                                    BarButton(
                                        LinenIcons.PageAdd,
                                        "Add page",
                                        width = slot,
                                        onClick = { askForNewPage() },
                                    )
                                }
                                Box {
                                    BarButton(
                                        LinenIcons.Share,
                                        "Share or export",
                                        width = slot,
                                        open = popover == ActivePopover.EXPORT && openedInSecondBar,
                                        onClick = { switchPanel(ActivePopover.EXPORT, inSecondBar = true) },
                                    )
                                    ShareMenu(inSecondBar = true)
                                }
                                if (!isDrawingCanvas) {
                                    BeautifyButton(
                                        on = autoBeautify,
                                        busy = recognizingBoxes.isNotEmpty(),
                                        optionsOpen = popover == ActivePopover.BEAUTIFY,
                                        width = slot * 2,
                                        onSwitch = { on ->
                                            switchAutoBeautify(on)
                                            when {
                                                !on -> showBanner("Beautify off · Ink stays ink", 1800L)
                                                currentPage().content.strokes.any { it.tool != EditorTool.HIGHLIGHTER.name } ->
                                                    showBanner("Beautify on", 8000L, "Convert this page" to { beautifyPage() })
                                                else -> showBanner("Beautify on · Ink becomes text when you pause", 2200L)
                                            }
                                        },
                                        onOptions = { popover = if (popover == ActivePopover.BEAUTIFY) ActivePopover.NONE else ActivePopover.BEAUTIFY },
                                        modifier = Modifier.opensPanel(ActivePopover.BEAUTIFY),
                                    )
                                }
                                if (wideBar) {
                                    BarButton(
                                        if (isDark) LinenIcons.Sun else LinenIcons.Moon,
                                        if (isDark) "Light theme" else "Dark theme",
                                        width = slot,
                                        onClick = { onThemeModeChange(if (isDark) AppThemeMode.LIGHT else AppThemeMode.DARK) },
                                    )
                                }
                                BarButton(
                                    LinenIcons.More,
                                    "More options",
                                    width = slot,
                                    open = popover == ActivePopover.MORE && openedInSecondBar,
                                    onClick = { switchPanel(ActivePopover.MORE, inSecondBar = true) },
                                    modifier = Modifier.opensPanel(MORE_IN_SECOND_BAR),
                                )
                            }

                            // The zoom stands below it, with the page at the other end. Next to the thumbnails a narrow window has room for only one.
                            val showsPageBar = isSinglePage || !showThumbnails || smallRoom >= 340.dp
                            FloatingPill(
                                modifier = Modifier
                                    .padding(start = smallStart, top = EditorBars.HEIGHT + EditorBars.GAP)
                                    .widthIn(max = if (showsPageBar) smallRoom - EditorBars.GAP - (if (isSinglePage) 120.dp else pageBarWidth) else smallRoom),
                                height = EditorBars.SMALL_HEIGHT,
                                padding = 4.dp,
                                scrolls = smallRoom < 340.dp,
                            ) {
                                SmallBarButton(LinenIcons.LockOpen, "Lock canvas", onClick = { lockCanvas(true) })
                                SmallBarButton(LinenIcons.Minus, "Zoom out", onClick = { canvasRef?.stepZoom(0.85f, animate = true) })
                                ZoomPercentBadge(zoomReadout)
                                SmallBarButton(LinenIcons.Plus, "Zoom in", onClick = { canvasRef?.stepZoom(1.18f, animate = true) })
                                SmallBarButton(LinenIcons.Reset, "Reset zoom", onClick = { canvasRef?.resetView() })
                                if (isMaximizedCanvas) {
                                    SmallBarButton(LinenIcons.CanvasCollapse, "Exit unlimited canvas", open = true, onClick = { leaveMaximizedCanvas() })
                                } else {
                                    SmallBarButton(
                                        if (fullScreenPage) LinenIcons.FullPageExit else LinenIcons.FullPage,
                                        if (fullScreenPage) "Exit full screen" else "Full screen",
                                        open = fullScreenPage,
                                        onClick = { switchFullScreenPage(!fullScreenPage) },
                                    )
                                }
                            }

                            if (showsPageBar) FloatingPill(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(end = smallEnd, top = EditorBars.HEIGHT + EditorBars.GAP)
                                    .widthIn(max = if (isSinglePage) (smallRoom - 210.dp).coerceIn(120.dp, 320.dp) else smallRoom)
                                    .onSizeChanged { pageBarWidth = with(density) { it.width.toDp() } },
                                height = EditorBars.SMALL_HEIGHT,
                                padding = 4.dp,
                            ) {
                                if (isSinglePage) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .clip(CircleShape)
                                            .clickable(enabled = !isDrawingCanvas) { showRenameDialog = true }
                                            .padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = if (isDrawingCanvas) "Canvas · Single page"
                                            else "Note · ${noteMeta.title}",
                                            color = NoteFlowColors.TextPrimary,
                                            fontFamily = NoteFlowFonts.Label,
                                            fontSize = 11.5.sp,
                                            lineHeight = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (!isDrawingCanvas) {
                                            Icon(LinenIcons.Edit, "Rename note", tint = NoteFlowColors.TextSecondary, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                } else if (isMaximizedCanvas) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(role = Role.Button) { leaveMaximizedCanvas() }
                                            .padding(horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            LinenIcons.CanvasCollapse,
                                            contentDescription = "Minimize to page view",
                                            tint = NoteFlowColors.AccentBlue,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "Page view",
                                            color = NoteFlowColors.TextPrimary,
                                            fontFamily = NoteFlowFonts.Label,
                                            fontSize = 11.5.sp,
                                            lineHeight = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                    }
                                } else {
                                    fun turnToVisible(vIdx: Int) {
                                        val targetId = visiblePageIds.getOrNull(vIdx) ?: return
                                        val idx = pageIndexById(targetId)
                                        if (idx !in pages.indices) return
                                        val target = pages[idx]
                                        currentPageIndex = idx
                                        refreshUndoFlags(target.id)
                                        syncContrastSwatchForPage(target)
                                        canvasRef?.scrollToPageId(target.id)
                                    }
                                    if (activePageFormat.isUnlimitedCanvas) {
                                        SmallBarButton(
                                            LinenIcons.CanvasExpand,
                                            "Maximize unlimited canvas",
                                            onClick = {
                                                maximizedCanvasPageId = activePageFormat.id
                                                showBanner("Unlimited Canvas · Pan freely in all directions", 2200L)
                                            },
                                        )
                                    }
                                    SmallBarButton(LinenIcons.ChevronLeft, "Previous page", enabled = visiblePageIndex > 0, onClick = { turnToVisible(visiblePageIndex - 1) })
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(role = Role.Button) { popover = if (showThumbnails) ActivePopover.NONE else ActivePopover.PAGES }
                                            .padding(horizontal = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "${visiblePageIndex + 1}".padStart("${visiblePageIds.size}".length) + " / ${visiblePageIds.size}",
                                            color = NoteFlowColors.TextPrimary,
                                            fontFamily = NoteFlowFonts.Label,
                                            fontSize = 12.sp,
                                            lineHeight = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                    }
                                    SmallBarButton(LinenIcons.ChevronRight, "Next page", enabled = visiblePageIndex < visiblePageIds.lastIndex, onClick = { turnToVisible(visiblePageIndex + 1) })
                                }
                            }
                        }
                    }

                    // Which panel is open, and where: below the button that it belongs to, as far as the edges allow
                    val panelWidth = when (popover) {
                        ActivePopover.BRUSH -> 310.dp
                        ActivePopover.COLOR -> 312.dp
                        ActivePopover.BEAUTIFY -> 344.dp
                        ActivePopover.MORE -> 316.dp
                        else -> 0.dp
                    }
                    val panelMiddle = when (popover) {
                        ActivePopover.BRUSH -> panelMiddles[activeTool]
                        ActivePopover.COLOR -> panelMiddles[selectedPresetIdx]
                        ActivePopover.BEAUTIFY -> panelMiddles[if (showSecondBar) ActivePopover.BEAUTIFY else ActivePopover.MORE]
                        ActivePopover.MORE -> panelMiddles[if (openedInSecondBar) MORE_IN_SECOND_BAR else ActivePopover.MORE]
                        else -> null
                    }?.let { with(density) { (it - overlayLeft).toDp() } } ?: fullWidth
                    val panelLeft = (panelMiddle - panelWidth / 2).coerceAtMost(fullWidth - EditorBars.SIDE - panelWidth).coerceAtLeast(EditorBars.SIDE)
                    val panelStart = if (mirrored) fullWidth - panelLeft - panelWidth else panelLeft
                    val belowSecondBarsButtons = popover == ActivePopover.BEAUTIFY && showSecondBar || popover == ActivePopover.MORE && openedInSecondBar
                    val panelPlace = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = panelStart, top = if (belowSecondBarsButtons) EditorBars.THIRD_ROW else EditorBars.SECOND_ROW, bottom = 12.dp)
                        .then(panel)

                    // Messages, and what is being read, stand below the bars: next to the second bar if there is room, and next to an open
                    // panel on the side with more room.
                    val besideBigBar = freeStart + EditorBars.SIDE + bigBarWidth + EditorBars.GAP
                    val isBesideBigBar = showSecondBar && panelWidth == 0.dp && fullWidth - besideBigBar - freeEnd - EditorBars.SIDE >= 280.dp
                    val isBeforePanel = panelWidth > 0.dp && panelStart > fullWidth - panelStart - panelWidth
                    val messageStart = when {
                        isBesideBigBar -> besideBigBar
                        panelWidth > 0.dp && !isBeforePanel -> panelStart + panelWidth + EditorBars.GAP
                        else -> freeStart + EditorBars.SIDE
                    }
                    val messageEnd = if (isBeforePanel) fullWidth - panelStart + EditorBars.GAP else freeEnd + EditorBars.SIDE
                    val lastMessage = remember { arrayOf("") }
                    if (recognizingBoxes.isNotEmpty()) lastMessage[0] = "Reading handwriting..." else if (statusBanner.isNotBlank()) lastMessage[0] = statusBanner
                    androidx.compose.animation.AnimatedVisibility(
                        visible = (statusBanner.isNotBlank() || recognizingBoxes.isNotEmpty()) && fullWidth - messageStart - messageEnd >= 160.dp,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(
                                start = messageStart,
                                end = messageEnd,
                                top = when {
                                    isBesideBigBar -> EditorBars.SECOND_ROW + (EditorBars.HEIGHT - EditorBars.SMALL_HEIGHT) / 2
                                    showSecondBar -> EditorBars.BELOW_SECOND_BAR
                                    else -> EditorBars.SECOND_ROW
                                },
                            )
                            .fillMaxWidth().wrapContentWidth(),
                    ) {
                        val words = bannerWords?.takeIf { recognizingBoxes.isEmpty() }
                        val item = words?.let { w -> pages.firstOrNull { it.id == w.pageId }?.content?.texts?.firstOrNull { it.id == w.textId } }
                        FlowRow(
                            modifier = Modifier
                                .paperSheet(16.dp)
                                .then(if (item != null || bannerAction != null) Modifier.overPage() else Modifier)
                                .heightIn(min = EditorBars.SMALL_HEIGHT)
                                .padding(horizontal = 14.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (recognizingBoxes.isNotEmpty()) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = NoteFlowColors.AccentBlue)
                                Text("Reading handwriting...", color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Body, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                            } else {
                                Text(
                                    statusBanner.ifBlank { lastMessage[0] },
                                    modifier = if (statusBanner.isBlank()) Modifier.clearAndSetSemantics { } else Modifier,
                                    color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Body, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, lineHeight = 17.sp,
                                )
                                if (words != null && item != null) {
                                    fun pick(text: String) {
                                        pickReading(words.pageId, item, text)
                                        if (words.isQuestion && words.at + 1 < words.textIds.size) askAbout(words.copy(at = words.at + 1))
                                        else if (text != item.text) showBanner("Updated: \"$text\"", 1500L)
                                        else hideBanner()
                                    }
                                    if (words.isQuestion) ChipButton("Yes") { pick(item.text) }
                                    item.otherReadings.forEach { (text, percent) -> ChipButton(readingLabel(text, percent)) { pick(text) } }
                                    if (words.isQuestion) ChipButton("Type it") {
                                        hideBanner()
                                        editingTextTarget = Triple(words.pageId, item, false)
                                    }
                                }
                                bannerAction?.let { (label, act) ->
                                    ChipButton(label) {
                                        hideBanner()
                                        act()
                                    }
                                }
                            }
                        }
                    }

                    // What can be done with the selection, or how to draw or connect a shape
                    val somethingSelected = selectionPageId != null &&
                        (selectedStrokeIds.isNotEmpty() || selectedTextIds.isNotEmpty() || selectedShapeIds.isNotEmpty() || selectedGroupId != null)
                    val awaitingTextSelection = selectingTextToBeautify && !somethingSelected
                    val drawsOrConnects = drawingShapeKind != null || connectingFromShapeId != null || selectingBeautifyBox || awaitingTextSelection
                    var selectionBarWidth by remember { mutableStateOf(0.dp) }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = drawsOrConnects || somethingSelected,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = freeStart + EditorBars.SIDE, end = freeEnd + EditorBars.SIDE, bottom = 18.dp),
                    ) {
                        val liveCurPage = currentPage()
                        val pageId = selectionPageId ?: liveCurPage.id
                        val page = pages.firstOrNull { it.id == pageId } ?: liveCurPage
                        val groupId = selectedGroupId
                        val strokes = page.content.strokes.filter { it.id in selectedStrokeIds || groupId != null && it.groupId == groupId }
                        val texts = page.content.texts.filter { it.id in selectedTextIds || groupId != null && it.groupId == groupId }
                        val shapes = page.content.shapes.filter { it.id in selectedShapeIds || groupId != null && it.groupId == groupId }
                        val picked = Pick(strokes.map { it.id }.toSet(), texts.map { it.id }.toSet(), shapes.map { it.id }.toSet())
                        Row(
                            modifier = Modifier
                                .onSizeChanged { selectionBarWidth = with(density) { it.width.toDp() } }
                                .paperSheet(18.dp, outline = if (drawsOrConnects) NoteFlowColors.AccentBlue else NoteFlowColors.PopoverBorder)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val box = (shapes.firstOrNull { it.id == selectedShapeId } ?: shapes.firstOrNull { groupId != null && DiagramLogic.isContainerShape(it) })
                                ?.takeIf { DiagramLogic.isContainerShape(it) }
                            val scroll = remember(picked) { ScrollState(0) }
                            Row(
                                modifier = Modifier.weight(1f, fill = false).fadingEnds(scroll).horizontalScroll(scroll),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (!drawsOrConnects && texts.isNotEmpty()) {
                                    SelectedTextSize(
                                        texts,
                                        onStep = { step ->
                                            val size = texts.maxOf { it.fontSize }
                                            resizeSelectedText { by((size + step) / size) }
                                            finishDrag()
                                        },
                                        onDrag = { capHeight -> resizeSelectedText { at(capHeight) } },
                                        onDone = { finishDrag() },
                                    )
                                }
                                if (selectingBeautifyBox) {
                                    Icon(
                                        LinenIcons.BeautifyBox,
                                        contentDescription = null,
                                        tint = NoteFlowColors.AccentBlue,
                                        modifier = Modifier.padding(start = 8.dp).size(18.dp),
                                    )
                                    Text(
                                        "Drag a box around handwriting to beautify",
                                        color = NoteFlowColors.TextPrimary,
                                        fontFamily = NoteFlowFonts.Body,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(start = 4.dp),
                                    )
                                    SelectionAction("Cancel", color = NoteFlowColors.TextSecondary) { selectingBeautifyBox = false }
                                } else if (awaitingTextSelection) {
                                    Icon(
                                        LinenIcons.SelectLoop,
                                        contentDescription = null,
                                        tint = NoteFlowColors.AccentBlue,
                                        modifier = Modifier.padding(start = 8.dp).size(18.dp),
                                    )
                                    Text(
                                        "Circle or tap the text you want, then tap Beautify selected",
                                        color = NoteFlowColors.TextPrimary,
                                        fontFamily = NoteFlowFonts.Body,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(start = 4.dp),
                                    )
                                    SelectionAction("Cancel", color = NoteFlowColors.TextSecondary) { selectingTextToBeautify = false }
                                } else if (drawingShapeKind != null) {
                                    val dk = drawingShapeKind!!
                                    Text("Drag to draw ${dk.label} · Tap to place", color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Body, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                                    SelectionAction("Cancel", color = NoteFlowColors.TextSecondary) { drawingShapeKind = null }
                                } else if (connectingFromShapeId != null) {
                                    Text("Tap another shape to connect", color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Body, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
                                    SelectionAction("Cancel", color = NoteFlowColors.TextSecondary) { connectingFromShapeId = null }
                                } else if (!picked.isEmpty) {
                                    val word = texts.firstOrNull { it.id == selectedTextId }
                                    val isText = picked.texts.size == picked.size
                                    val isLine = isText && linesOf(texts).size == 1
                                    if (groupId == null && picked.size > 1 && !isLine && box == null) {
                                        Text("${picked.size} items", color = NoteFlowColors.TextSecondary, fontFamily = NoteFlowFonts.Label, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
                                    }
                                    if (strokes.isNotEmpty() && !isDrawingCanvas) {
                                        InkButton(
                                            "Beautify selected",
                                            onClick = { beautifySelectedStrokes() },
                                            icon = LinenIcons.Wand,
                                            height = 34.dp,
                                            modifier = Modifier.padding(horizontal = 4.dp),
                                        )
                                        val tapCoord = lastTappedInkCoord?.takeIf { it.first == pageId }
                                        if (tapCoord != null && groupId == null && texts.isEmpty() && shapes.isEmpty()) {
                                            val singleWord = picking(page.content).wordInkAt(tapCoord.second, tapCoord.third, 24f)
                                            if (singleWord != null && singleWord.strokes.isNotEmpty() && singleWord.strokes.size < strokes.size) {
                                                SelectionAction("Only this word") {
                                                    select(pageId, singleWord)
                                                }
                                            }
                                        }
                                    }
                                    if (isLine && word != null) {
                                        word.certainty?.let {
                                            Text(
                                                if (texts.size > 1) "\"${word.text.take(14)}\" $it% sure" else "$it% sure",
                                                color = NoteFlowColors.TextSecondary, fontFamily = NoteFlowFonts.Label, fontSize = 11.5.sp, maxLines = 1,
                                                modifier = Modifier.padding(horizontal = 6.dp),
                                            )
                                        }
                                        word.otherReadings.forEach { (text, percent) ->
                                            ChipButton(readingLabel(text, percent)) {
                                                pickReading(pageId, word, text)
                                                showBanner("Updated: \"$text\"", 1400L)
                                            }
                                        }
                                    }
                                    (word ?: texts.singleOrNull() ?: texts.firstOrNull().takeIf { groupId != null })?.let { item ->
                                        SelectionAction(if (texts.size > 1) "Edit \"${item.text.take(12)}\"" else "Edit Text", strong = true) {
                                            editingTextTarget = Triple(pageId, item, false)
                                        }
                                    }
                                    if (isLine && word != null && groupId == null) {
                                        if (texts.size > 1) {
                                            SelectionAction("Only this word") { selectTouched(pageId, Touched.Text(word.id), alone = true) }
                                        } else if (picking(page.content).lineOf(word.id).size > 1) {
                                            SelectionAction("Whole line") { selectTouched(pageId, Touched.Text(word.id)) }
                                        }
                                    }
                                    if (box != null) {
                                        SelectionAction("Connect →", strong = true) {
                                            connectingFromShapeId = box.id
                                            activeTool = EditorTool.LASSO
                                        }
                                        if (groupId == null && picked.size > 1) {
                                            SelectionAction("Only the box") { selectTouched(pageId, Touched.Shape(box.id, isOnLine = true), alone = true) }
                                        }
                                    }
                                    if (groupId != null) {
                                        SelectionAction("Ungroup") {
                                            selectedGroupId = null
                                            updatePageContent(
                                                pageId,
                                                page.content.copy(
                                                    strokes = page.content.strokes.map { if (it.groupId == groupId) it.copy(groupId = null) else it },
                                                    texts = page.content.texts.map { if (it.groupId == groupId) it.copy(groupId = null) else it },
                                                    shapes = page.content.shapes.map { if (it.groupId == groupId) it.copy(groupId = null) else it },
                                                ),
                                            )
                                            showBanner("Ungrouped component", 1400L)
                                        }
                                    } else if (shapes.isNotEmpty() && (texts.isNotEmpty() || strokes.isNotEmpty())) {
                                        SelectionAction("Group", strong = true) {
                                            val newId = DiagramLogic.newGroupId()
                                            updatePageContent(
                                                pageId,
                                                page.content.copy(
                                                    strokes = page.content.strokes.map { if (it.id in picked.strokes) it.copy(groupId = newId) else it },
                                                    texts = page.content.texts.map { if (it.id in picked.texts) it.copy(groupId = newId) else it },
                                                    shapes = page.content.shapes.map { if (it.id in picked.shapes) it.copy(groupId = newId) else it },
                                                ),
                                            )
                                            selectedGroupId = newId
                                            showBanner("Grouped as one component", 1500L)
                                        }
                                    }
                                    if (groupId == null) {
                                        if (isText) {
                                            SelectionAction("Copy text") {
                                                val copied = linesOf(texts).joinToString("\n") { line -> line.joinToString(" ") { it.text } }
                                                androidClipboard.setText(androidx.compose.ui.text.AnnotatedString(copied))
                                                showBanner("Copied as text", 1400L)
                                            }
                                        } else if (strokes.isNotEmpty() || texts.isNotEmpty()) {
                                            SelectionAction("Copy") { copySelectionToClipboard(page, picked.strokes, picked.texts, picked.shapes, cut = false) }
                                            SelectionAction("Cut") { copySelectionToClipboard(page, picked.strokes, picked.texts, picked.shapes, cut = true) }
                                        }
                                        if (strokes.isNotEmpty() || texts.isNotEmpty()) {
                                            SelectionAction("Duplicate") { pasteClipboardOntoPage(page, CanvasClipboard(strokes = strokes, texts = texts, shapes = shapes)) }
                                        }
                                        val written = texts.filter { it.sourceStrokes.isNotEmpty() }
                                        if (written.isNotEmpty()) SelectionAction("Revert to Ink") { revertToInk(pageId, written) }
                                    }
                                    if (texts.isNotEmpty()) {
                                        SelectionAction("Default size") {
                                            resizeSelectedText { standard() }
                                            finishDrag()
                                        }
                                    }
                                }
                            }
                            // Always in sight, however long the rest is
                            if (!drawsOrConnects && !picked.isEmpty) {
                                if (box != null && groupId == null && picked.size > 1) {
                                    SelectionAction("Delete Shape", color = NoteFlowColors.DangerRed) { deleteFrom(pageId, Pick(shapes = setOf(box.id))) }
                                    SelectionAction("Delete all", color = NoteFlowColors.DangerRed) { deleteFrom(pageId, picked) }
                                } else {
                                    SelectionAction(
                                        if (picked.shapes.size == picked.size && picked.size == 1) "Delete Shape" else "Delete",
                                        icon = LinenIcons.Delete.takeIf { picked.strokes.size == picked.size }, color = NoteFlowColors.DangerRed,
                                    ) { deleteFrom(pageId, picked) }
                                }
                            }
                        }
                    }

                    // What was copied or cut can be pasted on any page. On a locked canvas only the lasso, which copies, brings the button.
                    if (canvasClipboard != null && !canvasClipboard!!.isEmpty && (!canvasLocked || activeTool == EditorTool.LASSO) && drawingShapeKind == null && connectingFromShapeId == null && !selectingBeautifyBox) {
                        // Above the selection bar where the two would meet
                        var pasteWidth by remember { mutableStateOf(98.dp) }
                        val meets = somethingSelected && selectionBarWidth > smallRoom - (pasteWidth + 16.dp) * 2
                        // The icon alone where the thumbnails leave too little room for the word
                        val pasteWord = smallRoom >= 140.dp
                        FloatingPill(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = smallEnd, bottom = if (meets) 84.dp else 18.dp)
                                .onSizeChanged { pasteWidth = with(density) { it.width.toDp() } },
                            height = 42.dp,
                            padding = 0.dp,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .clickable {
                                        val clip = canvasClipboard ?: return@clickable
                                        pasteClipboardOntoPage(currentPage(), clip)
                                    }
                                    .padding(horizontal = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(LinenIcons.Copy, if (pasteWord) null else "Paste", tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(17.dp))
                                if (pasteWord) Text("Paste", color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Body, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    // Unlike what floats over the page, the bar follows the theme. On a locked canvas the buttons that lead away from the
                    // page are gone, but they leave their room free, so that the tools stay where they are.
                    NoteFlowTheme(darkTheme = isDark) {
                        TopBar(
                            sizes = topBarSizes,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .onDoubleTap(initialNote.id) { if (!canvasLocked) showSecondBar = !showSecondBar },
                            back = {
                                if (canvasLocked) Spacer(Modifier.width(topBarSizes.back))
                                else TopBarButton(LinenIcons.BarBack, "Back", onClick = { goBack() }, width = topBarSizes.back, shift = 4.dp)
                            },
                            tools = {
                                toolbarTools.forEach { tool ->
                                    ToolButton(
                                        tool = tool,
                                        selected = if (tool == EditorTool.RULER) rulerState.visible else activeTool == tool,
                                        inkColor = activeColor,
                                        eraserMode = eraserMode,
                                        onClick = { onToolTapped(tool) },
                                        width = topBarSizes.tool(tool),
                                        modifier = Modifier.opensPanel(tool),
                                    )
                                }
                                Spacer(Modifier.width(TopBarSizes.BEFORE_COLORS))
                                presetColors.forEachIndexed { idx, argb ->
                                    val inUse = idx == selectedPresetIdx && activeTool != EditorTool.AI_PEN
                                    InkOrbButton(
                                        color = Color(argb.toInt()),
                                        selected = inUse,
                                        description = "Color ${idx + 1}",
                                        onClick = {
                                            if (inUse) {
                                                switchPanel(ActivePopover.COLOR)
                                            } else {
                                                selectedPresetIdx = idx
                                                leaveRainbowPen()
                                                if (popover != ActivePopover.COLOR) popover = ActivePopover.NONE
                                            }
                                        },
                                        width = topBarSizes.color,
                                        modifier = Modifier.opensPanel(idx),
                                    )
                                }
                            },
                            afterTools = {
                                if (canvasLocked) Spacer(Modifier.width(topBarSizes.toggle))
                                else SecondBarToggleButton(expanded = showSecondBar, onClick = { showSecondBar = !showSecondBar }, width = topBarSizes.toggle)
                            },
                            actions = {
                                TopBarButton(LinenIcons.BarUndo, "Undo", onClick = { performUndo() }, width = topBarSizes.button, enabled = canUndo)
                                TopBarButton(LinenIcons.BarRedo, "Redo", onClick = { performRedo() }, width = topBarSizes.button, enabled = canRedo)
                                if (canvasLocked) {
                                    Spacer(Modifier.width(topBarSizes.button))
                                    TopBarButton(LinenIcons.Lock, "Unlock", onClick = { lockCanvas(false) }, width = topBarSizes.button, open = true)
                                } else {
                                    Box {
                                        TopBarButton(
                                            LinenIcons.BarShare,
                                            "Share or export",
                                            onClick = { switchPanel(ActivePopover.EXPORT) },
                                            width = topBarSizes.button,
                                            open = popover == ActivePopover.EXPORT && !openedInSecondBar,
                                        )
                                        ShareMenu(inSecondBar = false)
                                    }
                                    TopBarButton(
                                        LinenIcons.BarMore,
                                        "More options",
                                        onClick = { switchPanel(ActivePopover.MORE) },
                                        width = topBarSizes.button,
                                        open = popover == ActivePopover.MORE && !openedInSecondBar,
                                        tint = NoteFlowColors.TextSecondary,
                                        modifier = Modifier.opensPanel(ActivePopover.MORE),
                                    )
                                }
                            },
                        )
                    }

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
                            modifier = panelPlace,
                        )
                    }

                    if (popover == ActivePopover.COLOR) {
                        NoteFlowTheme(darkTheme = isDark) {
                            ColorPickerPopover(
                                colorArgb = activeColorArgb,
                                opacity = activeOpacity,
                                strokeWidth = activeWidth,
                                onColorChange = { setActivePresetColor(it) },
                                onOpacityChange = {
                                    activeOpacity = it
                                    toolOpacities[activeTool] = it
                                },
                                onStrokeWidthChange = {
                                    activeWidth = it
                                    toolWidths[activeTool] = it
                                },
                                onPickEyedropper = {
                                    toolBeforeEyedropper = activeTool.takeIf { it.isDrawingTool && it != EditorTool.AI_PEN } ?: EditorTool.BALLPOINT
                                    activeTool = EditorTool.EYEDROPPER
                                    popover = ActivePopover.NONE
                                    showBanner("Tap anywhere on a page to pick a color")
                                },
                                paper = paperColor,
                                modifier = panelPlace,
                            )
                        }
                    }

                    if (!isDrawingCanvas && popover == ActivePopover.BEAUTIFY) {
                        val liveCurPage = currentPage()
                        val hasSelectedText = selectionPageId == liveCurPage.id && liveCurPage.content.texts.any { it.id in selectedTextIds }
                        val activeSelectedStrokeCount = if (selectionPageId == liveCurPage.id) {
                            liveCurPage.content.strokes.count {
                                (it.id in selectedStrokeIds || (selectedGroupId != null && it.groupId == selectedGroupId)) &&
                                    it.tool != EditorTool.HIGHLIGHTER.name
                            }
                        } else 0
                        AutoBeautifyPopover(
                            autoConvert = autoBeautify,
                            font = beautifyFont,
                            textSize = textSize,
                            pauseMs = pauseMs,
                            detectShapes = detectShapes,
                            readerStatus = modelStatuses[BeautifyEngine.ENGLISH] ?: ModelStatus.UNKNOWN,
                            paper = paperColor,
                            pageHasText = liveCurPage.content.texts.any { it.text.isNotBlank() },
                            pageCapHeight = remember(liveCurPage.content.texts) { TextSizing.usualCapHeight(app, liveCurPage.content.texts) },
                            selectedCapHeight = if (hasSelectedText) TextSizing.usualCapHeight(app, liveCurPage.content.texts.filter { it.id in selectedTextIds }) else null,
                            selectedStrokeCount = activeSelectedStrokeCount,
                            onConvertPage = { beautifyPage() },
                            onConvertSelected = { beautifySelectedStrokes() },
                            onSelectTextToConvert = { startSelectTextToBeautifyMode() },
                            onDrawBoxToConvert = { startBeautifyBoxMode() },
                            onAutoConvertChange = { switchAutoBeautify(it) },
                            onPauseChange = {
                                pauseMs = it
                                persistPrefs()
                            },
                            onFontChange = {
                                beautifyFont = it
                                persistPrefs()
                            },
                            onMatchWriting = {
                                if (hasSelectedText) {
                                    resizeSelectedText { asWritten() }
                                    finishDrag()
                                } else if (textSize != TextSizeChoice.MATCH) {
                                    textSize = TextSizeChoice.MATCH
                                    persistPrefs()
                                    val page = currentPage()
                                    val next = TextSizing.restyle(app, page.content, newFont = null, matchWriting = true, pageWidth = aspectRatio.pageWidth)
                                    if (next !== page.content) updatePageContent(page.id, next)
                                }
                            },
                            onTextSizeDrag = { if (hasSelectedText) resizeSelectedText { at(it) } else resizePageText(it) },
                            onTextSizeDone = {
                                finishDrag()
                                pageSizing = null
                                persistPrefs()
                            },
                            onRestylePage = {
                                val page = currentPage()
                                val fixed = textSize.capHeight
                                val w = if (page.isUnlimitedCanvas) Float.POSITIVE_INFINITY else aspectRatio.pageWidth
                                val set = TextSizing.restyle(app, page.content, beautifyFont.id, matchWriting = fixed == null, pageWidth = w)
                                val next = if (fixed == null) set else scalingOf(page, set).at(fixed)
                                if (next == page.content) {
                                    showBanner("The text on this page already looks like this", 1800L)
                                } else {
                                    updatePageContent(page.id, next)
                                    showBanner("Text changed to ${beautifyFont.label} · Undo anytime", 1800L)
                                }
                            },
                            onDetectShapesChange = {
                                detectShapes = it
                                persistPrefs()
                            },
                            onDownloadReader = {
                                scope.launch {
                                    val ok = beautifyEngine.ensureModelReady(BeautifyEngine.ENGLISH)
                                    showBanner(if (ok) "The handwriting reader now works offline" else "Download failed. Check your connection.")
                                }
                            },
                            modifier = panelPlace,
                        )
                    }

                    if (popover == ActivePopover.MORE) {
                        MoreOptionsPopover(
                            paperColor = paperColor,
                            paperTemplate = paperTemplate,
                            aspectRatio = aspectRatio,
                            drawWithFingers = drawWithFingers,
                            twoFingerUndo = twoFingerUndo,
                            fullScreenPage = fullScreenPage,
                            beautifyFont = beautifyFont.takeIf { !isDrawingCanvas },
                            onOpenBeautify = { popover = ActivePopover.BEAUTIFY },
                            onPaperColorChange = { pc ->
                                val idx = currentPageIndex.coerceIn(0, pages.lastIndex)
                                val targetPage = pages[idx]
                                val adapted = InkContrast.adaptContentInkForPaper(targetPage.content, pc)
                                if (adapted.changedCount > 0) {
                                    historyFor(targetPage.id).record(targetPage.content)
                                    refreshUndoFlags(targetPage.id)
                                }
                                val updatedPage = targetPage.copy(
                                    paperColor = pc.id,
                                    content = adapted.content,
                                    updatedAt = System.currentTimeMillis(),
                                )
                                pages[idx] = updatedPage
                                canvasRef?.pages = NotebookChapters.visiblePagesFor(pages, idx)
                                syncInksForPaper(pc)
                                scheduleSave(updatedPage)
                                val noteMsg = if (adapted.changedCount > 0) {
                                    "Page ${idx + 1}: ${pc.label} paper · ${adapted.changedCount} ink item(s) adjusted for visibility"
                                } else {
                                    "Page ${idx + 1}: ${pc.label} paper"
                                }
                                showBanner(noteMsg, 1800L)
                            },
                            onPaperTemplateChange = { tmpl ->
                                val updatedPage = currentPage().copy(paperTemplate = tmpl.id, updatedAt = System.currentTimeMillis())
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
                                canvasRef?.pages = NotebookChapters.visiblePagesFor(pages, idx)
                                canvasRef?.refitPageId(updatedPage.id)
                                scheduleSave(updatedPage)
                                showBanner("Page ${idx + 1}: ${ar.label}", 1500L)
                            },
                            onInsertImage = {
                                popover = ActivePopover.NONE
                                val pg = currentPage()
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
                                    // It lies near the top, and that of a full-screen page may be out of sight.
                                    val idx = pageIndexById(pg.id)
                                    if (fullScreenPage && idx >= 0) {
                                        canvasRef?.pages = NotebookChapters.visiblePagesFor(pages, idx)
                                        canvasRef?.refitPageId(pg.id)
                                    }
                                    showBanner("Image inserted on Page ${currentPageIndex + 1}")
                                }
                            },
                            onInsertText = {
                                popover = ActivePopover.NONE
                                val item = BeautifiedTextItem(
                                    text = "",
                                    x = 140f,
                                    baselineY = 240f,
                                    fontSize = TextSizing.defaultSize(app, beautifyFont.id),
                                    colorArgb = activeColorArgb,
                                    alpha = 1f,
                                    fontId = beautifyFont.id,
                                )
                                menuTextId = item.id
                                editingTextTarget = Triple(currentPage().id, item, true)
                            },
                            onInsertShape = { kind ->
                                startFreeShapeDraw(kind)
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
                            onFullScreenPageChange = { switchFullScreenPage(it) },
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            modifier = panelPlace,
                        )
                    }

                    if (popover == ActivePopover.RADIAL) {
                        val center = ringPlace()
                        RadialToolPalette(
                            activeTool = activeTool,
                            presetColors = presetColors.toList(),
                            selectedPresetIdx = selectedPresetIdx.takeIf { activeTool != EditorTool.AI_PEN },
                            strokeColor = activeColor.copy(alpha = activeOpacity),
                            strokeWidth = (activeWidth * 0.8f).dp,
                            hoveredHit = radialHoveredHit,
                            onPick = { hit -> pickFromRing(hit) },
                            onDismiss = {
                                radialHoveredHit = RadialHit.None
                                popover = ActivePopover.NONE
                            },
                            modifier = Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset {
                                val corner = RadialPaletteGeometry.corner(center, ringRadius)
                                IntOffset(corner.x.roundToInt(), corner.y.roundToInt())
                            }.then(panel),
                        )
                    }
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
                    // From the menu it lies near the top, and that of a full-screen page may be out of sight or behind the bars.
                    if (fullScreenPage && created.id == menuTextId) {
                        canvasRef?.pages = NotebookChapters.visiblePagesFor(pages, pIdx)
                        canvasRef?.refitPageId(pg.id)
                    }
                } else {
                    val updatedItem = item.copy(
                        text = newText, fontId = fontId, fontSize = fontSize, bold = bold,
                        createdAt = if (item.text != newText) 0L else item.createdAt,
                    )
                    val withBounds = updatedItem.copy(
                        inkRightX = maxOf(item.inkRightX, PageRenderer.textBounds(app, updatedItem).right),
                    )
                    val updatedList = pg.content.texts.map {
                        if (it.id == item.id) withBounds else it
                    }
                    val nextShapes = if (withBounds.groupId != null) {
                        val newBounds = PageRenderer.textBounds(app, withBounds)
                        DiagramLogic.resizeAttachedFramesForText(pg.content.shapes, withBounds, newBounds)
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

    editingPageIdx?.let { editIdx ->
        val target = pages.getOrNull(editIdx)
        val availableChapters = NotebookChapters.chaptersOf(pages)
        if (target != null) {
            EditPageFormatDialog(
                pageNumber = editIdx + 1,
                page = target,
                fallbackAspectRatio = noteMeta.aspectRatio,
                chapters = availableChapters,
                onDismiss = { editingPageIdx = null },
                onApply = { newColor, newTemplate, newRatio, newChapterId, newUnlimited ->
                    editingPageIdx = null
                    val adapted = InkContrast.adaptContentInkForPaper(target.content, newColor)
                    if (adapted.changedCount > 0) {
                        historyFor(target.id).record(target.content)
                        refreshUndoFlags(target.id)
                    }
                    val targetChapter = newChapterId?.let { id -> availableChapters.firstOrNull { it.id == id } }
                    val updated = target.copy(
                        paperColor = newColor.id,
                        paperTemplate = newTemplate.id,
                        aspectRatio = newRatio.id,
                        content = adapted.content.copy(
                            aspectRatio = newRatio.id,
                            chapterId = targetChapter?.id,
                            chapterTitle = targetChapter?.title,
                            unlimitedCanvas = newUnlimited,
                        ),
                        updatedAt = System.currentTimeMillis(),
                    )
                    if (!newUnlimited && maximizedCanvasPageId == updated.id) {
                        maximizedCanvasPageId = null
                    }
                    pages[editIdx] = updated
                    val chapterChanged = target.content.chapterId?.takeIf { it.isNotBlank() } != targetChapter?.id
                    if (chapterChanged) {
                        // Reset before moving so chapter grouping places it cleanly inside the target chapter block.
                        val snapshot = pages.toList().map {
                            if (it.id == updated.id) updated.copy(content = updated.content.copy(chapterId = target.content.chapterId, chapterTitle = target.content.chapterTitle)) else it
                        }
                        val reordered = NotebookChapters.movePageToChapter(
                            pages = snapshot,
                            pageId = updated.id,
                            targetChapterId = targetChapter?.id,
                            targetChapterTitle = targetChapter?.title,
                            now = updated.updatedAt,
                        )
                        if (reordered != null) {
                            pages.clear()
                            pages.addAll(reordered)
                            val newIdx = pages.indexOfFirst { it.id == updated.id }.coerceAtLeast(0)
                            reindexAndPersistPages(updated.id)
                            syncContrastSwatchForPage(pages[newIdx])
                            canvasRef?.scrollToPageId(updated.id)
                            val chLabel = targetChapter?.title ?: "General"
                            showBanner("Moved to $chLabel (Page ${newIdx + 1})", 2000L)
                            return@EditPageFormatDialog
                        }
                    }
                    canvasRef?.pages = NotebookChapters.visiblePagesFor(pages, currentPageIndex)
                    if (editIdx == currentPageIndex) {
                        syncContrastSwatchForPage(updated)
                        canvasRef?.refitPageId(updated.id)
                    }
                    scheduleSave(updated)
                    val msg = if (adapted.changedCount > 0) {
                        "Updated Page ${editIdx + 1}: ${newColor.label} · ${newTemplate.label} · ${newRatio.label} (${adapted.changedCount} ink adjusted)"
                    } else {
                        "Updated Page ${editIdx + 1}: ${newColor.label} · ${newTemplate.label} · ${newRatio.label}"
                    }
                    showBanner(msg, 2400L)
                },
            )
        } else {
            editingPageIdx = null
        }
    }

    if (!isSinglePage && showAddPageDialog) {
        val availableChapters = NotebookChapters.chaptersOf(pages)
        var addMode by remember(addDialogInitialMode) { mutableStateOf(addDialogInitialMode) }
        var chapterName by remember(addDialogInitialMode) { mutableStateOf("") }
        var selectedChapterId by remember(addDialogTargetChapterId, availableChapters.size) {
            mutableStateOf(
                addDialogTargetChapterId?.takeIf { id -> availableChapters.any { it.id == id } },
            )
        }
        var newPageColor by remember { mutableStateOf(paperColor) }
        var newPageTemplate by remember { mutableStateOf(paperTemplate) }
        var newPageRatio by remember { mutableStateOf(aspectRatio) }
        val selectedChapter = selectedChapterId?.let { id -> availableChapters.firstOrNull { it.id == id } }
        val insertAt = NotebookChapters.insertIndexFor(pages, selectedChapter?.id)
        val defaultChapterTitle = "Chapter ${availableChapters.size + 1}"

        PaperDialog(
            title = when (addMode) {
                AddNotebookItemMode.CHAPTER -> "New Chapter"
                AddNotebookItemMode.UNLIMITED_CANVAS -> if (selectedChapter != null) "Add Unlimited Canvas to ${selectedChapter.title}" else "Add Unlimited Canvas"
                AddNotebookItemMode.PAGE -> if (selectedChapter != null) "Add Page to ${selectedChapter.title}" else "Add Page ${insertAt + 1}"
            },
            onDismiss = { showAddPageDialog = false },
            confirm = {
                val confirmLabel = when (addMode) {
                    AddNotebookItemMode.CHAPTER -> "Create Chapter"
                    AddNotebookItemMode.UNLIMITED_CANVAS -> "Add Canvas"
                    AddNotebookItemMode.PAGE -> "Add Page"
                }
                InkButton(confirmLabel, onClick = {
                    showAddPageDialog = false
                    maximizedCanvasPageId = null
                    val now = System.currentTimeMillis()
                    if (addMode == AddNotebookItemMode.CHAPTER) {
                        val title = chapterName.trim().ifEmpty { defaultChapterTitle }
                        val chId = java.util.UUID.randomUUID().toString()
                        val newPage = PageData(
                            index = pages.size,
                            paperTemplate = newPageTemplate.id,
                            paperColor = newPageColor.id,
                            aspectRatio = newPageRatio.id,
                            content = PageContent(
                                aspectRatio = newPageRatio.id,
                                chapterId = chId,
                                chapterTitle = title,
                            ),
                            updatedAt = now,
                        )
                        pages.add(newPage)
                        reindexAndPersistPages(newPage.id)
                        syncInksForPaper(newPageColor)
                        canvasRef?.scrollToPageId(newPage.id)
                        showBanner("Created \"$title\" · Page ${pages.size}", 2000L)
                    } else {
                        val isCanvas = addMode == AddNotebookItemMode.UNLIMITED_CANVAS
                        val at = NotebookChapters.insertIndexFor(pages, selectedChapter?.id)
                        val newPage = PageData(
                            index = at,
                            paperTemplate = newPageTemplate.id,
                            paperColor = newPageColor.id,
                            aspectRatio = newPageRatio.id,
                            content = PageContent(
                                aspectRatio = newPageRatio.id,
                                chapterId = selectedChapter?.id,
                                chapterTitle = selectedChapter?.title,
                                unlimitedCanvas = isCanvas,
                            ),
                            updatedAt = now,
                        )
                        pages.add(at, newPage)
                        reindexAndPersistPages(newPage.id)
                        syncInksForPaper(newPageColor)
                        canvasRef?.scrollToPageId(newPage.id)
                        val msg = when {
                            isCanvas && selectedChapter != null -> "Added Unlimited Canvas under ${selectedChapter.title} · Tap Maximize to expand"
                            isCanvas -> "Added Unlimited Canvas · Tap Maximize on the side to open full screen"
                            selectedChapter != null -> "Added Page ${at + 1} under ${selectedChapter.title}"
                            else -> "Added Page ${at + 1}: ${newPageColor.label} · ${newPageTemplate.label} · ${newPageRatio.label}"
                        }
                        showBanner(msg, 2200L)
                    }
                })
            },
            dismiss = { InkButton("Cancel", onClick = { showAddPageDialog = false }, style = InkButtonStyle.QUIET) },
        ) {
            ScrollingPanel(horizontal = 0.dp, vertical = 0.dp) {
                Segments(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    Segment("Page", selected = addMode == AddNotebookItemMode.PAGE, height = 36.dp) { addMode = AddNotebookItemMode.PAGE }
                    Segment("Unlimited Canvas", selected = addMode == AddNotebookItemMode.UNLIMITED_CANVAS, height = 36.dp) { addMode = AddNotebookItemMode.UNLIMITED_CANVAS }
                    Segment("Chapter", selected = addMode == AddNotebookItemMode.CHAPTER, height = 36.dp) { addMode = AddNotebookItemMode.CHAPTER }
                }
                when (addMode) {
                    AddNotebookItemMode.CHAPTER -> {
                        InkTextField(
                            value = chapterName,
                            onValueChange = { chapterName = it.take(60) },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            label = "Chapter name",
                            placeholder = "e.g. $defaultChapterTitle",
                            singleLine = true,
                        )
                        DialogText("Starts a new chapter with its first page right at the end of your notebook.")
                    }
                    AddNotebookItemMode.UNLIMITED_CANVAS -> {
                        DialogText("Shown inline as a page first — tap its side Maximize button anytime to expand to full width & height.")
                        if (availableChapters.isNotEmpty()) {
                            DialogLabel("Chapter", Modifier.padding(top = 14.dp, bottom = 7.dp))
                            ChapterChoices(
                                chapters = availableChapters,
                                selectedChapterId = selectedChapterId,
                                onSelect = { selectedChapterId = it },
                            )
                        }
                    }
                    AddNotebookItemMode.PAGE -> {
                        DialogText("Only the new page uses these settings — existing pages stay unchanged.")
                        if (availableChapters.isNotEmpty()) {
                            DialogLabel("Chapter", Modifier.padding(top = 14.dp, bottom = 7.dp))
                            ChapterChoices(
                                chapters = availableChapters,
                                selectedChapterId = selectedChapterId,
                                onSelect = { selectedChapterId = it },
                            )
                        }
                    }
                }
                DialogLabel(
                    when (addMode) {
                        AddNotebookItemMode.CHAPTER -> "First page color"
                        AddNotebookItemMode.UNLIMITED_CANVAS -> "Canvas color"
                        AddNotebookItemMode.PAGE -> "Paper color"
                    },
                    Modifier.padding(top = 14.dp, bottom = 7.dp),
                )
                PaperColorChoices(newPageColor, onSelect = { newPageColor = it })
                DialogLabel(if (addMode == AddNotebookItemMode.UNLIMITED_CANVAS) "Canvas pattern" else "Paper pattern", Modifier.padding(top = 14.dp, bottom = 7.dp))
                PaperTemplateChoices(
                    newPageTemplate,
                    newPageColor,
                    onSelect = { newPageTemplate = it },
                    landscape = addMode != AddNotebookItemMode.UNLIMITED_CANVAS && newPageRatio.pageWidth > newPageRatio.pageHeight,
                )
                if (addMode != AddNotebookItemMode.UNLIMITED_CANVAS) {
                    DialogLabel("Paper size & orientation", Modifier.padding(top = 14.dp, bottom = 7.dp))
                    PaperSizeChoices(newPageRatio, onSelect = { newPageRatio = it })
                }
            }
        }
    }

    renamingChapter?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.title) }
        PaperDialog(
            title = "Rename Chapter",
            onDismiss = { renamingChapter = null },
            confirm = {
                InkButton("Save", onClick = {
                    val trimmed = newName.trim()
                    renamingChapter = null
                    if (trimmed.isNotEmpty() && trimmed != target.title) {
                        val now = System.currentTimeMillis()
                        for (i in pages.indices) {
                            if (pages[i].content.chapterId == target.id) {
                                val updated = pages[i].copy(
                                    content = pages[i].content.copy(chapterTitle = trimmed),
                                    updatedAt = now,
                                )
                                pages[i] = updated
                                app.localStore.savePage(noteMeta.id, updated)
                            }
                        }
                        canvasRef?.pages = NotebookChapters.visiblePagesFor(pages, currentPageIndex)
                        scheduleSave(pages[currentPageIndex.coerceIn(0, pages.lastIndex)])
                        showBanner("Renamed chapter to \"$trimmed\"", 1800L)
                    }
                })
            },
            dismiss = { InkButton("Cancel", onClick = { renamingChapter = null }, style = InkButtonStyle.QUIET) },
        ) {
            InkTextField(
                value = newName,
                onValueChange = { newName = it.take(60) },
                modifier = Modifier.fillMaxWidth(),
                label = "Chapter name",
                singleLine = true,
            )
        }
    }

    deletingChapter?.let { target ->
        val chapterPageIds = pages.filter { it.content.chapterId == target.id }.map { it.id }.toSet()
        val canDeletePages = pages.size > chapterPageIds.size && chapterPageIds.isNotEmpty()
        PaperDialog(
            title = "Delete \"${target.title}\"?",
            onDismiss = { deletingChapter = null },
            confirm = {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (canDeletePages) {
                        InkButton("Delete pages", style = InkButtonStyle.DANGER, onClick = {
                            deletingChapter = null
                            val activeId = pages.getOrNull(currentPageIndex)?.id
                            val removed = pages.filter { it.id in chapterPageIds }
                            pages.removeAll { it.id in chapterPageIds }
                            removed.forEach { pg ->
                                app.localStore.deletePage(noteMeta.id, pg.id, pg.updatedAt)
                                undoStacks.remove(pg.id)
                                bookmarkedPageIds = bookmarkedPageIds - pg.id
                                if (selectionPageId == pg.id) clearSelection()
                                pendingInk.clear(pg.id)
                            }
                            val nextPage = pages.firstOrNull { it.id == activeId } ?: pages.first()
                            reindexAndPersistPages(nextPage.id)
                            syncContrastSwatchForPage(nextPage)
                            canvasRef?.scrollToPageId(nextPage.id)
                            showBanner("Deleted \"${target.title}\" (${removed.size} page${if (removed.size == 1) "" else "s"})", 2000L)
                        })
                    }
                    Spacer(Modifier.weight(1f))
                    InkButton("Cancel", onClick = { deletingChapter = null }, style = InkButtonStyle.QUIET)
                    InkButton("Keep pages", style = if (canDeletePages) InkButtonStyle.OUTLINED else InkButtonStyle.FILLED, onClick = {
                        deletingChapter = null
                        val now = System.currentTimeMillis()
                        for (i in pages.indices) {
                            if (pages[i].content.chapterId == target.id) {
                                val updated = pages[i].copy(
                                    content = pages[i].content.copy(chapterId = null, chapterTitle = null),
                                    updatedAt = now,
                                )
                                pages[i] = updated
                                app.localStore.savePage(noteMeta.id, updated)
                            }
                        }
                        canvasRef?.pages = NotebookChapters.visiblePagesFor(pages, currentPageIndex)
                        scheduleSave(pages[currentPageIndex.coerceIn(0, pages.lastIndex)])
                        showBanner("Removed chapter \"${target.title}\" · pages kept", 2000L)
                    })
                }
            },
        ) {
            DialogText(
                if (canDeletePages) {
                    val count = chapterPageIds.size
                    val noun = if (count == 1) "page belongs" else "pages belong"
                    "$count $noun to this chapter. Keep the pages under General, or delete the chapter and its pages?"
                } else {
                    "This chapter holds all pages in the notebook. Remove the chapter label while keeping your pages intact?"
                },
            )
        }
    }

    // By page, not by position: a second tap on Delete must not remove the next page.
    deletePageId?.let { pageId ->
        val number = pageIndexById(pageId) + 1
        if (number > 0 && pages.size > 1) {
            PaperDialog(
                title = "Delete Page $number?",
                onDismiss = { deletePageId = null },
                confirm = {
                    InkButton("Delete", style = InkButtonStyle.DANGER, onClick = {
                        deletePageId = null
                        deletePageAt(pageIndexById(pageId))
                    })
                },
                dismiss = { InkButton("Cancel", onClick = { deletePageId = null }, style = InkButtonStyle.QUIET) },
            ) {
                DialogText("Page $number and its notes will be removed permanently. Other pages will stay intact and renumber cleanly.")
            }
        } else {
            deletePageId = null
        }
    }

    if (showClearConfirm) {
        PaperDialog(
            title = "Clear Page ${currentPageIndex + 1}?",
            onDismiss = { showClearConfirm = false },
            confirm = {
                InkButton("Clear", style = InkButtonStyle.DANGER, onClick = {
                    showClearConfirm = false
                    val cur = currentPage()
                    val pgId = cur.id
                    pendingInk.clear(pgId)
                    clearSelection()
                    updatePageContent(pgId, NotebookChapters.preserveMetadata(PageContent(), cur))
                })
            },
            dismiss = { InkButton("Cancel", onClick = { showClearConfirm = false }, style = InkButtonStyle.QUIET) },
        ) {
            DialogText("All ink, text, shapes, and images on Page ${currentPageIndex + 1} will be cleared (other pages stay untouched; Undo still works).")
        }
    }

    if (showRenameDialog) {
        var newTitle by remember(noteMeta.title) { mutableStateOf(noteMeta.title) }
        PaperDialog(
            title = "Rename Note",
            onDismiss = { showRenameDialog = false },
            confirm = {
                InkButton("Save", onClick = {
                    showRenameDialog = false
                    val trimmed = newTitle.trim()
                    if (trimmed.isNotEmpty()) scheduleSave(currentPage(), noteMeta.copy(title = trimmed))
                })
            },
            dismiss = { InkButton("Cancel", onClick = { showRenameDialog = false }, style = InkButtonStyle.QUIET) },
        ) {
            InkTextField(value = newTitle, onValueChange = { newTitle = it }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
    }
}

@Stable
private class ZoomReadoutState(initialPercent: Int = 100) {
    var percent by mutableIntStateOf(initialPercent)
}

@Composable
private fun ZoomPercentBadge(zoomReadout: ZoomReadoutState) {
    val density = LocalDensity.current
    Text(
        "${zoomReadout.percent}%",
        color = NoteFlowColors.TextPrimary,
        fontFamily = NoteFlowFonts.Label,
        fontSize = 12.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.widthIn(min = maxOf(44.dp, with(density) { 12.sp.toDp() } * 2.45f)),
    )
}

@Composable
private fun DialogText(text: String) =
    Text(text, color = NoteFlowColors.TextSecondary, fontFamily = NoteFlowFonts.Body, fontSize = 13.5.sp, lineHeight = 19.sp)
