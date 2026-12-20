package com.noteflow.pad.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.noteflow.pad.engine.DiagramLogic
import com.noteflow.pad.engine.EraserEngine
import com.noteflow.pad.engine.PageRenderer
import com.noteflow.pad.engine.RulerGeometry
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.EraserMode
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.RulerState
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.model.StrokePoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Continuous vertically-stacked multi-page stylus canvas tuned for Xiaomi Pad 8 & Focus Pen.
 *  - Renders ALL pages vertically stacked (Page 1 above Page 2 above Page 3...) with a crisp
 *    dark gap between pages — each page keeps its own independent paper color & pattern!
 *  - Strict palm rejection state machine (STYLUS_ACTIVE / TWO_FINGER_NAV / IGNORED_PALM):
 *    resting palm never cancels ink, never pans, and never zooms.
 *  - Focus Pen hover + 450ms post-lift grace window + palm contact-size filter.
 *  - Smooth unified two-finger scroll/pinch math with zero fighting or double-panning.
 */
class StylusCanvasView(context: Context) : View(context) {
    // Stacked pages state (each page carries its own color, pattern, AND size/orientation!)
    var pages: List<PageData> = emptyList()
        set(value) {
            field = value
            recomputePageLayout()
            val pendingId = pendingScrollPageId
            if (pendingId != null && width > 0 && height > 0) {
                val idx = value.indexOfFirst { it.id == pendingId }
                if (idx >= 0) {
                    pendingScrollPageId = null
                    scrollToPage(idx)
                    return
                }
            }
            if (width > 0 && height > 0 && value.isNotEmpty()) {
                clampPan()
            }
            invalidate()
        }
    var aspectRatio: AspectRatioOption = AspectRatioOption.UNLIMITED
        set(value) {
            field = value
            recomputePageLayout()
            invalidate()
        }

    // Tool state
    var activeTool: EditorTool = EditorTool.BALLPOINT
    var inkColorArgb: Long = 0xFFF0F0F2
    var inkAlpha: Float = 1f
    var strokeWidth: Float = 3.2f
    var drawWithFingers: Boolean = false
    var twoFingerUndo: Boolean = true
    var zoomLocked: Boolean = false
    var isPopoverOpen: Boolean = false
    var canvasSurroundColor: Int = 0xFF151412.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    // Selection & recognition overlay (scoped to pageId!)
    var selectionPageId: String? = null
        set(value) {
            field = value
            invalidate()
        }
    var selectedStrokeIds: Set<String> = emptySet()
        set(value) {
            field = value
            invalidate()
        }
    var selectedTextId: String? = null
        set(value) {
            field = value
            invalidate()
        }
    var selectedTextIds: Set<String> = emptySet()
        set(value) {
            field = value
            invalidate()
        }
    var selectedShapeId: String? = null
        set(value) {
            field = value
            invalidate()
        }
    var selectedShapeIds: Set<String> = emptySet()
        set(value) {
            field = value
            invalidate()
        }
    var selectedGroupId: String? = null
        set(value) {
            field = value
            invalidate()
        }
    var connectingFromShapeId: String? = null
        set(value) {
            field = value
            invalidate()
        }
    var drawingShapeKind: ShapeKind? = null
        set(value) {
            field = value
            if (value == null) isDrawingShapeLive = false
            invalidate()
        }
    var eraserMode: EraserMode = EraserMode.PIXEL
    var brushSensitivity: Float = 0.65f
    var rulerState: RulerState = RulerState()
        set(value) {
            field = value
            invalidate()
        }
    var recognizingPageId: String? = null
        set(value) {
            field = value
            invalidate()
        }
    var recognizingBoxes: List<FloatRect> = emptyList()
        set(value) {
            field = value
            if (value.isNotEmpty()) startPulse() else stopPulse()
            invalidate()
        }

    // Cached vertical layout: independent width/height/left/top per page in doc units
    private var pageLefts: FloatArray = FloatArray(0)
    private var pageTops: FloatArray = FloatArray(0)
    private var pageWidths: FloatArray = FloatArray(0)
    private var pageHeights: FloatArray = FloatArray(0)
    private var maxPageWidth: Float = 1280f
    private var totalDocHeight: Float = 1600f
    private var pendingScrollPageId: String? = null

    // Viewport transform (screen = doc * zoom + pan)
    var zoom: Float = 1f
        private set
    var panX: Float = 0f
        private set
    var panY: Float = 0f
        private set
    private var initialCentered = false
    private var lastReportedPageIdx = 0

    // Callbacks (all include exact pageId so multi-page edits always hit the right page!)
    var onViewportChanged: ((zoom: Float) -> Unit)? = null
    var onVisiblePageChanged: ((pageIndex: Int) -> Unit)? = null
    var onPenTouchingChanged: ((Boolean) -> Unit)? = null
    var onStrokeFinished: ((pageId: String, InkStroke) -> Unit)? = null
    var onBeforeEraseMutation: ((pageId: String) -> Unit)? = null
    var onStrokesErased: ((pageId: String, Set<String>) -> Unit)? = null
    var onEraseContentUpdated: ((pageId: String, content: PageContent, removedStrokeIds: Set<String>, removedTextIds: Set<String>) -> Unit)? = null
    var onTwoFingerUndo: (() -> Unit)? = null
    var onLassoFinished: ((pageId: String, Set<String>) -> Unit)? = null
    var onLassoMultiFinished: ((pageId: String, strokeIds: Set<String>, textIds: Set<String>, shapeIds: Set<String>) -> Unit)? = null
    var onMoveSelection: ((pageId: String, dx: Float, dy: Float, commit: Boolean) -> Unit)? = null
    var onSelectTextItem: ((pageId: String, String?) -> Unit)? = null
    var onTextDoubleTapped: ((pageId: String, BeautifiedTextItem) -> Unit)? = null
    var onSelectShapeItem: ((pageId: String, String?) -> Unit)? = null
    var onShapeConnectTargetPicked: ((pageId: String, targetShapeId: String?) -> Unit)? = null
    var onShapeDrawn: ((pageId: String, kind: ShapeKind, startX: Float, startY: Float, endX: Float, endY: Float) -> Unit)? = null
    var onResizeShape: ((pageId: String, shapeId: String, left: Float, top: Float, right: Float, bottom: Float, commit: Boolean) -> Unit)? = null
    var onCanvasTapForNewText: ((pageId: String, pageX: Float, pageY: Float) -> Unit)? = null
    var onColorPicked: ((Long) -> Unit)? = null
    var onDismissPopovers: (() -> Unit)? = null
    var onRadialMenuRequested: ((screenX: Float, screenY: Float) -> Unit)? = null
    var onRadialDragChanged: ((screenX: Float, screenY: Float) -> Unit)? = null
    var onRadialDragRelease: ((screenX: Float, screenY: Float) -> Unit)? = null
    var onRadialDragCancel: (() -> Unit)? = null
    var onRulerChanged: ((RulerState) -> Unit)? = null

    private enum class GestureMode {
        NONE,
        STYLUS_ACTIVE,
        RADIAL_DRAG,
        RULER_DRAG,
        RULER_ROTATE,
        SINGLE_FINGER_PAN,
        TWO_FINGER_NAV,
        IGNORED_PALM,
    }

    // Active Ruler manipulation & magnetic edge snapping state
    private var rulerPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var rulerDragStartDocX: Float = 0f
    private var rulerDragStartDocY: Float = 0f
    private var rulerStartCenterX: Float = 0f
    private var rulerStartCenterY: Float = 0f
    private var rulerStartAngleOffset: Float = 0f
    private var activeRulerEdge: Float = 0f // -1f top edge, +1f bottom edge, 0f freehand

    private var singlePanPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var singlePanStartX: Float = 0f
    private var singlePanStartY: Float = 0f
    private var singlePanLastX: Float = 0f
    private var singlePanLastY: Float = 0f
    private var singlePanActivated: Boolean = false
    private var dismissingPopoverGesture: Boolean = false

    private var gestureMode: GestureMode = GestureMode.NONE
    private var activeStylusPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var activeStylusTool: EditorTool = EditorTool.BALLPOINT
    private var activeGesturePageIdx: Int = 0
    private var lastStylusActivityMs: Long = 0L
    // Timestamp-bounded hover state so a missed ACTION_HOVER_EXIT on HyperOS never locks swiping!
    private var lastStylusHoverMs: Long = 0L

    // Two-finger smooth nav state
    private var navPointerA: Int = MotionEvent.INVALID_POINTER_ID
    private var navPointerB: Int = MotionEvent.INVALID_POINTER_ID
    private var navStartDist: Float = 0f
    private var navStartMidX: Float = 0f
    private var navStartMidY: Float = 0f
    private var navLastMidX: Float = 0f
    private var navLastMidY: Float = 0f
    private var navLastDist: Float = 0f
    private var navDownTime: Long = 0L
    private var navMoved: Boolean = false
    private var navPinchActivated: Boolean = false

    // Live interaction buffers
    private var liveStrokePoints = mutableListOf<StrokePoint>()
    private var liveStroke: InkStroke? = null
    private var eraseDirtyRecorded = false
    private var workingEraseContent: PageContent? = null
    private var workingEraseChanged = false
    private val accumulatedRemovedStrokes = mutableSetOf<String>()
    private val accumulatedRemovedTexts = mutableSetOf<String>()
    private val touchedTextIdsDuringErase = mutableSetOf<String>()
    private var lastEraseX = Float.NaN
    private var lastEraseY = Float.NaN
    private var eraserCursorX = Float.NaN
    private var eraserCursorY = Float.NaN

    private var lassoPoints = mutableListOf<Pair<Float, Float>>()
    private var lassoPath: Path? = null

    private var draggingSelection = false
    private var lastDragPageX = 0f
    private var lastDragPageY = 0f

