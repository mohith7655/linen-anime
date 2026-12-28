package com.noteflow.pad.ui.components

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import androidx.annotation.RequiresApi
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.input.motionprediction.MotionEventPredictor
import com.noteflow.pad.R
import com.noteflow.pad.engine.DiagramLogic
import com.noteflow.pad.engine.EraserEngine
import com.noteflow.pad.engine.HighRefreshRate
import com.noteflow.pad.engine.PageRenderer
import com.noteflow.pad.engine.Picking
import com.noteflow.pad.engine.RainbowInk
import com.noteflow.pad.engine.RulerGeometry
import com.noteflow.pad.engine.RulerGrips
import com.noteflow.pad.engine.Touched
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.EraserMode
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.NotebookChapters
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
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import java.util.concurrent.Executors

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
    private var silentLocalPageCommit: Boolean = false
    var pages: List<PageData> = emptyList()
        set(value) {
            if (silentLocalPageCommit) {
                field = value
                return
            }
            if (pendingScrollPageId == null && pendingRefitPageId == null && samePageRefs(field, value)) return
            val sameIds = field.size == value.size && field.indices.all { field[it].id == value[it].id }
            val switchedSection = field.isNotEmpty() && value.isNotEmpty() && value.none { v -> field.any { it.id == v.id } }
            if (!sameIds) places.clear()
            val widthsBefore = pageWidths
            val read = if (fillsWidth) pageBeingRead() else -1
            val readId = field.getOrNull(read)?.id
            val readLeft = pageLefts.getOrNull(read) ?: 0f
            field = value
            lastReportedPageIdx = lastReportedPageIdx.coerceIn(0, (value.size - 1).coerceAtLeast(0))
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
            val refitId = pendingRefitPageId
            if (refitId != null && width > 0 && height > 0) {
                val idx = value.indexOfFirst { it.id == refitId }
                if (idx >= 0) {
                    pendingRefitPageId = null
                    refitPage(idx)
                    return
                }
            }
            if (width > 0 && height > 0 && value.isNotEmpty()) {
                if (maximizedUnlimitedMode) {
                    if (switchedSection) resetView()
                    invalidate()
                    return
                }
                if (switchedSection) {
                    scrollToPage(0)
                    return
                }
                if (effectiveFillsWidth && (!pageWidths.contentEquals(widthsBefore) || !sameIds)) {
                    stopFling()
                    finishGlide()
                    // Pages are centered on the widest one, which may have come or gone. The one that is being read stays put.
                    val now = value.indexOfFirst { it.id == readId }
                    if (now >= 0) {
                        panX += (readLeft - pageLefts[now]) * zoom
                        spanWidthAgain()
                    } else {
                        showPageTop(0, times = 1f)
                        return
                    }
                }
                clampPan()
            }
            invalidate()
        }
    var aspectRatio: AspectRatioOption = AspectRatioOption.A4
        set(value) {
            if (field == value) return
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
        set(value) {
            if (field == value) return
            field = value
            if (!initialCentered || width <= 0 || height <= 0 || pages.isEmpty() || maximizedUnlimitedMode) {
                invalidate()
                return
            }
            stopFling()
            finishGlide()
            places.clear()
            if (value) {
                val belowIcons = coveredTop + coveredCorners
                val idx = if (fillsWidth) pageBeingRead() else currentPageIdx()
                if (fillsWidth) {
                    val pageTopScreen = panY + pageTops[idx] * zoom
                    if (pageTopScreen > -belowIcons * 0.35f && pageTopScreen < belowIcons) {
                        panY += belowIcons - pageTopScreen
                    }
                    clampPan()
                } else {
                    refitPage(idx)
                    return
                }
            } else {
                clampPan()
            }
            updateVisiblePageReport()
            invalidate()
        }

    /** The full-screen page. Pages span the free width from edge to edge and move only up and down, until they are zoomed in. */
    var fillsWidth: Boolean = false
        private set

    /** True while a notebook's Unlimited Canvas page is maximized to full width & height with unbounded 2D pan/zoom. */
    var maximizedUnlimitedMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            stopFling()
            finishGlide()
            places.clear()
            inlineExpandButtons.clear()
            pressedExpandPageId = null
            recomputePageLayout()
            if (width > 0 && height > 0 && pages.isNotEmpty()) {
                resetView()
            }
            invalidate()
        }

    private val effectiveFillsWidth: Boolean get() = fillsWidth && !maximizedUnlimitedMode

    /** A panel or dialog is open. The next touch only closes it. */
    var isPopoverOpen: Boolean = false
        set(value) {
            if (!field && value) stopFling()
            if (field && !value && !closedByLifting) tapGuardUntil = maxOf(tapGuardUntil, SystemClock.uptimeMillis() + CLOSE_TAP_MS)
            if (!value) closedByLifting = false
            field = value
        }
    private var closedByLifting = false

    /** The tool ring closes because the pen slid over it and was lifted, not by a tap. It can be opened again right away. */
    fun ringClosedByLifting() {
        closedByLifting = isPopoverOpen
    }
    var canvasSurroundColor: Int = 0xFF151412.toInt()
        set(value) {
            if (field != value) {
                field = value
                surroundIsLight = ColorUtils.calculateLuminance(value) > 0.5
                invalidate()
            }
        }
    private var surroundIsLight: Boolean = ColorUtils.calculateLuminance(0xFF151412.toInt()) > 0.5

    // Selection & recognition overlay (scoped to pageId!)
    var selectionPageId: String? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var selectedStrokeIds: Set<String> = emptySet()
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var selectedTextId: String? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var selectedTextIds: Set<String> = emptySet()
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var selectedShapeId: String? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var selectedShapeIds: Set<String> = emptySet()
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var selectedGroupId: String? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var connectingFromShapeId: String? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var drawingShapeKind: ShapeKind? = null
        set(value) {
            if (field == value) return
            field = value
            if (value == null) isDrawingShapeLive = false
            invalidate()
        }
    var selectingBeautifyBox: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) isDrawingBeautifyBoxLive = false
            invalidate()
        }
    /** On a drawing canvas there is no writing, and the Select tool can start a loop anywhere on a drawing. */
    var isDrawing: Boolean = false
    var eraserMode: EraserMode = EraserMode.PIXEL
    var brushSensitivity: Float = 0.65f
    var rulerState: RulerState = RulerState()
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var recognizingPageId: String? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    var recognizingBoxes: List<FloatRect> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            if (value.isNotEmpty()) startPulse() else stopPulse()
            invalidate()
        }

    /** The converted word that the banner asks about. */
    var askedTextId: String? = null
        set(value) {
            if (field == value) return
            field = value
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
    private var pendingRefitPageId: String? = null

    // Viewport transform (screen = doc * zoom + pan)
    var zoom: Float = 1f
        private set
    var panX: Float = 0f
        private set
    var panY: Float = 0f
        private set
    private var initialCentered = false
    private var lastReportedPageIdx = 0

    /** What the zoom is called on screen. The full-screen page is at 100% when it spans the width. */
    val shownZoom: Float get() = if (effectiveFillsWidth) zoom / fullWidthZoom else zoom

    // What the bars above the page and the thumbnails beside it cover. Pages run on behind them, but come to rest in between.
    private var coveredTop = 0f
    private var coveredLeft = 0f
    private var coveredRight = 0f
    private val effectiveTop: Float get() = if (zoomLocked && !maximizedUnlimitedMode) coveredTop + coveredCorners else coveredTop
    private val freeWidth: Float get() = (width - coveredLeft - coveredRight).coerceAtLeast(1f)
    private val freeHeight: Float get() = (height - effectiveTop).coerceAtLeast(1f)
    private val freeCenterX: Float get() = coveredLeft + freeWidth * 0.5f
    private val freeCenterY: Float get() = effectiveTop + freeHeight * 0.5f

    /** How far down the second bar reaches from [coveredTop] while it is shown. */
    private var coveredCorners = 0f

    // Pages can have different widths. The full-screen page follows the width of this one until another is scrolled into view.
    private var fittedPageIdx = 0
    private var fullWidthZoom = 1f
    private var leavingFullWidth = false
    private var glide: ValueAnimator? = null

    /** Called when a full-screen page comes to lie behind the navigation bar, and with null when none does any more. */
    var onPageBehindBar: ((Int?) -> Unit)? = null
    private var pageBehindBar: Int? = null

    /** Where the full-screen page was with and without the thumbnails, for as long as nobody moves it. The last one is its place now. */
    private val places = mutableListOf<Place>()

    private data class Place(
        val top: Float, val left: Float, val right: Float, val width: Int, val height: Int, val docHeight: Float,
        val fitted: Int, val zoom: Float, val panX: Float, val panY: Float,
    )

    private fun place() = Place(coveredTop, coveredLeft, coveredRight, width, height, totalDocHeight, fittedPageIdx, zoom, panX, panY)
    private val minZoom: Float get() = if (maximizedUnlimitedMode) 0.25f else if (effectiveFillsWidth) fullWidthZoom else MIN_ZOOM
    private val maxZoom: Float get() = if (maximizedUnlimitedMode) 3.5f else if (effectiveFillsWidth) maxOf(MAX_ZOOM, fullWidthZoom * 2f) else MAX_ZOOM

    // Callbacks (all include exact pageId so multi-page edits always hit the right page!)
    var onViewportChanged: ((zoom: Float) -> Unit)? = null
    var onVisiblePageChanged: ((pageIndex: Int) -> Unit)? = null
    var onPenTouchingChanged: ((Boolean) -> Unit)? = null
    var onStrokeFinished: ((pageId: String, InkStroke) -> Unit)? = null
    var onStrokeCommittedWithPage: ((pageId: String, InkStroke, PageData) -> Unit)? = null
    var onBeforeEraseMutation: ((pageId: String) -> Unit)? = null
    var onStrokesErased: ((pageId: String, Set<String>) -> Unit)? = null
    var onEraseContentUpdated: ((pageId: String, content: PageContent, removedStrokeIds: Set<String>, removedTextIds: Set<String>) -> Unit)? = null
    var onTwoFingerUndo: (() -> Unit)? = null
    var onLassoFinished: ((pageId: String, Set<String>) -> Unit)? = null
    var onLassoMultiFinished: ((pageId: String, strokeIds: Set<String>, textIds: Set<String>, shapeIds: Set<String>) -> Unit)? = null
    var onMoveSelection: ((pageId: String, dx: Float, dy: Float, commit: Boolean) -> Unit)? = null

    /** The selected text gets this many times as large as it was when its handle was taken. */
    var onScaleTexts: ((pageId: String, by: Float, commit: Boolean) -> Unit)? = null

    /** What is being moved or resized goes back to how it was. */
    var onTakenBack: ((pageId: String) -> Unit)? = null

    /** Something was tapped that is selected already. */
    var onSelectedTapped: ((pageId: String, what: Touched) -> Unit)? = null
    var onSelectTextItem: ((pageId: String, String?) -> Unit)? = null
    var onTextDoubleTapped: ((pageId: String, BeautifiedTextItem) -> Unit)? = null
    var onSelectShapeItem: ((pageId: String, String?) -> Unit)? = null
    var onShapeConnectTargetPicked: ((pageId: String, targetShapeId: String?) -> Unit)? = null
    var onShapeDrawn: ((pageId: String, kind: ShapeKind, startX: Float, startY: Float, endX: Float, endY: Float) -> Unit)? = null
    var onBeautifyBoxDrawn: ((pageId: String, left: Float, top: Float, right: Float, bottom: Float) -> Unit)? = null
    var onMaximizeUnlimitedCanvas: ((pageId: String) -> Unit)? = null
    var onAddPageAtEnd: (() -> Unit)? = null

    /** Whether there is a + below the last page, for one more. */
    var canAddPageAtEnd: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) dropAddPagePress()
            if (initialCentered && pages.isNotEmpty() && gestureMode == GestureMode.NONE) clampPan()
            invalidate()
        }
    var onRawInkTappedAt: ((pageId: String, pageX: Float, pageY: Float, reach: Float) -> Unit)? = null
    var onResizeShape: ((pageId: String, shapeId: String, left: Float, top: Float, right: Float, bottom: Float, commit: Boolean) -> Unit)? = null
    var onCanvasTapForNewText: ((pageId: String, pageX: Float, pageY: Float) -> Unit)? = null
    var onColorPicked: ((Long) -> Unit)? = null
    var onDismissPopovers: (() -> Unit)? = null
    var onRadialMenuRequested: ((screenX: Float, screenY: Float) -> Unit)? = null
    var onRadialDragChanged: ((screenX: Float, screenY: Float) -> Unit)? = null
    var onRadialDragRelease: ((screenX: Float, screenY: Float) -> Unit)? = null
    var onRadialDragCancel: (() -> Unit)? = null
    var onRulerChanged: ((RulerState) -> Unit)? = null
    var onToggleSecondBar: (() -> Unit)? = null

    private enum class GestureMode {
        NONE,
        STYLUS_ACTIVE,
        RADIAL_DRAG,
        RULER_DRAG,
        RULER_ROTATE,
        RULER_RESIZE,
        SINGLE_FINGER_PAN,
        TWO_FINGER_NAV,
        IGNORED_PALM,
    }

    // What holds the ruler, and how the ruler was when that took hold of it
    private var rulerPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var rulerHeldByFinger: Boolean = false
    private var rulerBefore: RulerState = RulerState()
    private var rulerMoved: Boolean = false

    /** Whether lifting without a move is a tap, and not just the hand that writes. */
    private var rulerTapCounts: Boolean = true
    private var rulerDownTime: Long = 0L
    private var rulerDownX: Float = 0f
    private var rulerDownY: Float = 0f
    private var rulerDocX: Float = 0f
    private var rulerDocY: Float = 0f

    /** How far the turning finger is ahead of the ruler, in degrees. */
    private var rulerAngleAhead: Float = 0f

    /** The end that is held, `-1f` or `1f`, and how far beyond the finger or pen it lies. */
    private var rulerEnd: Float = 0f
    private var rulerEndAhead: Float = 0f

    /** How far from the middle the handle waits for an end that is off the screen. */
    private var rulerEndWaitsAt: Float = Float.POSITIVE_INFINITY
    private var rulerTapTime: Long = 0L
    private var rulerEndAreas: List<Rect> = emptyList()
    private var activeRulerEdge: Float = 0f // -1f top edge, +1f bottom edge, 0f freehand

    // 1-finger canvas double-tap detector to show/hide the 2nd bar cleanly
    private var fingerTapCandidate: Boolean = false
    private var fingerTapDownTime: Long = 0L
    private var fingerTapDownX: Float = 0f
    private var fingerTapDownY: Float = 0f
    private var lastCanvasFingerTapTime: Long = 0L
    private var lastCanvasFingerTapX: Float = 0f
    private var lastCanvasFingerTapY: Float = 0f

    private var singlePanPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var singlePanStartX: Float = 0f
    private var singlePanStartY: Float = 0f
    private var singlePanLastX: Float = 0f
    private var singlePanLastY: Float = 0f
    private var singlePanStartPanX: Float = 0f
    private var singlePanStartPanY: Float = 0f
    private var singlePanStartZoom: Float = 1f
    private var singlePanMaxTravel: Float = 0f
    private var singlePanActivated: Boolean = false
    private var dismissingPopoverGesture: Boolean = false

    // Once a stylus joins a touch sequence, every finger that was already on the glass (or joins later)
    // belongs to the writing hand. Keep ignoring it until the whole sequence has ended, so a palm that
    // is left behind after the pen lifts cannot turn into a pinch, pan, tap or stroke.
    private var stylusOwnsTouchSequence: Boolean = false

    // A second tap or a palm often touches the paper while a panel is being tapped away. Until this time
    // a new contact must first travel like a stroke. Its events wait here and are replayed once it does.
    private var tapGuardUntil: Long = 0L
    private val heldTouch = mutableListOf<MotionEvent>()
    private var heldPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var heldStartX: Float = 0f
    private var heldStartY: Float = 0f

    // "Select" acts on what a finger touches. It waits until it moves or lifts, because it may be a hand that rests there
    // before the pen comes. In full screen a second one may also follow it, and two fingers only move the page.
    private val waitingFinger = mutableListOf<MotionEvent>()
    private var pageBeforeFinger: Int = 0

    private var gestureMode: GestureMode = GestureMode.NONE
    private var activeStylusPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var activeStylusTool: EditorTool = EditorTool.BALLPOINT
    private var activeGesturePageIdx: Int = 0
    private var lastStylusActivityMs: Long = 0L
    private var penLiftedMs: Long = -WRITING_GAP_MS
    // Timestamp-bounded hover state so a missed ACTION_HOVER_EXIT on HyperOS never locks swiping!
    private var lastStylusHoverMs: Long = 0L
    private var hoverX: Float = 0f
    private var hoverY: Float = 0f

    // Two-finger smooth nav state
    private var navPointerA: Int = MotionEvent.INVALID_POINTER_ID
    private var navPointerB: Int = MotionEvent.INVALID_POINTER_ID
    private var navStartDist: Float = 0f
    private var navStartMidX: Float = 0f
    private var navStartMidY: Float = 0f
    private var navStartPanX: Float = 0f
    private var navStartPanY: Float = 0f
    private var navStartZoom: Float = 1f
    private var navLastMidX: Float = 0f
    private var navLastMidY: Float = 0f
    private var navLastDist: Float = 0f
    private var navDownTime: Long = 0L
    private var navMoved: Boolean = false
    private var navPinchActivated: Boolean = false

    // Live interaction buffers
    private val motionPredictor: MotionEventPredictor? = runCatching { MotionEventPredictor.newInstance(this) }.getOrNull()
    private var liveStrokePoints = mutableListOf<StrokePoint>()
    private var liveStroke: InkStroke? = null
    private class WetRun(val path: Path, val width: Float)
    private val liveWetPath = Path()
    private val liveWetCompositePath = Path()
    private val liveWetTailPath = Path()
    private val liveWetRuns = ArrayList<WetRun>(24)
    private var liveWetCurRunPath: Path? = null
    private var liveWetCurRunWidth = -1f
    private var liveWetLastMidX = 0f
    private var liveWetLastMidY = 0f
    private var liveWetBuiltCount = 0
    private var liveTiltSum = 0f
    private var hasPredictedTip = false
    private var predictedTipX = 0f
    private var predictedTipY = 0f
    private var predictedTipPressure = 0.5f
    private var predictedTipTilt = 0f
    private val wetPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wetHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wetCorePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reusableEraserFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val reusableEraserRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    // GPU cache for the static part of a page. Paper, images, highlighters and shapes stay one
    // RenderNode display list. Dry ink is rasterised once into a transparent RGBA bitmap, so a
    // dense page costs one textured quad per frame instead of re-painting every stroke on the GPU.
    // A committed stroke is drawn straight into that bitmap on lift (O(1)); zoom uses a sharper
    // bitmap after the pinch has settled, so resizing never rebuilds the page inside the gesture.
    @RequiresApi(Build.VERSION_CODES.Q)
    private class PageRenderNodeCache(
        private val maxSlots: Int = 4,
        private val post: (Runnable) -> Unit,
        private val onReady: () -> Unit,
    ) {
        companion object {
            private const val MAX_INK_BYTES = 96L * 1024 * 1024
            private const val MAX_INK_PIXELS = 16_000_000L
            private const val MAX_INK_SIDE = 4096
            // One worker keeps the UI thread free while still letting both visible pages queue builds.
            private val INK_BUILD_EXECUTOR = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "linen-ink-cache").apply {
                    isDaemon = true
                    priority = Thread.NORM_PRIORITY - 1
                }
            }
        }

        class Slot {
            var pageId: String = ""
            var lastUsedTick: Int = 0
            val baseNode: RenderNode = RenderNode("page_base")
            val textNode: RenderNode = RenderNode("page_text")

            var strokesRef: List<InkStroke>? = null
            var shapesRef: List<ShapeItem>? = null
            var imagesRef: List<com.noteflow.pad.model.EmbeddedImageItem>? = null
            var textsRef: List<BeautifiedTextItem>? = null
            var highlighterRef: List<InkStroke> = emptyList()
            var paperColorId: String = ""
            var paperTemplateId: String = ""
            var pageWidth: Float = 0f
            var pageHeight: Float = 0f
            var drawBackground: Boolean = true
            var drawBoundary: Boolean = true

            var inkBitmap: Bitmap? = null
            var inkCanvas: Canvas? = null
            var inkScale: Float = 0f
            var inkLeft: Float = 0f
            var inkTop: Float = 0f
            var inkRight: Float = 0f
            var inkBottom: Float = 0f
            var inkStrokesRef: List<InkStroke>? = null
            var inkPaperColorId: String = ""
            var inkPageWidth: Float = 0f
            var inkPageHeight: Float = 0f
            var inkFailedRef: List<InkStroke>? = null
            @Volatile var inkBuildToken: Int = 0
            var inkBuildStrokesRef: List<InkStroke>? = null
            var inkBuildScale: Float = 0f

            fun release() {
                inkBuildToken++
                pageId = ""
                strokesRef = null
                shapesRef = null
                imagesRef = null
                textsRef = null
                highlighterRef = emptyList()
                baseNode.discardDisplayList()
                textNode.discardDisplayList()
                inkBitmap = null
                inkCanvas = null
                inkScale = 0f
                inkStrokesRef = null
                inkPaperColorId = ""
                inkPageWidth = 0f
                inkPageHeight = 0f
                inkFailedRef = null
                inkBuildStrokesRef = null
                inkBuildScale = 0f
            }
        }

        private val slots = ArrayList<Slot>(maxSlots)
        private val inkPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val inkDst = RectF()
        private var clock = 0

        private fun recordNode(node: RenderNode, w: Int, h: Int, draw: (Canvas) -> Unit) {
            node.setPosition(0, 0, w.coerceAtLeast(1), h.coerceAtLeast(1))
            node.setClipToBounds(false)
            val rec = node.beginRecording()
            try {
                draw(rec)
            } finally {
                node.endRecording()
            }
        }

        private fun extractHighlighters(strokes: List<InkStroke>): List<InkStroke> {
            val out = ArrayList<InkStroke>()
            for (s in strokes) {
                if (s.tool == EditorTool.HIGHLIGHTER.name) out.add(s)
            }
            return out
        }

        private fun sameRefs(a: List<InkStroke>, b: List<InkStroke>): Boolean {
            if (a.size != b.size) return false
            for (i in a.indices) {
                if (a[i] !== b[i]) return false
            }
            return true
        }

        private fun obtainSlot(pageId: String): Slot {
            val existing = slots.firstOrNull { it.pageId == pageId }
            if (existing != null) return existing
            if (slots.size < maxSlots) {
                return Slot().also { slots.add(it) }
            }
            val lru = slots.minBy { it.lastUsedTick }
            lru.release()
            return lru
        }

        private fun dropInk(slot: Slot) {
            // Do not recycle here: the RenderThread may still hold last frame's texture for a beat.
            slot.inkBuildToken++
            slot.inkBitmap = null
            slot.inkCanvas = null
            slot.inkScale = 0f
            slot.inkStrokesRef = null
            slot.inkPaperColorId = ""
            slot.inkPageWidth = 0f
            slot.inkPageHeight = 0f
            slot.inkFailedRef = null
            slot.inkBuildStrokesRef = null
            slot.inkBuildScale = 0f
        }

        private fun makeRoomForInk(using: Slot, newBytes: Long) {
            var total = newBytes
            for (s in slots) if (s !== using) total += (s.inkBitmap?.allocationByteCount ?: 0).toLong()
            if (total <= MAX_INK_BYTES) return
            val others = slots.filter { it !== using && it.inkBitmap != null }.sortedBy { it.lastUsedTick }
            for (s in others) {
                if (total <= MAX_INK_BYTES) break
                total -= (s.inkBitmap?.allocationByteCount ?: 0).toLong()
                dropInk(s)
            }
        }

        private fun strokeFitsInk(stroke: InkStroke, l: Float, t: Float, r: Float, b: Float): Boolean {
            if (stroke.points.isEmpty()) return true
            val raw = stroke.rawBounds()
            val pad = maxOf(24f, stroke.width * 4f)
            return raw.left - pad >= l && raw.right + pad <= r && raw.top - pad >= t && raw.bottom + pad <= b
        }

        private class BuiltInk(
            val bitmap: Bitmap,
            val canvas: Canvas,
            val left: Float,
            val top: Float,
            val right: Float,
            val bottom: Float,
        )

        /**
         * Draws the dry ink of one immutable stroke list into a bitmap-sized snapshot. This is
         * deliberately free of View/state access: it runs on the ink-cache worker, so opening a
         * dense page never blocks the frame that first shows it.
         */
        private fun buildInkBitmap(
            strokes: List<InkStroke>,
            pW: Float,
            pH: Float,
            darkPaper: Boolean,
            scale: Float,
        ): BuiltInk? {
            var left = 0f
            var top = 0f
            var right = pW
            var bottom = pH
            for (s in strokes) {
                if (s.tool == EditorTool.HIGHLIGHTER.name || s.points.isEmpty()) continue
                val raw = s.rawBounds()
                val pad = maxOf(24f, s.width * 4f)
                left = minOf(left, raw.left - pad)
                top = minOf(top, raw.top - pad)
                right = maxOf(right, raw.right + pad)
                bottom = maxOf(bottom, raw.bottom + pad)
            }
            val bw = ceil((right - left) * scale).toInt().coerceAtLeast(1)
            val bh = ceil((bottom - top) * scale).toInt().coerceAtLeast(1)
            if (bw > MAX_INK_SIDE || bh > MAX_INK_SIDE || bw.toLong() * bh > MAX_INK_PIXELS) return null
            val bitmap = try {
                Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            } catch (_: Throwable) {
                return null
            }
            val inkCanvas = Canvas(bitmap)
            inkCanvas.scale(scale, scale)
            inkCanvas.translate(-left, -top)
            for (s in strokes) {
                if (s.tool != EditorTool.HIGHLIGHTER.name && s.points.isNotEmpty()) {
                    PageRenderer.drawStroke(inkCanvas, s, selected = false, darkPaper = darkPaper)
                }
            }
            return BuiltInk(bitmap, inkCanvas, left, top, right, bottom)
        }

        private fun ensureInkBitmap(
            slot: Slot,
            page: PageData,
            pW: Float,
            pH: Float,
            darkPaper: Boolean,
            scale: Float,
        ) {
            val strokes = page.content.strokes
            if (slot.inkFailedRef === strokes) return
            if (slot.inkBuildStrokesRef === strokes && slot.inkBuildScale == scale) return
            // Cancels a build for a superseded revision/scale (its posted result will see the new token).
            dropInk(slot)
            val token = slot.inkBuildToken
            slot.inkBuildStrokesRef = strokes
            slot.inkBuildScale = scale
            val pageId = page.id
            INK_BUILD_EXECUTOR.execute {
                if (slot.inkBuildToken != token) return@execute
                val built = buildInkBitmap(strokes, pW, pH, darkPaper, scale)
                post(Runnable {
                    if (slot.inkBuildToken != token || slot.pageId != pageId) return@Runnable
                    slot.inkBuildStrokesRef = null
                    slot.inkBuildScale = 0f
                    if (built == null) {
                        slot.inkFailedRef = strokes
                    } else {
                        makeRoomForInk(slot, built.bitmap.allocationByteCount.toLong())
                        slot.inkBitmap = built.bitmap
                        slot.inkCanvas = built.canvas
                        slot.inkScale = scale
                        slot.inkLeft = built.left
                        slot.inkTop = built.top
                        slot.inkRight = built.right
                        slot.inkBottom = built.bottom
                        slot.inkStrokesRef = strokes
                        slot.inkPaperColorId = page.paperColor
                        slot.inkPageWidth = pW
                        slot.inkPageHeight = pH
                        slot.inkFailedRef = null
                    }
                    onReady()
                })
            }
        }

        fun syncAndDrawDry(
            canvas: Canvas,
            page: PageData,
            pW: Float,
            pH: Float,
            template: PaperTemplate,
            paperColor: PaperColor,
            drawBackground: Boolean,
            drawBoundary: Boolean,
            inkBitmapScale: Float = 1f,
            inkBitmapEnabled: Boolean = true,
            allowInkRescale: Boolean = false,
            liveHighlighter: InkStroke? = null,
        ): Slot {
            val slot = obtainSlot(page.id)
            slot.lastUsedTick = ++clock
            val w = ceil(pW).toInt().coerceAtLeast(1)
            val h = ceil(pH).toInt().coerceAtLeast(1)
            val samePage = slot.pageId == page.id
            val strokesChanged = !samePage || slot.strokesRef !== page.content.strokes
            val currentHighlighters = if (strokesChanged) extractHighlighters(page.content.strokes) else slot.highlighterRef
            val highlightersDirty = strokesChanged && !sameRefs(currentHighlighters, slot.highlighterRef)

            val baseDirty = !samePage ||
                slot.imagesRef !== page.content.images ||
                slot.shapesRef !== page.content.shapes ||
                slot.paperColorId != page.paperColor ||
                slot.paperTemplateId != page.paperTemplate ||
                slot.pageWidth != pW ||
                slot.pageHeight != pH ||
                slot.drawBackground != drawBackground ||
                slot.drawBoundary != drawBoundary ||
                highlightersDirty ||
                !slot.baseNode.hasDisplayList()

            if (baseDirty) {
                recordNode(slot.baseNode, w, h) { rec ->
                    PageRenderer.renderBaseLayers(
                        canvas = rec,
                        pageWidth = pW,
                        pageHeight = pH,
                        template = template,
                        paperColor = paperColor,
                        content = page.content,
                        drawPaperBoundary = drawBoundary,
                        drawPaperBackground = drawBackground,
                    )
                }
                slot.imagesRef = page.content.images
                slot.shapesRef = page.content.shapes
                slot.paperTemplateId = page.paperTemplate
                slot.pageWidth = pW
                slot.pageHeight = pH
                slot.drawBackground = drawBackground
                slot.drawBoundary = drawBoundary
                slot.highlighterRef = currentHighlighters
            }

            val darkPaper = paperColor == PaperColor.BLACK
            if (!inkBitmapEnabled) {
                dropInk(slot)
            } else {
                val existing = slot.inkBitmap
                if (existing != null) {
                    val sameInk = slot.inkStrokesRef === page.content.strokes &&
                        slot.inkPaperColorId == page.paperColor &&
                        slot.inkPageWidth == pW &&
                        slot.inkPageHeight == pH
                    val scaleMismatch = sameInk && abs(slot.inkScale - inkBitmapScale) > 0.01f
                    if (!sameInk || (scaleMismatch && allowInkRescale)) {
                        dropInk(slot)
                    }
                }
                if (slot.inkBitmap == null) {
                    // The first frame keeps drawing the real vector strokes. A denser bitmap is
                    // prepared on the worker and swapped in on a later frame, without a UI stall.
                    ensureInkBitmap(slot, page, pW, pH, darkPaper, inkBitmapScale)
                }
            }

            slot.pageId = page.id
            slot.paperColorId = page.paperColor
            slot.strokesRef = page.content.strokes

            canvas.drawRenderNode(slot.baseNode)
            if (liveHighlighter != null) {
                // A highlighter is translucent and belongs below the ink. The restored drawing
                // order is base → live highlighter → cached ink, so highlighting a dense page
                // stays as fast as writing on it.
                PageRenderer.drawStroke(canvas, liveHighlighter, selected = false, darkPaper = darkPaper, cacheable = false)
            }
            val ink = slot.inkBitmap
            if (inkBitmapEnabled && ink != null) {
                inkDst.set(slot.inkLeft, slot.inkTop, slot.inkRight, slot.inkBottom)
                canvas.drawBitmap(ink, null, inkDst, inkPaint)
            } else {
                for (s in page.content.strokes) {
                    if (s.tool != EditorTool.HIGHLIGHTER.name && s.points.isNotEmpty()) {
                        PageRenderer.drawStroke(canvas, s, selected = false, darkPaper = darkPaper)
                    }
                }
            }
            return slot
        }

        fun syncAndDrawText(
            context: Context,
            canvas: Canvas,
            slot: Slot,
            page: PageData,
            paperColor: PaperColor,
            pW: Float,
            pH: Float,
        ) {
            val w = ceil(pW).toInt().coerceAtLeast(1)
            val h = ceil(pH).toInt().coerceAtLeast(1)
            if (slot.textsRef !== page.content.texts || slot.paperColorId != page.paperColor || !slot.textNode.hasDisplayList()) {
                recordNode(slot.textNode, w, h) { rec ->
                    PageRenderer.renderTextLayer(
                        context = context,
                        canvas = rec,
                        content = page.content,
                        paperColor = paperColor,
                    )
                }
                slot.textsRef = page.content.texts
            }
            if (page.content.texts.isNotEmpty()) {
                canvas.drawRenderNode(slot.textNode)
            }
        }

        fun appendCommittedStroke(oldStrokesRef: List<InkStroke>, updatedPage: PageData, finalStroke: InkStroke) {
            val slot = slots.firstOrNull {
                it.pageId == updatedPage.id &&
                    it.strokesRef === oldStrokesRef &&
                    it.shapesRef === updatedPage.content.shapes &&
                    it.imagesRef === updatedPage.content.images &&
                    it.paperColorId == updatedPage.paperColor &&
                    it.paperTemplateId == updatedPage.paperTemplate
            } ?: return
            val w = ceil(slot.pageWidth).toInt().coerceAtLeast(1)
            val h = ceil(slot.pageHeight).toInt().coerceAtLeast(1)
            val paperColor = PaperColor.fromId(updatedPage.paperColor)
            val darkPaper = paperColor == PaperColor.BLACK
            if (finalStroke.tool == EditorTool.HIGHLIGHTER.name) {
                recordNode(slot.baseNode, w, h) { rec ->
                    PageRenderer.renderBaseLayers(
                        canvas = rec,
                        pageWidth = slot.pageWidth,
                        pageHeight = slot.pageHeight,
                        template = PaperTemplate.fromId(updatedPage.paperTemplate),
                        paperColor = paperColor,
                        content = updatedPage.content,
                        drawPaperBoundary = slot.drawBoundary,
                        drawPaperBackground = slot.drawBackground,
                    )
                }
                slot.highlighterRef = extractHighlighters(updatedPage.content.strokes)
                // Highlighters live in the base display list, not in the ink bitmap. The dry ink
                // is the same list of objects, so it stays valid under the new list wrapper.
                if (slot.inkStrokesRef === oldStrokesRef) slot.inkStrokesRef = updatedPage.content.strokes
            } else {
                val inkCanvas = slot.inkCanvas
                if (inkCanvas != null && slot.inkStrokesRef === oldStrokesRef &&
                    strokeFitsInk(finalStroke, slot.inkLeft, slot.inkTop, slot.inkRight, slot.inkBottom)
                ) {
                    PageRenderer.drawStroke(inkCanvas, finalStroke, selected = false, darkPaper = darkPaper)
                    slot.inkStrokesRef = updatedPage.content.strokes
                } else if (slot.inkStrokesRef === oldStrokesRef) {
                    // The mark goes past the bitmap rectangle. Forget the old content reference so
                    // the next frame rebuilds at the wider bounds instead of clipping the mark.
                    slot.inkStrokesRef = null
                }
            }
            slot.strokesRef = updatedPage.content.strokes
            slot.lastUsedTick = ++clock
        }

        fun releaseAll() {
            slots.forEach { it.release() }
            slots.clear()
        }
    }

    private val pageRenderNodeCache: PageRenderNodeCache? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            PageRenderNodeCache(4, { post(it) }, { invalidate() })
        } else null

    // Dirty-check state for reserveRulerEnds() so we don't query root WindowInsets on every 144Hz frame
    private var lastReservedRuler: RulerState? = null
    private var lastReservedZoom = -1f
    private var lastReservedPanX = Float.NaN
    private var lastReservedPanY = Float.NaN
    private var lastReservedW = -1
    private var lastReservedH = -1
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

    // Where the Select tool came down, and how far beside a line it may be to mean that line
    private var touchedX = 0f
    private var touchedY = 0f
    private var touchReach = 0f

    /** Whether it has moved from there. Until then it is a tap. */
    private var hasMoved = false
    private var tappedAgain: Touched? = null

    // Freehand shape drawing & corner/endpoint resize handles
    private enum class ResizeHandle { NONE, TL, TR, BL, BR, START, END }
    private class Handle(val kind: ResizeHandle, val x: Float, val y: Float)
    private var isDrawingShapeLive = false
    private var liveShapeStartX = 0f
    private var liveShapeStartY = 0f
    private var liveShapeEndX = 0f
    private var liveShapeEndY = 0f
    private var isDrawingBeautifyBoxLive = false
    private var liveBeautifyStartX = 0f
    private var liveBeautifyStartY = 0f
    private var liveBeautifyEndX = 0f
    private var liveBeautifyEndY = 0f
    private val inlineExpandButtons = mutableListOf<Pair<String, RectF>>()
    private var pressedExpandPageId: String? = null

    /** A contact on the + below the last page. It is kept until it is clear whether it is a tap or moves the page. */
    private val addPagePress = mutableListOf<MotionEvent>()
    private var addPagePressCounts = false
    private var resizingShapeId: String? = null
    private var activeResizeHandle: ResizeHandle = ResizeHandle.NONE
    private var resizeOrigShape: ShapeItem? = null
    private var lastResizeRect: FloatArray? = null

    /** From the pen to the middle of the handle that it took. */
    private var grabX = 0f
    private var grabY = 0f

    /** The box of the selected text when its handle was taken. */
    private var scaledBox: FloatRect? = null
    private var scaledBy = 1f

    private var lastTapTime = 0L
    private var lastTapTextId: String? = null

    // Stylus press-and-hold radial menu detector (a pen that rests on the paper opens the tool ring)
    private val radialHandler = Handler(Looper.getMainLooper())
    private var radialPending = false
    private var radialStartScreenX = 0f
    private var radialStartScreenY = 0f
    private val radialRunnable = Runnable {
        if (!radialPending || gestureMode != GestureMode.STYLUS_ACTIVE) return@Runnable
        radialPending = false
        // Cancel the tiny stationary hold stroke so zero stray dot is left behind!
        dropWhatBegan()
        // Keep activeStylusPointerId alive in RADIAL_DRAG so holding & sliding onto
        // any wedge or color dot live-highlights and selects right when the stylus lifts!
        gestureMode = GestureMode.RADIAL_DRAG
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        invalidate()
        onRadialMenuRequested?.invoke(radialStartScreenX, radialStartScreenY)
    }

    /** Nothing that the pen or a finger has begun goes on. What it moved goes back, and what it erased is there again. */
    private fun dropWhatBegan() {
        liveStroke = null
        liveStrokePoints.clear()
        clearLiveWetState()
        activeRulerEdge = 0f
        isDrawingShapeLive = false
        isDrawingBeautifyBoxLive = false
        onPenTouchingChanged?.invoke(false)
        if (holdsSomething && hasMoved) activePage()?.let { onTakenBack?.invoke(it.id) }
        letGo()
        lassoPath = null
        lassoPoints.clear()
        forgetErasing()
    }

    /** Whether the Select tool has taken something along or by a handle. */
    private val holdsSomething: Boolean get() = draggingSelection || resizingShapeId != null || scaledBox != null

    private fun letGo() {
        draggingSelection = false
        tappedAgain = null
        resizingShapeId = null
        activeResizeHandle = ResizeHandle.NONE
        resizeOrigShape = null
        lastResizeRect = null
        scaledBox = null
    }

    private fun cancelRadialTimer() {
        radialPending = false
        radialHandler.removeCallbacks(radialRunnable)
    }

    private fun scheduleRadialTimer(screenX: Float, screenY: Float, isWriting: Boolean) {
        cancelRadialTimer()
        radialPending = true
        radialStartScreenX = screenX
        radialStartScreenY = screenY
        radialHandler.postDelayed(radialRunnable, if (isWriting) STYLUS_HOLD_WRITING_MS else STYLUS_HOLD_MS)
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

    private val viewConfig = ViewConfiguration.get(context)
    private val touchSlop = viewConfig.scaledTouchSlop
    private val minFlingVelocity = viewConfig.scaledMinimumFlingVelocity.toFloat()
    private val maxFlingVelocity = viewConfig.scaledMaximumFlingVelocity.toFloat()
    private val scroller = OverScroller(context).apply {
        // Lower than Android's default (0.015f) so one flick glides smoothly across multi-page notebooks.
        setFriction(0.006f)
    }
    // Lightweight ring-buffer velocity estimator (immune to API 34+ zero-delta ACTION_UP quirks and zero-alloc for 2-finger pan).
    private val velCap = 16
    private val velTimes = LongArray(velCap)
    private val velXs = FloatArray(velCap)
    private val velYs = FloatArray(velCap)
    private var velHead = 0
    private var velCount = 0
    private var lastVelMoveTime = 0L
    private var flingPendingSettle = false
    private var wasFlingingAtDown = false

    /** How fast the page still ran when it was touched, in pixels per second. */
    private var speedAtDown = 0f
    // Drive OverScroller via Choreographer/postOnAnimation so flings work identically inside Compose AndroidView.
    private val flingStepRunnable = Runnable { stepFling() }
    private val bgPaint = Paint().apply { style = Paint.Style.FILL }
    private val pageNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
    }
    private val edgePaintLight by lazy { PageRenderer.edgePaint(PaperColor.WHITE) }
    private val edgePaintDark by lazy { PageRenderer.edgePaint(PaperColor.BLACK) }
    private val numberFont by lazy { resources.getFont(R.font.jetbrains_mono_medium) }
    private val pageNumberSize get() = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)

    private data class PanBounds(val minX: Float, val maxX: Float, val minY: Float, val maxY: Float)

    private fun samePageRefs(a: List<PageData>, b: List<PageData>): Boolean {
        if (a === b) return true
        if (a.size != b.size) return false
        for (i in a.indices) {
            if (a[i] !== b[i]) return false
        }
        return true
    }

    companion object {
        const val PAGE_GAP = 36f
        private const val STYLUS_GRACE_MS = 180L
        private const val STYLUS_PALM_GUARD_MS = 900L
        private const val HOVER_STALE_MS = 400L
        private const val STYLUS_HOLD_MS = 420L

        /** How far a resting pen may move, about a millimeter. A small letter that is written slowly needs more room than that. */
        private const val STYLUS_HOLD_SLOP_DP = 5f

        /** Within a word, the pen also rests now and then. So soon after another stroke, it has to rest longer to open the ring. */
        private const val WRITING_GAP_MS = 600L
        private const val STYLUS_HOLD_WRITING_MS = 700L

        /** How long after closing a panel a tap is still taken for a part of closing it. */
        private const val CLOSE_TAP_MS = 600L
        private const val CLOSE_TAP_SLOP_DP = 8f

        /** Nobody holds a pen quite still. What is selected goes along once it has moved this far. */
        private const val DRAG_SLOP_DP = 2.5f

        /** How far beside a line one can be and still mean it. A finger hides what is under it. */
        private const val PEN_REACH_DP = 8f
        private const val FINGER_REACH_DP = 14f

        /** The second tap on a word follows the first one within this time. */
        private const val DOUBLE_TAP_MS = 400L

        /** A hand that rests on the screen to write touches it this long before the pen does at most. */
        private const val HAND_BEFORE_PEN_MS = 400L

        /** The fingers and the side of the hand that holds the pen touch the screen this close to its tip. */
        private const val WRITING_HAND_DP = 250f

        /** A finger that has only shifted this little since it came down, right before the pen, is a resting hand and not a scroll. */
        private const val HAND_REVERT_MAX_DP = 48f

        /** A finger that stays longer on an end of the ruler only holds it. */
        private const val LONGEST_TAP_MS = 700L

        /** The + below the last page: how large it is, and how far from the page and from the lower edge of the screen. */
        private const val ADD_PAGE_SIZE_DP = 48f
        private const val ADD_PAGE_ABOVE_DP = 8f
        private const val ADD_PAGE_BELOW_DP = 32f

        /** A page that runs faster than this, in dp per second, is only stopped by a touch. Slower, one can aim at the +. */
        private const val ADD_PAGE_MAX_SPEED_DP = 160f

        /** Two fingers that move the page touch it within this time. */
        private const val TWO_FINGERS_MS = 250L
        private const val MIN_ZOOM = 0.55f
        private const val MAX_ZOOM = 2.6f
        // Calibrated for real Xiaomi Pad 8 thumbs/fingers vs flat resting palms
        private const val PALM_MAX_SIZE = 0.65f
        private const val PALM_MAX_MAJOR_DP = 68f
        private const val MID_DRAG_PALM_SIZE = 0.78f
        private const val MID_DRAG_PALM_MAJOR_DP = 88f
        private const val PINCH_DEADZONE_RATIO = 0.032f

        /** How far the dashed box stands off a single text, and off several things. */
        private const val ONE_PAD = 10f
        private const val MANY_PAD = 14f

        /** Room above the first page when it is as far down as it goes. */
        private const val TOP_PAD = 24f

        /** From one mark of the ruler to the next, in page units. */
        private const val TICK = 12f

        // The full-screen page holds on to its width: a pinch has to be meant, and a small one does not last.
        private const val FULL_WIDTH_PINCH_DEADZONE = 0.085f
        private const val FULL_WIDTH_SNAP = 1.12f
        private const val GLIDE_MS = 150L
        private const val FLING_WINDOW_MS = 150L
        private const val FLING_STALE_MS = 120L

        // Marks on the paper that are not a part of it, for light and for black paper, in the colors of SuminekoBrand
        private const val MARK = 0xFF8A5A36.toInt()
        private const val MARK_ON_BLACK = 0xFFD6A576.toInt()
        private const val INK = 0xFF2B2420.toInt()
        private const val CHALK = 0xFFF3EAD7.toInt()
        private const val PAPER = 0xFFFDF9EF.toInt()
        private const val PAPER_PRESSED = 0xFFEBD9BD.toInt()
        private const val PAPER_AT_NIGHT = 0xFF28211C.toInt()
        private const val PAPER_AT_NIGHT_PRESSED = 0xFF3D342B.toInt()
        private const val PAGE_NUMBER = 0xFF6E6153.toInt()
        private const val PAGE_NUMBER_AT_NIGHT = 0xFFB8AB95.toInt()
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

    /** Page [idx] is behind the reader once it ends above this height. A short full-screen page still counts while it is at the top. */
    private fun readingLine(idx: Int): Float =
        effectiveTop + 0.42f * if (fillsWidth) minOf(freeHeight, pageHeights[idx] * zoom) else freeHeight

    /** Where page [idx] ends on the screen, with half of the gap below it. */
    private fun endOnScreen(idx: Int): Float = panY + (pageTops[idx] + pageHeights[idx] + PAGE_GAP * 0.5f) * zoom

    /** The page that counts as the current one after scrolling. */
    private fun pageBeingRead(): Int {
        for (i in pages.indices) if (endOnScreen(i) >= readingLine(i)) return i
        return pages.lastIndex.coerceAtLeast(0)
    }

    private fun updateVisiblePageReport() {
        if (pages.isEmpty() || height <= 0) return
        val idx = pageBeingRead()
        if (idx != lastReportedPageIdx) {
            lastReportedPageIdx = idx
            onVisiblePageChanged?.invoke(idx)
        }
    }

    /**
     * The view itself moved a full-screen page: a zoom button, the thumbnails, a turn. The page that was current stays
     * current while it can be seen. Undo and paste go by it, and it may be the one written on last, further down.
     */
    private fun reportAfterMoving() {
        val idx = currentPageIdx()
        if (fillsWidth && idx in pageTops.indices) {
            val top = panY + pageTops[idx] * zoom
            if (top < height && top + pageHeights[idx] * zoom > effectiveTop) return
        }
        updateVisiblePageReport()
    }

    private fun startPulse() {
        pulseHandler.removeCallbacks(pulseRunnable)
        pulseHandler.post(pulseRunnable)
    }

    private fun stopPulse() {
        pulseHandler.removeCallbacks(pulseRunnable)
        pulsePhase = 0f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        boostFrameRate()
    }

    private fun boostFrameRate() {
        HighRefreshRate.voteForCanvas(this)
    }

    override fun onDetachedFromWindow() {
        cancelRadialTimer()
        stopPulse()
        stopFling()
        releaseVelocityTracker()
        finishGlide()
        dropHeldTouch()
        dropAddPagePress()
        dropWaitingFinger()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            pageRenderNodeCache?.releaseAll()
        }
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        stopFling()
        if (!initialCentered) {
            resetView()
            initialCentered = true
        } else if (pages.isEmpty()) {
            return
        } else if (maximizedUnlimitedMode) {
            panX += (w - oldw) * 0.5f
            panY += (h - oldh) * 0.5f
            invalidate()
        } else if (leavingFullWidth) {
            refitPage(currentPageIdx())
        } else if (w != oldw) {
            // The tablet was turned.
            finishGlide()
            if (fillsWidth) {
                val middle = toDocX(freeCenterX + (oldw - w) * 0.5f)
                spanWidth(currentPageIdx(), lineAtTop(currentPageIdx()), shownZoom, middle)
            } else {
                clampPan()
            }
            onViewportChanged?.invoke(shownZoom)
            // In the normal view only scrolling changes the current page.
            if (fillsWidth) reportAfterMoving()
            invalidate()
        } else if (fillsWidth) {
            clampPan()
            invalidate()
        }
    }

    /**
     * Sets how much the bar at the top covers and the thumbnails at the sides, in pixels, and whether pages fill the width
     * between them. The second bar floats over the page down to [corners] below the first one: a full-screen page can be
     * pulled down from under it. What is being read stays where it is.
     */
    fun setFrame(top: Float, left: Float = 0f, right: Float = 0f, fillWidth: Boolean = false, corners: Float = 0f) {
        if (maximizedUnlimitedMode) {
            coveredTop = top
            coveredLeft = left
            coveredRight = right
            coveredCorners = corners
            fillsWidth = fillWidth
            invalidate()
            return
        }
        if (top == coveredTop && left == coveredLeft && right == coveredRight && fillWidth == fillsWidth) {
            if (corners != coveredCorners) setCorners(corners)
            return
        }
        coveredCorners = corners
        stopFling()
        finishGlide()
        val here = if (abs(widthZoomOf(pageBeingRead()) - fullWidthZoom) < 0.0005f) place() else null
        val times = shownZoom
        val middle = toDocX(freeCenterX)
        val docTop = toDocY(effectiveTop)
        val wasFilled = fillsWidth
        // The thumbnails only make a full-screen page narrower or wider. Whoever comes from the other view wants the page in use.
        val idx = if (wasFilled && fillWidth) pageBeingRead() else currentPageIdx()
        val line = if (pages.isEmpty()) null else lineAtTop(idx)
        coveredTop = top
        coveredLeft = left
        coveredRight = right
        fillsWidth = fillWidth
        if (!initialCentered || pages.isEmpty()) return
        when {
            fillWidth -> {
                // Once the thumbnails close, a page that nobody moved in the meantime is where it was before.
                if (!wasFilled || places.lastOrNull() != here) places.clear()
                if (wasFilled && places.isEmpty() && here != null) places += here
                val back = places.firstOrNull { it.top == top && it.left == left && it.right == right }
                if (back != null) {
                    places -= back
                    fitTo(back.fitted)
                    zoom = back.zoom
                    panX = back.panX
                    panY = back.panY
                    clampPan()
                } else {
                    spanWidth(idx, line, if (wasFilled) times else 1f, middle)
                }
                onViewportChanged?.invoke(shownZoom)
                reportAfterMoving()
                invalidate()
                places += place()
            }
            wasFilled -> {
                refitPage(currentPageIdx())
                // With the next layout the view may get lower, above the navigation bar. Then the page is fitted once more.
                leavingFullWidth = true
                postOnAnimation { post { leavingFullWidth = false } }
            }
            else -> {
                panY = effectiveTop - docTop * zoom
                clampPan()
                updateVisiblePageReport()
                invalidate()
            }
        }
    }

    /**
     * The second bar came or went. It only floats over the page, so while it comes the page stays where it is. A locked page
     * gives its room up to it: one that begins at the top moves along. Once the bar is gone, a page that was pulled down from
     * under it goes back up.
     */
    private fun setCorners(corners: Float) {
        val by = corners - coveredCorners
        val oldTop = coveredTop + coveredCorners
        finishGlide()
        coveredCorners = corners
        if (!initialCentered || pages.isEmpty() || gestureMode != GestureMode.NONE) {
            invalidate()
            return
        }
        val untouched = places.lastOrNull() == place()
        val beginsBelowIt = pages.indices.any { panY + pageTops[it] * zoom in oldTop - 1.5f..oldTop + TOP_PAD }
        val bounds = panBounds()
        val y = (if (beginsBelowIt && (zoomLocked || by < 0f)) panY + by else panY).coerceIn(bounds.minY, bounds.maxY)
        if (untouched) places[places.lastIndex] = place().copy(panY = y)
        if (abs(y - panY) < 1f) {
            panY = y
            invalidate()
            return
        }
        val from = panY
        startGlide { t ->
            panY = from + (y - from) * t
            invalidate()
        }
    }

    private fun currentPageIdx(): Int = lastReportedPageIdx.coerceIn(0, pages.lastIndex.coerceAtLeast(0))

    /** The zoom at which page [idx] spans the free width. */
    private fun widthZoomOf(idx: Int): Float =
        freeWidth / (pageWidths.getOrNull(idx) ?: aspectRatio.pageWidth)

    private fun fitTo(idx: Int) {
        fittedPageIdx = idx
        fullWidthZoom = widthZoomOf(idx)
    }

    /**
     * Lets page [idx] span the width, or [times] the width. It is the page that is being read then. The [line] of the document
     * comes to the upper edge of the free area; without one the page shows from its top. Of a page that is wider than the free
     * area, [middle] comes to the middle.
     */
    private fun spanWidth(idx: Int, line: Float?, times: Float = 1f, middle: Float = pageLefts[idx] + pageWidths[idx] * 0.5f) {
        fitTo(idx)
        zoom = (fullWidthZoom * times).coerceIn(minZoom, maxZoom)
        panX = freeCenterX - middle * zoom
        panY = if (line != null) effectiveTop - line * zoom else restingTop(idx) - pageTops[idx] * zoom
        clampPan()
        keepReading(idx)
    }

    /** Moves as little as needed for page [idx] to be the one that is being read. */
    private fun keepReading(idx: Int) {
        val above = if (idx > 0) endOnScreen(idx - 1) - readingLine(idx - 1) else -1f
        val missing = readingLine(idx) - endOnScreen(idx)
        when {
            above >= 0f -> panY -= above + 1f
            missing > 0f -> panY += missing + 1f
            else -> return
        }
        clampPan()
    }

    /** The line of the document that is at the upper edge of the free area, or null where page [idx] begins there. */
    private fun lineAtTop(idx: Int): Float? {
        val pageTop = panY + pageTops[idx] * zoom
        val begins = pageTop >= coveredTop - 1.5f && (idx == 0 || pageTop <= coveredTop + coveredCorners + TOP_PAD)
        return if (begins) null else toDocY(effectiveTop)
    }

    /** Pages came, went or got another size. The one that is being read spans the width again. */
    private fun spanWidthAgain() {
        if (gestureMode != GestureMode.NONE) return
        val idx = pageBeingRead()
        if (abs(widthZoomOf(idx) - fullWidthZoom) < 0.0005f) {
            fittedPageIdx = idx
            return
        }
        finishGlide()
        spanWidth(idx, lineAtTop(idx), times = shownZoom)
        onViewportChanged?.invoke(shownZoom)
        reportAfterMoving()
    }

    /** Where a full-screen page begins: below the bar at the top. Its empty upper margin may be behind the second bar, but nothing written. */
    private fun restingTop(idx: Int): Float {
        if (zoomLocked) return coveredTop + coveredCorners
        val content = pages[idx].content
        var first = Float.POSITIVE_INFINITY
        content.strokes.forEach { first = minOf(first, it.rawBounds().top) }
        content.texts.forEach { first = minOf(first, it.baselineY - it.fontSize) }
        content.shapes.forEach { first = minOf(first, it.top, it.bottom) }
        content.images.forEach { first = minOf(first, it.y) }
        return if (first * zoom >= coveredCorners) coveredTop else coveredTop + coveredCorners
    }

    /** After scrolling: the page that is being read now spans the width, and nearly 100% becomes 100%. */
    private fun settleFullWidth() {
        if (!effectiveFillsWidth || pages.isEmpty()) return
        val idx = pageBeingRead()
        val times = shownZoom
        val docX = pageLefts[idx]
        val docY = toDocY(readingLine(idx))
        val fromZoom = zoom
        val fromX = panX + docX * zoom
        val fromY = panY + docY * zoom
        val fromCenter = toDocX(freeCenterX)

        fitTo(idx)
        zoom = (fullWidthZoom * if (times < FULL_WIDTH_SNAP) 1f else times).coerceIn(minZoom, maxZoom)
        panX = freeCenterX - fromCenter * zoom
        panY = fromY - docY * zoom
        clampPan()
        keepReading(idx)
        val toZoom = zoom
        val toX = panX + docX * zoom
        val toY = panY + docY * zoom
        if (abs(toZoom - fromZoom) < 0.0005f && hypot(toX - fromX, toY - fromY) < 1f) {
            invalidate()
            return
        }
        fun moveTo(t: Float) {
            zoom = fromZoom + (toZoom - fromZoom) * t
            panX = fromX + (toX - fromX) * t - docX * zoom
            panY = fromY + (toY - fromY) * t - docY * zoom
            invalidate()
        }
        startGlide(::moveTo)
    }

    /** Moves the page in a moment, and not at once. [moveTo] gets how much of the way is done. */
    private fun startGlide(moveTo: (Float) -> Unit) {
        boostFrameRate()
        moveTo(0f)
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = GLIDE_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { moveTo(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    moveTo(1f)
                    glide = null
                    onViewportChanged?.invoke(shownZoom)
                }
            })
            start()
        }
    }

    /** Whatever comes next starts from where the page is going, not from halfway. */
    private fun finishGlide() {
        glide?.end()
    }

    private fun stopFling() {
        removeCallbacks(flingStepRunnable)
        if (!scroller.isFinished) {
            scroller.abortAnimation()
        }
        flingPendingSettle = false
    }

    private fun resetVelocityTracker() {
        velHead = 0
        velCount = 0
        lastVelMoveTime = 0L
    }

    private fun releaseVelocityTracker() {
        resetVelocityTracker()
    }

    private fun recordVelocityPoint(eventTime: Long, x: Float, y: Float, isUp: Boolean = false) {
        if (isUp) return
        if (velCount > 0) {
            val prevIdx = (velHead - 1 + velCap) % velCap
            if (eventTime < velTimes[prevIdx]) return
            if (hypot(x - velXs[prevIdx], y - velYs[prevIdx]) >= 1f) {
                lastVelMoveTime = eventTime
            }
            if (eventTime == velTimes[prevIdx]) {
                velXs[prevIdx] = x
                velYs[prevIdx] = y
                return
            }
        } else {
            lastVelMoveTime = eventTime
        }
        velTimes[velHead] = eventTime
        velXs[velHead] = x
        velYs[velHead] = y
        velHead = (velHead + 1) % velCap
        if (velCount < velCap) velCount++
    }

    private fun recordVelocityEvent(event: MotionEvent, pointerIndex: Int) {
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) return
        for (h in 0 until event.historySize) {
            recordVelocityPoint(event.getHistoricalEventTime(h), event.getHistoricalX(pointerIndex, h), event.getHistoricalY(pointerIndex, h))
        }
        recordVelocityPoint(event.eventTime, event.getX(pointerIndex), event.getY(pointerIndex))
    }

    private fun computeVelocity(upEventTime: Long): Pair<Float, Float> {
        val staleMs = upEventTime - lastVelMoveTime
        if (velCount < 2 || staleMs > FLING_STALE_MS) return 0f to 0f
        val lastIdx = (velHead - 1 + velCap) % velCap
        val lastT = velTimes[lastIdx]
        val windowStart = lastT - FLING_WINDOW_MS
        var firstIdx = lastIdx
        for (k in 1 until velCount) {
            val idx = (velHead - 1 - k + velCap) % velCap
            if (k > 1 && velTimes[idx] < windowStart) break
            if (k == 1 && lastT - velTimes[idx] > 200L) break
            firstIdx = idx
        }
        val dtMs = lastT - velTimes[firstIdx]
        if (dtMs < 6L) return 0f to 0f
        val scale = 1000f / dtMs
        val vx = ((velXs[lastIdx] - velXs[firstIdx]) * scale).coerceIn(-maxFlingVelocity, maxFlingVelocity)
        val vy = ((velYs[lastIdx] - velYs[firstIdx]) * scale).coerceIn(-maxFlingVelocity, maxFlingVelocity)
        return vx to vy
    }

    private fun startFlingFromTracker(upEventTime: Long): Boolean {
        val (rawVx, rawVy) = computeVelocity(upEventTime)
        val bounds = panBounds()
        val canScrollX = bounds.maxX - bounds.minX >= 1f
        val canScrollY = bounds.maxY - bounds.minY >= 1f
        val vx = if (canScrollX) rawVx else 0f
        val vy = if (canScrollY) rawVy else 0f
        releaseVelocityTracker()
        if (hypot(vx, vy) < minFlingVelocity) return false
        removeCallbacks(flingStepRunnable)
        scroller.forceFinished(true)
        scroller.fling(
            panX.roundToInt(),
            panY.roundToInt(),
            vx.roundToInt(),
            vy.roundToInt(),
            bounds.minX.roundToInt(),
            bounds.maxX.roundToInt(),
            bounds.minY.roundToInt(),
            bounds.maxY.roundToInt(),
        )
        flingPendingSettle = effectiveFillsWidth
        postOnAnimation(flingStepRunnable)
        return true
    }

    private fun stepFling() {
        if (scroller.computeScrollOffset()) {
            val bounds = panBounds()
            val newX = if (bounds.maxX - bounds.minX < 1f) bounds.minX else scroller.currX.toFloat().coerceIn(bounds.minX, bounds.maxX)
            val newY = if (bounds.maxY - bounds.minY < 1f) bounds.minY else scroller.currY.toFloat().coerceIn(bounds.minY, bounds.maxY)
            if (newX != panX || newY != panY) {
                panX = newX
                panY = newY
                updateVisiblePageReport()
                invalidate()
            }
            if (!scroller.isFinished) {
                postOnAnimation(flingStepRunnable)
            } else if (flingPendingSettle) {
                flingPendingSettle = false
                settleFullWidth()
            }
        } else if (flingPendingSettle) {
            flingPendingSettle = false
            settleFullWidth()
        }
    }

    /** Shows page [idx] from its top, as wide as the last one was shown. */
    private fun showPageTop(idx: Int, times: Float) {
        stopFling()
        finishGlide()
        spanWidth(idx, line = null, times = times)
        lastReportedPageIdx = idx
        onViewportChanged?.invoke(shownZoom)
        onVisiblePageChanged?.invoke(idx)
        invalidate()
    }

    fun resetView() {
        if (width <= 0 || height <= 0) return
        stopFling()
        if (maximizedUnlimitedMode && pages.isNotEmpty()) {
            finishGlide()
            val topClear = coveredTop + coveredCorners
            val availW = (width - coveredLeft - coveredRight).coerceAtLeast(1f)
            val availH = (height - topClear).coerceAtLeast(1f)
            val cb = PageRenderer.contentBounds(context, pages[0].content)
            if (!cb.isEmpty) {
                val padded = cb.expand(96f)
                zoom = minOf(1f, (availW * 0.92f) / padded.width.coerceAtLeast(1f), (availH * 0.90f) / padded.height.coerceAtLeast(1f))
                    .coerceIn(minZoom, 1.15f)
                panX = coveredLeft + availW * 0.5f - padded.centerX * zoom
                panY = topClear + availH * 0.5f - padded.centerY * zoom
            } else {
                zoom = 1f
                panX = coveredLeft + 24f
                panY = topClear + 18f
            }
            onViewportChanged?.invoke(shownZoom)
            invalidate()
            return
        }
        if (effectiveFillsWidth && pages.isNotEmpty()) {
            finishGlide()
            val idx = if (initialCentered) pageBeingRead() else 0
            spanWidth(idx, if (initialCentered) lineAtTop(idx) else null)
            onViewportChanged?.invoke(shownZoom)
            reportAfterMoving()
            invalidate()
            return
        }
        val firstW = pageWidths.firstOrNull() ?: aspectRatio.pageWidth
        val firstH = pageHeights.firstOrNull() ?: aspectRatio.pageHeight
        val firstRatio = pages.firstOrNull()?.effectiveAspectRatio(aspectRatio.id) ?: aspectRatio
        val fitW = (freeWidth * 0.94f) / maxPageWidth.coerceAtLeast(firstW)
        zoom = if (firstRatio == AspectRatioOption.UNLIMITED) {
            fitW.coerceIn(0.85f, 1.35f)
        } else {
            minOf(fitW, (freeHeight * 0.92f) / firstH).coerceIn(0.55f, 1.35f)
        }
        val firstLeft = pageLefts.firstOrNull() ?: 0f
        panX = freeCenterX - (firstLeft + firstW * 0.5f) * zoom
        panY = effectiveTop + 18f
        clampPan()
        onViewportChanged?.invoke(shownZoom)
        updateVisiblePageReport()
        invalidate()
    }

    fun refitPageId(pageId: String) {
        val idx = pages.indexOfFirst { it.id == pageId }
        if (idx >= 0 && width > 0 && height > 0) {
            pendingRefitPageId = null
            refitPage(idx)
        } else {
            pendingRefitPageId = pageId
        }
    }

    /** Refits zoom/pan onto the given page WITHOUT ever jumping back to Page 1. */
    fun refitPage(index: Int) {
        if (pages.isEmpty() || width <= 0 || height <= 0) return
        stopFling()
        val safeIdx = index.coerceIn(0, pages.lastIndex)
        if (fillsWidth) {
            showPageTop(safeIdx, times = 1f)
            return
        }
        val pW = pageWidths[safeIdx]
        val pH = pageHeights[safeIdx]
        val ratio = pages[safeIdx].effectiveAspectRatio(aspectRatio.id)
        val fitW = (freeWidth * 0.94f) / pW
        zoom = if (ratio == AspectRatioOption.UNLIMITED) {
            fitW.coerceIn(0.85f, 1.35f)
        } else {
            minOf(fitW, (freeHeight * 0.92f) / pH).coerceIn(MIN_ZOOM, 1.35f)
        }
        panX = freeCenterX - (pageLefts[safeIdx] + pW * 0.5f) * zoom
        panY = effectiveTop + 18f - pageTops[safeIdx] * zoom
        clampPan()
        lastReportedPageIdx = safeIdx
        onViewportChanged?.invoke(shownZoom)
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
        stopFling()
        places.clear()
        val safeIdx = index.coerceIn(0, pages.lastIndex)
        if (fillsWidth) {
            finishGlide()
            showPageTop(safeIdx, times = shownZoom)
            return
        }
        panX = freeCenterX - (pageLefts[safeIdx] + pageWidths[safeIdx] * 0.5f) * zoom
        panY = effectiveTop + 18f - pageTops[safeIdx] * zoom
        clampPan()
        lastReportedPageIdx = safeIdx
        onVisiblePageChanged?.invoke(safeIdx)
        invalidate()
    }

    fun stepZoom(deltaFactor: Float, animate: Boolean = false) {
        if (zoomLocked || width <= 0 || height <= 0) return
        stopFling()
        finishGlide()
        val spans = effectiveFillsWidth && pages.isNotEmpty()
        val read = pageBeingRead()
        if (spans) fitTo(read)
        val fromZoom = zoom
        val fromPanX = panX
        val fromPanY = panY
        var target = (zoom * deltaFactor).coerceIn(minZoom, maxZoom)
        if (effectiveFillsWidth && target < fullWidthZoom * FULL_WIDTH_SNAP) target = fullWidthZoom
        val cx = freeCenterX
        val cy = freeCenterY
        val docCx = (cx - panX) / fromZoom
        val docCy = (cy - panY) / fromZoom
        zoom = target
        panX = cx - docCx * zoom
        panY = cy - docCy * zoom
        clampPan()
        if (spans) keepReading(read)
        val toZoom = zoom
        val toPanX = panX
        val toPanY = panY
        if (!animate || (abs(toZoom - fromZoom) < 0.0005f && hypot(toPanX - fromPanX, toPanY - fromPanY) < 1f)) {
            onViewportChanged?.invoke(shownZoom)
            reportAfterMoving()
            invalidate()
            return
        }
        startGlide { t ->
            zoom = fromZoom + (toZoom - fromZoom) * t
            panX = fromPanX + (toPanX - fromPanX) * t
            panY = fromPanY + (toPanY - fromPanY) * t
            if (t >= 1f) reportAfterMoving()
            invalidate()
        }
    }

    private fun panBounds(): PanBounds {
        if (maximizedUnlimitedMode) {
            val span = 100_000f * zoom
            return PanBounds(-span, span, -span, span)
        }
        val scaledH = totalDocHeight * zoom
        val roomToAdd = roomForAddPage()
        val bottomPad = maxOf(freeHeight * 0.30f, roomToAdd)

        if (effectiveFillsWidth) {
            // Edge to edge. Every page can lie at the top, a short last one too. The first one can come out below the second bar.
            val i = fittedPageIdx.coerceIn(0, pageWidths.lastIndex.coerceAtLeast(0))
            val pageLeft = (pageLefts.getOrNull(i) ?: 0f) * zoom
            val pageWidth = (pageWidths.getOrNull(i) ?: aspectRatio.pageWidth) * zoom
            val leftmost = coveredLeft + freeWidth - pageLeft - pageWidth
            val minX = minOf(leftmost, coveredLeft - pageLeft)
            val maxX = coveredLeft - pageLeft
            val lastTop = (pageTops.lastOrNull() ?: 0f) * zoom
            val minY = minOf(effectiveTop - lastTop, height - scaledH - bottomPad)
            val maxY = coveredTop + coveredCorners
            return PanBounds(minX, maxX, minY, maxY)
        }

        val scaledW = maxPageWidth * zoom
        val minX: Float
        val maxX: Float
        if (scaledW <= freeWidth) {
            val centered = coveredLeft + (freeWidth - scaledW) * 0.5f
            minX = centered
            maxX = centered
        } else {
            val pad = minOf(freeWidth * 0.08f, scaledW - freeWidth)
            minX = coveredLeft + freeWidth - scaledW - pad
            maxX = coveredLeft + pad
        }

        val minY: Float
        val maxY: Float
        if (scaledH <= freeHeight) {
            val centered = effectiveTop + ((freeHeight - scaledH) * 0.5f).coerceAtLeast(TOP_PAD)
            // A page that just fits hides the + below it. Then it can be pushed up as far as that needs.
            minY = if (roomToAdd > 0f) minOf(centered, height - scaledH - roomToAdd) else centered
            maxY = centered
        } else {
            minY = height - scaledH - bottomPad
            maxY = effectiveTop + TOP_PAD
        }
        return PanBounds(minX, maxX, minY, maxY)
    }

    private fun clampPan() {
        val b = panBounds()
        panX = panX.coerceIn(b.minX, b.maxX)
        panY = panY.coerceIn(b.minY, b.maxY)
    }

    private fun clampPanSoftDuringPinch() {
        val b = panBounds()
        val slackX = freeWidth * 0.42f
        val slackY = freeHeight * 0.35f
        panX = panX.coerceIn(b.minX - slackX, b.maxX + slackX)
        panY = panY.coerceIn(b.minY - slackY, b.maxY + slackY)
    }

    private fun settlePinchBounds() {
        if (maximizedUnlimitedMode || pages.isEmpty()) return
        if (effectiveFillsWidth) {
            settleFullWidth()
            return
        }
        val b = panBounds()
        val fromX = panX
        val fromY = panY
        val toX = panX.coerceIn(b.minX, b.maxX)
        val toY = panY.coerceIn(b.minY, b.maxY)
        if (hypot(toX - fromX, toY - fromY) < 1f) {
            panX = toX
            panY = toY
            invalidate()
            return
        }
        startGlide { t ->
            panX = fromX + (toX - fromX) * t
            panY = fromY + (toY - fromY) * t
            updateVisiblePageReport()
            invalidate()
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

    /** How many page units long one dp of the screen is. */
    private val unitsPerDp: Float get() = resources.displayMetrics.density / zoom

    /** The part of the paper on the screen where the ends of [ruler] can be reached. */
    private fun rulerArea(ruler: RulerState): FloatRect {
        // The ends of an upright ruler stay clear of the second bar and of where one swipes up to leave the app.
        // One that lies flat may be beside them.
        val isUpright = abs(sin(ruler.angleDeg * PI / 180.0)) > 0.5
        val top = if (isUpright) coveredTop + coveredCorners else effectiveTop
        val swipesUp = if (isUpright) {
            ViewCompat.getRootWindowInsets(this)?.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures())?.bottom ?: 0
        } else {
            0
        }
        val right = (width - coveredRight).coerceAtLeast(coveredLeft + 1f)
        val bottom = (height - swipesUp).toFloat().coerceAtLeast(top + 1f)
        return FloatRect(toDocX(coveredLeft), toDocY(top), toDocX(right), toDocY(bottom))
    }

    /** [ruler] as it comes when it is switched on: in the middle of what is on the screen. */
    fun switchedOn(ruler: RulerState): RulerState =
        if (width > 0 && height > 0) RulerGeometry.switchedOn(ruler, rulerArea(ruler), unitsPerDp) else ruler.copy(visible = true)

    /** Swiping in from the side of the screen means "back". Not where an end of the ruler waits to be pulled, or a line begins along it. */
    private fun reserveRulerEnds() {
        val ruler = rulerState
        if (!ruler.visible && rulerEndAreas.isEmpty()) {
            lastReservedRuler = ruler
            return
        }
        if (ruler == lastReservedRuler &&
            zoom == lastReservedZoom &&
            panX == lastReservedPanX &&
            panY == lastReservedPanY &&
            width == lastReservedW &&
            height == lastReservedH
        ) {
            return
        }
        lastReservedRuler = ruler
        lastReservedZoom = zoom
        lastReservedPanX = panX
        lastReservedPanY = panY
        lastReservedW = width
        lastReservedH = height
        val density = resources.displayMetrics.density
        val grips = if (ruler.visible) RulerGeometry.grips(ruler, rulerArea(ruler), unitsPerDp) else null
        val areas = if (grips == null) emptyList() else floatArrayOf(-1f, 1f).toList().mapNotNull { side ->
            val end = grips.end(side) ?: return@mapNotNull null
            val (x, y) = RulerGeometry.toPage(ruler, end - side * grips.endWidth * 0.5f, 0f)
            // Android leaves an app 200 dp of each side at most.
            val reach = maxOf(grips.endWidth * zoom + 8f * density, minOf((ruler.halfThickness + RulerGeometry.SNAP_TOLERANCE) * zoom, 98f * density))
            val middleX = x * zoom + panX
            val middleY = y * zoom + panY
            Rect((middleX - reach).toInt(), (middleY - reach).toInt(), (middleX + reach).toInt(), (middleY + reach).toInt())
        }
        if (areas == rulerEndAreas) return
        rulerEndAreas = areas
        ViewCompat.setSystemGestureExclusionRects(this, areas)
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

    private val isPenHovering: Boolean
        get() = lastStylusHoverMs > 0L && (SystemClock.uptimeMillis() - lastStylusHoverMs) in 0L until HOVER_STALE_MS

    private fun inStylusGraceWindow(): Boolean = isPenHovering || inStylusLiftGrace()

    /** A short guard for the controls that a resting hand may also touch, such as the + below the last page. */
    private fun inStylusHandGrace(): Boolean {
        val now = SystemClock.uptimeMillis()
        return lastStylusActivityMs > 0L && (now - lastStylusActivityMs) in 0L until STYLUS_GRACE_MS
    }

    /** Whether a touch at ([x], [y]) can come from the hand that holds the pen. With the other hand one reaches further away. */
    private fun isByWritingHand(x: Float, y: Float): Boolean =
        inStylusHandGrace() || isPenHovering && hypot(x - hoverX, y - hoverY) < WRITING_HAND_DP * resources.displayMetrics.density

    /** Mi Canvas keeps fingers out of the page for a moment after the pen: a palm lands in that gap. */
    private fun inStylusLiftGrace(): Boolean {
        val now = SystemClock.uptimeMillis()
        return lastStylusActivityMs > 0L && (now - lastStylusActivityMs) in 0L until STYLUS_PALM_GUARD_MS
    }

    /**
     * A hand that rests on the glass before the pen can start a slow one-finger pan by a few pixels.
     * Once the pen arrives that was clearly not a scroll: put the page back where it was and keep the
     * rest of this touch sequence away from the viewport. A real swipe travels further than this long
     * before a pen would join it, so its motion is left alone.
     *
     * A resting palm may stay on the glass for an arbitrary time before the pen lands, so elapsed
     * time is not evidence of a scroll. The small-distance check is what separates the two.
     */
    private fun undoRestingFingerPan(): Boolean {
        if (gestureMode != GestureMode.SINGLE_FINGER_PAN || !singlePanActivated) return false
        if (singlePanMaxTravel > HAND_REVERT_MAX_DP * resources.displayMetrics.density) return false
        revertPalmNavigation()
        return true
    }

    /**
     * Puts the viewport back where it was before a contact that turned out to be a resting hand
     * began moving it. A one-finger pan and a two-finger scroll/pinch keep their own starting
     * snapshots, so this is safe for either; the rest of the touch sequence stays ignored until
     * every pointer has lifted (also enforced by [stylusOwnsTouchSequence]).
     */
    private fun revertPalmNavigation() {
        val twoFinger = gestureMode == GestureMode.TWO_FINGER_NAV
        val moved = if (twoFinger) navMoved || navPinchActivated else singlePanActivated
        val startX = if (twoFinger) navStartPanX else singlePanStartPanX
        val startY = if (twoFinger) navStartPanY else singlePanStartPanY
        val startZoom = if (twoFinger) navStartZoom else singlePanStartZoom
        releaseVelocityTracker()
        wasFlingingAtDown = false
        singlePanPointerId = MotionEvent.INVALID_POINTER_ID
        singlePanActivated = false
        resetTwoFingerNav()
        if (moved) {
            panX = startX
            panY = startY
            zoom = startZoom
            clampPan()
            onViewportChanged?.invoke(shownZoom)
            updateVisiblePageReport()
        }
        gestureMode = GestureMode.IGNORED_PALM
        invalidate()
    }

    /**
     * Finds two non-palm finger pointers when no stylus/mouse pointer is touching.
     * Lets two-finger scrolling work reliably on lock even while the Focus Pen hovers nearby or a palm rests on the edge.
     */
    private fun findTwoNavFingers(event: MotionEvent): Pair<Int, Int>? {
        var first = -1
        var second = -1
        for (i in 0 until event.pointerCount) {
            val tool = event.getToolType(i)
            if (isStylusOrMouse(tool)) return null
            if (tool == MotionEvent.TOOL_TYPE_FINGER && !isPalmLikeFinger(event, i)) {
                if (first < 0) first = i
                else if (second < 0) second = i
                else return null
            }
        }
        return if (first >= 0 && second >= 0) first to second else null
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (isStylusToolType(event.getToolType(0))) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    val now = SystemClock.uptimeMillis()
                    lastStylusHoverMs = now
                    hoverX = event.x
                    hoverY = event.y
                    // A hand that came down just before the pen hovered in was not scrolling.
                    undoRestingFingerPan()
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    lastStylusHoverMs = 0L
                }
            }
        }
        return super.onHoverEvent(event)
    }

    private fun reportPageBehindBar() {
        if (maximizedUnlimitedMode && pages.isNotEmpty()) {
            if (pageBehindBar != 0) {
                pageBehindBar = 0
                post { onPageBehindBar?.invoke(0) }
            }
            return
        }
        val middle = toDocY(height - 24f * resources.displayMetrics.density)
        val here = if (effectiveFillsWidth) pages.indices.firstOrNull { middle >= pageTops[it] && middle <= pageTops[it] + pageHeights[it] } else null
        if (here == pageBehindBar) return
        pageBehindBar = here
        post { onPageBehindBar?.invoke(pageBehindBar) }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        reportPageBehindBar()
        reserveRulerEnds()
        inlineExpandButtons.clear()
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())

        if (maximizedUnlimitedMode && pages.isNotEmpty()) {
            val page = pages[0]
            val paperColor = PaperColor.fromId(page.paperColor)
            val template = PaperTemplate.fromId(page.paperTemplate)
            val onBlack = paperColor == PaperColor.BLACK
            val mark = if (onBlack) MARK_ON_BLACK else MARK
            val isSelPage = page.id == selectionPageId
            val isRecPage = page.id == recognizingPageId
            val activeGroupId = if (isSelPage) selectedGroupId else null
            val isMultiSelection = isSelPage && activeGroupId == null &&
                (selectedStrokeIds.size + allSelectedTextIds.size + allSelectedShapeIds.size) > 1
            val hasWorkingErase = workingEraseContent != null

            canvas.save()
            canvas.translate(panX, panY)
            canvas.scale(zoom, zoom)

            val visLeft = -panX / zoom - 80f
            val visTop = -panY / zoom - 80f
            val visRight = (width - panX) / zoom + 80f
            val visBottom = (height - panY) / zoom + 80f
            val activeContent = if (hasWorkingErase) workingEraseContent!! else page.content
            val selStrokes = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedStrokeIds else emptySet()
            val selTextSingle = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedTextId else null
            val selShapeSingle = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedShapeId else null
            val selTexts = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedTextIds else emptySet()
            val selShapes = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedShapeIds else emptySet()
            PageRenderer.drawUnlimitedBackground(canvas, visLeft, visTop, visRight, visBottom, template, paperColor)
            val canUseUnlimCache = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                canvas.isHardwareAccelerated &&
                !hasWorkingErase &&
                selStrokes.isEmpty() &&
                selShapes.isEmpty() &&
                selShapeSingle == null &&
                (liveStroke == null || liveStroke!!.tool != EditorTool.HIGHLIGHTER.name)
            if (canUseUnlimCache && pageRenderNodeCache != null) {
                val slot = pageRenderNodeCache.syncAndDrawDry(
                    canvas = canvas,
                    page = page,
                    pW = 1000f,
                    pH = 1000f,
                    template = template,
                    paperColor = paperColor,
                    drawBackground = false,
                    drawBoundary = false,
                    inkBitmapEnabled = false,
                )
                if (liveStroke != null) {
                    drawActiveWetStroke(canvas, liveStroke!!, darkPaper = onBlack)
                }
                if (selTextSingle == null && selTexts.isEmpty()) {
                    pageRenderNodeCache.syncAndDrawText(context, canvas, slot, page, paperColor, 1000f, 1000f)
                    PageRenderer.drawTransientOverlays(
                        context = context,
                        canvas = canvas,
                        content = activeContent,
                        darkPaper = onBlack,
                        askedTextId = askedTextId,
                        recognizingBoxes = if (isRecPage) recognizingBoxes else emptyList(),
                        recognizingPulse = pulsePhase,
                        lassoPath = lassoPath,
                    )
                } else {
                    PageRenderer.renderTextAndOverlays(
                        context = context,
                        canvas = canvas,
                        content = activeContent,
                        paperColor = paperColor,
                        selectedTextId = selTextSingle,
                        selectedTextIds = selTexts,
                        recognizingBoxes = if (isRecPage) recognizingBoxes else emptyList(),
                        recognizingPulse = pulsePhase,
                        askedTextId = askedTextId,
                        lassoPath = lassoPath,
                        visibleTop = visTop,
                        visibleBottom = visBottom,
                    )
                }
            } else {
                PageRenderer.renderDryLayers(
                    canvas = canvas,
                    pageWidth = visRight,
                    pageHeight = visBottom,
                    template = template,
                    paperColor = paperColor,
                    content = activeContent,
                    liveHighlighterStroke = liveStroke?.takeIf { it.tool == EditorTool.HIGHLIGHTER.name },
                    selectedStrokeIds = selStrokes,
                    selectedShapeId = selShapeSingle,
                    selectedShapeIds = selShapes,
                    drawPaperBoundary = false,
                    drawPaperBackground = false,
                    visibleTop = visTop,
                    visibleBottom = visBottom,
                )
                if (liveStroke != null && liveStroke!!.tool != EditorTool.HIGHLIGHTER.name) {
                    if (canvas.isHardwareAccelerated) {
                        drawActiveWetStroke(canvas, liveStroke!!, darkPaper = onBlack)
                    } else {
                        PageRenderer.drawStroke(canvas, liveStroke!!, selected = false, darkPaper = onBlack, cacheable = false)
                    }
                }
                PageRenderer.renderTextAndOverlays(
                    context = context,
                    canvas = canvas,
                    content = activeContent,
                    paperColor = paperColor,
                    selectedTextId = selTextSingle,
                    selectedTextIds = selTexts,
                    recognizingBoxes = if (isRecPage) recognizingBoxes else emptyList(),
                    recognizingPulse = pulsePhase,
                    askedTextId = askedTextId,
                    lassoPath = lassoPath,
                    visibleTop = visTop,
                    visibleBottom = visBottom,
                )
            }
            val unionSelBox = if (activeGroupId != null || isMultiSelection) selectionUnionBox(page) else null
            if (unionSelBox != null) {
                val b = unionSelBox.expand(MANY_PAD)
                val groupFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mark; alpha = 22; style = Paint.Style.FILL }
                val groupBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = mark; style = Paint.Style.STROKE; strokeWidth = 2.6f
                    pathEffect = DashPathEffect(floatArrayOf(10f, 7f), 0f)
                }
                canvas.drawRoundRect(RectF(b.left, b.top, b.right, b.bottom), 14f, 14f, groupFill)
                canvas.drawRoundRect(RectF(b.left, b.top, b.right, b.bottom), 14f, 14f, groupBorder)
            }
            if (isSelPage && connectingFromShapeId == null) {
                val textCorner = textHandle(page)?.let { listOf(it) }
                (textCorner ?: singleHandleShape(page)?.let(::handlesOf))?.let { drawHandles(canvas, it, mark) }
            }
            val drawKind = drawingShapeKind
            if (isDrawingShapeLive && drawKind != null) {
                val preview = buildPreviewShape(drawKind, liveShapeStartX, liveShapeStartY, liveShapeEndX, liveShapeEndY)
                PageRenderer.drawShape(canvas, preview, selected = false)
            }
            if (isDrawingBeautifyBoxLive && selectingBeautifyBox) {
                drawLiveBeautifyBoxOverlay(canvas, mark)
            }
            if (!eraserCursorX.isNaN() && !eraserCursorY.isNaN() && activeStylusTool == EditorTool.ERASER) {
                val erR = maxOf(6f, strokeWidth * 0.85f)
                reusableEraserFillPaint.color = if (onBlack) 0x26F3EAD7 else 0x222B2420
                reusableEraserRingPaint.color = if (onBlack) 0xCCF3EAD7.toInt() else 0xBB2B2420.toInt()
                reusableEraserRingPaint.strokeWidth = (2.2f / zoom.coerceIn(0.75f, 1.8f)).coerceIn(1.5f, 3.2f)
                canvas.drawCircle(eraserCursorX, eraserCursorY, erR, reusableEraserFillPaint)
                canvas.drawCircle(eraserCursorX, eraserCursorY, erR, reusableEraserRingPaint)
            }
            if (rulerState.visible) {
                drawRulerOverlay(canvas, rulerState, activeRulerEdge)
            }
            canvas.restore()
            canvas.restore()
            return
        }

        bgPaint.color = canvasSurroundColor
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val lockedHeaderBottom = if (zoomLocked) coveredTop + coveredCorners else 0f
        if (lockedHeaderBottom > 0f) {
            canvas.clipRect(0f, lockedHeaderBottom, width.toFloat(), height.toFloat())
        }

        canvas.save()
        canvas.translate(panX, panY)
        canvas.scale(zoom, zoom)

        val visibleTopDoc = (lockedHeaderBottom - panY) / zoom - 120f
        val visibleBottomDoc = (height - panY) / zoom + 120f
        // 1x is already sharper than the fit-to-page view. When zoomed in, redraw the bitmap at
        // 1.5x / 2x after the pinch has settled so ink stays crisp without hitching the pinch.
        val inkBitmapScale = when {
            zoom <= 1.15f -> 1f
            zoom <= 1.8f -> 1.5f
            else -> 2f
        }
        val allowInkRescale = gestureMode == GestureMode.NONE && glide == null

        for (i in pages.indices) {
            val left = pageLefts[i]
            val top = pageTops[i]
            val pW = pageWidths[i]
            val pH = pageHeights[i]
            if (top + pH < visibleTopDoc || top > visibleBottomDoc) continue

            val page = pages[i]
            val paperColor = PaperColor.fromId(page.paperColor)
            val template = PaperTemplate.fromId(page.paperTemplate)
            val onBlack = paperColor == PaperColor.BLACK
            val mark = if (onBlack) MARK_ON_BLACK else MARK
            val isLivePage = liveStroke != null && i == activeGesturePageIdx
            val isLassoPage = lassoPath != null && i == activeGesturePageIdx
            val isSelPage = page.id == selectionPageId
            val isRecPage = page.id == recognizingPageId
            val activeGroupId = if (isSelPage) selectedGroupId else null
            val isMultiSelection = isSelPage && activeGroupId == null &&
                (selectedStrokeIds.size + allSelectedTextIds.size + allSelectedShapeIds.size) > 1
            val hasWorkingErase = i == activeGesturePageIdx && workingEraseContent != null

            canvas.save()
            canvas.translate(left, top)
            val activeContent = if (hasWorkingErase) workingEraseContent!! else page.content
            val selStrokes = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedStrokeIds else emptySet()
            val selTextSingle = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedTextId else null
            val selShapeSingle = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedShapeId else null
            val selTexts = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedTextIds else emptySet()
            val selShapes = if (isSelPage && activeGroupId == null && !isMultiSelection) selectedShapeIds else emptySet()
            val liveForPage = if (isLivePage) liveStroke else null
            if (page.isUnlimitedCanvas) {
                val vp = PageRenderer.unlimitedInlineViewport(context, activeContent, pW, pH)
                val vpScale = pW / vp.width.coerceAtLeast(1f)
                canvas.save()
                canvas.clipRect(0f, 0f, pW, pH)
                canvas.scale(vpScale, vpScale)
                canvas.translate(-vp.left, -vp.top)
                PageRenderer.drawUnlimitedBackground(canvas, vp.left, vp.top, vp.right, vp.bottom, template, paperColor)
                PageRenderer.renderDryLayers(
                    canvas = canvas,
                    pageWidth = vp.width,
                    pageHeight = vp.height,
                    template = template,
                    paperColor = paperColor,
                    content = activeContent,
                    liveHighlighterStroke = liveForPage?.takeIf { it.tool == EditorTool.HIGHLIGHTER.name },
                    selectedStrokeIds = selStrokes,
                    selectedShapeId = selShapeSingle,
                    selectedShapeIds = selShapes,
                    drawPaperBoundary = false,
                    drawPaperBackground = false,
                    visibleTop = vp.top - 120f,
                    visibleBottom = vp.bottom + 120f,
                )
                if (liveForPage != null && liveForPage.tool != EditorTool.HIGHLIGHTER.name) {
                    if (canvas.isHardwareAccelerated) {
                        drawActiveWetStroke(canvas, liveForPage, darkPaper = onBlack)
                    } else {
                        PageRenderer.drawStroke(canvas, liveForPage, selected = false, darkPaper = onBlack, cacheable = false)
                    }
                }
                PageRenderer.renderTextAndOverlays(
                    context = context,
                    canvas = canvas,
                    content = activeContent,
                    paperColor = paperColor,
                    selectedTextId = selTextSingle,
                    selectedTextIds = selTexts,
                    recognizingBoxes = if (isRecPage) recognizingBoxes else emptyList(),
                    recognizingPulse = pulsePhase,
                    askedTextId = askedTextId,
                    lassoPath = if (isLassoPage) lassoPath else null,
                    visibleTop = vp.top - 120f,
                    visibleBottom = vp.bottom + 120f,
                )
                canvas.restore()
                if (!effectiveFillsWidth) {
                    canvas.drawRect(0f, 0f, pW, pH, PageRenderer.edgePaint(paperColor))
                }
                recordInlineExpandButton(page.id, left, top, pW, pH, lockedHeaderBottom)
            } else {
                val canUseDryCache = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    canvas.isHardwareAccelerated &&
                    !hasWorkingErase &&
                    selStrokes.isEmpty() &&
                    selShapes.isEmpty() &&
                    selShapeSingle == null
                if (canUseDryCache && pageRenderNodeCache != null) {
                    val slot = pageRenderNodeCache.syncAndDrawDry(
                        canvas = canvas,
                        page = page,
                        pW = pW,
                        pH = pH,
                        template = template,
                        paperColor = paperColor,
                        drawBackground = true,
                        drawBoundary = !effectiveFillsWidth,
                        inkBitmapScale = inkBitmapScale,
                        allowInkRescale = allowInkRescale,
                        liveHighlighter = liveForPage?.takeIf { it.tool == EditorTool.HIGHLIGHTER.name },
                    )
                    if (liveForPage != null && liveForPage.tool != EditorTool.HIGHLIGHTER.name) {
                        drawActiveWetStroke(canvas, liveForPage, darkPaper = onBlack)
                    }
                    if (selTextSingle == null && selTexts.isEmpty()) {
                        pageRenderNodeCache.syncAndDrawText(context, canvas, slot, page, paperColor, pW, pH)
                        PageRenderer.drawTransientOverlays(
                            context = context,
                            canvas = canvas,
                            content = activeContent,
                            darkPaper = onBlack,
                            askedTextId = askedTextId,
                            recognizingBoxes = if (isRecPage) recognizingBoxes else emptyList(),
                            recognizingPulse = pulsePhase,
                            lassoPath = if (isLassoPage) lassoPath else null,
                        )
                    } else {
                        PageRenderer.renderTextAndOverlays(
                            context = context,
                            canvas = canvas,
                            content = activeContent,
                            paperColor = paperColor,
                            selectedTextId = selTextSingle,
                            selectedTextIds = selTexts,
                            recognizingBoxes = if (isRecPage) recognizingBoxes else emptyList(),
                            recognizingPulse = pulsePhase,
                            askedTextId = askedTextId,
                            lassoPath = if (isLassoPage) lassoPath else null,
                            visibleTop = visibleTopDoc - top,
                            visibleBottom = visibleBottomDoc - top,
                        )
                    }
                } else {
                    PageRenderer.renderDryLayers(
                        canvas = canvas,
                        pageWidth = pW,
                        pageHeight = pH,
                        template = template,
                        paperColor = paperColor,
                        content = activeContent,
                        liveHighlighterStroke = liveForPage?.takeIf { it.tool == EditorTool.HIGHLIGHTER.name },
                        selectedStrokeIds = selStrokes,
                        selectedShapeId = selShapeSingle,
                        selectedShapeIds = selShapes,
                        drawPaperBoundary = !effectiveFillsWidth,
                        visibleTop = visibleTopDoc - top,
                        visibleBottom = visibleBottomDoc - top,
                    )
                    if (liveForPage != null && liveForPage.tool != EditorTool.HIGHLIGHTER.name) {
                        if (canvas.isHardwareAccelerated) {
                            drawActiveWetStroke(canvas, liveForPage, darkPaper = onBlack)
                        } else {
                            PageRenderer.drawStroke(canvas, liveForPage, selected = false, darkPaper = onBlack, cacheable = false)
                        }
                    }
                    PageRenderer.renderTextAndOverlays(
                        context = context,
                        canvas = canvas,
                        content = activeContent,
                        paperColor = paperColor,
                        selectedTextId = selTextSingle,
                        selectedTextIds = selTexts,
                        recognizingBoxes = if (isRecPage) recognizingBoxes else emptyList(),
                        recognizingPulse = pulsePhase,
                        askedTextId = askedTextId,
                        lassoPath = if (isLassoPage) lassoPath else null,
                        visibleTop = visibleTopDoc - top,
                        visibleBottom = visibleBottomDoc - top,
                    )
                }
            }
            // Pages that run from edge to edge only have an upper and a lower end
            if (effectiveFillsWidth) {
                val end = if (onBlack) edgePaintDark else edgePaintLight
                canvas.drawLine(0f, 0f, pW, 0f, end)
                canvas.drawLine(0f, pH, pW, pH, end)
            }
            // Unified dashed bounding box for an attached word+shape component OR multi-item lasso!
            val unionSelBox = if (activeGroupId != null || isMultiSelection) selectionUnionBox(page) else null
            if (unionSelBox != null) {
                val b = unionSelBox.expand(MANY_PAD)
                val groupFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = mark
                    alpha = 22
                    style = Paint.Style.FILL
                }
                val groupBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = mark
                    style = Paint.Style.STROKE
                    strokeWidth = 2.6f
                    pathEffect = DashPathEffect(floatArrayOf(10f, 7f), 0f)
                }
                canvas.drawRoundRect(RectF(b.left, b.top, b.right, b.bottom), 14f, 14f, groupFill)
                canvas.drawRoundRect(RectF(b.left, b.top, b.right, b.bottom), 14f, 14f, groupBorder)
            }
            // Handles to drag: the corners of a box, the ends of a line, or the corner of the selected text
            if (isSelPage && connectingFromShapeId == null) {
                val textCorner = textHandle(page)?.let { listOf(it) }
                (textCorner ?: singleHandleShape(page)?.let(::handlesOf))?.let { drawHandles(canvas, it, mark) }
            }
            // Live freehand shape preview while dragging a new shape onto this page
            val drawKind = drawingShapeKind
            if (isDrawingShapeLive && drawKind != null && i == activeGesturePageIdx) {
                val preview = buildPreviewShape(drawKind, liveShapeStartX, liveShapeStartY, liveShapeEndX, liveShapeEndY)
                if (drawKind == ShapeKind.ARROW) {
                    val startTarget = DiagramLogic.findShapeAtPoint(page.content.shapes, liveShapeStartX, liveShapeStartY, pad = 44f)
                    val endTarget = DiagramLogic.findShapeAtPoint(page.content.shapes, liveShapeEndX, liveShapeEndY, pad = 44f, excludeId = startTarget?.id)
                    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = mark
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
            // Live rectangle selection box when dragging "Draw box to beautify"
            if (isDrawingBeautifyBoxLive && selectingBeautifyBox && i == activeGesturePageIdx) {
                drawLiveBeautifyBoxOverlay(canvas, mark)
            }
            // Translucent circular eraser brush cursor showing exact cut diameter
            if (!eraserCursorX.isNaN() && !eraserCursorY.isNaN() && i == activeGesturePageIdx && activeStylusTool == EditorTool.ERASER) {
                val erR = maxOf(6f, strokeWidth * 0.85f)
                val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (onBlack) 0x26F3EAD7 else 0x222B2420
                    style = Paint.Style.FILL
                }
                val ringP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (onBlack) 0xCCF3EAD7.toInt() else 0xBB2B2420.toInt()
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
                    color = if (onBlack) CHALK else INK
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                    pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
                }
                val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = mark
                    style = Paint.Style.FILL
                }
                val dotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = PAPER
                    style = Paint.Style.STROKE
                    strokeWidth = 2.2f
                }
                val targetHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = mark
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
            // The page number in the gap below each page. The bars would cut it off, so it fades before it gets there.
            if (pages.size > 1) {
                val free = panY + (top + pH) * zoom - coveredTop - coveredCorners
                pageNumberPaint.color = if (surroundIsLight) PAGE_NUMBER else PAGE_NUMBER_AT_NIGHT
                pageNumberPaint.alpha = (255f * (1f + free / (8f * resources.displayMetrics.density))).coerceIn(0f, 255f).toInt()
                pageNumberPaint.textSize = (pageNumberSize / zoom).coerceIn(18f, 26f)
                pageNumberPaint.typeface = numberFont
                canvas.drawText(
                    NotebookChapters.canvasPageLabel(page, i + 1),
                    pW - 10f,
                    pH + PAGE_GAP * 0.5f + 0.36f * pageNumberPaint.textSize,
                    pageNumberPaint,
                )
            }
            canvas.restore()
        }

        addPageButton()?.let { button ->
            canvas.save()
            canvas.scale(1f / zoom, 1f / zoom)
            canvas.translate(-panX, -panY)
            drawAddPageButton(canvas, button)
            canvas.restore()
        }

        // Interactive Mi Canvas Ruler straightedge overlay (drawn in doc space so it tracks zoom/pan!)
        if (rulerState.visible) {
            drawRulerOverlay(canvas, rulerState, activeRulerEdge)
        }

        canvas.restore()
        drawInlineExpandButtons(canvas)
        if (lockedHeaderBottom > 0f && panY < lockedHeaderBottom - 0.5f) {
            val headerRule = if (surroundIsLight) edgePaintLight else edgePaintDark
            canvas.drawLine(coveredLeft, lockedHeaderBottom, width - coveredRight, lockedHeaderBottom, headerRule)
        }
        canvas.restore()
    }

    private fun drawLiveBeautifyBoxOverlay(canvas: Canvas, mark: Int) {
        val bLeft = minOf(liveBeautifyStartX, liveBeautifyEndX)
        val bTop = minOf(liveBeautifyStartY, liveBeautifyEndY)
        val bRight = maxOf(liveBeautifyStartX, liveBeautifyEndX)
        val bBottom = maxOf(liveBeautifyStartY, liveBeautifyEndY)
        val boxRect = RectF(bLeft, bTop, bRight, bBottom)
        val strokeScale = (1f / zoom.coerceIn(0.75f, 1.8f))
        val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mark
            alpha = 26
            style = Paint.Style.FILL
        }
        val boxDash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mark
            style = Paint.Style.STROKE
            strokeWidth = (2.6f * strokeScale).coerceIn(1.8f, 3.6f)
            pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
        }
        canvas.drawRoundRect(boxRect, 12f, 12f, boxFill)
        canvas.drawRoundRect(boxRect, 12f, 12f, boxDash)
        val bw = bRight - bLeft
        val bh = bBottom - bTop
        if (bw >= 24f && bh >= 24f) {
            val arm = minOf(18f, bw * 0.25f, bh * 0.25f)
            val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mark
                style = Paint.Style.STROKE
                strokeWidth = (3.8f * strokeScale).coerceIn(2.4f, 4.8f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val cornersPath = Path().apply {
                moveTo(bLeft, bTop + arm); lineTo(bLeft, bTop); lineTo(bLeft + arm, bTop)
                moveTo(bRight - arm, bTop); lineTo(bRight, bTop); lineTo(bRight, bTop + arm)
                moveTo(bLeft, bBottom - arm); lineTo(bLeft, bBottom); lineTo(bLeft + arm, bBottom)
                moveTo(bRight - arm, bBottom); lineTo(bRight, bBottom); lineTo(bRight, bBottom - arm)
            }
            canvas.drawPath(cornersPath, cornerPaint)
        }
    }

    /** Places a crisp screen-space side-expand pill on the right edge of an inline Unlimited Canvas page card. */
    private fun recordInlineExpandButton(pageId: String, docLeft: Float, docTop: Float, pW: Float, pH: Float, headerBottom: Float) {
        val d = resources.displayMetrics.density
        val cardLeft = panX + docLeft * zoom
        val cardTop = panY + docTop * zoom
        val cardRight = panX + (docLeft + pW) * zoom
        val cardBottom = panY + (docTop + pH) * zoom
        val minTop = maxOf(headerBottom, coveredTop + coveredCorners) + 12f * d
        val btnH = 38f * d
        val btnW = minOf(238f * d, (cardRight - cardLeft - 24f * d).coerceAtLeast(136f * d))
        if (cardBottom < minTop + btnH + 8f * d || cardTop > height - btnH - 8f * d) return
        val rightEdge = minOf(cardRight - 12f * d, width - coveredRight - 12f * d)
        val leftEdge = (rightEdge - btnW).coerceAtLeast(coveredLeft + 12f * d)
        val topEdge = cardTop + 14f * d
        val clampedTop = topEdge.coerceIn(minTop, maxOf(minTop, minOf(cardBottom - btnH - 14f * d, height - btnH - 14f * d)))
        inlineExpandButtons += pageId to RectF(leftEdge, clampedTop, leftEdge + btnW, clampedTop + btnH)
    }

    /** How much room the + needs below the last page, or 0 where there is none. */
    private fun roomForAddPage(): Float {
        if (!canAddPageAtEnd || maximizedUnlimitedMode) return 0f
        return PAGE_GAP * zoom + (ADD_PAGE_ABOVE_DP + ADD_PAGE_SIZE_DP + ADD_PAGE_BELOW_DP) * resources.displayMetrics.density
    }

    /** Where the + below the last page is on the screen, or null while it is not there. Its size is the same at every zoom. */
    internal fun addPageButton(): RectF? {
        if (!canAddPageAtEnd || maximizedUnlimitedMode || pages.isEmpty() || pageTops.size != pages.size) return null
        val d = resources.displayMetrics.density
        val top = panY + (totalDocHeight + PAGE_GAP) * zoom + ADD_PAGE_ABOVE_DP * d
        val size = ADD_PAGE_SIZE_DP * d
        if (top > height || top + size < effectiveTop) return null
        // Below the middle of what can be seen of the page.
        val last = pages.lastIndex
        val from = maxOf(coveredLeft, panX + pageLefts[last] * zoom)
        val to = minOf(width - coveredRight, panX + (pageLefts[last] + pageWidths[last]) * zoom)
        val middle = if (to > from) (from + to) * 0.5f else freeCenterX
        return RectF(middle - size * 0.5f, top, middle + size * 0.5f, top + size)
    }

    private fun drawAddPageButton(canvas: Canvas, r: RectF) {
        val d = resources.displayMetrics.density
        val radius = r.width() * 0.5f - d
        val isPressed = addPagePress.isNotEmpty() && addPagePressCounts
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0x262B2420
        canvas.drawCircle(r.centerX() + 2f * d, r.centerY() + 3f * d, radius, paint)
        paint.color = when {
            surroundIsLight -> if (isPressed) PAPER_PRESSED else PAPER
            else -> if (isPressed) PAPER_AT_NIGHT_PRESSED else PAPER_AT_NIGHT
        }
        canvas.drawCircle(r.centerX(), r.centerY(), radius, paint)
        paint.color = if (surroundIsLight) INK else CHALK
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * d
        canvas.drawCircle(r.centerX(), r.centerY(), radius, paint)
        paint.strokeWidth = 2.4f * d
        paint.strokeCap = Paint.Cap.ROUND
        val arm = 8.5f * d
        canvas.drawLine(r.centerX() - arm, r.centerY(), r.centerX() + arm, r.centerY(), paint)
        canvas.drawLine(r.centerX(), r.centerY() - arm, r.centerX(), r.centerY() + arm, paint)
    }

    private fun drawInlineExpandButtons(canvas: Canvas) {
        if (inlineExpandButtons.isEmpty()) return
        val d = resources.displayMetrics.density
        val radius = 19f * d
        val shadowP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x262B2420; style = Paint.Style.FILL }
        val paperP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PAPER; style = Paint.Style.FILL }
        val borderP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; style = Paint.Style.STROKE; strokeWidth = 2f * d }
        val badgeFillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PAPER_PRESSED; style = Paint.Style.FILL }
        val badgeStrokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MARK
            style = Paint.Style.STROKE
            strokeWidth = 1.8f * d
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val textP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
            typeface = numberFont
            isFakeBoldText = true
        }
        for ((_, r) in inlineExpandButtons) {
            canvas.drawRoundRect(RectF(r.left + 2f * d, r.top + 3f * d, r.right + 2f * d, r.bottom + 3f * d), radius, radius, shadowP)
            canvas.drawRoundRect(r, radius, radius, paperP)
            canvas.drawRoundRect(r, radius, radius, borderP)

            val iconCx = r.right - 19f * d
            val iconCy = r.centerY()
            val badgeR = 13f * d
            canvas.drawCircle(iconCx, iconCy, badgeR, badgeFillP)
            canvas.drawCircle(iconCx, iconCy, badgeR, badgeStrokeP)
            val s = 5.5f * d
            val arm = 3.6f * d
            val expandPath = Path().apply {
                // Outward top-right arrow
                moveTo(iconCx + s - arm, iconCy - s)
                lineTo(iconCx + s, iconCy - s)
                lineTo(iconCx + s, iconCy - s + arm)
                moveTo(iconCx + s, iconCy - s)
                lineTo(iconCx + 1.2f * d, iconCy - 1.2f * d)
                // Outward bottom-left arrow
                moveTo(iconCx - s + arm, iconCy + s)
                lineTo(iconCx - s, iconCy + s)
                lineTo(iconCx - s, iconCy + s - arm)
                moveTo(iconCx - s, iconCy + s)
                lineTo(iconCx - 1.2f * d, iconCy + 1.2f * d)
            }
            canvas.drawPath(expandPath, badgeStrokeP)

            val label = if (r.width() >= 210f * d) "Unlimited · Maximize" else "Maximize"
            canvas.drawText(label, r.left + 13f * d, r.centerY() + 0.35f * textP.textSize, textP)
        }
    }

    private fun drawRulerOverlay(canvas: Canvas, r: RulerState, snapEdgeSign: Float) {
        val halfL = r.length * 0.5f
        val halfT = r.halfThickness
        canvas.save()
        canvas.translate(r.centerX, r.centerY)
        canvas.rotate(r.angleDeg)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x382B2420
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(-halfL + 4f, -halfT + 6f, halfL + 4f, halfT + 6f), 14f, 14f, shadowPaint)

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xEBEDE2CA.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(-halfL, -halfT, halfL, halfT), 14f, 14f, bodyPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(RectF(-halfL, -halfT, halfL, halfT), 14f, 14f, borderPaint)

        // The edge that the pen is held to
        if (snapEdgeSign != 0f) {
            val edgeY = snapEdgeSign * halfT
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = MARK_ON_BLACK
                style = Paint.Style.STROKE
                strokeWidth = 7f
            }
            canvas.drawLine(-halfL + 10f, edgeY, halfL - 10f, edgeY, glowPaint)
        }

        // Everything that is held or read has the same size at every zoom
        val dp = unitsPerDp
        val area = rulerArea(r)
        val grips = RulerGeometry.grips(r, area, dp)

        // Crisp ruler tick marks along both top & bottom edges
        val majorTick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            strokeWidth = 2f
        }
        val minorTick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xB32B2420.toInt()
            strokeWidth = 1.2f
        }
        // Only those near the screen: a ruler can be much longer than that
        val nearest = RulerGeometry.toLocal(r, toDocX(width * 0.5f), toDocY(height * 0.5f)).first
        val near = hypot(width.toFloat(), height.toFloat()) * 0.5f / zoom + halfT
        val firstTick = ceil((maxOf(-halfL + 12f, nearest - near) - r.scaleOrigin) / TICK).toInt()
        val lastTick = floor((minOf(halfL - 12f, nearest + near) - r.scaleOrigin) / TICK).toInt()
        val isDense = TICK < 1.6f * dp
        for (i in firstTick..lastTick) {
            if (isDense && i % 5 != 0) continue
            val x = r.scaleOrigin + i * TICK
            if (grips != null && isUnderEnd(grips, x, 5f * dp)) continue
            val len = when {
                i % 10 == 0 -> 20f
                i % 5 == 0 -> 13f
                else -> 8f
            }
            val p = if (i % 5 == 0) majorTick else minorTick
            canvas.drawLine(x, -halfT, x, -halfT + len, p)
            canvas.drawLine(x, halfT, x, halfT - len, p)
        }

        if (grips != null) drawRulerGrips(canvas, r, grips, RulerGeometry.reachesAcross(r, area, dp), dp)
        canvas.restore()
    }

    /** Whether a mark of the scale at [x] would peek out from under the handle at an end. */
    private fun isUnderEnd(grips: RulerGrips, x: Float, gap: Float): Boolean =
        grips.left.let { it != null && x > it - gap && x < it + grips.endWidth + gap } ||
            grips.right.let { it != null && x < it + gap && x > it - grips.endWidth - gap }

    /**
     * What the ruler is held by: a handle at either end (tap it for the whole screen, pull it to make the ruler longer or shorter),
     * a knob beside each to turn it, and its angle in between. [isLong] is whether a tap on an end makes it shorter now.
     */
    private fun drawRulerGrips(canvas: Canvas, r: RulerState, grips: RulerGrips, isLong: Boolean, dp: Float) {
        val halfT = r.halfThickness
        val knobRadius = RulerGeometry.knobRadius(r, dp)

        // Subtle center guide line
        val centerGuide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x332B2420
            strokeWidth = 1.2f
        }
        val lineFrom = grips.knob(-1f)?.let { it + knobRadius + 6f * dp } ?: grips.from
        val lineTo = grips.knob(1f)?.let { it - knobRadius - 6f * dp } ?: grips.to
        if (lineTo > lineFrom) canvas.drawLine(lineFrom, 0f, lineTo, 0f, centerGuide)

        val endFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MARK
            style = Paint.Style.FILL
        }
        val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PAPER
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val knobFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PAPER
            style = Paint.Style.FILL
        }
        val knobRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            style = Paint.Style.STROKE
            strokeWidth = knobRadius * 0.16f
        }
        val knobDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK }

        val halfH = RulerGeometry.endHalfHeight(r, dp)
        val gap = minOf(4f * dp, grips.endWidth * 0.14f)
        for (side in floatArrayOf(-1f, 1f)) {
            val end = grips.end(side) ?: continue
            val outer = end - side * gap
            val inner = end - side * grips.endWidth
            val box = RectF(minOf(outer, inner), -halfH, maxOf(outer, inner), halfH)
            val round = minOf(8f * dp, box.width() * 0.34f, halfH)
            canvas.drawRoundRect(box, round, round, endFill)

            // An arrow to the edge of the screen, or one back to the middle
            val u = minOf(dp, box.width() / 24f, halfH / 11f)
            arrow.strokeWidth = 2f * u
            val way = if (isLong) -side else side
            val x = box.centerX() - if (isLong) 0f else way * 1.5f * u
            canvas.drawPath(
                Path().apply {
                    moveTo(x - way * 5.5f * u, 0f)
                    lineTo(x + way * 5.5f * u, 0f)
                    moveTo(x + way * 1.5f * u, -4f * u)
                    lineTo(x + way * 5.5f * u, 0f)
                    lineTo(x + way * 1.5f * u, 4f * u)
                    if (!isLong) {
                        moveTo(x + way * 8.5f * u, -6f * u)
                        lineTo(x + way * 8.5f * u, 6f * u)
                    }
                },
                arrow,
            )

            val knob = grips.knob(side) ?: continue
            canvas.drawCircle(knob, 0f, knobRadius, knobFill)
            canvas.drawCircle(knob, 0f, knobRadius, knobRing)
            canvas.drawCircle(knob, 0f, knobRadius * 0.25f, knobDot)
        }

        // Live angle readout badge in the middle of what is on the screen (keeps text upright even if upside down)
        canvas.save()
        canvas.translate((grips.from + grips.to) * 0.5f, 0f)
        if (abs(r.angleDeg) > 90f) canvas.rotate(180f)
        val badgeH = minOf(10f * dp, halfT * 0.55f)
        val badgeW = badgeH * 2.25f
        val badgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            style = Paint.Style.STROKE
            strokeWidth = badgeH * 0.11f
        }
        val badge = RectF(-badgeW, -badgeH, badgeW, badgeH)
        canvas.drawRoundRect(badge, badgeH * 0.66f, badgeH * 0.66f, knobFill)
        canvas.drawRoundRect(badge, badgeH * 0.66f, badgeH * 0.66f, badgeBorder)
        val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            textSize = badgeH * 1.12f
            textAlign = Paint.Align.CENTER
            typeface = numberFont
            isFakeBoldText = true
        }
        canvas.drawText(RulerGeometry.formatAngle(r.angleDeg), 0f, badgeH * 0.4f, txtPaint)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val actionIndex = event.actionIndex

        if (action == MotionEvent.ACTION_DOWN) {
            stylusOwnsTouchSequence = false
            boostFrameRate()
        }
        var hasStylusPointer = false
        for (i in 0 until event.pointerCount) {
            if (isStylusToolType(event.getToolType(i))) {
                hasStylusPointer = true
                lastStylusActivityMs = SystemClock.uptimeMillis()
            }
        }
        if (hasStylusPointer) {
            stylusOwnsTouchSequence = true
            // A stylus sample is useless after the next vsync. Ask for it to be delivered as soon as
            // the digitizer has it; drawing still happens once per frame and predicts the short gap
            // with MotionEventPredictor instead of making the tip wait for the batched sample.
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                runCatching { requestUnbufferedDispatch(event) }
            }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            stylusOwnsTouchSequence = false
        }

        if (action == MotionEvent.ACTION_DOWN) {
            wasFlingingAtDown = !scroller.isFinished
            speedAtDown = if (wasFlingingAtDown) scroller.currVelocity else 0f
            stopFling()
            finishGlide()
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            stopFling()
            finishGlide()
        }
        if (action == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
            // A brand-new contact. Whatever is left of an earlier one is over, even if its UP got lost.
            dismissingPopoverGesture = false
            dropHeldTouch()
            dropWaitingFinger()
            if (holdsSomething) activePage()?.let { endLassoOrDrag(it) }
            // While any panel is open, touching the canvas only closes it: no ink, no panning, no zooming.
            if (isPopoverOpen) {
                dismissingPopoverGesture = true
                gestureMode = GestureMode.IGNORED_PALM
                tapGuardUntil = event.eventTime + CLOSE_TAP_MS
                onDismissPopovers?.invoke()
                return true
            }
            if (!maximizedUnlimitedMode && inlineExpandButtons.isNotEmpty()) {
                val slop = 6f * resources.displayMetrics.density
                val hit = inlineExpandButtons.firstOrNull { (_, r) ->
                    event.x in (r.left - slop)..(r.right + slop) && event.y in (r.top - slop)..(r.bottom + slop)
                }
                if (hit != null) {
                    pressedExpandPageId = hit.first
                    gestureMode = GestureMode.IGNORED_PALM
                    return true
                }
            }
            pressedExpandPageId = null
            dropAddPagePress()
            if (isOnAddPageButton(event)) {
                addPagePress += MotionEvent.obtain(event)
                addPagePressCounts = true
                invalidate()
                return true
            }
        }
        if (addPagePress.isNotEmpty()) return continueAddPagePress(event)
        if (pressedExpandPageId != null) {
            val targetId = pressedExpandPageId!!
            if (action == MotionEvent.ACTION_UP) {
                pressedExpandPageId = null
                gestureMode = GestureMode.NONE
                val slop = 18f * resources.displayMetrics.density
                val hit = inlineExpandButtons.firstOrNull { (id, r) ->
                    id == targetId && event.x in (r.left - slop)..(r.right + slop) && event.y in (r.top - slop)..(r.bottom + slop)
                }
                if (hit != null) {
                    onMaximizeUnlimitedCanvas?.invoke(targetId)
                }
            } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
                pressedExpandPageId = null
            }
            return true
        }
        if (heldTouch.isNotEmpty()) return continueHeldTouch(event)
        if (mayBelongToClosingTap(event)) {
            heldPointerId = event.getPointerId(actionIndex)
            heldStartX = event.getX(actionIndex)
            heldStartY = event.getY(actionIndex)
            heldTouch += MotionEvent.obtain(event)
            return true
        }
        if (dismissingPopoverGesture) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                dismissingPopoverGesture = false
                gestureMode = GestureMode.NONE
                tapGuardUntil = maxOf(tapGuardUntil, event.eventTime + CLOSE_TAP_MS)
            }
            return true
        }
        return handleTouch(event)
    }

    /** Whether a new contact means the + below the last page. The hand that writes often rests there, and a page that still runs is only stopped. */
    private fun isOnAddPageButton(event: MotionEvent): Boolean {
        val d = resources.displayMetrics.density
        if (speedAtDown > ADD_PAGE_MAX_SPEED_DP * d || event.eventTime <= tapGuardUntil) return false
        val button = addPageButton() ?: return false
        val slop = 6f * d
        if (event.x !in button.left - slop..button.right + slop || event.y !in button.top - slop..button.bottom + slop) return false
        if (event.y < effectiveTop || rulerState.visible && isOnRuler(event, 0)) return false
        if (isStylusOrMouse(event.getToolType(0))) return (event.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY) == 0
        return !isPalmLikeFinger(event, 0) && !isByWritingHand(event.x, event.y)
    }

    private fun continueAddPagePress(event: MotionEvent): Boolean {
        val first = addPagePress.first()
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
                val isPen = isStylusOrMouse(event.getToolType(0))
                val isTap = addPagePressCounts && event.eventTime - event.downTime < LONGEST_TAP_MS &&
                    hypot(event.x - first.x, event.y - first.y) < touchSlop && (isPen || !isByWritingHand(event.x, event.y))
                dropAddPagePress()
                if (isTap) {
                    // A second tap right after it leaves no dot and does not count again.
                    tapGuardUntil = event.eventTime + CLOSE_TAP_MS
                    onAddPageAtEnd?.invoke()
                }
                endScroll()
            }
            MotionEvent.ACTION_CANCEL -> {
                dropAddPagePress()
                endScroll()
            }
            else -> {
                addPagePress += MotionEvent.obtain(event)
                val isAway = hypot(event.getX(0) - first.x, event.getY(0) - first.y) >= touchSlop
                if (isAway || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    // It moves the page or writes. Then it does all it has done so far.
                    val events = addPagePress.toList()
                    addPagePress.clear()
                    for (e in events) {
                        handleTouch(e)
                        e.recycle()
                    }
                    invalidate()
                } else if (addPagePressCounts && isMidDragPalm(event, 0)) {
                    addPagePressCounts = false
                    invalidate()
                }
            }
        }
        return true
    }

    private fun dropAddPagePress() {
        if (addPagePress.isEmpty()) return
        addPagePress.forEach { it.recycle() }
        addPagePress.clear()
        invalidate()
    }

    /** Whether a new contact would leave a mark, although it may just be a part of tapping a panel away. */
    private fun mayBelongToClosingTap(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_POINTER_DOWN) return false
        if (!dismissingPopoverGesture && event.eventTime > tapGuardUntil) return false
        // Tools that are meant to be tapped (text, eyedropper, selection, new shapes) leave no accidental marks.
        if (!activeTool.isDrawingTool && activeTool != EditorTool.ERASER) return false
        if (drawingShapeKind != null || connectingFromShapeId != null || selectingBeautifyBox) return false
        val i = event.actionIndex
        return if (isStylusOrMouse(event.getToolType(i))) {
            (event.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY) == 0
        } else {
            action == MotionEvent.ACTION_DOWN && (drawWithFingers || !activeTool.isDrawingTool) && !isPalmLikeFinger(event, i)
        }
    }

    private fun continueHeldTouch(event: MotionEvent): Boolean {
        heldTouch += MotionEvent.obtain(event)
        val action = event.actionMasked
        val i = event.findPointerIndex(heldPointerId)
        if (i >= 0 && action != MotionEvent.ACTION_CANCEL) {
            var travel = hypot(event.getX(i) - heldStartX, event.getY(i) - heldStartY)
            for (h in 0 until event.historySize) {
                travel = maxOf(travel, hypot(event.getHistoricalX(i, h) - heldStartX, event.getHistoricalY(i, h) - heldStartY))
            }
            if (travel > CLOSE_TAP_SLOP_DP * resources.displayMetrics.density) {
                // A real stroke. Draw it from where it began.
                dismissingPopoverGesture = false
                val events = heldTouch.toList()
                heldTouch.clear()
                for (e in events) {
                    handleTouch(e)
                    e.recycle()
                }
                return true
            }
        }
        val over = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (over || i < 0 || (action == MotionEvent.ACTION_POINTER_UP && event.actionIndex == i)) dropHeldTouch()
        if (over) {
            dismissingPopoverGesture = false
            gestureMode = GestureMode.NONE
        }
        return true
    }

    private fun dropHeldTouch() {
        heldTouch.forEach { it.recycle() }
        heldTouch.clear()
    }

    /** Whether the first finger still waits. Once it has moved away or lifts, it does all it has done so far. */
    private fun keepsWaiting(event: MotionEvent, pIdx: Int): Boolean {
        val first = waitingFinger.firstOrNull() ?: return false
        val action = event.actionMasked
        val lifts = action == MotionEvent.ACTION_UP || (action == MotionEvent.ACTION_POINTER_UP && event.actionIndex == pIdx)
        if (!lifts && action != MotionEvent.ACTION_CANCEL) {
            val isAway = hypot(event.getX(pIdx) - first.x, event.getY(pIdx) - first.y) >= touchSlop
            // In a flick both land moving, so in the beginning it does not count how far the first one has come.
            if (!isAway || fillsWidth && event.eventTime - event.downTime < ViewConfiguration.getTapTimeout()) {
                if (isAway && action == MotionEvent.ACTION_MOVE) waitingFinger += MotionEvent.obtain(event)
                return true
            }
        }
        if (action != MotionEvent.ACTION_CANCEL) {
            dispatchStylusStart(first, 0)
            // Only a lasso needs every point. Anything else goes all the way at once.
            if (!holdsSomething) for (e in waitingFinger.drop(1)) dispatchStylusMove(e, 0)
            if (lifts) dispatchStylusMove(event, pIdx)
        }
        dropWaitingFinger()
        return false
    }

    private fun dropWaitingFinger() {
        waitingFinger.forEach { it.recycle() }
        waitingFinger.clear()
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val actionIndex = event.actionIndex

        if (fingerTapCandidate) {
            when (action) {
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                    fingerTapCandidate = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (hypot(event.getX(0) - fingerTapDownX, event.getY(0) - fingerTapDownY) >= touchSlop) {
                        fingerTapCandidate = false
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val upX = event.getX(0)
                    val upY = event.getY(0)
                    // With the eraser, a tap on something erases it and means nothing else.
                    val isTap = event.eventTime - fingerTapDownTime < 260L &&
                        hypot(upX - fingerTapDownX, upY - fingerTapDownY) < touchSlop && !workingEraseChanged
                    fingerTapCandidate = false
                    val pause = fingerTapDownTime - lastCanvasFingerTapTime
                    val isNear = hypot(upX - lastCanvasFingerTapX, upY - lastCanvasFingerTapY) <= 44f * resources.displayMetrics.density
                    if (isTap && isNear && pause in 20L..ViewConfiguration.getDoubleTapTimeout().toLong()) {
                        lastCanvasFingerTapTime = 0L
                        onToggleSecondBar?.invoke()
                    } else {
                        lastCanvasFingerTapTime = if (isTap) event.eventTime else 0L
                        lastCanvasFingerTapX = upX
                        lastCanvasFingerTapY = upY
                    }
                }
            }
        }

        if (!selectingBeautifyBox && activeTool == EditorTool.EYEDROPPER) {
            // In full screen two fingers move the page with this tool too, and pick no color. A pen beside them picks one where it lifts itself.
            val lifts = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP
            if (fillsWidth && (lifts || action == MotionEvent.ACTION_POINTER_DOWN) && isStylusOrMouse(event.getToolType(actionIndex))) {
                endScroll()
                finishGlide()
                gestureMode = if (action == MotionEvent.ACTION_UP) GestureMode.NONE else GestureMode.IGNORED_PALM
                if (lifts) pickColorAt(event.getX(actionIndex), event.getY(actionIndex))
                return true
            }
            val scrolls = (fillsWidth || zoomLocked) && action != MotionEvent.ACTION_DOWN &&
                (gestureMode == GestureMode.TWO_FINGER_NAV || gestureMode == GestureMode.IGNORED_PALM || isSecondFingerOfTwo(event))
            if (!scrolls) {
                if (action == MotionEvent.ACTION_UP && (!zoomLocked || isStylusOrMouse(event.getToolType(0)) || drawWithFingers)) {
                    pickColorAt(event.x, event.y)
                }
                return true
            }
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

        if (gestureMode == GestureMode.RULER_DRAG || gestureMode == GestureMode.RULER_ROTATE || gestureMode == GestureMode.RULER_RESIZE) {
            val joins = action == MotionEvent.ACTION_POINTER_DOWN && rulerHeldByFinger
            if (joins && isStylusOrMouse(event.getToolType(actionIndex))) {
                // One hand holds the ruler still, and the pen in the other one draws along it. If both come together, it is only
                // the hand with the pen that rests there, and what it has begun does not count.
                if (event.eventTime - rulerDownTime < HAND_BEFORE_PEN_MS) changeRuler(rulerBefore)
                letGoOfRuler()
            } else if (joins && isSecondFingerOfTwo(event) && !isOnRuler(event, actionIndex)) {
                // Two fingers move the page, even if one of them has landed on the ruler.
                changeRuler(rulerBefore)
                letGoOfRuler()
                findTwoNavFingers(event)?.let { (a, b) ->
                    startTwoFingerNav(event, a, b)
                    gestureMode = GestureMode.TWO_FINGER_NAV
                }
                return true
            } else {
                continueWithRuler(event)
                return true
            }
        }

        // A hand often rests on the screen before the pen comes, and some tools take it for a finger. What it has begun does not count.
        if (gestureMode == GestureMode.STYLUS_ACTIVE && action == MotionEvent.ACTION_POINTER_DOWN && isStylusOrMouse(event.getToolType(actionIndex)) &&
            event.findPointerIndex(activeStylusPointerId).let { it < 0 || !isStylusOrMouse(event.getToolType(it)) }
        ) {
            dropWaitingFinger()
            dropWhatBegan()
            gestureMode = GestureMode.NONE
        }

        // Strict active stylus lock — resting palms are 100% ignored
        if (gestureMode == GestureMode.STYLUS_ACTIVE) {
            // With some tools one finger works like the pen. A full-screen or locked page moves smoothly with two fingers even then.
            if ((fillsWidth || zoomLocked) && isSecondFingerOfTwo(event)) {
                val pair = findTwoNavFingers(event)
                if (pair != null) {
                    dropWaitingFinger()
                    dropWhatBegan()
                    // Tapping with both undoes on the current page. The first one alone may just have changed that.
                    if (lastReportedPageIdx != pageBeforeFinger && pageBeforeFinger in pages.indices) {
                        lastReportedPageIdx = pageBeforeFinger
                        onVisiblePageChanged?.invoke(pageBeforeFinger)
                    }
                    activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
                    startTwoFingerNav(event, pair.first, pair.second)
                    gestureMode = GestureMode.TWO_FINGER_NAV
                    invalidate()
                    return true
                }
            }
            val sIdx = event.findPointerIndex(activeStylusPointerId)
            if (sIdx < 0) {
                dropWaitingFinger()
                dropWhatBegan()
                gestureMode = if (event.pointerCount > 1) GestureMode.IGNORED_PALM else GestureMode.NONE
                invalidate()
                return true
            }
            if (keepsWaiting(event, sIdx)) return true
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
                    penLiftedMs = lastStylusActivityMs
                    lastStylusHoverMs = 0L
                }
                activeStylusPointerId = MotionEvent.INVALID_POINTER_ID
                // Contacts still on the glass came from the writing hand. Ignore them until they all lift.
                gestureMode = if (event.pointerCount > 1) GestureMode.IGNORED_PALM else GestureMode.NONE
            }
            return true
        }

        // Stylus or mouse takes immediate priority (even if palm or finger-pan was already down!)
        val incomingTool = event.getToolType(actionIndex)
        val penComes = (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) && isStylusOrMouse(incomingTool)
        if (action == MotionEvent.ACTION_POINTER_DOWN || penComes) {
            fingerTapCandidate = false
        }
        // A palm that had barely nudged the page before the pen landed is put back, not treated as a scroll.
        if (penComes && gestureMode == GestureMode.SINGLE_FINGER_PAN) undoRestingFingerPan()
        // The pen ends a scroll like a lifted finger does. The page comes to rest before the first point, not under the pen.
        if (penComes && (gestureMode == GestureMode.SINGLE_FINGER_PAN || gestureMode == GestureMode.TWO_FINGER_NAV)) {
            singlePanPointerId = MotionEvent.INVALID_POINTER_ID
            endScroll()
            finishGlide()
        }

        // The ruler comes before ink and scrolling. A pen can take hold of it while the hand already rests on the screen.
        if ((penComes || action == MotionEvent.ACTION_DOWN) && takeHoldOfRuler(event, actionIndex)) return true

        if (penComes) {
            val lockedTop = if (zoomLocked) coveredTop + coveredCorners else 0f
            if (lockedTop > 0f && event.getY(actionIndex) < lockedTop) {
                gestureMode = GestureMode.IGNORED_PALM
                return true
            }
            // Focus Pen secondary button click immediately opens radial palette (and tracks drag!)
            if ((event.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) {
                cancelRadialTimer()
                activeStylusPointerId = event.getPointerId(actionIndex)
                gestureMode = GestureMode.RADIAL_DRAG
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                onRadialMenuRequested?.invoke(event.getX(actionIndex), event.getY(actionIndex))
                return true
            }
            val pointerId = event.getPointerId(actionIndex)
            val isHardwareEraser = incomingTool == MotionEvent.TOOL_TYPE_ERASER ||
                (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
            activeStylusPointerId = pointerId
            activeStylusTool = if (isHardwareEraser) EditorTool.ERASER else activeTool
            gestureMode = GestureMode.STYLUS_ACTIVE
            lastStylusActivityMs = SystemClock.uptimeMillis()
            if (!isHardwareEraser && connectingFromShapeId == null && drawingShapeKind == null && !selectingBeautifyBox) {
                val isWriting = lastStylusActivityMs - penLiftedMs < WRITING_GAP_MS
                scheduleRadialTimer(event.getX(actionIndex), event.getY(actionIndex), isWriting)
            }
            dispatchStylusStart(event, actionIndex)
            // A pen may rest on what it is about to move. The ring opens on free paper.
            if (activeStylusTool == EditorTool.LASSO && lassoPath == null) cancelRadialTimer()
            return true
        }

        // Single finger behavior:
        //  - Wide palm OR during stylus hover/grace window => IGNORED
        //  - Draw-with-fingers ON (or non-drawing tool like Eraser/Lasso/Text) => active tool
        //  - Zoom UNLOCKED + normal finger => smooth single-finger pan/scroll across pages!
        //  - Zoom LOCKED + stylus-only => IGNORED (rock-solid palm-safe writing!)
        if (action == MotionEvent.ACTION_DOWN) {
            if (isPalmLikeFinger(event, 0) || (!drawWithFingers && inStylusGraceWindow())) {
                fingerTapCandidate = false
                gestureMode = GestureMode.IGNORED_PALM
                return true
            }
            fingerTapCandidate = !(drawWithFingers && activeTool.isDrawingTool) &&
                event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER &&
                activeTool != EditorTool.EYEDROPPER &&
                activeTool != EditorTool.TEXT &&
                drawingShapeKind == null &&
                connectingFromShapeId == null &&
                !selectingBeautifyBox
            if (fingerTapCandidate) {
                fingerTapDownTime = event.eventTime
                fingerTapDownX = event.getX(0)
                fingerTapDownY = event.getY(0)
            }
            if (drawWithFingers || (!zoomLocked && (!activeTool.isDrawingTool || drawingShapeKind != null || selectingBeautifyBox))) {
                val lockedTop = if (zoomLocked) coveredTop + coveredCorners else 0f
                if (lockedTop > 0f && event.getY(0) < lockedTop) {
                    fingerTapCandidate = false
                    gestureMode = GestureMode.IGNORED_PALM
                    return true
                }
                if (activeTool == EditorTool.LASSO) {
                    val coords = screenToPageCoords(event.getX(0), event.getY(0))
                    val hitPage = coords?.let { (pgId, _, _) -> pages.firstOrNull { it.id == pgId } }
                    if (hitPage != null && picking(hitPage).at(coords.second, coords.third, 24f / zoom) != null) {
                        fingerTapCandidate = false
                    }
                } else if (activeTool != EditorTool.ERASER) {
                    fingerTapCandidate = false
                }
                activeStylusPointerId = event.getPointerId(0)
                activeStylusTool = activeTool
                gestureMode = GestureMode.STYLUS_ACTIVE
                pageBeforeFinger = lastReportedPageIdx
                if (activeTool == EditorTool.LASSO && drawingShapeKind == null && !selectingBeautifyBox) {
                    waitingFinger += MotionEvent.obtain(event)
                } else {
                    dispatchStylusStart(event, 0)
                }
                return true
            }
            if (!zoomLocked) {
                singlePanPointerId = event.getPointerId(0)
                singlePanStartX = event.getX(0)
                singlePanStartY = event.getY(0)
                singlePanLastX = singlePanStartX
                singlePanLastY = singlePanStartY
                singlePanActivated = false
                singlePanStartPanX = panX
                singlePanStartPanY = panY
                singlePanStartZoom = zoom
                singlePanMaxTravel = 0f
                resetVelocityTracker()
                recordVelocityEvent(event, 0)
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
                    val pair = findTwoNavFingers(event)
                    singlePanPointerId = MotionEvent.INVALID_POINTER_ID
                    releaseVelocityTracker()
                    if (pair != null) {
                        startTwoFingerNav(event, pair.first, pair.second)
                        gestureMode = GestureMode.TWO_FINGER_NAV
                    } else {
                        endScroll()
                        gestureMode = GestureMode.IGNORED_PALM
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val idx = event.findPointerIndex(singlePanPointerId)
                    if (idx < 0) {
                        singlePanPointerId = MotionEvent.INVALID_POINTER_ID
                        releaseVelocityTracker()
                        endScroll()
                        gestureMode = GestureMode.IGNORED_PALM
                        return true
                    }
                    if (isMidDragPalm(event, idx)) {
                        revertPalmNavigation()
                        return true
                    }
                    recordVelocityEvent(event, idx)
                    val cx = event.getX(idx)
                    val cy = event.getY(idx)
                    val travel = hypot(cx - singlePanStartX, cy - singlePanStartY)
                    if (travel > singlePanMaxTravel) singlePanMaxTravel = travel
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
                MotionEvent.ACTION_UP -> {
                    singlePanPointerId = MotionEvent.INVALID_POINTER_ID
                    val flung = if (singlePanActivated) startFlingFromTracker(event.eventTime) else {
                        releaseVelocityTracker()
                        false
                    }
                    endScroll(flung)
                    gestureMode = GestureMode.NONE
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    singlePanPointerId = MotionEvent.INVALID_POINTER_ID
                    releaseVelocityTracker()
                    endScroll(flung = false)
                    gestureMode = GestureMode.NONE
                    return true
                }
            }
        }

        // Clean two-finger scroll/zoom across ALL vertically stacked pages (enabled on lock while 1-finger hand pan stays blocked!)
        if (action == MotionEvent.ACTION_POINTER_DOWN && gestureMode != GestureMode.TWO_FINGER_NAV && !stylusOwnsTouchSequence) {
            val pair = findTwoNavFingers(event)
            if (pair != null) {
                startTwoFingerNav(event, pair.first, pair.second)
                gestureMode = GestureMode.TWO_FINGER_NAV
            }
            return true
        }

        if (gestureMode == GestureMode.TWO_FINGER_NAV) {
            when (action) {
                MotionEvent.ACTION_POINTER_DOWN -> {
                    val idxA = event.findPointerIndex(navPointerA)
                    val idxB = event.findPointerIndex(navPointerB)
                    val extraNonPalm = (0 until event.pointerCount).any { i ->
                        i != idxA && i != idxB && !isPalmLikeFinger(event, i)
                    }
                    if (idxA < 0 || idxB < 0 || extraNonPalm) {
                        releaseVelocityTracker()
                        endScroll()
                        gestureMode = GestureMode.IGNORED_PALM
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val idxA = event.findPointerIndex(navPointerA)
                    val idxB = event.findPointerIndex(navPointerB)
                    if (idxA < 0 || idxB < 0) {
                        releaseVelocityTracker()
                        endScroll()
                        gestureMode = GestureMode.IGNORED_PALM
                        return true
                    }
                    if (isMidDragPalm(event, idxA) || isMidDragPalm(event, idxB)) {
                        revertPalmNavigation()
                        return true
                    }
                    handleTwoFingerNavMove(event, idxA, idxB)
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    val liftedId = event.getPointerId(actionIndex)
                    if (liftedId == navPointerA || liftedId == navPointerB) {
                        val elapsed = event.eventTime - navDownTime
                        if (twoFingerUndo && !navMoved && elapsed < 260L && !inStylusLiftGrace()) {
                            onTwoFingerUndo?.invoke()
                        }
                        val flung = if (navMoved && !navPinchActivated) {
                            startFlingFromTracker(event.eventTime)
                        } else {
                            releaseVelocityTracker()
                            false
                        }
                        endScroll(flung)
                        gestureMode = GestureMode.IGNORED_PALM
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val elapsed = event.eventTime - navDownTime
                    if (twoFingerUndo && !navMoved && elapsed < 260L && !inStylusLiftGrace()) {
                        onTwoFingerUndo?.invoke()
                    }
                    val flung = if (navMoved && !navPinchActivated) {
                        startFlingFromTracker(event.eventTime)
                    } else {
                        releaseVelocityTracker()
                        false
                    }
                    endScroll(flung)
                    gestureMode = GestureMode.NONE
                }
                MotionEvent.ACTION_CANCEL -> {
                    releaseVelocityTracker()
                    endScroll(flung = false)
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

    private fun isOnRuler(event: MotionEvent, i: Int): Boolean =
        RulerGeometry.isOnBody(rulerState, toDocX(event.getX(i)), toDocY(event.getY(i)), unitsPerDp, wide = true)

    /** Takes hold of the ruler if that is what the new contact is on: a handle at an end, a rotation knob, or the body. */
    private fun takeHoldOfRuler(event: MotionEvent, i: Int): Boolean {
        val ruler = rulerState
        if (!ruler.visible || drawingShapeKind != null || connectingFromShapeId != null || selectingBeautifyBox) return false
        // A hand that rests on the ruler while the pen draws along it does not move it.
        if (isPalmLikeFinger(event, i) || event.getY(i) < effectiveTop) return false
        val isPen = isStylusOrMouse(event.getToolType(i))
        // A finger that draws has to be as exact as a pen.
        val wide = !isPen && !(drawWithFingers && activeTool.isDrawingTool)
        val docX = toDocX(event.getX(i))
        val docY = toDocY(event.getY(i))
        val dp = unitsPerDp
        val grips = RulerGeometry.grips(ruler, rulerArea(ruler), dp)
        val end = if (grips != null) RulerGeometry.endAt(ruler, grips, docX, docY, dp, wide) else 0f
        gestureMode = when {
            grips != null && end != 0f -> {
                val handle = grips.end(end) ?: 0f
                rulerEnd = end
                rulerEndAhead = end * (handle - RulerGeometry.toLocal(ruler, docX, docY).first)
                rulerEndWaitsAt = if (end * handle < ruler.length * 0.5f - 0.5f) end * handle else Float.POSITIVE_INFINITY
                GestureMode.RULER_RESIZE
            }
            grips != null && RulerGeometry.isOnKnob(ruler, grips, docX, docY, dp, wide) -> {
                rulerAngleAhead = angleFromRuler(docX, docY) - ruler.angleDeg
                GestureMode.RULER_ROTATE
            }
            RulerGeometry.isOnBody(ruler, docX, docY, dp, wide) -> GestureMode.RULER_DRAG
            else -> return false
        }
        fingerTapCandidate = false
        rulerPointerId = event.getPointerId(i)
        rulerHeldByFinger = !isPen
        rulerBefore = ruler
        rulerMoved = false
        rulerTapCounts = isPen || !isByWritingHand(event.getX(i), event.getY(i))
        rulerDownTime = event.eventTime
        rulerDownX = event.getX(i)
        rulerDownY = event.getY(i)
        rulerDocX = docX
        rulerDocY = docY
        return true
    }

    /** The direction in which a point lies from the middle of the ruler, in degrees. */
    private fun angleFromRuler(docX: Float, docY: Float): Float =
        (atan2(docY - rulerState.centerY, docX - rulerState.centerX) * (180.0 / PI)).toFloat()

    private fun continueWithRuler(event: MotionEvent) {
        val action = event.actionMasked
        val i = event.findPointerIndex(rulerPointerId)
        val lifts = action == MotionEvent.ACTION_UP || (action == MotionEvent.ACTION_POINTER_UP && event.actionIndex == i)
        if (i < 0 || lifts || action == MotionEvent.ACTION_CANCEL) {
            val held = event.eventTime - rulerDownTime
            if (lifts && rulerMoved) {
                moveRuler(event.getX(i), event.getY(i))
            } else if (lifts && gestureMode == GestureMode.RULER_RESIZE && rulerTapCounts && held < LONGEST_TAP_MS) {
                tapRulerEnd(event.eventTime)
            } else if (action == MotionEvent.ACTION_CANCEL && held < HAND_BEFORE_PEN_MS) {
                // Android has found out by itself that this was the hand that writes.
                changeRuler(rulerBefore)
            }
            letGoOfRuler()
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (rulerHeldByFinger && isMidDragPalm(event, i)) {
                // It has turned out to be a hand that rests there.
                changeRuler(rulerBefore)
                letGoOfRuler()
                gestureMode = GestureMode.IGNORED_PALM
                return
            }
            moveRuler(event.getX(i), event.getY(i))
        }
    }

    private fun moveRuler(x: Float, y: Float) {
        val docX = toDocX(x)
        val docY = toDocY(y)
        if (!rulerMoved) {
            // A tap is never quite still, and a finger that only holds the ruler does not nudge it.
            val slop = when {
                gestureMode == GestureMode.RULER_RESIZE -> if (rulerHeldByFinger) touchSlop.toFloat() else touchSlop * 0.65f
                rulerHeldByFinger -> touchSlop * 0.5f
                else -> 0f
            }
            if (hypot(x - rulerDownX, y - rulerDownY) < slop) return
            rulerMoved = true
            // From here on it goes along, without a jump.
            if (gestureMode == GestureMode.RULER_RESIZE) {
                val pulled = RulerGeometry.toLocal(rulerBefore, docX, docY).first - RulerGeometry.toLocal(rulerBefore, rulerDocX, rulerDocY).first
                rulerEndAhead -= rulerEnd * pulled
            } else if (rulerHeldByFinger) {
                rulerDocX = docX
                rulerDocY = docY
                if (gestureMode == GestureMode.RULER_ROTATE) rulerAngleAhead = angleFromRuler(docX, docY) - rulerBefore.angleDeg
            }
        }
        val before = rulerBefore
        changeRuler(
            when (gestureMode) {
                GestureMode.RULER_DRAG -> before.copy(centerX = before.centerX + docX - rulerDocX, centerY = before.centerY + docY - rulerDocY)
                GestureMode.RULER_ROTATE -> before.copy(angleDeg = RulerGeometry.snapAngleDeg(angleFromRuler(docX, docY) - rulerAngleAhead))
                else -> {
                    val (anchorX, anchorY) = RulerGeometry.toPage(before, -rulerEnd * before.length * 0.5f, 0f)
                    val pulled = RulerGeometry.resizeFromAnchor(before, rulerEnd, anchorX, anchorY, docX, docY, rulerEndAhead)
                    // An end that is outside already stays there, until its handle comes inward and brings it along.
                    if (pulled.length - before.length * 0.5f < rulerEndWaitsAt - 1f) pulled else before
                }
            },
        )
    }

    /** A tap on an end: the ruler reaches across the screen, or goes back to the length it had. */
    private fun tapRulerEnd(time: Long) {
        // Tapping twice in a row out of habit does the same as tapping once.
        if (time - rulerTapTime < ViewConfiguration.getDoubleTapTimeout()) return
        rulerTapTime = time
        changeRuler(RulerGeometry.tapEnd(rulerState, rulerArea(rulerState), unitsPerDp))
    }

    private fun changeRuler(next: RulerState) {
        if (next == rulerState) return
        rulerState = next
        onRulerChanged?.invoke(next)
    }

    private fun letGoOfRuler() {
        rulerPointerId = MotionEvent.INVALID_POINTER_ID
        rulerEnd = 0f
        rulerMoved = false
        gestureMode = GestureMode.NONE
    }

    /** Whether a second finger has joined the first one so soon that both belong together. */
    private fun isSecondFingerOfTwo(event: MotionEvent): Boolean =
        event.actionMasked == MotionEvent.ACTION_POINTER_DOWN &&
            event.eventTime - event.downTime < TWO_FINGERS_MS &&
            findTwoNavFingers(event) != null

    private fun startTwoFingerNav(event: MotionEvent, idxA: Int = 0, idxB: Int = 1) {
        navPointerA = event.getPointerId(idxA)
        navPointerB = event.getPointerId(idxB)
        val x0 = event.getX(idxA)
        val y0 = event.getY(idxA)
        val x1 = event.getX(idxB)
        val y1 = event.getY(idxB)
        navStartDist = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
        navLastDist = navStartDist
        navStartMidX = (x0 + x1) * 0.5f
        navStartMidY = (y0 + y1) * 0.5f
        navStartPanX = panX
        navStartPanY = panY
        navStartZoom = zoom
        navLastMidX = navStartMidX
        navLastMidY = navStartMidY
        navDownTime = event.eventTime
        navMoved = false
        navPinchActivated = false
        resetVelocityTracker()
        recordVelocityPoint(event.eventTime, navStartMidX, navStartMidY)
    }

    private fun handleTwoFingerNavMove(event: MotionEvent, idxA: Int, idxB: Int) {
        val x0 = event.getX(idxA)
        val y0 = event.getY(idxA)
        val x1 = event.getX(idxB)
        val y1 = event.getY(idxB)
        val curDist = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
        val curMidX = (x0 + x1) * 0.5f
        val curMidY = (y0 + y1) * 0.5f
        recordVelocityPoint(event.eventTime, curMidX, curMidY)

        val totalPan = hypot(curMidX - navStartMidX, curMidY - navStartMidY)
        val distDeltaPx = abs(curDist - navStartDist)
        val distRatioChange = distDeltaPx / navStartDist
        val minPinchPx = 5.5f * resources.displayMetrics.density

        val panSlop = touchSlop * if (zoomLocked) 0.7f else 0.95f
        val earlyPinch = distRatioChange > PINCH_DEADZONE_RATIO && distDeltaPx > minPinchPx
        if (!navMoved) {
            if (totalPan > panSlop || earlyPinch) {
                navMoved = true
                navLastMidX = curMidX
                navLastMidY = curMidY
                navLastDist = curDist
                if (zoomLocked || !earlyPinch) return
            } else {
                return
            }
        }

        val docFocusX = (navLastMidX - panX) / zoom
        val docFocusY = (navLastMidY - panY) / zoom

        val pinchDeadzone = if (fillsWidth) FULL_WIDTH_PINCH_DEADZONE else PINCH_DEADZONE_RATIO
        val pinchTriggered = distRatioChange > pinchDeadzone && distDeltaPx > minPinchPx
        if (!zoomLocked && (navPinchActivated || pinchTriggered)) {
            navPinchActivated = true
            val stepScale = (curDist / navLastDist).coerceIn(0.65f, 1.55f)
            zoom = (zoom * stepScale).coerceIn(minZoom, maxZoom)
            onViewportChanged?.invoke(shownZoom)
        }

        panX = curMidX - docFocusX * zoom
        panY = curMidY - docFocusY * zoom
        if (navPinchActivated) {
            clampPanSoftDuringPinch()
        } else {
            clampPan()
        }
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

    /** The fingers no longer move the page. One finger may have done so before a second one joined it. */
    private fun endScroll(flung: Boolean = false) {
        val wasPinching = navPinchActivated
        val wasMoved = singlePanActivated || navMoved || wasFlingingAtDown
        wasFlingingAtDown = false
        singlePanActivated = false
        resetTwoFingerNav()
        if (!flung && wasPinching) {
            settlePinchBounds()
        } else if (!flung && wasMoved) {
            settleFullWidth()
        }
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

        if (selectingBeautifyBox) {
            isDrawingBeautifyBoxLive = true
            liveBeautifyStartX = localX
            liveBeautifyStartY = localY
            liveBeautifyEndX = localX
            liveBeautifyEndY = localY
            invalidate()
            return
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
                forgetErasing()
                lastEraseX = localX
                lastEraseY = localY
                eraserCursorX = localX
                eraserCursorY = localY
                eraseSegment(page, localX, localY, localX, localY, maxOf(6f, strokeWidth * 0.85f))
                invalidate()
            }
            EditorTool.LASSO -> startLassoOrDrag(page, localX, localY, event.eventTime, isPen = isStylusOrMouse(event.getToolType(pIdx)))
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
                resetLiveWetGeometry(sx, sy, scaledTilt)
                if (isStylusToolType(event.getToolType(pIdx))) {
                    runCatching { motionPredictor?.record(event) }
                }
                // Pass liveStrokePoints directly (no per-move toList() copy) until final commit on ACTION_UP!
                liveStroke = InkStroke(
                    tool = activeStylusTool.name,
                    colorArgb = inkColorArgb,
                    width = strokeWidth,
                    alpha = inkAlpha,
                    points = liveStrokePoints,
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

        if (isDrawingBeautifyBoxLive && selectingBeautifyBox) {
            liveBeautifyEndX = px
            liveBeautifyEndY = py
            invalidate()
            return
        }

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
                val minStep = (0.55f / zoom.coerceIn(0.6f, 2.2f)).coerceIn(0.28f, 0.8f)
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
                    if (last == null || hypot(hx - last.x, hy - last.y) >= minStep) {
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
                if (last == null || hypot(sx - last.x, sy - last.y) >= minStep) {
                    liveStrokePoints.add(StrokePoint(sx, sy, sp, event.eventTime, scaledTilt))
                }
                extendLiveWetGeometry()
                updatePredictedStylusTip(event, pIdx, leftX, topY, sensFactor, scaledTilt)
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
        if (isDrawingBeautifyBoxLive) {
            isDrawingBeautifyBoxLive = false
            invalidate()
            if (!cancelled && selectingBeautifyBox) {
                onBeautifyBoxDrawn?.invoke(
                    page.id,
                    minOf(liveBeautifyStartX, px),
                    minOf(liveBeautifyStartY, py),
                    maxOf(liveBeautifyStartX, px),
                    maxOf(liveBeautifyStartY, py),
                )
            }
            return
        }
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
                    onBeforeEraseMutation?.invoke(page.id)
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
                forgetErasing()
                invalidate()
            }
            EditorTool.LASSO -> if (cancelled) dropWhatBegan() else endLassoOrDrag(page)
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
                        val pressure = event.getPressure(pIdx).coerceIn(0.08f, 1f)
                        val sensPressure = (0.5f + (pressure - 0.5f) * (0.2f + 1.2f * brushSensitivity)).coerceIn(0.08f, 1f)
                        liveStrokePoints.add(StrokePoint(sx, sy, sensPressure, event.eventTime, scaledTilt))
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
        clearLiveWetState()
        activeRulerEdge = 0f
        if (!cancelled && page != null && finalStroke != null && finalStroke.points.isNotEmpty()) {
            val commitWithPage = onStrokeCommittedWithPage
            if (commitWithPage != null) {
                val oldStrokes = page.content.strokes
                val ratioId = page.aspectRatio ?: page.content.aspectRatio ?: aspectRatio.id
                val updatedPage = page.copy(
                    aspectRatio = ratioId,
                    content = page.content.copy(strokes = oldStrokes + finalStroke, aspectRatio = ratioId),
                    updatedAt = System.currentTimeMillis(),
                )
                if (finalStroke.tool != EditorTool.HIGHLIGHTER.name) {
                    appendStrokeToDryCache(oldStrokes, updatedPage, finalStroke)
                }
                if (activeGesturePageIdx in pages.indices && pages[activeGesturePageIdx].id == page.id) {
                    val updatedList = pages.toMutableList()
                    updatedList[activeGesturePageIdx] = updatedPage
                    silentLocalPageCommit = true
                    try {
                        pages = updatedList
                    } finally {
                        silentLocalPageCommit = false
                    }
                    val ratio = updatedPage.effectiveAspectRatio(aspectRatio.id)
                    if (ratio == AspectRatioOption.UNLIMITED &&
                        finalStroke.rawBounds().bottom + 260f > pageHeights[activeGesturePageIdx]
                    ) {
                        recomputePageLayout()
                    }
                }
                commitWithPage.invoke(page.id, finalStroke, updatedPage)
            } else {
                onStrokeFinished?.invoke(page.id, finalStroke)
            }
        }
        invalidate()
    }

    private fun clearLiveWetState() {
        liveWetPath.rewind()
        liveWetCompositePath.rewind()
        liveWetTailPath.rewind()
        liveWetRuns.clear()
        liveWetCurRunPath = null
        liveWetCurRunWidth = -1f
        liveWetBuiltCount = 0
        liveTiltSum = 0f
        hasPredictedTip = false
    }

    private fun resetLiveWetGeometry(startX: Float, startY: Float, startTilt: Float) {
        clearLiveWetState()
        liveWetPath.moveTo(startX, startY)
        liveWetLastMidX = startX
        liveWetLastMidY = startY
        liveWetBuiltCount = 1
        liveTiltSum = startTilt
    }

    /** Incrementally extends [liveWetPath] / [liveWetRuns] in O(1) for only the newly arrived points. */
    private fun extendLiveWetGeometry() {
        val pts = liveStrokePoints
        val isVarWidth = activeStylusTool == EditorTool.FOUNTAIN || activeStylusTool == EditorTool.BRUSH
        val isBrush = activeStylusTool == EditorTool.BRUSH
        while (liveWetBuiltCount < pts.size) {
            val i = liveWetBuiltCount
            val p0 = pts[i - 1]
            val p1 = pts[i]
            val midX = (p0.x + p1.x) * 0.5f
            val midY = (p0.y + p1.y) * 0.5f
            liveTiltSum += p1.tilt
            if (isVarWidth) {
                val pr = ((p0.pressure + p1.pressure) * 0.5f).coerceIn(0.08f, 1f)
                val dist = hypot(p1.x - p0.x, p1.y - p0.y)
                val w = if (isBrush) {
                    val speedFactor = 1f - (dist / 48f).coerceIn(0f, 0.28f)
                    (strokeWidth * (0.45f + 1.55f * pr) * speedFactor).coerceAtLeast(1.2f)
                } else {
                    val speedFactor = 1f - (dist / 38f).coerceIn(0f, 0.38f)
                    (strokeWidth * (0.42f + 1.18f * pr) * speedFactor).coerceAtLeast(0.75f)
                }
                val tol = maxOf(0.18f, liveWetCurRunWidth * 0.055f)
                var cur = liveWetCurRunPath
                if (cur == null || abs(w - liveWetCurRunWidth) > tol) {
                    cur = Path().apply { moveTo(liveWetLastMidX, liveWetLastMidY) }
                    liveWetCurRunPath = cur
                    liveWetCurRunWidth = w
                    liveWetRuns.add(WetRun(cur, w))
                }
                cur.quadTo(p0.x, p0.y, midX, midY)
            } else {
                liveWetPath.quadTo(p0.x, p0.y, midX, midY)
            }
            liveWetLastMidX = midX
            liveWetLastMidY = midY
            liveWetBuiltCount++
        }
    }

    /**
     * Records [event] in Android's hardware-calibrated [MotionEventPredictor] and computes a safely
     * clamped transient wet-tip extension that closes display pipeline lag without ever altering
     * the saved [liveStrokePoints] coordinates.
     */
    private fun updatePredictedStylusTip(
        event: MotionEvent,
        pIdx: Int,
        leftX: Float,
        topY: Float,
        sensFactor: Float,
        scaledTilt: Float,
    ) {
        hasPredictedTip = false
        if (!isStylusToolType(event.getToolType(pIdx))) return
        val predictor = motionPredictor ?: return
        runCatching { predictor.record(event) }
        if (liveStrokePoints.size < 2) return
        val predicted = runCatching { predictor.predict() }.getOrNull() ?: return
        try {
            val predIdx = predicted.findPointerIndex(activeStylusPointerId)
            if (predIdx < 0) return
            val predDocX = toDocX(predicted.getX(predIdx))
            val predDocY = toDocY(predicted.getY(predIdx))
            var (tx, ty) = if (activeRulerEdge != 0f && rulerState.visible) {
                val (rx, ry) = RulerGeometry.projectOntoEdge(rulerState, activeRulerEdge, predDocX, predDocY)
                (rx - leftX) to (ry - topY)
            } else {
                (predDocX - leftX) to (predDocY - topY)
            }
            val lastPt = liveStrokePoints[liveStrokePoints.lastIndex]
            val prevPt = liveStrokePoints[liveStrokePoints.lastIndex - 1]
            val dx = tx - lastPt.x
            val dy = ty - lastPt.y
            val predDist = hypot(dx, dy)
            if (predDist < 0.35f) return
            val recentStep = hypot(lastPt.x - prevPt.x, lastPt.y - prevPt.y)
            val maxLookahead = minOf(recentStep * 1.35f + 3.5f, 26f / zoom.coerceAtLeast(0.5f))
            if (predDist > maxLookahead) {
                val k = maxLookahead / predDist
                tx = lastPt.x + dx * k
                ty = lastPt.y + dy * k
            }
            hasPredictedTip = true
            predictedTipX = tx
            predictedTipY = ty
            val rawP = predicted.getPressure(predIdx).coerceIn(0.08f, 1f)
            predictedTipPressure = (0.5f + (rawP - 0.5f) * sensFactor).coerceIn(0.08f, 1f)
            predictedTipTilt = scaledTilt
        } finally {
            predicted.recycle()
        }
    }

    /** Renders the active wet stroke in O(1) using incremental [liveWetPath]/[liveWetRuns] + transient predicted tip. */
    private fun drawActiveWetStroke(canvas: Canvas, stroke: InkStroke, darkPaper: Boolean) {
        val pts = liveStrokePoints
        if (pts.isEmpty()) return
        extendLiveWetGeometry()
        val tool = activeStylusTool
        val alphaInt = (stroke.alpha.coerceIn(0.05f, 1f) * 255f).toInt()
        val paint = wetPaint.apply {
            reset()
            flags = Paint.ANTI_ALIAS_FLAG
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = stroke.colorArgb.toInt()
            alpha = alphaInt
            strokeWidth = stroke.width
        }
        if (stroke.isRainbow) paint.shader = RainbowInk.shader(darkPaper)

        if (pts.size == 1 && !hasPredictedTip) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(pts[0].x, pts[0].y, (stroke.width * 0.55f).coerceAtLeast(1.2f), paint)
            return
        }

        val last = pts.last()
        if (tool == EditorTool.FOUNTAIN || tool == EditorTool.BRUSH) {
            val isBrush = tool == EditorTool.BRUSH
            liveWetTailPath.rewind()
            liveWetTailPath.moveTo(liveWetLastMidX, liveWetLastMidY)
            val tailW = if (hasPredictedTip) {
                val midX = (last.x + predictedTipX) * 0.5f
                val midY = (last.y + predictedTipY) * 0.5f
                liveWetTailPath.quadTo(last.x, last.y, midX, midY)
                liveWetTailPath.lineTo(predictedTipX, predictedTipY)
                val pr = ((last.pressure + predictedTipPressure) * 0.5f).coerceIn(0.08f, 1f)
                val dist = hypot(predictedTipX - last.x, predictedTipY - last.y)
                if (isBrush) {
                    val sf = 1f - (dist / 48f).coerceIn(0f, 0.28f)
                    (stroke.width * (0.45f + 1.55f * pr) * sf).coerceAtLeast(1.2f)
                } else {
                    val sf = 1f - (dist / 38f).coerceIn(0f, 0.38f)
                    (stroke.width * (0.42f + 1.18f * pr) * sf).coerceAtLeast(0.75f)
                }
            } else {
                liveWetTailPath.lineTo(last.x, last.y)
                if (liveWetCurRunWidth > 0f) liveWetCurRunWidth else stroke.width
            }
            if (isBrush) {
                val halo = wetHaloPaint.apply {
                    set(paint)
                    alpha = (alphaInt * 0.24f).toInt().coerceIn(10, 90)
                }
                val core = wetCorePaint.apply {
                    set(paint)
                    alpha = (alphaInt * 0.72f).toInt().coerceIn(24, 210)
                }
                for (run in liveWetRuns) {
                    halo.strokeWidth = run.width * 1.48f
                    core.strokeWidth = run.width * 0.88f
                    canvas.drawPath(run.path, halo)
                    canvas.drawPath(run.path, core)
                }
                halo.strokeWidth = tailW * 1.48f
                core.strokeWidth = tailW * 0.88f
                canvas.drawPath(liveWetTailPath, halo)
                canvas.drawPath(liveWetTailPath, core)
            } else {
                for (run in liveWetRuns) {
                    paint.strokeWidth = run.width
                    canvas.drawPath(run.path, paint)
                }
                paint.strokeWidth = tailW
                canvas.drawPath(liveWetTailPath, paint)
            }
            return
        }

        liveWetCompositePath.set(liveWetPath)
        if (hasPredictedTip) {
            liveWetCompositePath.quadTo(last.x, last.y, (last.x + predictedTipX) * 0.5f, (last.y + predictedTipY) * 0.5f)
            liveWetCompositePath.lineTo(predictedTipX, predictedTipY)
        } else {
            liveWetCompositePath.lineTo(last.x, last.y)
        }

        if (tool == EditorTool.PENCIL) {
            val totalPts = pts.size + if (hasPredictedTip) 1 else 0
            val avgTilt = ((liveTiltSum + if (hasPredictedTip) predictedTipTilt else 0f) / totalPts).coerceIn(0f, 1.1f)
            val tiltFactor = ((avgTilt - 0.18f) / 0.85f).coerceIn(0f, 1f)
            val baseW = stroke.width * (1f + tiltFactor * 2.1f)
            paint.strokeWidth = baseW
            paint.alpha = (alphaInt * (0.86f - tiltFactor * 0.34f)).toInt().coerceIn(22, 235)
            canvas.drawPath(liveWetCompositePath, paint)
            paint.alpha = (alphaInt * (0.28f + tiltFactor * 0.22f)).toInt().coerceIn(14, 130)
            paint.strokeWidth = baseW * 1.45f
            canvas.save()
            canvas.translate(0.9f + tiltFactor * 1.6f, 0.7f + tiltFactor * 1.2f)
            canvas.drawPath(liveWetCompositePath, paint)
            canvas.restore()
            paint.alpha = (alphaInt * 0.20f).toInt().coerceIn(10, 80)
            paint.strokeWidth = (baseW * 0.65f).coerceAtLeast(1f)
            canvas.save()
            canvas.translate(-0.7f, -0.5f)
            canvas.drawPath(liveWetCompositePath, paint)
            canvas.restore()
        } else {
            canvas.drawPath(liveWetCompositePath, paint)
        }
    }

    /** Incrementally updates the GPU RenderNode tail chunk for [finalStroke] in ~0.04ms on ACTION_UP. */
    private fun appendStrokeToDryCache(oldStrokesRef: List<InkStroke>, updatedPage: PageData, finalStroke: InkStroke) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            pageRenderNodeCache?.appendCommittedStroke(oldStrokesRef, updatedPage, finalStroke)
        }
    }

    private fun forgetErasing() {
        workingEraseContent = null
        workingEraseChanged = false
        accumulatedRemovedStrokes.clear()
        accumulatedRemovedTexts.clear()
        touchedTextIdsDuringErase.clear()
        lastEraseX = Float.NaN
        lastEraseY = Float.NaN
        eraserCursorX = Float.NaN
        eraserCursorY = Float.NaN
    }

    private fun eraseSegment(page: PageData, ax: Float, ay: Float, bx: Float, by: Float, radius: Float) {
        val current = workingEraseContent ?: page.content
        val res = EraserEngine.eraseAlongSegment(context, current, ax, ay, bx, by, radius, mode = eraserMode)
        if (res.changed) {
            workingEraseContent = res.content
            workingEraseChanged = true
            accumulatedRemovedStrokes.addAll(res.removedStrokeIds)
            accumulatedRemovedTexts.addAll(res.removedTextIds)
            touchedTextIdsDuringErase.addAll(res.touchedTextIds)
            // ZERO Compose recomposition / gzip / disk writes during drag — committed ONCE on ACTION_UP!
        }
    }

    /** The shape that has handles: the one that was picked, also when what is in it is selected with it. */
    private fun singleHandleShape(page: PageData): ShapeItem? {
        if (selectedGroupId != null) {
            return page.content.shapes.firstOrNull { it.groupId == selectedGroupId && DiagramLogic.isContainerShape(it) }
        }
        return selectedShapeId?.let { id -> page.content.shapes.firstOrNull { it.id == id } }
    }

    /** The handle that makes the selected text larger or smaller, where only text is selected. */
    private fun textHandle(page: PageData): Handle? {
        if (selectedGroupId != null || selectedStrokeIds.isNotEmpty() || allSelectedShapeIds.isNotEmpty()) return null
        val count = allSelectedTextIds.size
        val box = if (count == 0) return null else selectionUnionBox(page)?.expand(if (count == 1) ONE_PAD else MANY_PAD) ?: return null
        return Handle(ResizeHandle.BR, box.right, box.bottom)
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

    private fun handlesOf(sh: ShapeItem): List<Handle> {
        if (!DiagramLogic.isContainerShape(sh)) return listOf(Handle(ResizeHandle.START, sh.left, sh.top), Handle(ResizeHandle.END, sh.right, sh.bottom))
        val r = DiagramLogic.shapeRect(sh)
        return listOf(
            Handle(ResizeHandle.TL, r.left, r.top), Handle(ResizeHandle.TR, r.right, r.top),
            Handle(ResizeHandle.BL, r.left, r.bottom), Handle(ResizeHandle.BR, r.right, r.bottom),
        )
    }

    private fun drawHandles(canvas: Canvas, handles: List<Handle>, mark: Int) {
        val rPx = (10f / zoom.coerceIn(0.75f, 1.8f)).coerceIn(7f, 14f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PAPER
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mark
            style = Paint.Style.STROKE
            strokeWidth = (2.8f / zoom.coerceIn(0.75f, 1.8f)).coerceIn(2f, 4f)
        }
        for (h in handles) {
            canvas.drawCircle(h.x, h.y, rPx, fill)
            canvas.drawCircle(h.x, h.y, rPx, stroke)
        }
    }

    /** Takes the handle at a place, if there is one. Within something small, enough room stays free to move it by. */
    private fun takesHandle(page: PageData, px: Float, py: Float): Boolean {
        val far = maxOf(28f, 1.3f * touchReach)
        textHandle(page)?.let { h ->
            val box = selectionUnionBox(page) ?: return false
            val reach = if (box.contains(px, py)) minOf(far, MANY_PAD + 0.25f * minOf(box.width, box.height)) else far
            if (hypot(px - h.x, py - h.y) > reach) return false
            scaledBox = box
            scaledBy = 1f
            return true
        }
        val shape = singleHandleShape(page) ?: return false
        val h = handlesOf(shape).minBy { hypot(px - it.x, py - it.y) }
        val r = DiagramLogic.shapeRect(shape)
        val isLine = !DiagramLogic.isContainerShape(shape)
        val reach = if (!r.expand(if (isLine) far else 0f).contains(px, py)) far else minOf(far, 0.3f * if (isLine) hypot(r.width, r.height) else minOf(r.width, r.height))
        if (hypot(px - h.x, py - h.y) > reach) return false
        resizingShapeId = shape.id
        activeResizeHandle = h.kind
        resizeOrigShape = shape
        lastResizeRect = floatArrayOf(shape.left, shape.top, shape.right, shape.bottom)
        grabX = h.x - px
        grabY = h.y - py
        return true
    }

    private fun picking(page: PageData) = Picking(page.content, isDrawing) { PageRenderer.textBounds(context, it) }

    private fun startLassoOrDrag(page: PageData, px: Float, py: Float, eventTime: Long, isPen: Boolean) {
        letGo()
        lassoPath = null
        touchedX = px
        touchedY = py
        touchReach = maxOf(14f, (if (isPen) PEN_REACH_DP else FINGER_REACH_DP) * resources.displayMetrics.density / zoom)
        hasMoved = false
        val srcId = connectingFromShapeId
        if (srcId != null) {
            if (page.id == selectionPageId) {
                val target = DiagramLogic.findShapeAtPoint(page.content.shapes, px, py, pad = 34f, excludeId = srcId)
                onShapeConnectTargetPicked?.invoke(page.id, target?.id)
            } else {
                onShapeConnectTargetPicked?.invoke(page.id, null)
            }
            return
        }
        val isSelPage = page.id == selectionPageId
        if (isSelPage && takesHandle(page, px, py)) return

        val touched = picking(page).at(px, py, touchReach)
        val word = (touched as? Touched.Text)?.let { t -> page.content.texts.firstOrNull { it.id == t.id } }
        if (word != null && lastTapTextId == word.id && eventTime - lastTapTime < DOUBLE_TAP_MS) {
            lastTapTextId = null
            onTextDoubleTapped?.invoke(page.id, word)
            return
        }
        lastTapTextId = word?.id
        lastTapTime = eventTime

        if (isSelPage && isOnSelection(page, touched, px, py)) {
            tappedAgain = touched
        } else when (touched) {
            is Touched.Text -> onSelectTextItem?.invoke(page.id, touched.id)
            is Touched.Shape -> onSelectShapeItem?.invoke(page.id, touched.id)
            is Touched.Sketch -> onLassoMultiFinished?.invoke(page.id, touched.all.strokes, touched.all.texts, touched.all.shapes)
            null -> {
                onSelectTextItem?.invoke(page.id, null)
                onSelectShapeItem?.invoke(page.id, null)
                lassoPoints = mutableListOf(px to py)
                lassoPath = Path().apply { moveTo(px, py) }
                invalidate()
                return
            }
        }
        draggingSelection = true
        lastDragPageX = px
        lastDragPageY = py
    }

    private fun moveLassoOrDrag(page: PageData, px: Float, py: Float) {
        if (!hasMoved && hypot(px - touchedX, py - touchedY) * zoom >= DRAG_SLOP_DP * resources.displayMetrics.density) {
            hasMoved = true
            lastTapTextId = null
            // Handwriting that is about to be converted waits until this is done.
            if (holdsSomething) onPenTouchingChanged?.invoke(true)
        }
        if (lassoPath != null) {
            lassoPoints.add(px to py)
            lassoPath?.lineTo(px, py)
            invalidate()
            return
        }
        if (!hasMoved) return
        val rId = resizingShapeId
        val orig = resizeOrigShape
        val box = scaledBox
        if (box != null) {
            // The corner follows the pen along the diagonal of the box.
            val along = (px - touchedX) * box.width + (py - touchedY) * box.height
            scaledBy = (1f + along / (box.width * box.width + box.height * box.height).coerceAtLeast(1f)).coerceIn(0.05f, 20f)
            onScaleTexts?.invoke(page.id, scaledBy, false)
        } else if (rId != null && orig != null) {
            val hx = px + grabX
            val hy = py + grabY
            val r = DiagramLogic.shapeRect(orig)
            val rect = when (activeResizeHandle) {
                ResizeHandle.START -> floatArrayOf(hx, hy, orig.right, orig.bottom)
                ResizeHandle.END -> floatArrayOf(orig.left, orig.top, hx, hy)
                ResizeHandle.TL -> floatArrayOf(minOf(hx, r.right - 24f), minOf(hy, r.bottom - 24f), r.right, r.bottom)
                ResizeHandle.TR -> floatArrayOf(r.left, minOf(hy, r.bottom - 24f), maxOf(hx, r.left + 24f), r.bottom)
                ResizeHandle.BL -> floatArrayOf(minOf(hx, r.right - 24f), r.top, r.right, maxOf(hy, r.top + 24f))
                ResizeHandle.BR -> floatArrayOf(r.left, r.top, maxOf(hx, r.left + 24f), maxOf(hy, r.top + 24f))
                ResizeHandle.NONE -> return
            }
            lastResizeRect = rect
            onResizeShape?.invoke(page.id, rId, rect[0], rect[1], rect[2], rect[3], false)
        } else if (draggingSelection) {
            val dx = px - lastDragPageX
            val dy = py - lastDragPageY
            if (dx == 0f && dy == 0f) return
            lastDragPageX = px
            lastDragPageY = py
            onMoveSelection?.invoke(page.id, dx, dy, false)
        }
    }

    private fun endLassoOrDrag(page: PageData) {
        val rId = resizingShapeId
        val rect = lastResizeRect
        val isScaled = scaledBox != null
        val isDragged = draggingSelection
        val again = tappedAgain
        letGo()
        if (hasMoved && (isDragged || isScaled || rId != null)) onPenTouchingChanged?.invoke(false)
        if (rId != null && rect != null) {
            if (hasMoved) onResizeShape?.invoke(page.id, rId, rect[0], rect[1], rect[2], rect[3], true)
            return
        }
        if (isScaled) {
            if (hasMoved) onScaleTexts?.invoke(page.id, scaledBy, true)
            return
        }
        if (isDragged) {
            onMoveSelection?.invoke(page.id, 0f, 0f, true)
            if (!hasMoved && again != null) {
                onSelectedTapped?.invoke(page.id, again)
            } else if (!hasMoved && selectedGroupId == null && selectedStrokeIds.isNotEmpty() && selectedTextIds.isEmpty() && selectedShapeIds.isEmpty()) {
                val p = picking(page)
                val wordPick = p.wordInkAt(touchedX, touchedY, touchReach)
                val linePick = p.inkAt(touchedX, touchedY, touchReach)
                if (wordPick != null && wordPick.strokes.isNotEmpty()) {
                    val target = if (wordPick.strokes == selectedStrokeIds && linePick != null) linePick else wordPick
                    onLassoMultiFinished?.invoke(page.id, target.strokes, emptySet(), emptySet())
                    onRawInkTappedAt?.invoke(page.id, touchedX, touchedY, touchReach)
                }
            }
            return
        }
        if (lassoPath == null) return
        val ink = if (hasMoved) null else picking(page).inkAt(touchedX, touchedY, touchReach)
        if (ink != null) {
            onLassoMultiFinished?.invoke(page.id, ink.strokes, ink.texts, ink.shapes)
            onRawInkTappedAt?.invoke(page.id, touchedX, touchedY, touchReach)
        } else if (hasMoved && lassoPoints.size >= 4) {
            selectInLasso(page)
        } else if (onLassoMultiFinished != null) {
            onLassoMultiFinished?.invoke(page.id, emptySet(), emptySet(), emptySet())
        } else {
            onLassoFinished?.invoke(page.id, emptySet())
        }
        lassoPath = null
        lassoPoints.clear()
        invalidate()
    }

    /** Selects everything that the lasso runs around or through. */
    private fun selectInLasso(page: PageData) {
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

    private val allSelectedTextIds: Set<String> get() = selectedTextId?.let { selectedTextIds + it } ?: selectedTextIds
    private val allSelectedShapeIds: Set<String> get() = selectedShapeId?.let { selectedShapeIds + it } ?: selectedShapeIds

    private fun selectedStrokes(page: PageData) =
        page.content.strokes.filter { it.id in selectedStrokeIds || selectedGroupId != null && it.groupId == selectedGroupId }

    private fun selectedTexts(page: PageData) = allSelectedTextIds.let { ids ->
        page.content.texts.filter { it.id in ids || selectedGroupId != null && it.groupId == selectedGroupId }
    }

    private fun selectedShapes(page: PageData) = allSelectedShapeIds.let { ids ->
        page.content.shapes.filter { it.id in ids || selectedGroupId != null && it.groupId == selectedGroupId }
    }

    private fun selectionUnionBox(page: PageData): FloatRect? = FloatRect.unionAll(
        selectedStrokes(page).map { it.bounds() } + selectedTexts(page).map { PageRenderer.textBounds(context, it) } +
            selectedShapes(page).map { DiagramLogic.shapeRect(it) },
    ).takeIf { !it.isEmpty }

    /**
     * Whether a touch takes hold of what is selected. In the dashed box that is so everywhere, but at its edge, and beside a
     * line that is selected, something else that is right under the pen comes first.
     */
    private fun isOnSelection(page: PageData, touched: Touched?, px: Float, py: Float): Boolean {
        val strokes = selectedStrokes(page)
        val texts = selectedTexts(page)
        val shapes = selectedShapes(page)
        val inner = FloatRect.unionAll(
            strokes.map { it.bounds() } + shapes.filter { DiagramLogic.isContainerShape(it) }.map { DiagramLogic.shapeRect(it) } +
                texts.map { t -> PageRenderer.textBounds(context, t).let { FloatRect(it.left, t.baselineY - 0.75f * t.fontSize, it.right, maxOf(t.baselineY + 0.1f * t.fontSize, it.bottom - 0.3f * t.fontSize)) } },
        )
        if (inner.contains(px, py)) return true
        val isOther = when (touched) {
            is Touched.Text -> texts.none { it.id == touched.id }
            is Touched.Shape -> shapes.none { it.id == touched.id }
            is Touched.Sketch -> strokes.none { it.id in touched.all.strokes }
            null -> false
        }
        return !isOther && selectionUnionBox(page)?.expand(18f)?.contains(px, py) == true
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