    // Freehand shape drawing & corner/endpoint resize handles
    private enum class ResizeHandle { NONE, TL, TR, BL, BR, START, END }
    private var isDrawingShapeLive = false
    private var liveShapeStartX = 0f
    private var liveShapeStartY = 0f
    private var liveShapeEndX = 0f
    private var liveShapeEndY = 0f
    private var resizingShapeId: String? = null
    private var activeResizeHandle: ResizeHandle = ResizeHandle.NONE
    private var resizeOrigShape: ShapeItem? = null
    private var lastResizeRect: FloatArray? = null

    private var lastTapUpTime = 0L
    private var lastTapTextId: String? = null

    // Stylus press-and-hold radial menu detector (420ms stationary hold -> opens Concept 2 wheel!)
    private val radialHandler = Handler(Looper.getMainLooper())
    private var radialPending = false
    private var radialStartScreenX = 0f
    private var radialStartScreenY = 0f
    private val radialRunnable = Runnable {
        if (!radialPending || gestureMode != GestureMode.STYLUS_ACTIVE) return@Runnable
        radialPending = false
        // Cancel the tiny stationary hold stroke so zero stray dot is left behind!
        liveStroke = null
        liveStrokePoints.clear()
        onPenTouchingChanged?.invoke(false)
        draggingSelection = false
        lassoPath = null
        lassoPoints.clear()
        eraseDirtyRecorded = false
        // Keep activeStylusPointerId alive in RADIAL_DRAG so holding & sliding onto
        // any wedge or color dot live-highlights and selects right when the stylus lifts!
        gestureMode = GestureMode.RADIAL_DRAG
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        invalidate()
        onRadialMenuRequested?.invoke(radialStartScreenX, radialStartScreenY)
    }

    private fun cancelRadialTimer() {
        radialPending = false
        radialHandler.removeCallbacks(radialRunnable)
    }

    private fun scheduleRadialTimer(screenX: Float, screenY: Float) {
        cancelRadialTimer()
        radialPending = true
        radialStartScreenX = screenX
        radialStartScreenY = screenY
        radialHandler.postDelayed(radialRunnable, STYLUS_HOLD_MS)
    }

    // Shimmer animation for Auto-Beautify recognizing state
    private val pulseHandler = Handler(Looper.getMainLooper())
    private var pulsePhase = 0f
    private val pulseRunnable = object : Runnable {
        override fun run() {
            if (recognizingBoxes.isEmpty()) return
            pulsePhase = (pulsePhase + 0.12f) % 1f
            invalidate()
            pulseHandler.postDelayed(this, 32L)
        }
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val bgPaint = Paint().apply { style = Paint.Style.FILL }

    companion object {
        const val PAGE_GAP = 36f
        private const val STYLUS_GRACE_MS = 180L
        private const val HOVER_STALE_MS = 400L
        private const val STYLUS_HOLD_MS = 420L
        private const val STYLUS_HOLD_SLOP_DP = 12f
        private const val MIN_ZOOM = 0.55f
        private const val MAX_ZOOM = 2.6f
        // Calibrated for real Xiaomi Pad 8 thumbs/fingers vs flat resting palms
        private const val PALM_MAX_SIZE = 0.65f
        private const val PALM_MAX_MAJOR_DP = 68f
        private const val MID_DRAG_PALM_SIZE = 0.78f
        private const val MID_DRAG_PALM_MAJOR_DP = 88f
        private const val PINCH_DEADZONE_RATIO = 0.08f
    }

    private fun recomputePageLayout() {
        val count = pages.size
        if (count == 0) {
            pageLefts = FloatArray(0)
            pageTops = FloatArray(0)
            pageWidths = FloatArray(0)
            pageHeights = FloatArray(0)
            maxPageWidth = aspectRatio.pageWidth
            totalDocHeight = aspectRatio.pageHeight
            return
        }
        val widths = FloatArray(count)
        val heights = FloatArray(count)
        var maxW = 0f
        for (i in 0 until count) {
            val p = pages[i]
            val ratio = p.effectiveAspectRatio(aspectRatio.id)
            widths[i] = ratio.pageWidth
            if (ratio.pageWidth > maxW) maxW = ratio.pageWidth
            val h = if (ratio == AspectRatioOption.UNLIMITED) {
                var maxY = ratio.pageHeight
                p.content.strokes.forEach { maxY = maxOf(maxY, it.rawBounds().bottom + 260f) }
                p.content.texts.forEach { maxY = maxOf(maxY, it.baselineY + it.fontSize * 2f + 260f) }
                p.content.shapes.forEach { maxY = maxOf(maxY, maxOf(it.top, it.bottom) + 220f) }
                p.content.images.forEach { maxY = maxOf(maxY, it.y + it.height + 220f) }
                maxY
            } else {
                ratio.pageHeight
            }
            heights[i] = h
        }
        val lefts = FloatArray(count)
        val tops = FloatArray(count)
        var y = 0f
        for (i in 0 until count) {
            lefts[i] = (maxW - widths[i]) * 0.5f
            tops[i] = y
            y += heights[i] + if (i < count - 1) PAGE_GAP else 0f
        }
        pageLefts = lefts
        pageTops = tops
        pageWidths = widths
        pageHeights = heights
        maxPageWidth = maxW.coerceAtLeast(aspectRatio.pageWidth)
        totalDocHeight = y
    }

    private fun pageIndexAtDocY(docY: Float): Int {
        if (pages.isEmpty()) return 0
        for (i in pages.indices) {
            val top = pageTops[i]
            val bottom = top + pageHeights[i] + PAGE_GAP * 0.5f
            if (docY <= bottom) return i
        }
        return pages.lastIndex
    }

    private fun updateVisiblePageReport() {
        if (pages.isEmpty() || height <= 0) return
        val centerDocY = (height * 0.42f - panY) / zoom
        val idx = pageIndexAtDocY(centerDocY)
        if (idx != lastReportedPageIdx) {
            lastReportedPageIdx = idx
            onVisiblePageChanged?.invoke(idx)
        }
    }

    private fun startPulse() {
        pulseHandler.removeCallbacks(pulseRunnable)
        pulseHandler.post(pulseRunnable)
    }

    private fun stopPulse() {
        pulseHandler.removeCallbacks(pulseRunnable)
        pulsePhase = 0f
    }

    override fun onDetachedFromWindow() {
        cancelRadialTimer()
        stopPulse()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initialCentered && w > 0 && h > 0) {
            resetView()
            initialCentered = true
        }
    }

    fun resetView() {
        if (width <= 0 || height <= 0) return
        val firstW = pageWidths.firstOrNull() ?: aspectRatio.pageWidth
        val firstH = pageHeights.firstOrNull() ?: aspectRatio.pageHeight
        val firstRatio = pages.firstOrNull()?.effectiveAspectRatio(aspectRatio.id) ?: aspectRatio
        val fitW = (width * 0.94f) / maxPageWidth.coerceAtLeast(firstW)
        zoom = if (firstRatio == AspectRatioOption.UNLIMITED) {
            fitW.coerceIn(0.85f, 1.05f)
        } else {
            minOf(fitW, (height * 0.92f) / firstH).coerceIn(0.55f, 1.35f)
        }
        val firstLeft = pageLefts.firstOrNull() ?: 0f
        panX = width * 0.5f - (firstLeft + firstW * 0.5f) * zoom
        panY = 18f
        clampPan()
        onViewportChanged?.invoke(zoom)
        updateVisiblePageReport()
        invalidate()
    }

    /** Refits zoom/pan onto the given page WITHOUT ever jumping back to Page 1. */
    fun refitPage(index: Int) {
        if (pages.isEmpty() || width <= 0 || height <= 0) return
        val safeIdx = index.coerceIn(0, pages.lastIndex)
        val pW = pageWidths[safeIdx]
        val pH = pageHeights[safeIdx]
        val ratio = pages[safeIdx].effectiveAspectRatio(aspectRatio.id)
        val fitW = (width * 0.94f) / pW
        zoom = if (ratio == AspectRatioOption.UNLIMITED) {
            fitW.coerceIn(0.85f, 1.05f)
        } else {
            minOf(fitW, (height * 0.92f) / pH).coerceIn(MIN_ZOOM, 1.35f)
        }
        panX = width * 0.5f - (pageLefts[safeIdx] + pW * 0.5f) * zoom
        panY = 18f - pageTops[safeIdx] * zoom
        clampPan()
        lastReportedPageIdx = safeIdx
        onViewportChanged?.invoke(zoom)
        onVisiblePageChanged?.invoke(safeIdx)
        invalidate()
    }

    fun scrollToPageId(pageId: String) {
        val idx = pages.indexOfFirst { it.id == pageId }
        if (idx >= 0 && width > 0 && height > 0) {
            pendingScrollPageId = null
            scrollToPage(idx)
        } else {
            pendingScrollPageId = pageId
        }
    }

    fun scrollToPage(index: Int) {
        if (pages.isEmpty() || width <= 0 || height <= 0) return
        val safeIdx = index.coerceIn(0, pages.lastIndex)
        panX = width * 0.5f - (pageLefts[safeIdx] + pageWidths[safeIdx] * 0.5f) * zoom
        panY = 18f - pageTops[safeIdx] * zoom
        clampPan()
        lastReportedPageIdx = safeIdx
        onVisiblePageChanged?.invoke(safeIdx)
        invalidate()
    }

    fun stepZoom(deltaFactor: Float) {
        if (zoomLocked || width <= 0 || height <= 0) return
        val oldZoom = zoom
        val target = (zoom * deltaFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val docCx = (cx - panX) / oldZoom
        val docCy = (cy - panY) / oldZoom
        zoom = target
        panX = cx - docCx * zoom
        panY = cy - docCy * zoom
        clampPan()
        onViewportChanged?.invoke(zoom)
        updateVisiblePageReport()
        invalidate()
    }

    private fun clampPan() {
        val scaledW = maxPageWidth * zoom
        val scaledH = totalDocHeight * zoom

        panX = if (scaledW <= width) {
            (width - scaledW) * 0.5f
        } else {
            val pad = width * 0.08f
            panX.coerceIn(width - scaledW - pad, pad)
        }

        val topPad = 24f
        val bottomPad = height * 0.30f
        panY = if (scaledH <= height) {
            ((height - scaledH) * 0.5f).coerceAtLeast(topPad)
        } else {
            panY.coerceIn(height - scaledH - bottomPad, topPad)
        }
    }

    private fun toDocX(screenX: Float): Float = (screenX - panX) / zoom
    private fun toDocY(screenY: Float): Float = (screenY - panY) / zoom

    /** Maps a viewport pixel coordinate to exact (pageId, localX, localY) on the page beneath it. */
    fun screenToPageCoords(screenX: Float, screenY: Float): Triple<String, Float, Float>? {
        if (pages.isEmpty()) return null
        val docX = toDocX(screenX)
        val docY = toDocY(screenY)
        val idx = pageIndexAtDocY(docY)
        val pg = pages.getOrNull(idx) ?: return null
        return Triple(pg.id, docX - pageLefts[idx], docY - pageTops[idx])
    }

    /** Returns the document-space center of the currently visible viewport (used to center the Ruler). */
    fun viewportCenterDoc(): Pair<Float, Float> {
        val cx = if (width > 0) toDocX(width * 0.5f) else maxPageWidth * 0.5f
        val cy = if (height > 0) toDocY(height * 0.5f) else 620f
        return cx to cy
    }

    private fun isStylusToolType(toolType: Int): Boolean =
        toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER

    private fun isStylusOrMouse(toolType: Int): Boolean =
        isStylusToolType(toolType) || toolType == MotionEvent.TOOL_TYPE_MOUSE

    private fun isPalmLikeFinger(event: MotionEvent, pointerIndex: Int): Boolean {
        if (event.getToolType(pointerIndex) != MotionEvent.TOOL_TYPE_FINGER) return false
        val majorPx = event.getTouchMajor(pointerIndex)
        val size = event.getSize(pointerIndex)
        val maxMajorPx = PALM_MAX_MAJOR_DP * resources.displayMetrics.density
        // Some Android/HyperOS drivers and emulators report uncalibrated size=1.0f with major=0.0f;
        // never reject a real finger solely because the driver omitted touchMajor and maxed size.
        if (majorPx > maxMajorPx) return true
        return majorPx > 0f && size in PALM_MAX_SIZE..0.985f
    }

    private fun isMidDragPalm(event: MotionEvent, pointerIndex: Int): Boolean {
        if (event.getToolType(pointerIndex) != MotionEvent.TOOL_TYPE_FINGER) return false
        val majorPx = event.getTouchMajor(pointerIndex)
        val size = event.getSize(pointerIndex)
        val maxMajorPx = MID_DRAG_PALM_MAJOR_DP * resources.displayMetrics.density
        if (majorPx > maxMajorPx) return true
        return majorPx > 0f && size in MID_DRAG_PALM_SIZE..0.985f
    }

    private fun inStylusGraceWindow(): Boolean {
        val now = SystemClock.uptimeMillis()
        val hoverActive = lastStylusHoverMs > 0L && (now - lastStylusHoverMs) in 0L until HOVER_STALE_MS
        val liftGrace = lastStylusActivityMs > 0L && (now - lastStylusActivityMs) in 0L until STYLUS_GRACE_MS
        return hoverActive || liftGrace
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (isStylusToolType(event.getToolType(0))) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    lastStylusHoverMs = SystemClock.uptimeMillis()
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    lastStylusHoverMs = 0L
                }
            }
        }
        return super.onHoverEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())

        // Crisp dark surround matching Image 1's stacked vertical page look!
        bgPaint.color = canvasSurroundColor
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        canvas.save()
        canvas.translate(panX, panY)
        canvas.scale(zoom, zoom)

        val visibleTopDoc = -panY / zoom - 120f
        val visibleBottomDoc = (height - panY) / zoom + 120f

        for (i in pages.indices) {
            val left = pageLefts[i]
            val top = pageTops[i]
            val pW = pageWidths[i]
            val pH = pageHeights[i]
            if (top + pH < visibleTopDoc || top > visibleBottomDoc) continue

            val page = pages[i]
            val isLivePage = liveStroke != null && i == activeGesturePageIdx
            val isLassoPage = lassoPath != null && i == activeGesturePageIdx
            val isSelPage = page.id == selectionPageId
            val isRecPage = page.id == recognizingPageId
            val activeGroupId = if (isSelPage) selectedGroupId else null
            val allSelTextIds = if (isSelPage) {
                if (selectedTextId != null) selectedTextIds + selectedTextId!! else selectedTextIds
            } else emptySet()
            val allSelShapeIds = if (isSelPage) {
                if (selectedShapeId != null) selectedShapeIds + selectedShapeId!! else selectedShapeIds
            } else emptySet()
            val isMultiSelection = isSelPage && activeGroupId == null &&
                (selectedStrokeIds.size + allSelTextIds.size + allSelShapeIds.size) > 1

            canvas.save()
            canvas.translate(left, top)
            PageRenderer.renderPage(
                context = context,
                canvas = canvas,
                pageWidth = pW,
                pageHeight = pH,
                template = PaperTemplate.fromId(page.paperTemplate),
                paperColor = PaperColor.fromId(page.paperColor),
                content = if (i == activeGesturePageIdx && workingEraseContent != null) workingEraseContent!! else page.content,
                liveStroke = if (isLivePage) liveStroke else null,
                selectedStrokeIds = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedStrokeIds else emptySet(),
                selectedTextId = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedTextId else null,
                selectedShapeId = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedShapeId else null,
                selectedTextIds = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedTextIds else emptySet(),
                selectedShapeIds = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedShapeIds else emptySet(),
                recognizingBoxes = if (isRecPage) recognizingBoxes else emptyList(),
                recognizingPulse = pulsePhase,
                lassoPath = if (isLassoPage) lassoPath else null,
                drawPaperBoundary = true,
            )
            // Unified dashed blue bounding box for an attached word+shape component OR multi-item lasso!
            val unionSelBox = when {
                activeGroupId != null -> groupUnionBox(page, activeGroupId)
                isMultiSelection -> selectionUnionBox(page)
                else -> null
            }
            if (unionSelBox != null) {
                val b = unionSelBox.expand(14f)
                val groupFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF3B82F6.toInt()
                    alpha = 18
                    style = Paint.Style.FILL
                }
                val groupBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF60A5FA.toInt()
                    style = Paint.Style.STROKE
                    strokeWidth = 2.6f
                    pathEffect = DashPathEffect(floatArrayOf(10f, 7f), 0f)
                }
                canvas.drawRoundRect(RectF(b.left, b.top, b.right, b.bottom), 14f, 14f, groupFill)
                canvas.drawRoundRect(RectF(b.left, b.top, b.right, b.bottom), 14f, 14f, groupBorder)
            }
            // Interactive resize/endpoint handles on the active single shape (free width/height/angle!)
            if (isSelPage && connectingFromShapeId == null && !isMultiSelection) {
                singleHandleShape(page)?.let { sh ->
                    drawShapeResizeHandles(canvas, sh)
                }
            }
            // Live freehand shape preview while dragging a new shape onto this page
            val drawKind = drawingShapeKind
            if (isDrawingShapeLive && drawKind != null && i == activeGesturePageIdx) {
                val preview = buildPreviewShape(drawKind, liveShapeStartX, liveShapeStartY, liveShapeEndX, liveShapeEndY)
                if (drawKind == ShapeKind.ARROW) {
                    val startTarget = DiagramLogic.findShapeAtPoint(page.content.shapes, liveShapeStartX, liveShapeStartY, pad = 44f)
                    val endTarget = DiagramLogic.findShapeAtPoint(page.content.shapes, liveShapeEndX, liveShapeEndY, pad = 44f, excludeId = startTarget?.id)
                    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0xFF3B82F6.toInt()
                        alpha = 180
                        style = Paint.Style.STROKE
                        strokeWidth = 3f
                    }
                    listOfNotNull(startTarget, endTarget).forEach { target ->
                        val r = DiagramLogic.shapeRect(target)
                        canvas.drawRoundRect(RectF(r.left - 8f, r.top - 8f, r.right + 8f, r.bottom + 8f), 10f, 10f, haloPaint)
                    }
                }
                PageRenderer.drawShape(canvas, preview, selected = false)
            }
            // Translucent circular eraser brush cursor showing exact cut diameter
            if (!eraserCursorX.isNaN() && !eraserCursorY.isNaN() && i == activeGesturePageIdx && activeStylusTool == EditorTool.ERASER) {
                val erR = maxOf(6f, strokeWidth * 0.85f)
                val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (PaperColor.fromId(page.paperColor) == PaperColor.BLACK) 0x26FFFFFF else 0x22000000
                    style = Paint.Style.FILL
                }
                val ringP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (PaperColor.fromId(page.paperColor) == PaperColor.BLACK) 0xCCFFFFFF.toInt() else 0xBB1F2937.toInt()
                    style = Paint.Style.STROKE
                    strokeWidth = (2.2f / zoom.coerceIn(0.75f, 1.8f)).coerceIn(1.5f, 3.2f)
                }
                canvas.drawCircle(eraserCursorX, eraserCursorY, erR, fillP)
                canvas.drawCircle(eraserCursorX, eraserCursorY, erR, ringP)
            }
            // Visual Connect-Arrow target anchors on every connectable container shape
            val srcId = if (isSelPage) connectingFromShapeId else null
            if (srcId != null) {
                val srcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFBBF24.toInt()
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                    pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
                }
                val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF3B82F6.toInt()
                    style = Paint.Style.FILL
                }
                val dotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFFFFFF.toInt()
                    style = Paint.Style.STROKE
                    strokeWidth = 2.2f
                }
                val targetHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF60A5FA.toInt()
                    alpha = 120
                    style = Paint.Style.STROKE
                    strokeWidth = 2f
                }
                for (sh in page.content.shapes) {
                    if (!DiagramLogic.isContainerShape(sh)) continue
                    val r = DiagramLogic.shapeRect(sh)
                    if (sh.id == srcId) {
                        canvas.drawRoundRect(RectF(r.left - 12f, r.top - 12f, r.right + 12f, r.bottom + 12f), 12f, 12f, srcPaint)
                    } else {
                        canvas.drawRoundRect(RectF(r.left - 8f, r.top - 8f, r.right + 8f, r.bottom + 8f), 10f, 10f, targetHalo)
                        val anchors = listOf(
                            r.centerX to r.top,
                            r.centerX to r.bottom,
                            r.left to r.centerY,
                            r.right to r.centerY,
                        )
                        for ((ax, ay) in anchors) {
                            canvas.drawCircle(ax, ay, 8f, dotFill)
                            canvas.drawCircle(ax, ay, 8f, dotStroke)
                        }
                    }
                }
            }
            // Subtle page number chip rendered cleanly in the gap below each page
            if (pages.size > 1) {
                val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0x66B0B0BA.toInt()
                    textSize = 18f
                    textAlign = Paint.Align.RIGHT
                }
                canvas.drawText("Page ${i + 1}", pW - 10f, pH + 22f, labelPaint)
            }
            canvas.restore()
        }

        // Interactive Mi Canvas Ruler straightedge overlay (drawn in doc space so it tracks zoom/pan!)
        if (rulerState.visible) {
            drawRulerOverlay(canvas, rulerState, activeRulerEdge)
        }

        canvas.restore()
        canvas.restore()
    }

    private fun drawRulerOverlay(canvas: Canvas, r: RulerState, snapEdgeSign: Float) {
        val halfL = r.length * 0.5f
        val halfT = r.halfThickness
        canvas.save()
        canvas.translate(r.centerX, r.centerY)
        canvas.rotate(r.angleDeg)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55000000
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(-halfL + 4f, -halfT + 8f, halfL + 4f, halfT + 8f), 14f, 14f, shadowPaint)

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xD828282E.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(-halfL, -halfT, halfL, halfT), 14f, 14f, bodyPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xAA9CA3AF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(RectF(-halfL, -halfT, halfL, halfT), 14f, 14f, borderPaint)

        // Glowing blue straightedge highlight when drawing snaps magnetically to top or bottom edge!
        if (snapEdgeSign != 0f) {
            val edgeY = snapEdgeSign * halfT
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF60A5FA.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 5f
            }
            canvas.drawLine(-halfL + 10f, edgeY, halfL - 10f, edgeY, glowPaint)
        }

        // Crisp ruler tick marks along both top & bottom edges
        val majorTick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE5E7EB.toInt()
            strokeWidth = 2f
        }
        val minorTick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99CBD5E1.toInt()
            strokeWidth = 1.2f
        }
        val step = 12f
        var x = -halfL + 60f
        var idx = 0
        while (x <= halfL - 60f) {
            val len = when {
                idx % 10 == 0 -> 20f
                idx % 5 == 0 -> 13f
                else -> 8f
            }
            val p = if (idx % 5 == 0) majorTick else minorTick
            canvas.drawLine(x, -halfT, x, -halfT + len, p)
            canvas.drawLine(x, halfT, x, halfT - len, p)
            x += step
            idx++
        }

        // Subtle center guide line
        val centerGuide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33FFFFFF
            strokeWidth = 1.2f
        }
        canvas.drawLine(-halfL + 72f, 0f, halfL - 72f, 0f, centerGuide)

        // Two circular end rotation knobs (drag either knob to rotate smoothly!)
        val knobFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF3F3F46.toInt()
            style = Paint.Style.FILL
        }
        val knobRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF93C5FD.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
        }
        for (kx in floatArrayOf(-halfL + 36f, halfL - 36f)) {
            canvas.drawCircle(kx, 0f, 16f, knobFill)
            canvas.drawCircle(kx, 0f, 16f, knobRing)
            canvas.drawCircle(kx, 0f, 4f, majorTick)
        }

        // Center live angle readout badge (keeps text upright even if upside down)
        canvas.save()
        if (abs(r.angleDeg) > 90f) canvas.rotate(180f)
        val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xEE18181B.toInt()
            style = Paint.Style.FILL
        }
        val badgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x6660A5FA
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        canvas.drawRoundRect(RectF(-40f, -18f, 40f, 18f), 12f, 12f, badgeBg)
        canvas.drawRoundRect(RectF(-40f, -18f, 40f, 18f), 12f, 12f, badgeBorder)
        val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF3F4F6.toInt()
            textSize = 20f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        canvas.drawText(RulerGeometry.formatAngle(r.angleDeg), 0f, 7f, txtPaint)
        canvas.restore()

        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val actionIndex = event.actionIndex

        for (i in 0 until event.pointerCount) {
            if (isStylusToolType(event.getToolType(i))) {
                lastStylusActivityMs = SystemClock.uptimeMillis()
            }
        }

        if (action == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
            // Always clear stale popover flag on a brand-new DOWN so a dropped UP/CANCEL never locks touch!
            dismissingPopoverGesture = false
            // When ANY popup/panel is open (color, brush width, ⋮ menu, pages, export),
            // touching the canvas ONLY closes the popup — NEVER records ink, pans, or zooms!
            if (isPopoverOpen) {
                dismissingPopoverGesture = true
                gestureMode = GestureMode.IGNORED_PALM
                onDismissPopovers?.invoke()
                return true
            }
        }
        if (dismissingPopoverGesture) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                dismissingPopoverGesture = false
                gestureMode = GestureMode.NONE
            }
            return true
        }

        if (activeTool == EditorTool.EYEDROPPER) {
            if (action == MotionEvent.ACTION_UP) {
                pickColorAt(event.x, event.y)
            }
            return true
        }

        // Continuous stylus hold-and-slide tracking for the radial palette!
        if (gestureMode == GestureMode.RADIAL_DRAG) {
            val sIdx = event.findPointerIndex(activeStylusPointerId)
            val isMyAction = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) ||
                (action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(actionIndex) == activeStylusPointerId)
            if (sIdx >= 0) {
                val sx = event.getX(sIdx)
                val sy = event.getY(sIdx)
                if (action == MotionEvent.ACTION_MOVE) {
                    onRadialDragChanged?.invoke(sx, sy)
                } else if (action == MotionEvent.ACTION_CANCEL) {
                    onRadialDragCancel?.invoke()
                    activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
                    gestureMode = GestureMode.NONE
                } else if (isMyAction) {
                    onRadialDragRelease?.invoke(sx, sy)
                    activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
                    gestureMode = GestureMode.NONE
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                onRadialDragCancel?.invoke()
                activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
                gestureMode = GestureMode.NONE
            }
            return true
        }

        // Interactive Ruler body drag & end-knob rotation (works smoothly with stylus OR finger!)
        if (gestureMode == GestureMode.RULER_DRAG || gestureMode == GestureMode.RULER_ROTATE) {
            val rIdx = event.findPointerIndex(rulerPointerId)
            val isMyAction = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) ||
                (action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(actionIndex) == rulerPointerId)
            if (rIdx >= 0 && (action == MotionEvent.ACTION_MOVE)) {
                val dxDoc = toDocX(event.getX(rIdx))
                val dyDoc = toDocY(event.getY(rIdx))
                val updated = if (gestureMode == GestureMode.RULER_DRAG) {
                    rulerState.copy(
                        centerX = rulerStartCenterX + (dxDoc - rulerDragStartDocX),
                        centerY = rulerStartCenterY + (dyDoc - rulerDragStartDocY),
                    )
                } else {
                    val curDeg = (atan2(dyDoc - rulerState.centerY, dxDoc - rulerState.centerX) * (180.0 / PI)).toFloat()
                    rulerState.copy(angleDeg = RulerGeometry.snapAngleDeg(curDeg - rulerStartAngleOffset))
                }
                rulerState = updated
                onRulerChanged?.invoke(updated)
            } else if (isMyAction || rIdx < 0) {
                rulerPointerId = MotionEvent.INVALID_POINTER_ID
                gestureMode = GestureMode.NONE
            }
            return true
        }

        // Strict active stylus lock — resting palms are 100% ignored
        if (gestureMode == GestureMode.STYLUS_ACTIVE) {
            val sIdx = event.findPointerIndex(activeStylusPointerId)
            if (sIdx < 0) {
                finishActiveStylusGesture(cancelled = true)
                gestureMode = GestureMode.NONE
                return true
            }
            val isMyAction = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) ||
                (action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(actionIndex) == activeStylusPointerId)

            if (action == MotionEvent.ACTION_MOVE) {
                if (radialPending) {
                    val holdSlopPx = STYLUS_HOLD_SLOP_DP * resources.displayMetrics.density
                    if (hypot(event.getX(sIdx) - radialStartScreenX, event.getY(sIdx) - radialStartScreenY) > holdSlopPx) {
                        cancelRadialTimer()
                    }
                }
                dispatchStylusMove(event, sIdx)
            } else if (isMyAction) {
                cancelRadialTimer()
                val wasStylus = isStylusOrMouse(event.getToolType(sIdx))
                dispatchStylusEnd(event, sIdx, action == MotionEvent.ACTION_CANCEL)
                if (wasStylus) {
                    lastStylusActivityMs = SystemClock.uptimeMillis()
                    lastStylusHoverMs = 0L
                }
                activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
                gestureMode = GestureMode.NONE
            }
            return true
        }

        // Intercept ruler body / rotation knob BEFORE ink drawing or panning!
        if (action == MotionEvent.ACTION_DOWN && rulerState.visible && drawingShapeKind == null && connectingFromShapeId == null) {
            val dX = toDocX(event.getX(0))
            val dY = toDocY(event.getY(0))
            if (RulerGeometry.hitRotationKnob(rulerState, dX, dY, zoom)) {
                rulerPointerId = event.getPointerId(0)
                val startDeg = (atan2(dY - rulerState.centerY, dX - rulerState.centerX) * (180.0 / PI)).toFloat()
                rulerStartAngleOffset = startDeg - rulerState.angleDeg
                gestureMode = GestureMode.RULER_ROTATE
                return true
            }
            if (RulerGeometry.isInsideBody(rulerState, dX, dY)) {
                rulerPointerId = event.getPointerId(0)
                rulerDragStartDocX = dX
                rulerDragStartDocY = dY
                rulerStartCenterX = rulerState.centerX
                rulerStartCenterY = rulerState.centerY
                gestureMode = GestureMode.RULER_DRAG
                return true
            }
        }

        // Stylus or mouse takes immediate priority (even if palm or finger-pan was already down!)
        val incomingTool = event.getToolType(actionIndex)
        if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) &&
            isStylusOrMouse(incomingTool)
        ) {
            // Focus Pen secondary button click immediately opens radial palette (and tracks drag!)
            if ((event.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) {
                cancelRadialTimer()
                activeStylusPointerId = event.getPointerId(actionIndex)
                gestureMode = GestureMode.RADIAL_DRAG
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                onRadialMenuRequested?.invoke(event.getX(actionIndex), event.getY(actionIndex))
                return true
            }
            if (gestureMode == GestureMode.TWO_FINGER_NAV) {
                resetTwoFingerNav()
            } else if (gestureMode == GestureMode.SINGLE_FINGER_PAN) {
                singlePanPointerId = MotionEvent.INVALID_POINTER_ID
            }
            val pointerId = event.getPointerId(actionIndex)
            val isHardwareEraser = incomingTool == MotionEvent.TOOL_TYPE_ERASER ||
                (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
            activeStylusPointerId = pointerId
            activeStylusTool = if (isHardwareEraser) EditorTool.ERASER else activeTool
            gestureMode = GestureMode.STYLUS_ACTIVE
            lastStylusActivityMs = SystemClock.uptimeMillis()
            if (!isHardwareEraser && connectingFromShapeId == null && drawingShapeKind == null) {
                scheduleRadialTimer(event.getX(actionIndex), event.getY(actionIndex))
            }
            dispatchStylusStart(event, actionIndex)
            return true
        }

        // Single finger behavior:
        //  - Wide palm OR during stylus hover/grace window => IGNORED
        //  - Draw-with-fingers ON (or non-drawing tool like Eraser/Lasso/Text) => active tool
        //  - Zoom UNLOCKED + normal finger => smooth single-finger pan/scroll across pages!
        //  - Zoom LOCKED + stylus-only => IGNORED (rock-solid palm-safe writing!)
        if (action == MotionEvent.ACTION_DOWN) {
            if (isPalmLikeFinger(event, 0) || (!drawWithFingers && activeTool.isDrawingTool && inStylusGraceWindow())) {
                gestureMode = GestureMode.IGNORED_PALM
                return true
            }
            if (drawWithFingers || !activeTool.isDrawingTool || drawingShapeKind != null) {
                activeStylusPointerId = event.getPointerId(0)
                activeStylusTool = activeTool
                gestureMode = GestureMode.STYLUS_ACTIVE
                dispatchStylusStart(event, 0)
                return true
            }
            if (!zoomLocked) {
                singlePanPointerId = event.getPointerId(0)
                singlePanStartX = event.getX(0)
                singlePanStartY = event.getY(0)
                singlePanLastX = singlePanStartX
                singlePanLastY = singlePanStartY
                singlePanActivated = false
                gestureMode = GestureMode.SINGLE_FINGER_PAN
                return true
            }
            gestureMode = GestureMode.IGNORED_PALM
            return true
        }

        // Handle active single-finger pan when unlocked (seamlessly upgrades to 2-finger pinch if 2nd finger lands!)
        if (gestureMode == GestureMode.SINGLE_FINGER_PAN) {
            when (action) {
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (event.pointerCount == 2) {
                        val anyStylus = isStylusOrMouse(event.getToolType(0)) || isStylusOrMouse(event.getToolType(1))
                        val anyPalm = isPalmLikeFinger(event, 0) || isPalmLikeFinger(event, 1)
                        singlePanPointerId = MotionEvent.INVALID_POINTER_ID
                        singlePanActivated = false
                        if (!anyStylus && !anyPalm && !inStylusGraceWindow()) {
                            startTwoFingerNav(event)
                            gestureMode = GestureMode.TWO_FINGER_NAV
                        } else {
                            gestureMode = GestureMode.IGNORED_PALM
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val idx = event.findPointerIndex(singlePanPointerId)
                    if (idx < 0 || isMidDragPalm(event, idx)) {
                        singlePanPointerId = MotionEvent.INVALID_POINTER_ID
                        singlePanActivated = false
                        gestureMode = GestureMode.IGNORED_PALM
                        return true
                    }
                    val cx = event.getX(idx)
                    val cy = event.getY(idx)
                    if (!singlePanActivated) {
                        if (hypot(cx - singlePanStartX, cy - singlePanStartY) < touchSlop * 0.55f) {
                            return true
                        }
                        singlePanActivated = true
                        singlePanLastX = cx
                        singlePanLastY = cy
                        return true
                    }
                    panX += cx - singlePanLastX
                    panY += cy - singlePanLastY
                    singlePanLastX = cx
                    singlePanLastY = cy
                    clampPan()
                    updateVisiblePageReport()
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    singlePanPointerId = MotionEvent.INVALID_POINTER_ID
                    singlePanActivated = false
                    gestureMode = GestureMode.NONE
                    return true
                }
            }
        }

        // Clean two-finger scroll/zoom across ALL vertically stacked pages!
        if (action == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount == 2) {
            val anyStylus = isStylusOrMouse(event.getToolType(0)) || isStylusOrMouse(event.getToolType(1))
            val anyPalm = isPalmLikeFinger(event, 0) || isPalmLikeFinger(event, 1)
            if (!anyStylus && !anyPalm && !inStylusGraceWindow()) {
                startTwoFingerNav(event)
                gestureMode = GestureMode.TWO_FINGER_NAV
            }
            return true
        }

        if (gestureMode == GestureMode.TWO_FINGER_NAV) {
            when (action) {
                MotionEvent.ACTION_MOVE -> {
                    val idxA = event.findPointerIndex(navPointerA)
                    val idxB = event.findPointerIndex(navPointerB)
                    if (idxA < 0 || idxB < 0 || event.pointerCount != 2) {
                        resetTwoFingerNav()
                        gestureMode = GestureMode.IGNORED_PALM
                        return true
                    }
                    if (isMidDragPalm(event, idxA) || isMidDragPalm(event, idxB)) {
                        resetTwoFingerNav()
                        gestureMode = GestureMode.IGNORED_PALM
                        return true
                    }
                    handleTwoFingerNavMove(event, idxA, idxB)
                }
                MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                    val elapsed = event.eventTime - navDownTime
                    if (twoFingerUndo && !navMoved && elapsed < 260L) {
                        onTwoFingerUndo?.invoke()
                    }
                    resetTwoFingerNav()
                    gestureMode = GestureMode.IGNORED_PALM
                }
                MotionEvent.ACTION_CANCEL -> {
                    resetTwoFingerNav()
                    gestureMode = GestureMode.NONE
                }
            }
            return true
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            gestureMode = GestureMode.NONE
        }
        return true
    }

    private fun startTwoFingerNav(event: MotionEvent) {
        navPointerA = event.getPointerId(0)
        navPointerB = event.getPointerId(1)
        val x0 = event.getX(0)
        val y0 = event.getY(0)
        val x1 = event.getX(1)
        val y1 = event.getY(1)
        navStartDist = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
        navLastDist = navStartDist
        navStartMidX = (x0 + x1) * 0.5f
        navStartMidY = (y0 + y1) * 0.5f
        navLastMidX = navStartMidX
        navLastMidY = navStartMidY
        navDownTime = event.eventTime
        navMoved = false
        navPinchActivated = false
    }

    private fun handleTwoFingerNavMove(event: MotionEvent, idxA: Int, idxB: Int) {
        val x0 = event.getX(idxA)
        val y0 = event.getY(idxA)
        val x1 = event.getX(idxB)
        val y1 = event.getY(idxB)
        val curDist = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
        val curMidX = (x0 + x1) * 0.5f
        val curMidY = (y0 + y1) * 0.5f

        val totalPan = hypot(curMidX - navStartMidX, curMidY - navStartMidY)
        val distRatioChange = abs(curDist - navStartDist) / navStartDist

        if (totalPan > touchSlop * 1.4f || distRatioChange > PINCH_DEADZONE_RATIO) {
            navMoved = true
        }
        if (!navMoved) return

        val docFocusX = (navLastMidX - panX) / zoom
        val docFocusY = (navLastMidY - panY) / zoom

        if (!zoomLocked && (navPinchActivated || distRatioChange > PINCH_DEADZONE_RATIO)) {
            navPinchActivated = true
            val stepScale = (curDist / navLastDist).coerceIn(0.88f, 1.14f)
            zoom = (zoom * stepScale).coerceIn(MIN_ZOOM, MAX_ZOOM)
            onViewportChanged?.invoke(zoom)
        }

        panX = curMidX - docFocusX * zoom
        panY = curMidY - docFocusY * zoom
        clampPan()
        updateVisiblePageReport()

        navLastMidX = curMidX
        navLastMidY = curMidY
        navLastDist = curDist
        invalidate()
    }

    private fun resetTwoFingerNav() {
        navPointerA = MotionEvent.INVALID_POINTER_ID
        navPointerB = MotionEvent.INVALID_POINTER_ID
        navMoved = false
        navPinchActivated = false
    }

    private fun activePage(): PageData? = pages.getOrNull(activeGesturePageIdx)

    private fun dispatchStylusStart(event: MotionEvent, pIdx: Int) {
        if (pages.isEmpty()) return
        val docX = toDocX(event.getX(pIdx))
        val docY = toDocY(event.getY(pIdx))
        activeGesturePageIdx = pageIndexAtDocY(docY)
        val page = activePage() ?: return
        val localX = docX - pageLefts[activeGesturePageIdx]
        val localY = docY - pageTops[activeGesturePageIdx]
        val pressure = event.getPressure(pIdx).coerceIn(0.08f, 1f)
        val rawTilt = event.getAxisValue(MotionEvent.AXIS_TILT, pIdx).coerceIn(0f, 1.3f)
        val scaledTilt = rawTilt * (0.25f + 0.95f * brushSensitivity)
        val sensPressure = (0.5f + (pressure - 0.5f) * (0.2f + 1.2f * brushSensitivity)).coerceIn(0.08f, 1f)

        if (activeGesturePageIdx != lastReportedPageIdx) {
            lastReportedPageIdx = activeGesturePageIdx
            onVisiblePageChanged?.invoke(activeGesturePageIdx)
        }

        if (drawingShapeKind != null) {
            isDrawingShapeLive = true
            liveShapeStartX = localX
            liveShapeStartY = localY
            liveShapeEndX = localX
            liveShapeEndY = localY
            invalidate()
            return
        }

        when (activeStylusTool) {
            EditorTool.ERASER -> {
                eraseDirtyRecorded = false
                workingEraseContent = null
                workingEraseChanged = false
                accumulatedRemovedStrokes.clear()
                accumulatedRemovedTexts.clear()
                touchedTextIdsDuringErase.clear()
                lastEraseX = localX
                lastEraseY = localY
                eraserCursorX = localX
                eraserCursorY = localY
                eraseSegment(page, localX, localY, localX, localY, maxOf(6f, strokeWidth * 0.85f))
                invalidate()
            }
            EditorTool.LASSO -> startLassoOrDrag(page, localX, localY, event.eventTime)
            EditorTool.TEXT -> startTextMode(page, localX, localY)
            EditorTool.EYEDROPPER -> Unit
            else -> {
                activeRulerEdge = if (rulerState.visible) RulerGeometry.detectSnapEdge(rulerState, docX, docY) else 0f
                val (sx, sy) = if (activeRulerEdge != 0f) {
                    val (rx, ry) = RulerGeometry.projectOntoEdge(rulerState, activeRulerEdge, docX, docY)
                    (rx - pageLefts[activeGesturePageIdx]) to (ry - pageTops[activeGesturePageIdx])
                } else {
                    localX to localY
                }
                liveStrokePoints = mutableListOf(StrokePoint(sx, sy, sensPressure, event.eventTime, scaledTilt))
                liveStroke = InkStroke(
                    tool = activeStylusTool.name,
                    colorArgb = inkColorArgb,
                    width = strokeWidth,
                    alpha = if (activeStylusTool == EditorTool.HIGHLIGHTER) inkAlpha.coerceAtMost(0.42f) else inkAlpha,
                    points = liveStrokePoints.toList(),
                )
                onPenTouchingChanged?.invoke(true)
                invalidate()
            }
        }
    }

    private fun dispatchStylusMove(event: MotionEvent, pIdx: Int) {
        val page = activePage() ?: return
        val leftX = pageLefts[activeGesturePageIdx]
        val topY = pageTops[activeGesturePageIdx]
        val px = toDocX(event.getX(pIdx)) - leftX
        val py = toDocY(event.getY(pIdx)) - topY
        val pressure = event.getPressure(pIdx).coerceIn(0.08f, 1f)

        if (isDrawingShapeLive && drawingShapeKind != null) {
            liveShapeEndX = px
            liveShapeEndY = py
            invalidate()
            return
        }

        when (activeStylusTool) {
            EditorTool.ERASER -> {
                val radius = maxOf(6f, strokeWidth * 0.85f)
                var prevX = if (lastEraseX.isNaN()) px else lastEraseX
                var prevY = if (lastEraseY.isNaN()) py else lastEraseY
                for (h in 0 until event.historySize) {
                    val hx = toDocX(event.getHistoricalX(pIdx, h)) - leftX
                    val hy = toDocY(event.getHistoricalY(pIdx, h)) - topY
                    eraseSegment(page, prevX, prevY, hx, hy, radius)
                    prevX = hx
                    prevY = hy
                }
                eraseSegment(page, prevX, prevY, px, py, radius)
                lastEraseX = px
                lastEraseY = py
                eraserCursorX = px
                eraserCursorY = py
                invalidate()
            }
            EditorTool.LASSO -> moveLassoOrDrag(page, px, py)
            EditorTool.TEXT -> {
                if (draggingSelection) {
                    val dx = px - lastDragPageX
                    val dy = py - lastDragPageY
                    if (hypot(dx, dy) > 1.5f) {
                        lastDragPageX = px
                        lastDragPageY = py
                        onMoveSelection?.invoke(page.id, dx, dy, false)
                    }
                }
            }
            EditorTool.EYEDROPPER -> Unit
            else -> {
                val sensFactor = 0.2f + 1.2f * brushSensitivity
                val rawTilt = event.getAxisValue(MotionEvent.AXIS_TILT, pIdx).coerceIn(0f, 1.3f)
                val scaledTilt = rawTilt * (0.25f + 0.95f * brushSensitivity)
                for (h in 0 until event.historySize) {
                    val rawDocX = toDocX(event.getHistoricalX(pIdx, h))
                    val rawDocY = toDocY(event.getHistoricalY(pIdx, h))
                    val (hx, hy) = if (activeRulerEdge != 0f && rulerState.visible) {
                        val (rx, ry) = RulerGeometry.projectOntoEdge(rulerState, activeRulerEdge, rawDocX, rawDocY)
                        (rx - leftX) to (ry - topY)
                    } else {
                        (rawDocX - leftX) to (rawDocY - topY)
                    }
                    val hpRaw = event.getHistoricalPressure(pIdx, h).coerceIn(0.08f, 1f)
                    val hp = (0.5f + (hpRaw - 0.5f) * sensFactor).coerceIn(0.08f, 1f)
                    val ht = event.getHistoricalEventTime(h)
                    val last = liveStrokePoints.lastOrNull()
                    if (last == null || hypot(hx - last.x, hy - last.y) >= 0.8f) {
                        liveStrokePoints.add(StrokePoint(hx, hy, hp, ht, scaledTilt))
                    }
                }
                val curDocX = toDocX(event.getX(pIdx))
                val curDocY = toDocY(event.getY(pIdx))
                val (sx, sy) = if (activeRulerEdge != 0f && rulerState.visible) {
                    val (rx, ry) = RulerGeometry.projectOntoEdge(rulerState, activeRulerEdge, curDocX, curDocY)
                    (rx - leftX) to (ry - topY)
                } else {
                    px to py
                }
                val sp = (0.5f + (pressure - 0.5f) * sensFactor).coerceIn(0.08f, 1f)
                val last = liveStrokePoints.lastOrNull()
                if (last == null || hypot(sx - last.x, sy - last.y) >= 0.8f) {
                    liveStrokePoints.add(StrokePoint(sx, sy, sp, event.eventTime, scaledTilt))
                }
                liveStroke = liveStroke?.copy(points = liveStrokePoints.toList())
                invalidate()
            }
        }
    }

    private fun dispatchStylusEnd(event: MotionEvent, pIdx: Int, cancelled: Boolean) {
        val page = activePage() ?: return
        val leftX = pageLefts[activeGesturePageIdx]
        val topY = pageTops[activeGesturePageIdx]
        val px = toDocX(event.getX(pIdx)) - leftX
        val py = toDocY(event.getY(pIdx)) - topY
        if (isDrawingShapeLive) {
            val kind = drawingShapeKind
            isDrawingShapeLive = false
            invalidate()
            if (!cancelled && kind != null) {
                onShapeDrawn?.invoke(page.id, kind, liveShapeStartX, liveShapeStartY, px, py)
            }
            return
        }
        when (activeStylusTool) {
            EditorTool.ERASER -> {
                if (workingEraseChanged && workingEraseContent != null) {
                    val (prunedContent, prunedIds) = if (eraserMode == EraserMode.PIXEL && touchedTextIdsDuringErase.isNotEmpty()) {
                        EraserEngine.pruneFullyErasedTexts(context, workingEraseContent!!, touchedTextIdsDuringErase)
                    } else {
                        workingEraseContent!! to emptySet()
                    }
                    accumulatedRemovedTexts.addAll(prunedIds)
                    if (onEraseContentUpdated != null) {
                        onEraseContentUpdated?.invoke(
                            page.id,
                            prunedContent,
                            accumulatedRemovedStrokes.toSet(),
                            accumulatedRemovedTexts.toSet(),
                        )
                    } else {
                        onStrokesErased?.invoke(page.id, accumulatedRemovedStrokes.toSet())
                    }
                }
                eraseDirtyRecorded = false
                workingEraseContent = null
                workingEraseChanged = false
                accumulatedRemovedStrokes.clear()
                accumulatedRemovedTexts.clear()
                touchedTextIdsDuringErase.clear()
                lastEraseX = Float.NaN
                lastEraseY = Float.NaN
                eraserCursorX = Float.NaN
                eraserCursorY = Float.NaN
                invalidate()
            }
            EditorTool.LASSO -> endLassoOrDrag(page)
            EditorTool.TEXT -> {
                if (draggingSelection) {
                    draggingSelection = false
                    onMoveSelection?.invoke(page.id, 0f, 0f, true)
                    val target = page.content.texts.firstOrNull { it.id == selectedTextId }
                    if (target != null && event.eventTime - event.downTime < 260L) {
                        onTextDoubleTapped?.invoke(page.id, target)
                    }
                } else if (!cancelled) {
                    onCanvasTapForNewText?.invoke(page.id, px, py)
                }
            }
            EditorTool.EYEDROPPER -> Unit
            else -> {
                if (!cancelled && liveStroke != null) {
                    val curDocX = toDocX(event.getX(pIdx))
                    val curDocY = toDocY(event.getY(pIdx))
                    val (sx, sy) = if (activeRulerEdge != 0f && rulerState.visible) {
                        val (rx, ry) = RulerGeometry.projectOntoEdge(rulerState, activeRulerEdge, curDocX, curDocY)
                        (rx - leftX) to (ry - topY)
                    } else {
                        px to py
                    }
                    val last = liveStrokePoints.lastOrNull()
                    if (last == null || hypot(sx - last.x, sy - last.y) >= 0.8f) {
                        val rawTilt = event.getAxisValue(MotionEvent.AXIS_TILT, pIdx).coerceIn(0f, 1.3f)
                        val scaledTilt = rawTilt * (0.25f + 0.95f * brushSensitivity)
                        liveStrokePoints.add(StrokePoint(sx, sy, event.getPressure(pIdx).coerceIn(0.08f, 1f), event.eventTime, scaledTilt))
                    }
                }
                finishActiveStylusGesture(cancelled)
            }
        }
    }

    private fun finishActiveStylusGesture(cancelled: Boolean) {
        onPenTouchingChanged?.invoke(false)
        val page = activePage()
        val finalStroke = liveStroke?.copy(points = liveStrokePoints.toList())
        liveStroke = null
        liveStrokePoints.clear()
        activeRulerEdge = 0f
        if (!cancelled && page != null && finalStroke != null && finalStroke.points.isNotEmpty()) {
            onStrokeFinished?.invoke(page.id, finalStroke)
        }
        invalidate()
    }

    private fun eraseSegment(page: PageData, ax: Float, ay: Float, bx: Float, by: Float, radius: Float) {
        val current = workingEraseContent ?: page.content
        val res = EraserEngine.eraseAlongSegment(context, current, ax, ay, bx, by, radius, mode = eraserMode)
        if (res.changed) {
            if (!eraseDirtyRecorded) {
                onBeforeEraseMutation?.invoke(page.id)
                eraseDirtyRecorded = true
            }
            workingEraseContent = res.content
            workingEraseChanged = true
            accumulatedRemovedStrokes.addAll(res.removedStrokeIds)
            accumulatedRemovedTexts.addAll(res.removedTextIds)
            touchedTextIdsDuringErase.addAll(res.touchedTextIds)
            // ZERO Compose recomposition / gzip / disk writes during drag — committed ONCE on ACTION_UP!
        }
    }

    private fun singleHandleShape(page: PageData): ShapeItem? {
        if (selectedGroupId != null) {
            return page.content.shapes.firstOrNull { it.groupId == selectedGroupId && DiagramLogic.isContainerShape(it) }
        }
        if (selectedStrokeIds.isNotEmpty()) return null
        val allShapes = if (selectedShapeId != null) selectedShapeIds + selectedShapeId!! else selectedShapeIds
        if (allShapes.size == 1 && selectedTextId == null && selectedTextIds.isEmpty()) {
            return page.content.shapes.firstOrNull { it.id == allShapes.first() }
        }
        return null
    }

    private fun buildPreviewShape(kind: ShapeKind, x0: Float, y0: Float, x1: Float, y1: Float): ShapeItem {
        val dist = hypot(x1 - x0, y1 - y0)
        return if (dist < 10f) {
            val halfW = if (kind == ShapeKind.CIRCLE) 90f else 120f
            val halfH = when (kind) {
                ShapeKind.CIRCLE -> 90f
                ShapeKind.LINE, ShapeKind.ARROW -> 0f
                else -> 75f
            }
            ShapeItem(
                kind = kind.id,
                left = x0 - halfW,
                top = y0 - halfH,
                right = x0 + halfW,
                bottom = y0 + halfH,
                strokeColorArgb = inkColorArgb,
                strokeWidth = maxOf(3.5f, strokeWidth.coerceAtMost(8f)),
                alpha = inkAlpha.coerceAtLeast(0.55f),
            )
        } else {
            ShapeItem(
                kind = kind.id,
                left = x0,
                top = y0,
                right = x1,
                bottom = y1,
                strokeColorArgb = inkColorArgb,
                strokeWidth = maxOf(3.5f, strokeWidth.coerceAtMost(8f)),
                alpha = inkAlpha.coerceAtLeast(0.55f),
            )
        }
    }

    private fun drawShapeResizeHandles(canvas: Canvas, sh: ShapeItem) {
        val rPx = (10f / zoom.coerceIn(0.75f, 1.8f)).coerceIn(7f, 14f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF3B82F6.toInt()
            style = Paint.Style.STROKE
            strokeWidth = (2.8f / zoom.coerceIn(0.75f, 1.8f)).coerceIn(2f, 4f)
        }
        val kind = ShapeKind.fromId(sh.kind)
        val pts = if (kind == ShapeKind.LINE || kind == ShapeKind.ARROW) {
            listOf(sh.left to sh.top, sh.right to sh.bottom)
        } else {
            val r = DiagramLogic.shapeRect(sh)
            listOf(r.left to r.top, r.right to r.top, r.left to r.bottom, r.right to r.bottom)
        }
        for ((hx, hy) in pts) {
            canvas.drawCircle(hx, hy, rPx, fill)
            canvas.drawCircle(hx, hy, rPx, stroke)
        }
    }

    private fun hitTestResizeHandle(sh: ShapeItem, px: Float, py: Float): ResizeHandle {
        val tol = maxOf(28f, 22f / zoom)
        val kind = ShapeKind.fromId(sh.kind)
        return if (kind == ShapeKind.LINE || kind == ShapeKind.ARROW) {
            when {
                hypot(px - sh.left, py - sh.top) <= tol -> ResizeHandle.START
                hypot(px - sh.right, py - sh.bottom) <= tol -> ResizeHandle.END
                else -> ResizeHandle.NONE
            }
        } else {
            val r = DiagramLogic.shapeRect(sh)
            when {
                hypot(px - r.left, py - r.top) <= tol -> ResizeHandle.TL
                hypot(px - r.right, py - r.top) <= tol -> ResizeHandle.TR
                hypot(px - r.left, py - r.bottom) <= tol -> ResizeHandle.BL
                hypot(px - r.right, py - r.bottom) <= tol -> ResizeHandle.BR
                else -> ResizeHandle.NONE
            }
        }
    }

    private fun startLassoOrDrag(page: PageData, px: Float, py: Float, eventTime: Long) {
        val srcId = connectingFromShapeId
        if (srcId != null) {
            if (page.id == selectionPageId) {
                val target = DiagramLogic.findShapeAtPoint(page.content.shapes, px, py, pad = 34f, excludeId = srcId)
                onShapeConnectTargetPicked?.invoke(page.id, target?.id)
            } else {
                onShapeConnectTargetPicked?.invoke(page.id, null)
            }
            draggingSelection = false
            return
        }
        // Check corner / endpoint resize handles BEFORE inside-selection drag!
        if (page.id == selectionPageId) {
            val handleShape = singleHandleShape(page)
            if (handleShape != null) {
                val hitHandle = hitTestResizeHandle(handleShape, px, py)
                if (hitHandle != ResizeHandle.NONE) {
                    resizingShapeId = handleShape.id
                    activeResizeHandle = hitHandle
                    resizeOrigShape = handleShape
                    lastResizeRect = floatArrayOf(handleShape.left, handleShape.top, handleShape.right, handleShape.bottom)
                    draggingSelection = false
                    return
                }
            }
        }
        if (page.id == selectionPageId && isInsideCurrentSelection(page, px, py)) {
            draggingSelection = true
            lastDragPageX = px
            lastDragPageY = py
            return
        }
        val hitText = page.content.texts.asReversed().firstOrNull {
            PageRenderer.textBounds(context, it).expand(14f).contains(px, py)
        }
        if (hitText != null) {
            onSelectTextItem?.invoke(page.id, hitText.id)
            draggingSelection = true
            lastDragPageX = px
            lastDragPageY = py
            if (lastTapTextId == hitText.id && eventTime - lastTapUpTime < 340L) {
                onTextDoubleTapped?.invoke(page.id, hitText)
                lastTapTextId = null
            } else {
                lastTapTextId = hitText.id
                lastTapUpTime = eventTime
            }
            return
        }
        val hitShape = page.content.shapes.asReversed().firstOrNull { shape ->
            FloatRect(
                minOf(shape.left, shape.right),
                minOf(shape.top, shape.bottom),
                maxOf(shape.left, shape.right),
                maxOf(shape.top, shape.bottom),
            ).expand(14f).contains(px, py)
        }
        if (hitShape != null) {
            onSelectShapeItem?.invoke(page.id, hitShape.id)
            draggingSelection = true
            lastDragPageX = px
            lastDragPageY = py
            return
        }

        onSelectTextItem?.invoke(page.id, null)
        onSelectShapeItem?.invoke(page.id, null)
        draggingSelection = false
        lassoPoints = mutableListOf(px to py)
        lassoPath = Path().apply { moveTo(px, py) }
        invalidate()
    }

    private fun moveLassoOrDrag(page: PageData, px: Float, py: Float) {
        val rId = resizingShapeId
        val orig = resizeOrigShape
        if (rId != null && orig != null && activeResizeHandle != ResizeHandle.NONE) {
            val nl: Float
            val nt: Float
            val nr: Float
            val nb: Float
            when (activeResizeHandle) {
                ResizeHandle.START -> {
                    nl = px; nt = py; nr = orig.right; nb = orig.bottom
                }
                ResizeHandle.END -> {
                    nl = orig.left; nt = orig.top; nr = px; nb = py
                }
                ResizeHandle.TL -> {
                    val r = DiagramLogic.shapeRect(orig)
                    nl = minOf(px, r.right - 24f); nt = minOf(py, r.bottom - 24f); nr = r.right; nb = r.bottom
                }
                ResizeHandle.TR -> {
                    val r = DiagramLogic.shapeRect(orig)
                    nl = r.left; nt = minOf(py, r.bottom - 24f); nr = maxOf(px, r.left + 24f); nb = r.bottom
                }
                ResizeHandle.BL -> {
                    val r = DiagramLogic.shapeRect(orig)
                    nl = minOf(px, r.right - 24f); nt = r.top; nr = r.right; nb = maxOf(py, r.top + 24f)
                }
                ResizeHandle.BR -> {
                    val r = DiagramLogic.shapeRect(orig)
                    nl = r.left; nt = r.top; nr = maxOf(px, r.left + 24f); nb = maxOf(py, r.top + 24f)
                }
                ResizeHandle.NONE -> return
            }
            lastResizeRect = floatArrayOf(nl, nt, nr, nb)
            onResizeShape?.invoke(page.id, rId, nl, nt, nr, nb, false)
            return
        }
        if (draggingSelection) {
            val dx = px - lastDragPageX
            val dy = py - lastDragPageY
            lastDragPageX = px
            lastDragPageY = py
            onMoveSelection?.invoke(page.id, dx, dy, false)
        } else {
            lassoPoints.add(px to py)
            lassoPath?.lineTo(px, py)
            invalidate()
        }
    }

    private fun endLassoOrDrag(page: PageData) {
        val rId = resizingShapeId
        if (rId != null && activeResizeHandle != ResizeHandle.NONE) {
            val latest = lastResizeRect
            val cur = page.content.shapes.firstOrNull { it.id == rId }
            resizingShapeId = null
            activeResizeHandle = ResizeHandle.NONE
            resizeOrigShape = null
            lastResizeRect = null
            if (latest != null) {
                onResizeShape?.invoke(page.id, rId, latest[0], latest[1], latest[2], latest[3], true)
            } else if (cur != null) {
                onResizeShape?.invoke(page.id, rId, cur.left, cur.top, cur.right, cur.bottom, true)
            }
            return
        }
        if (draggingSelection) {
            draggingSelection = false
            onMoveSelection?.invoke(page.id, 0f, 0f, true)
        } else {
            val path = lassoPath ?: return
            if (lassoPoints.size >= 4) {
                path.close()
                val box = FloatRect(
                    lassoPoints.minOf { it.first },
                    lassoPoints.minOf { it.second },
                    lassoPoints.maxOf { it.first },
                    lassoPoints.maxOf { it.second },
                )
                val hitStrokes = page.content.strokes.filter { s ->
                    val sb = s.rawBounds()
                    box.intersects(sb) && (isPointInPolygon(sb.centerX, sb.centerY, lassoPoints) ||
                        s.points.any { isPointInPolygon(it.x, it.y, lassoPoints) })
                }.map { it.id }.toMutableSet()

                val hitTexts = page.content.texts.filter { t ->
                    val tb = PageRenderer.textBounds(context, t)
                    if (!box.intersects(tb)) return@filter false
                    val samples = listOf(
                        tb.centerX to tb.centerY,
                        tb.left to tb.top, tb.right to tb.top,
                        tb.left to tb.bottom, tb.right to tb.bottom,
                        tb.centerX to tb.top, tb.centerX to tb.bottom,
                        tb.left to tb.centerY, tb.right to tb.centerY,
                    )
                    samples.any { (sx, sy) -> isPointInPolygon(sx, sy, lassoPoints) } ||
                        lassoPoints.any { (lx, ly) -> tb.contains(lx, ly) }
                }.map { it.id }.toMutableSet()

                val hitShapes = page.content.shapes.filter { sh ->
                    val kind = ShapeKind.fromId(sh.kind)
                    val sb = DiagramLogic.shapeRect(sh)
                    if (!box.intersects(sb)) return@filter false
                    val samples = if (kind == ShapeKind.LINE || kind == ShapeKind.ARROW) {
                        listOf(
                            sh.left to sh.top,
                            (sh.left + sh.right) * 0.5f to (sh.top + sh.bottom) * 0.5f,
                            sh.right to sh.bottom,
                        )
                    } else {
                        listOf(
                            sb.centerX to sb.centerY,
                            sb.left to sb.top, sb.right to sb.top,
                            sb.left to sb.bottom, sb.right to sb.bottom,
                        )
                    }
                    samples.any { (sx, sy) -> isPointInPolygon(sx, sy, lassoPoints) }
                }.map { it.id }.toMutableSet()

                // Auto-expand any hit groupId so word+shape components ALWAYS select together!
                val hitGroups = mutableSetOf<String>()
                page.content.strokes.filter { it.id in hitStrokes }.mapNotNullTo(hitGroups) { it.groupId }
                page.content.texts.filter { it.id in hitTexts }.mapNotNullTo(hitGroups) { it.groupId }
                page.content.shapes.filter { it.id in hitShapes }.mapNotNullTo(hitGroups) { it.groupId }
                if (hitGroups.isNotEmpty()) {
                    page.content.strokes.filter { it.groupId in hitGroups }.forEach { hitStrokes.add(it.id) }
                    page.content.texts.filter { it.groupId in hitGroups }.forEach { hitTexts.add(it.id) }
                    page.content.shapes.filter { it.groupId in hitGroups }.forEach { hitShapes.add(it.id) }
                }

                if (onLassoMultiFinished != null) {
                    onLassoMultiFinished?.invoke(page.id, hitStrokes, hitTexts, hitShapes)
                } else {
                    onLassoFinished?.invoke(page.id, hitStrokes)
                }
            } else {
                if (onLassoMultiFinished != null) {
                    onLassoMultiFinished?.invoke(page.id, emptySet(), emptySet(), emptySet())
                } else {
                    onLassoFinished?.invoke(page.id, emptySet())
                }
            }
            lassoPath = null
            lassoPoints.clear()
            invalidate()
        }
    }

    private fun startTextMode(page: PageData, px: Float, py: Float) {
        val hitText = page.content.texts.asReversed().firstOrNull {
            PageRenderer.textBounds(context, it).expand(16f).contains(px, py)
        }
        if (hitText != null) {
            onSelectTextItem?.invoke(page.id, hitText.id)
            draggingSelection = true
            lastDragPageX = px
            lastDragPageY = py
        } else {
            draggingSelection = false
        }
    }

    private fun groupUnionBox(page: PageData, groupId: String): FloatRect? {
        val boxes = mutableListOf<FloatRect>()
        page.content.strokes.filter { it.groupId == groupId }.forEach { boxes.add(it.bounds()) }
        page.content.texts.filter { it.groupId == groupId }.forEach { boxes.add(PageRenderer.textBounds(context, it)) }
        page.content.shapes.filter { it.groupId == groupId }.forEach { boxes.add(DiagramLogic.shapeRect(it)) }
        if (boxes.isEmpty()) return null
        return FloatRect.unionAll(boxes)
    }

    private fun selectionUnionBox(page: PageData): FloatRect? {
        val boxes = mutableListOf<FloatRect>()
        if (selectedStrokeIds.isNotEmpty()) {
            page.content.strokes.filter { it.id in selectedStrokeIds }.forEach { boxes.add(it.bounds()) }
        }
        val allT = if (selectedTextId != null) selectedTextIds + selectedTextId!! else selectedTextIds
        if (allT.isNotEmpty()) {
            page.content.texts.filter { it.id in allT }.forEach { boxes.add(PageRenderer.textBounds(context, it)) }
        }
        val allS = if (selectedShapeId != null) selectedShapeIds + selectedShapeId!! else selectedShapeIds
        if (allS.isNotEmpty()) {
            page.content.shapes.filter { it.id in allS }.forEach { boxes.add(DiagramLogic.shapeRect(it)) }
        }
        if (boxes.isEmpty()) return null
        return FloatRect.unionAll(boxes)
    }

    private fun isInsideCurrentSelection(page: PageData, px: Float, py: Float): Boolean {
        selectedGroupId?.let { gId ->
            val gb = groupUnionBox(page, gId)?.expand(18f)
            if (gb != null && gb.contains(px, py)) return true
        }
        selectionUnionBox(page)?.expand(18f)?.let { ub ->
            if (ub.contains(px, py)) return true
        }
        return false
    }

    private fun isPointInPolygon(x: Float, y: Float, poly: List<Pair<Float, Float>>): Boolean {
        var inside = false
        var j = poly.lastIndex
        for (i in poly.indices) {
            val (xi, yi) = poly[i]
            val (xj, yj) = poly[j]
            val intersect = ((yi > y) != (yj > y)) &&
                (x < (xj - xi) * (y - yi) / ((yj - yi).takeIf { abs(it) > 1e-4f } ?: 1e-4f) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    private fun pickColorAt(screenX: Float, screenY: Float) {
        if (width <= 0 || height <= 0) return
        val x = screenX.toInt().coerceIn(0, width - 1)
        val y = screenY.toInt().coerceIn(0, height - 1)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp))
        val pixel = bmp.getPixel(x, y)
        bmp.recycle()
        onColorPicked?.invoke(pixel.toLong() and 0xFFFFFFFFL)
    }
}
