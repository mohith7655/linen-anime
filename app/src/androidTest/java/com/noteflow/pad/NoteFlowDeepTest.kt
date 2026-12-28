package com.noteflow.pad

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.noteflow.pad.engine.BeautifyEngine
import com.noteflow.pad.engine.DiagramLogic
import com.noteflow.pad.engine.EraserEngine
import com.noteflow.pad.engine.GzipCodec
import com.noteflow.pad.engine.HandwritingDisambiguator
import com.noteflow.pad.engine.PageRenderer
import com.noteflow.pad.engine.PdfExporter
import com.noteflow.pad.engine.SelectionScaling
import com.noteflow.pad.engine.TextSizing
import com.noteflow.pad.engine.RulerGeometry
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.EraserMode
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.RulerState
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.model.StrokePoint
import com.noteflow.pad.model.TextEraserPath
import com.noteflow.pad.model.TextSizeChoice
import com.noteflow.pad.model.UndoHistory
import com.noteflow.pad.ui.components.RadialHit
import com.noteflow.pad.ui.components.RadialPaletteGeometry
import com.noteflow.pad.ui.components.StylusCanvasView
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class NoteFlowDeepTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = inst.targetContext

    private fun createMeasuredCanvas(pages: List<PageData>, zoomLocked: Boolean = false): StylusCanvasView {
        lateinit var view: StylusCanvasView
        inst.runOnMainSync {
            view = StylusCanvasView(ctx).apply {
                this.pages = pages
                this.aspectRatio = AspectRatioOption.UNLIMITED
                this.drawWithFingers = false
                this.twoFingerUndo = true
                this.zoomLocked = zoomLocked
                measure(
                    View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                )
                layout(0, 0, 1280, 800)
                resetView()
            }
        }
        return view
    }

    private fun <T> main(block: () -> T): T {
        var out: Result<T>? = null
        inst.runOnMainSync { out = runCatching(block) }
        return out!!.getOrThrow()
    }

    private fun StylusCanvasView.lay(w: Int, h: Int) = main {
        measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        layout(0, 0, w, h)
    }

    /** One finger that scrolls, until the page has come to rest. */
    private fun StylusCanvasView.drag(dx: Float, dy: Float) {
        val t = SystemClock.uptimeMillis()
        fun send(after: Long, action: Int, x: Float, y: Float) =
            dispatchTouchEvent(pointerEvent(t, t + after, action, listOf(Triple(0, x, y)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
        main {
            send(0L, MotionEvent.ACTION_DOWN, 640f, 500f)
            for (i in 1..8) send(i * 16L, MotionEvent.ACTION_MOVE, 640f + dx * i / 8, 500f + dy * i / 8)
            send(150L, MotionEvent.ACTION_UP, 640f + dx, 500f + dy)
        }
        Thread.sleep(420L)
        inst.waitForIdleSync()
    }

    private fun pointerEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        coords: List<Triple<Int, Float, Float>>, // id, x, y
        toolTypes: List<Int>,
        touchMajors: List<Float> = List(coords.size) { 8f },
        sizes: List<Float> = List(coords.size) { 0.04f },
    ): MotionEvent {
        val props = Array(coords.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = coords[i].first
                toolType = toolTypes[i]
            }
        }
        val pc = Array(coords.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = coords[i].second
                y = coords[i].third
                pressure = 0.7f
                touchMajor = touchMajors[i]
                touchMinor = touchMajors[i] * 0.8f
                size = sizes[i]
            }
        }
        return MotionEvent.obtain(downTime, eventTime, action, coords.size, props, pc, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    private fun samplePages3(): List<PageData> = listOf(
        PageData(id = "pg-1", index = 0, paperColor = PaperColor.WHITE.id, paperTemplate = PaperTemplate.BLANK.id),
        PageData(id = "pg-2", index = 1, paperColor = PaperColor.BLACK.id, paperTemplate = PaperTemplate.GRID.id),
        PageData(id = "pg-3", index = 2, paperColor = PaperColor.CREAM.id, paperTemplate = PaperTemplate.DOTTED.id),
    )

    @Test
    fun test01_palmRejection_singleFingerLockedVsUnlocked() {
        // Locked mode: single finger must NOT draw or move page!
        val locked = createMeasuredCanvas(samplePages3(), zoomLocked = true)
        val lx0 = locked.panX
        val ly0 = locked.panY
        val lz0 = locked.zoom
        var lockedStrokes = 0
        locked.onStrokeFinished = { _, _ -> lockedStrokes++ }

        val t0 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            locked.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, 500f, 300f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
            for (step in 1..6) {
                locked.dispatchTouchEvent(pointerEvent(t0, t0 + step * 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 500f + step * 40f, 300f + step * 35f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
            }
            locked.dispatchTouchEvent(pointerEvent(t0, t0 + 120L, MotionEvent.ACTION_UP, listOf(Triple(0, 740f, 510f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
        }
        assertEquals("Locked single finger must NOT draw ink", 0, lockedStrokes)
        assertEquals("Locked single finger must NOT pan X", lx0, locked.panX, 0.01f)
        assertEquals("Locked single finger must NOT pan Y", ly0, locked.panY, 0.01f)
        assertEquals("Locked single finger must NOT change zoom", lz0, locked.zoom, 0.001f)

        // Unlocked mode: single normal finger smoothly scrolls vertically WITHOUT drawing ink!
        val unlocked = createMeasuredCanvas(samplePages3(), zoomLocked = false)
        val uy0 = unlocked.panY
        var unlockedStrokes = 0
        unlocked.onStrokeFinished = { _, _ -> unlockedStrokes++ }
        inst.runOnMainSync {
            unlocked.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, 500f, 600f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
            for (step in 1..6) {
                unlocked.dispatchTouchEvent(pointerEvent(t0, t0 + step * 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 500f, 600f - step * 45f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
            }
            unlocked.dispatchTouchEvent(pointerEvent(t0, t0 + 120L, MotionEvent.ACTION_UP, listOf(Triple(0, 500f, 330f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
        }
        assertEquals("Unlocked single finger must NOT draw ink", 0, unlockedStrokes)
        assertTrue("Unlocked single finger must scroll page UP (got ${unlocked.panY} vs $uy0)", unlocked.panY < uy0 - 150f)
    }

    @Test
    fun test08_popoverOpenBlocksStylusRecordingAndOnlyDismisses() {
        val view = createMeasuredCanvas(samplePages3(), zoomLocked = false)
        view.isPopoverOpen = true
        var dismissed = 0
        var strokes = 0
        view.onDismissPopovers = { dismissed++ }
        view.onStrokeFinished = { _, _ -> strokes++ }
        val startY = view.panY

        val t0 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, 600f, 350f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 640f, 365f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 32L, MotionEvent.ACTION_UP, listOf(Triple(0, 680f, 380f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        assertEquals("Touching canvas with popup open must dismiss popup once", 1, dismissed)
        assertEquals("Touching canvas with popup open must NEVER record ink", 0, strokes)
        assertEquals("Touching canvas with popup open must NOT pan", startY, view.panY, 0.01f)

        // After popover closes, next stylus stroke records cleanly!
        view.isPopoverOpen = false
        inst.runOnMainSync {
            val t1 = t0 + 100L
            view.dispatchTouchEvent(pointerEvent(t1, t1, MotionEvent.ACTION_DOWN, listOf(Triple(0, 600f, 350f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t1, t1 + 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 680f, 370f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t1, t1 + 32L, MotionEvent.ACTION_UP, listOf(Triple(0, 720f, 380f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        assertEquals("After popup closes, stylus must draw normally", 1, strokes)
    }

    @Test
    fun test02_palmRejection_restingPalmPlusStylusDrawsCleanlyWithoutMoving() {
        val view = createMeasuredCanvas(samplePages3())
        val startX = view.panX
        val startY = view.panY
        val startZ = view.zoom
        val captured = mutableListOf<Pair<String, InkStroke>>()
        view.onStrokeFinished = { pgId, stroke -> captured.add(pgId to stroke) }

        val t0 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            // Wide palm rests FIRST on screen (pointer id 0)
            view.dispatchTouchEvent(
                pointerEvent(
                    t0, t0, MotionEvent.ACTION_DOWN,
                    listOf(Triple(0, 760f, 580f)),
                    listOf(MotionEvent.TOOL_TYPE_FINGER),
                    touchMajors = listOf(96f), sizes = listOf(0.22f),
                )
            )
            // Focus Pen touches down as secondary pointer (id 1)
            val ptrDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            view.dispatchTouchEvent(
                pointerEvent(
                    t0, t0 + 20L, ptrDown,
                    listOf(Triple(0, 760f, 580f), Triple(1, 300f, 200f)),
                    listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_STYLUS),
                    touchMajors = listOf(96f, 4f), sizes = listOf(0.22f, 0.01f),
                )
            )
            // Both palm shifts slightly AND stylus draws a clean stroke!
            for (step in 1..8) {
                view.dispatchTouchEvent(
                    pointerEvent(
                        t0, t0 + 20L + step * 16L, MotionEvent.ACTION_MOVE,
                        listOf(Triple(0, 760f + step * 4f, 580f + step * 3f), Triple(1, 300f + step * 25f, 200f + step * 5f)),
                        listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_STYLUS),
                        touchMajors = listOf(96f, 4f), sizes = listOf(0.22f, 0.01f),
                    )
                )
            }
            // Stylus lifts
            val ptrUp = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            view.dispatchTouchEvent(
                pointerEvent(
                    t0, t0 + 180L, ptrUp,
                    listOf(Triple(0, 792f, 604f), Triple(1, 500f, 240f)),
                    listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_STYLUS),
                    touchMajors = listOf(96f, 4f), sizes = listOf(0.22f, 0.01f),
                )
            )
            // Palm lifts
            view.dispatchTouchEvent(
                pointerEvent(
                    t0, t0 + 210L, MotionEvent.ACTION_UP,
                    listOf(Triple(0, 792f, 604f)),
                    listOf(MotionEvent.TOOL_TYPE_FINGER),
                    touchMajors = listOf(96f), sizes = listOf(0.22f),
                )
            )
        }

        assertEquals("Stylus stroke must be captured despite resting palm", 1, captured.size)
        assertEquals("pg-1", captured.first().first)
        assertTrue("Stroke should have >= 5 points", captured.first().second.points.size >= 5)
        assertEquals("Viewport X must NOT drift with palm", startX, view.panX, 0.01f)
        assertEquals("Viewport Y must NOT drift with palm", startY, view.panY, 0.01f)
        assertEquals("Zoom must NOT change with palm+stylus", startZ, view.zoom, 0.001f)
    }

    @Test
    fun test03_palmRejection_palmArrivingMidStrokeDoesNotCancelInk() {
        val view = createMeasuredCanvas(samplePages3())
        val captured = mutableListOf<InkStroke>()
        view.onStrokeFinished = { _, s -> captured.add(s) }
        val startY = view.panY
        val startZ = view.zoom

        val t0 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, 260f, 220f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 320f, 225f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            // Palm slams down mid-stroke!
            val ptrDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 32L, ptrDown, listOf(Triple(0, 360f, 230f), Triple(1, 700f, 520f)), listOf(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_FINGER), listOf(4f, 88f), listOf(0.01f, 0.2f)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 48L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 420f, 235f), Triple(1, 740f, 560f)), listOf(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_FINGER), listOf(4f, 88f), listOf(0.01f, 0.2f)))
            val ptrUp = MotionEvent.ACTION_POINTER_UP or (0 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 64L, ptrUp, listOf(Triple(0, 460f, 240f), Triple(1, 740f, 560f)), listOf(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_FINGER), listOf(4f, 88f), listOf(0.01f, 0.2f)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 80L, MotionEvent.ACTION_UP, listOf(Triple(1, 740f, 560f)), listOf(MotionEvent.TOOL_TYPE_FINGER), listOf(88f), listOf(0.2f)))
        }

        assertEquals("Mid-stroke palm MUST NOT cancel stroke", 1, captured.size)
        assertTrue(captured.first().points.size >= 4)
        assertEquals(startY, view.panY, 0.01f)
        assertEquals(startZ, view.zoom, 0.001f)
    }

    @Test
    fun test04_zoomStability_lockedAndUnlockedPinch() {
        val lockedView = createMeasuredCanvas(samplePages3(), zoomLocked = true)
        val z0 = lockedView.zoom
        val t0 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            lockedView.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, 400f, 400f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
            val pDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            lockedView.dispatchTouchEvent(pointerEvent(t0, t0 + 10L, pDown, listOf(Triple(0, 400f, 400f), Triple(1, 600f, 400f)), listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_FINGER)))
            for (i in 1..6) {
                lockedView.dispatchTouchEvent(pointerEvent(t0, t0 + 10L + i * 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 400f - i * 35f, 400f), Triple(1, 600f + i * 35f, 400f)), listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_FINGER)))
            }
            lockedView.dispatchTouchEvent(pointerEvent(t0, t0 + 120L, MotionEvent.ACTION_UP, listOf(Triple(0, 190f, 400f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
        }
        assertEquals("Locked zoom must remain frozen during pinch", z0, lockedView.zoom, 0.001f)

        // Now unlocked pinch zooms smoothly without NaN / jumps
        val freeView = createMeasuredCanvas(samplePages3(), zoomLocked = false)
        val fz0 = freeView.zoom
        inst.runOnMainSync {
            freeView.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, 400f, 400f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
            val pDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            freeView.dispatchTouchEvent(pointerEvent(t0, t0 + 10L, pDown, listOf(Triple(0, 400f, 400f), Triple(1, 600f, 400f)), listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_FINGER)))
            for (i in 1..6) {
                freeView.dispatchTouchEvent(pointerEvent(t0, t0 + 10L + i * 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 400f - i * 25f, 400f), Triple(1, 600f + i * 25f, 400f)), listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_FINGER)))
            }
            freeView.dispatchTouchEvent(pointerEvent(t0, t0 + 120L, MotionEvent.ACTION_UP, listOf(Triple(0, 250f, 400f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
        }
        assertTrue("Unlocked pinch-out must increase zoom smoothly (got ${freeView.zoom} vs $fz0)", freeView.zoom > fz0 * 1.15f)
        assertTrue("Zoom must stay bounded & finite", freeView.zoom.isFinite() && freeView.zoom <= 2.6f)
        assertTrue("panX must stay finite", freeView.panX.isFinite())
        assertTrue("panY must stay finite", freeView.panY.isFinite())
    }

    @Test
    fun test05_continuousVerticalPages_renderAndHitTestIndependently() {
        val pages = samplePages3()
        val view = createMeasuredCanvas(pages)
        val hitPageIds = mutableListOf<String>()
        view.onStrokeFinished = { pgId, _ -> hitPageIds.add(pgId) }

        val t0 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            // Scroll to Page 2 (Dark Grid) and draw
            view.scrollToPage(1)
            view.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, 640f, 300f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 20L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 720f, 310f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 40L, MotionEvent.ACTION_UP, listOf(Triple(0, 720f, 310f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))

            // Scroll to Page 3 (Cream Dotted) and draw
            view.scrollToPage(2)
            view.dispatchTouchEvent(pointerEvent(t0 + 60L, t0 + 60L, MotionEvent.ACTION_DOWN, listOf(Triple(0, 640f, 300f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0 + 60L, t0 + 80L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 720f, 310f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0 + 60L, t0 + 100L, MotionEvent.ACTION_UP, listOf(Triple(0, 720f, 310f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))

            // Scroll back to Page 1 -> verify Page 1 is White AND verify bottom edge of Page 1 pixel color
            view.scrollToPage(0)
            val bmp = Bitmap.createBitmap(1280, 800, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bmp))
            val p1Pixel = bmp.getPixel(640, 200)
            assertEquals("Page 1 must render WHITE background", PaperColor.WHITE.bgArgb.toInt(), p1Pixel)
            bmp.recycle()

            // Scroll to Page 2 -> verify Page 2 is Dark (#11100E)
            view.scrollToPage(1)
            val bmp2 = Bitmap.createBitmap(1280, 800, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bmp2))
            val p2Pixel = bmp2.getPixel(640, 200)
            assertTrue(
                "Page 2 must render DARK background (got ${Integer.toHexString(p2Pixel)})",
                android.graphics.Color.red(p2Pixel) < 60 && android.graphics.Color.green(p2Pixel) < 60,
            )
            bmp2.recycle()
        }

        assertEquals(listOf("pg-2", "pg-3"), hitPageIds)
    }

    @Test
    fun test06_autoBeautify_helloFullAndReMergeHellPlusO() = runBlocking {
        val engine = BeautifyEngine(ctx)
        val ready = engine.ensureModelReady("en-US")
        Log.i("NoteFlowDeepTest", "ML Kit en-US ready=$ready status=${engine.statusFor("en-US")}")
        assertTrue("ML Kit en-US model must download & be ready on emulator", ready)

        val hStroke = strokeOf(
            "h",
            listOf(100f to 100f, 100f to 190f, 100f to 145f, 118f to 132f, 134f to 142f, 136f to 190f),
            baseTime = 100L,
        )
        val eStroke = strokeOf(
            "e",
            listOf(158f to 165f, 192f to 160f, 186f to 140f, 162f to 144f, 158f to 172f, 174f to 190f, 196f to 184f),
            baseTime = 400L,
        )
        val l1Stroke = strokeOf(
            "l1",
            listOf(216f to 100f, 218f to 182f, 226f to 190f),
            baseTime = 700L,
        )
        val l2Stroke = strokeOf(
            "l2",
            listOf(246f to 100f, 248f to 182f, 256f to 190f),
            baseTime = 950L,
        )
        val oPoints = (0..14).map { i ->
            val a = i * (2.0 * Math.PI / 14.0)
            (292f + cos(a).toFloat() * 19f) to (166f + sin(a).toFloat() * 23f)
        }
        val oStroke = strokeOf("o", oPoints, baseTime = 1200L)

        // Part A: Full "hello" in one batch
        val fullRes = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(hStroke, eStroke, l1Stroke, l2Stroke, oStroke),
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        assertTrue("Expected replacement for 'hello'", fullRes.isNotEmpty())
        val recognizedFull = fullRes.first().textItem.text
        Log.i("NoteFlowDeepTest", "FULL 'hello' => '$recognizedFull' alts=${fullRes.first().alternatives}")
        assertTrue(
            "Expected 'hello', got '$recognizedFull' (alts=${fullRes.first().alternatives})",
            recognizedFull.equals("hello", ignoreCase = true),
        )

        // Part B: Simulate writing "hell" -> pause -> Auto-Beautify -> then writing "o" right after!
        val hellRes = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(hStroke, eStroke, l1Stroke, l2Stroke),
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        assertTrue("Expected replacement for 'hell'", hellRes.isNotEmpty())
        val hellItem = hellRes.first().textItem
        Log.i("NoteFlowDeepTest", "STEP1 'hell' => '${hellItem.text}'")

        val mergeRes = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(oStroke),
            existingTexts = listOf(hellItem),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        assertTrue("Expected re-merge replacement for 'hell' + 'o'", mergeRes.isNotEmpty())
        val mergedText = mergeRes.first().textItem.text
        Log.i("NoteFlowDeepTest", "STEP2 'hell' + 'o' => '$mergedText' replacedId=${mergeRes.first().replacedTextId}")
        assertNotNull("Re-merge must replace the previous 'hell' item", mergeRes.first().replacedTextId)
        assertTrue(
            "Expected re-merged 'hello', got '$mergedText' (alts=${mergeRes.first().alternatives})",
            mergedText.equals("hello", ignoreCase = true),
        )

        // Part C: Slanted +12 deg "hello" (messy upward writing!)
        val rad = Math.toRadians(-12.0)
        val cx = 200f
        val cy = 155f
        val slant = listOf(hStroke, eStroke, l1Stroke, l2Stroke, oStroke).map { s ->
            s.copy(
                id = "${s.id}-slant",
                points = s.points.map { p ->
                    val dx = p.x - cx
                    val dy = p.y - cy
                    p.copy(
                        x = (dx * cos(rad) - dy * sin(rad) + cx).toFloat(),
                        y = (dx * sin(rad) + dy * cos(rad) + cy).toFloat(),
                    )
                },
            )
        }
        val slantRes = engine.recognizeAndBuildReplacements(
            pendingStrokes = slant,
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        val slantText = slantRes.firstOrNull()?.textItem?.text.orEmpty()
        Log.i("NoteFlowDeepTest", "SLANTED(-12deg) 'hello' => '$slantText' alts=${slantRes.firstOrNull()?.alternatives}")
        assertTrue(
            "Expected slanted 'hello', got '$slantText'",
            slantText.equals("hello", ignoreCase = true),
        )

        // A genuine space must produce two independently selectable, reversible words.
        val first = listOf(hStroke, eStroke, l1Stroke, l2Stroke, oStroke)
        val second = first.map { stroke ->
            stroke.copy(id = "next-" + stroke.id, points = stroke.points.map { it.copy(x = it.x + 280f, t = it.t + 2000) })
        }
        val pair = engine.recognizeAndBuildReplacements(first + second, emptyList(), "en-US", "caveat", PaperTemplate.GRID)
        assertEquals(listOf(first, second), pair.map { it.textItem.sourceStrokes })
        assertEquals(pair.first().textItem.baselineY, pair.last().textItem.baselineY, 0.5f)
        val afterPause = engine.recognizeAndBuildReplacements(
            second, listOf(fullRes.first().textItem), "en-US", "caveat", PaperTemplate.GRID,
        )
        assertEquals(second, afterPause.single().textItem.sourceStrokes)
        assertEquals(null, afterPause.single().replacedTextId)

        engine.close()
    }

    @Test
    fun test07_pdfExporter_and_gzipCodec_multiPageRoundTrip() {
        val pages = listOf(
            PageData(
                id = "p1", index = 0, paperColor = PaperColor.WHITE.id, paperTemplate = PaperTemplate.BLANK.id,
                content = PageContent(texts = listOf(BeautifiedTextItem(text = "Hello Xiaomi Pad 8", x = 100f, baselineY = 200f, fontSize = 52f, colorArgb = 0xFF1A1A1F))),
            ),
            PageData(
                id = "p2", index = 1, paperColor = PaperColor.BLACK.id, paperTemplate = PaperTemplate.GRID.id,
                content = PageContent(strokes = listOf(strokeOf("s1", listOf(100f to 100f, 300f to 160f), 100L))),
            ),
            PageData(
                id = "p3", index = 2, paperColor = PaperColor.CREAM.id, paperTemplate = PaperTemplate.DOTTED.id,
                content = PageContent(shapes = listOf(ShapeItem(left = 100f, top = 100f, right = 420f, bottom = 300f, strokeColorArgb = 0xFF23201B))),
            ),
        )
        // Gzip codec round-trip
        val encoded = GzipCodec.encodePage(pages[0].content)
        val decoded = GzipCodec.decodePage(encoded)
        assertEquals("Hello Xiaomi Pad 8", decoded.texts.first().text)
        assertTrue("Encoded page must stay tiny for Spark free tier", encoded.length < 2000)

        // PDF multi-page export + real PdfRenderer verification
        val meta = NoteMeta(id = "pdf-test", title = "Deep Test Note", pageCount = 3)
        val file = PdfExporter.exportToFile(ctx, meta, pages)
        assertTrue("PDF must exist and be non-empty", file.exists() && file.length() > 1000L)
        val header = file.inputStream().use { val b = ByteArray(5); it.read(b); String(b) }
        assertEquals("%PDF-", header)
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        assertEquals("PDF must contain all 3 pages", 3, renderer.pageCount)
        renderer.close()
        pfd.close()
        file.delete()
    }

    @Test
    fun test09_perPagePaperFormatAndPersistenceAndMixedPdf() {
        val store = com.noteflow.pad.data.LocalStore(ctx)
        val noteId = "mixed-format-test-${System.currentTimeMillis()}"
        val p1 = PageData(
            id = "mix-p1",
            index = 0,
            paperColor = PaperColor.WHITE.id,
            paperTemplate = PaperTemplate.BLANK.id,
            aspectRatio = AspectRatioOption.A4.id,
            content = PageContent(aspectRatio = AspectRatioOption.A4.id),
        )
        val p2 = PageData(
            id = "mix-p2",
            index = 1,
            paperColor = PaperColor.BLACK.id,
            paperTemplate = PaperTemplate.GRID.id,
            aspectRatio = AspectRatioOption.A4_LAND.id,
            content = PageContent(aspectRatio = AspectRatioOption.A4_LAND.id),
        )
        val meta = NoteMeta(
            id = noteId,
            title = "Mixed Orientation Note",
            aspectRatio = AspectRatioOption.UNLIMITED.id,
            pageCount = 2,
        )
        store.upsertNote(meta)
        store.savePage(noteId, p1)
        store.savePage(noteId, p2)

        val reloaded = store.loadPages(noteId)
        assertEquals("Both pages must persist after reload", 2, reloaded.size)
        assertEquals(AspectRatioOption.A4, reloaded[0].effectiveAspectRatio(meta.aspectRatio))
        assertEquals(PaperColor.WHITE.id, reloaded[0].paperColor)
        assertEquals(AspectRatioOption.A4_LAND, reloaded[1].effectiveAspectRatio(meta.aspectRatio))
        assertEquals(PaperColor.BLACK.id, reloaded[1].paperColor)
        assertEquals(PaperTemplate.GRID.id, reloaded[1].paperTemplate)

        // Verify live canvas preserves independent Page 1 Portrait & Page 2 Landscape and refitPage stays on Page 2
        val view = createMeasuredCanvas(listOf(reloaded[0]), zoomLocked = false)
        var lastVisiblePage = 0
        val hitPages = mutableListOf<String>()
        view.onVisiblePageChanged = { lastVisiblePage = it }
        view.onStrokeFinished = { pgId, _ -> hitPages.add(pgId) }

        inst.runOnMainSync {
            // Simulate adding Page 2 while calling scrollToPageId BEFORE view.pages updates (old race!)
            view.scrollToPageId(reloaded[1].id)
            view.pages = reloaded
            assertEquals("Pending scrollToPageId must land on Page 2 (index 1)", 1, lastVisiblePage)
            view.refitPage(1)
            assertEquals("refitPage(1) must keep user on Page 2 (never jump to Page 1!)", 1, lastVisiblePage)

            val t0 = SystemClock.uptimeMillis()
            view.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, 640f, 300f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 720f, 310f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 32L, MotionEvent.ACTION_UP, listOf(Triple(0, 760f, 315f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        assertEquals(listOf("mix-p2"), hitPages)

        // Verify mixed-orientation PDF export (Page 1 portrait, Page 2 landscape!)
        val pdfFile = PdfExporter.exportToFile(ctx, meta, reloaded)
        assertTrue(pdfFile.exists())
        val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        assertEquals(2, renderer.pageCount)
        val rPage1 = renderer.openPage(0)
        val rPage2 = renderer.openPage(1)
        assertTrue("PDF Page 1 must be portrait (${rPage1.width}x${rPage1.height})", rPage1.height > rPage1.width)
        assertTrue("PDF Page 2 must be landscape (${rPage2.width}x${rPage2.height})", rPage2.width > rPage2.height)
        rPage1.close()
        rPage2.close()
        renderer.close()
        pfd.close()
        pdfFile.delete()
        store.deleteNotePages(noteId)
        store.saveNotes(store.loadNotes().filterNot { it.id == noteId })
    }

    @Test
    fun test10_swipeReliability_missingHoverExit_rollingFinger_popoverRecovery() {
        val view = createMeasuredCanvas(samplePages3(), zoomLocked = false)
        var strokes = 0
        view.onStrokeFinished = { _, _ -> strokes++ }

        // 1. Simulate Xiaomi Focus Pen hover ENTER/MOVE with NO HOVER_EXIT (common HyperOS drop!)
        val th = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            view.dispatchGenericMotionEvent(
                pointerEvent(th, th, MotionEvent.ACTION_HOVER_ENTER, listOf(Triple(0, 400f, 300f)), listOf(MotionEvent.TOOL_TYPE_STYLUS))
            )
            view.dispatchGenericMotionEvent(
                pointerEvent(th, th + 10L, MotionEvent.ACTION_HOVER_MOVE, listOf(Triple(0, 420f, 310f)), listOf(MotionEvent.TOOL_TYPE_STYLUS))
            )
        }
        // After hover goes stale (>400ms), swiping MUST recover automatically!
        Thread.sleep(450L)

        // 2. Simulate 5 consecutive thumb/finger swipes that roll mid-drag (touchMajor 96px -> 112px, size 0.25 -> 0.36)
        var lastY = view.panY
        for (swipe in 1..5) {
            val t0 = SystemClock.uptimeMillis()
            val dir = if (swipe % 2 == 1) -1f else 1f
            inst.runOnMainSync {
                view.dispatchTouchEvent(
                    pointerEvent(
                        t0, t0, MotionEvent.ACTION_DOWN,
                        listOf(Triple(0, 600f, 500f)),
                        listOf(MotionEvent.TOOL_TYPE_FINGER),
                        touchMajors = listOf(84f), sizes = listOf(0.24f),
                    )
                )
                for (step in 1..6) {
                    view.dispatchTouchEvent(
                        pointerEvent(
                            t0, t0 + step * 16L, MotionEvent.ACTION_MOVE,
                            listOf(Triple(0, 600f, 500f + dir * step * 48f)),
                            listOf(MotionEvent.TOOL_TYPE_FINGER),
                            touchMajors = listOf(84f + step * 5f), sizes = listOf(0.24f + step * 0.02f),
                        )
                    )
                }
                view.dispatchTouchEvent(
                    pointerEvent(
                        t0, t0 + 120L, MotionEvent.ACTION_UP,
                        listOf(Triple(0, 600f, 500f + dir * 288f)),
                        listOf(MotionEvent.TOOL_TYPE_FINGER),
                        touchMajors = listOf(100f), sizes = listOf(0.32f),
                    )
                )
            }
            val delta = view.panY - lastY
            assertTrue("Swipe #$swipe must move viewport (dir=$dir, delta=$delta)", if (dir < 0) delta < -120f else delta > 120f)
            lastY = view.panY
        }

        // 3. Draw a real stylus stroke, wait past the 900 ms palm guard, verify swiping works again!
        val ts = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(ts, ts, MotionEvent.ACTION_DOWN, listOf(Triple(0, 300f, 300f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(ts, ts + 20L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 420f, 310f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(ts, ts + 40L, MotionEvent.ACTION_UP, listOf(Triple(0, 460f, 315f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        assertEquals("Real stylus stroke must record", 1, strokes)
        Thread.sleep(950L)

        // 4. Simulate popover dismissing with a DROPPED ACTION_UP, then a brand-new swipe!
        val tp = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            view.isPopoverOpen = true
            view.dispatchTouchEvent(pointerEvent(tp, tp, MotionEvent.ACTION_DOWN, listOf(Triple(0, 500f, 400f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
            view.isPopoverOpen = false
        }
        val beforeRecoveryY = view.panY
        val tr = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(tr, tr, MotionEvent.ACTION_DOWN, listOf(Triple(0, 600f, 550f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
            for (step in 1..6) {
                view.dispatchTouchEvent(pointerEvent(tr, tr + step * 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 600f, 550f - step * 45f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
            }
            view.dispatchTouchEvent(pointerEvent(tr, tr + 110L, MotionEvent.ACTION_UP, listOf(Triple(0, 600f, 280f)), listOf(MotionEvent.TOOL_TYPE_FINGER)))
        }
        assertTrue("Swipe must recover even after dropped popover ACTION_UP (got ${view.panY} vs $beforeRecoveryY)", view.panY < beforeRecoveryY - 120f)
        assertEquals("No stray finger ink during swipes", 1, strokes)

        // 5. Uncalibrated driver values: size=1.0f & touchMajor=0.0f (exact real Android/emulator touch!)
        val beforeUncalY = view.panY
        val tu = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            view.dispatchTouchEvent(
                pointerEvent(
                    tu, tu, MotionEvent.ACTION_DOWN,
                    listOf(Triple(0, 600f, 650f)),
                    listOf(MotionEvent.TOOL_TYPE_FINGER),
                    touchMajors = listOf(0f), sizes = listOf(1.0f),
                )
            )
            for (step in 1..6) {
                view.dispatchTouchEvent(
                    pointerEvent(
                        tu, tu + step * 16L, MotionEvent.ACTION_MOVE,
                        listOf(Triple(0, 600f, 650f - step * 50f)),
                        listOf(MotionEvent.TOOL_TYPE_FINGER),
                        touchMajors = listOf(0f), sizes = listOf(1.0f),
                    )
                )
            }
            view.dispatchTouchEvent(
                pointerEvent(
                    tu, tu + 120L, MotionEvent.ACTION_UP,
                    listOf(Triple(0, 600f, 350f)),
                    listOf(MotionEvent.TOOL_TYPE_FINGER),
                    touchMajors = listOf(0f), sizes = listOf(1.0f),
                )
            )
        }
        assertTrue(
            "Uncalibrated size=1.0f/major=0.0f finger MUST swipe smoothly (got ${view.panY} vs $beforeUncalY)",
            view.panY < beforeUncalY - 150f,
        )
        assertEquals("Still zero stray finger ink", 1, strokes)
    }

    @Test
    fun test11_textIsAboutAsLargeAsItWasWritten() = runBlocking {
        val engine = BeautifyEngine(ctx)
        assertTrue(engine.ensureModelReady("en-US"))

        // "hello", 90 units tall at a scale of 1
        fun makeHello(yOffset: Float, scaleY: Float, idPrefix: String, scaleX: Float = 1f): List<InkStroke> {
            fun x(v: Float) = 100f + (v - 100f) * scaleX
            fun at(vararg p: Pair<Float, Float>) = p.map { (px, py) -> x(px) to (py * scaleY + yOffset) }
            val h = strokeOf("${idPrefix}h", at(100f to 100f, 100f to 190f, 100f to 145f, 118f to 132f, 134f to 142f, 136f to 190f), 100L)
            val e = strokeOf("${idPrefix}e", at(158f to 165f, 192f to 160f, 186f to 140f, 162f to 144f, 158f to 172f, 174f to 190f, 196f to 184f), 400L)
            val l1 = strokeOf("${idPrefix}l1", at(216f to 100f, 218f to 182f, 226f to 190f), 700L)
            val l2 = strokeOf("${idPrefix}l2", at(246f to 100f, 248f to 182f, 256f to 190f), 950L)
            val oPts = (0..14).map { i ->
                val a = i * (2.0 * Math.PI / 14.0)
                (292f + cos(a).toFloat() * 19f) to (166f + sin(a).toFloat() * 23f)
            }
            return listOf(h, e, l1, l2, strokeOf("${idPrefix}o", at(*oPts.toTypedArray()), 1200L))
        }

        /** Writes the words one after the other, each at a scale and on a baseline, and returns what is on the page then. */
        suspend fun page(paper: PaperTemplate, vararg words: Pair<Float, Float>): List<BeautifiedTextItem> {
            var texts = listOf<BeautifiedTextItem>()
            words.forEachIndexed { i, (scale, baseline) ->
                for (res in engine.recognizeAndBuildReplacements(makeHello(baseline - 190f * scale, scale, "$paper$i", scaleX = scale), texts, "en-US", "caveat", paper)) {
                    val old = res.replacedTextId
                    texts = if (old == null) texts + res.textItem else texts.map { if (it.id == old) res.textItem else it }
                }
            }
            Log.i("NoteFlowDeepTest", "Written on $paper: ${words.toList()} typed: ${texts.map { "${it.text} ${it.fontSize} at ${it.baselineY}" }}")
            assertEquals("Every word was read", words.size, texts.size)
            return texts
        }
        fun tall(item: BeautifiedTextItem) = TextSizing.letters(ctx, item.fontId, item.text).height * item.fontSize
        for (paper in listOf(PaperTemplate.LINED, PaperTemplate.GRID, PaperTemplate.BLANK)) {
            // On different rows, from small print to a title
            val scales = listOf(0.65f, 0.4f, 1f, 0.5f)
            val sizes = page(paper, *scales.zip(listOf(218f, 330f, 498f, 666f)).toTypedArray())
            for ((scale, item) in scales.zip(sizes)) {
                val ratio = tall(item) / (90f * scale)
                assertTrue("Written at $scale on $paper it is $ratio times as tall", ratio in 0.85f..1.2f)
            }
            // Rows that differ as much as those of an even hand get one size.
            val even = page(paper, 0.52f to 218f, 0.47f to 330f, 0.55f to 442f)
            assertEquals("One size on $paper", 1, even.map { it.fontSize }.distinct().size)

            // Text that was made larger by hand gets back to the size that it was converted in.
            val rule = PageRenderer.RULED_SPACING.takeIf { paper == PaperTemplate.LINED }
            for ((texts, tolerance) in listOf(even to 0.01f, sizes to 0.06f)) for (one in texts) {
                fun scaling(page: PageContent) = SelectionScaling(ctx, page, setOf(one.id), 1240f, 1754f, rule)
                val larger = scaling(PageContent(texts = texts)).by(1.5f)
                val again = scaling(larger).standard().texts.first { it.id == one.id }
                assertEquals("The default size on $paper", one.fontSize, again.fontSize, tolerance * one.fontSize)
            }
        }

        // On ruled paper the words stand on the rules, whatever their size.
        val rTall = engine.recognizeAndBuildReplacements(makeHello(103f, 1.24f, "rt"), emptyList(), "en-US", "caveat", PaperTemplate.LINED)
        assertTrue(rTall.isNotEmpty())
        val firstItem = rTall.first().textItem

        val rShort = engine.recognizeAndBuildReplacements(makeHello(350f, 0.75f, "rs"), listOf(firstItem), "en-US", "caveat", PaperTemplate.LINED)
        assertTrue(rShort.isNotEmpty())
        val secondItem = rShort.first().textItem

        val rNextLine = engine.recognizeAndBuildReplacements(makeHello(427f, 1.30f, "rn"), listOf(firstItem, secondItem), "en-US", "caveat", PaperTemplate.LINED)
        assertTrue(rNextLine.isNotEmpty())
        val thirdItem = rNextLine.first().textItem

        Log.i("NoteFlowDeepTest", "RULED sizes: tall=${firstItem.fontSize} short=${secondItem.fontSize} next=${thirdItem.fontSize} baselines=${firstItem.baselineY}/${secondItem.baselineY}/${thirdItem.baselineY}")
        // Their letters are much taller but no wider.
        assertTrue("Lower letters stay smaller: ${firstItem.fontSize} ${secondItem.fontSize}", firstItem.fontSize > 1.15f * secondItem.fontSize)
        assertEquals("Letters as tall as the first ones get their size", firstItem.fontSize, thirdItem.fontSize, 0.5f)
        // Each baseline must sit cleanly on a ruled line multiple of 56f minus 6f!
        listOf(firstItem, secondItem, thirdItem).forEach { item ->
            val rem = abs(((item.baselineY + 6f) % 56f))
            assertTrue("Baseline ${item.baselineY} must snap to ruled line (rem=$rem)", rem < 0.5f || abs(rem - 56f) < 0.5f)
        }
        // What was written halfway between two rules was meant to stand there.
        val between = engine.recognizeAndBuildReplacements(makeHello(120f, 1.24f, "rb"), emptyList(), "en-US", "caveat", PaperTemplate.LINED).single().textItem
        assertEquals("Text stays where it was written", 120f + 190f * 1.24f, between.baselineY, 4f)

        // Text that was resized by hand has no say in how large the next title gets.
        val heading = firstItem.copy(fontSize = 90f, createdAt = 0L)
        for (paper in listOf(PaperTemplate.GRID, PaperTemplate.BLANK, PaperTemplate.DOTTED, PaperTemplate.LINED)) {
            val small = engine.recognizeAndBuildReplacements(makeHello(700f, 0.65f, "small"), emptyList(), "en-US", "caveat", paper)
            val large = engine.recognizeAndBuildReplacements(makeHello(0f, 2.1f, "large"), listOf(heading), "en-US", "caveat", paper)
            assertTrue("Expected text on $paper", small.isNotEmpty() && large.isNotEmpty())
            val (smallSize, largeSize) = (small + large).map { it.textItem.fontSize }
            Log.i("NoteFlowDeepTest", "Written sizes $paper small=$smallSize large=$largeSize")
            // These letters are three times as tall but no wider.
            assertTrue("Large writing stays larger on $paper: $smallSize $largeSize", largeSize > 1.6f * smallSize)
        }
        // A fixed size ignores how large the writing is.
        for (scale in listOf(0.65f, 2.1f)) {
            val fixed = engine.recognizeAndBuildSmartContent(
                pendingStrokes = makeHello(700f, scale, "fixed"), existingTexts = emptyList(), existingShapes = emptyList(),
                languageTag = "en-US", fontId = "caveat", template = PaperTemplate.LINED, textSize = TextSizeChoice(TextSizeChoice.ORDINARY),
            ).textReplacements
            assertEquals(TextSizing.defaultSize(ctx, "caveat"), fixed.first().textItem.fontSize, 0.01f)
        }

        engine.close()
    }

    @Test
    fun test12_pageReorderDuplicateDeletePersistence() {
        val store = com.noteflow.pad.data.LocalStore(ctx)
        val noteId = "reorder-test-${System.currentTimeMillis()}"
        val pA = PageData(id = "pg-A", index = 0, paperColor = PaperColor.BLACK.id, paperTemplate = PaperTemplate.GRID.id, aspectRatio = AspectRatioOption.UNLIMITED.id)
        val pB = PageData(id = "pg-B", index = 1, paperColor = PaperColor.WHITE.id, paperTemplate = PaperTemplate.BLANK.id, aspectRatio = AspectRatioOption.A4_LAND.id)
        val pC = PageData(id = "pg-C", index = 2, paperColor = PaperColor.CREAM.id, paperTemplate = PaperTemplate.DOTTED.id, aspectRatio = AspectRatioOption.A5.id)
        listOf(pA, pB, pC).forEach { store.savePage(noteId, it) }

        // Move Page C (index 2) to top (index 0) and persist reindexed order
        val list = store.loadPages(noteId).toMutableList()
        val moved = list.removeAt(2)
        list.add(0, moved)
        list.forEachIndexed { idx, pg -> store.savePage(noteId, pg.copy(index = idx)) }

        val reloaded = store.loadPages(noteId)
        assertEquals(listOf("pg-C", "pg-A", "pg-B"), reloaded.map { it.id })
        assertEquals(listOf(0, 1, 2), reloaded.map { it.index })
        assertEquals(PaperColor.CREAM.id, reloaded[0].paperColor)
        assertEquals(AspectRatioOption.A4_LAND.id, reloaded[2].aspectRatio)

        // Delete middle page (pg-A) and re-index
        store.deletePage(noteId, "pg-A")
        val afterDel = store.loadPages(noteId).toMutableList()
        afterDel.forEachIndexed { idx, pg -> store.savePage(noteId, pg.copy(index = idx)) }
        val finalReload = store.loadPages(noteId)
        assertEquals(listOf("pg-C", "pg-B"), finalReload.map { it.id })
        assertEquals(listOf(0, 1), finalReload.map { it.index })

        store.deleteNotePages(noteId)
    }

    @Test
    fun test13_radialMenu_holdTriggersWithoutInk_andMoveCancelsHold() {
        val view = createMeasuredCanvas(samplePages3(), zoomLocked = false)
        var radialOpened = 0
        var radialX = -1f
        var radialY = -1f
        var strokes = 0
        view.onRadialMenuRequested = { x, y ->
            radialOpened++
            radialX = x
            radialY = y
        }
        view.onStrokeFinished = { _, _ -> strokes++ }

        // 1. Stationary stylus hold (>420ms) MUST open radial menu and commit ZERO ink!
        val t0 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, 620f, 380f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        Thread.sleep(520L)
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 520L, MotionEvent.ACTION_UP, listOf(Triple(0, 620f, 380f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        assertEquals("Stationary stylus hold must open radial palette once", 1, radialOpened)
        assertEquals(620f, radialX, 1f)
        assertEquals(380f, radialY, 1f)
        assertEquals("Hold gesture must leave ZERO stray ink dot", 0, strokes)

        // 2. Normal writing stroke moving >12dp quickly MUST cancel radial timer & draw normally!
        val t1 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(t1, t1, MotionEvent.ACTION_DOWN, listOf(Triple(0, 400f, 300f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t1, t1 + 20L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 500f, 305f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        Thread.sleep(500L)
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(t1, t1 + 520L, MotionEvent.ACTION_UP, listOf(Triple(0, 540f, 308f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        assertEquals("Moving stylus stroke must NOT open radial menu", 1, radialOpened)
        assertEquals("Moving stylus stroke must record ink normally", 1, strokes)

        // 3. A small letter, written slowly, stays near its start. It is ink all the same. So is a short rest right after a stroke.
        val radius = 4.5f * inst.targetContext.resources.displayMetrics.density
        fun draw(points: List<Pair<Float, Float>>, stepMs: Long) {
            val t = SystemClock.uptimeMillis()
            for ((i, p) in points.withIndex()) {
                val action = if (i == 0) MotionEvent.ACTION_DOWN else if (i == points.lastIndex) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE
                inst.runOnMainSync {
                    view.dispatchTouchEvent(pointerEvent(t, SystemClock.uptimeMillis(), action, listOf(Triple(0, p.first, p.second)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
                }
                Thread.sleep(stepMs)
            }
        }
        Thread.sleep(700L)
        draw((0..24).map { i -> val a = Math.PI * 2 * i / 24; 400f + radius * (1f - Math.cos(a).toFloat()) to 300f + radius * Math.sin(a).toFloat() }, stepMs = 30L)
        assertEquals("A small letter must NOT open radial menu", 1, radialOpened)
        assertEquals("A small letter must record ink normally", 2, strokes)
        draw(List(6) { 430f + it to 300f } + (1..5).map { 435f + 20f * it to 300f }, stepMs = 90L)
        assertEquals("A short rest within a word must NOT open radial menu", 1, radialOpened)
        assertEquals("A short rest within a word must record ink normally", 3, strokes)

        // 4. Focus Pen secondary button click opens radial palette instantly!
        val t2 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
            val pc = arrayOf(MotionEvent.PointerCoords().apply { x = 700f; y = 420f; pressure = 0.6f })
            val ev = MotionEvent.obtain(t2, t2, MotionEvent.ACTION_DOWN, 1, props, pc, 0, MotionEvent.BUTTON_STYLUS_SECONDARY, 1f, 1f, 0, 0, 0, 0)
            view.dispatchTouchEvent(ev)
        }
        assertEquals("Secondary stylus button must open radial menu instantly", 2, radialOpened)
        assertEquals("No extra ink from secondary button click", 3, strokes)
    }

    @Test
    fun test14_radialMenu_holdSlideReleaseAndSharedHitTest() {
        val view = createMeasuredCanvas(samplePages3(), zoomLocked = false)
        var opened = false
        val drags = mutableListOf<Pair<Float, Float>>()
        var releasedAt: Pair<Float, Float>? = null
        var strokes = 0
        view.onRadialMenuRequested = { _, _ -> opened = true }
        view.onRadialDragChanged = { x, y -> drags.add(x to y) }
        view.onRadialDragRelease = { x, y -> releasedAt = x to y }
        view.onStrokeFinished = { _, _ -> strokes++ }

        // Hold stylus still -> keep holding -> slide UP onto Pen wedge -> lift!
        val t0 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, 620f, 380f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        val deadline = SystemClock.uptimeMillis() + 1200L
        while (!opened && SystemClock.uptimeMillis() < deadline) {
            Thread.sleep(40L)
            inst.waitForIdleSync()
        }
        assertTrue("Radial menu must open on hold", opened)
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 520L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 620f, 280f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 540L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 620f, 230f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 560L, MotionEvent.ACTION_UP, listOf(Triple(0, 620f, 230f)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        assertTrue("Drag events MUST be forwarded while holding stylus (got ${drags.size})", drags.size >= 2)
        assertEquals(620f, releasedAt?.first ?: -1f, 1f)
        assertEquals(230f, releasedAt?.second ?: -1f, 1f)
        assertEquals("Hold-slide-release MUST leave ZERO ink", 0, strokes)

        // The editor reads the same place on its ring: straight up from the pen is the marker.
        val radius = 112f * inst.targetContext.resources.displayMetrics.density
        assertEquals(
            RadialHit.ToolWedge(EditorTool.HIGHLIGHTER),
            RadialPaletteGeometry.hitTest(0f, -0.7f * radius, radius, presetCount = 3, sliding = true),
        )
    }

    /** Pages that fill the width: edge to edge, whatever is dragged, and as wide as before after a turn of the device. */
    @Test
    fun test26_fullScreenPages_fillTheWidthAndStayAnchored() {
        val pages = listOf(
            PageData(id = "wide-0", index = 0, aspectRatio = AspectRatioOption.A4.id),
            PageData(id = "wide-1", index = 1, aspectRatio = AspectRatioOption.A5.id),
            PageData(id = "wide-2", index = 2, aspectRatio = AspectRatioOption.A4_LAND.id),
        )
        val view = createMeasuredCanvas(pages)
        fun lay(w: Int, h: Int) = view.lay(w, h)
        fun drag(dx: Float, dy: Float) = view.drag(dx, dy)
        fun assertSpans(what: String, page: Int, left: Float, right: Float) = main {
            val ratio = pages[page].effectiveAspectRatio(AspectRatioOption.UNLIMITED.id)
            val y = view.height * 0.5f
            val a = view.screenToPageCoords(left + 1f, y)
            val b = view.screenToPageCoords(right - 1f, y)
            assertEquals("$what: page", pages[page].id, a?.first)
            assertEquals("$what: left edge", 0f, a!!.second, 2f / view.zoom)
            assertEquals("$what: right edge", ratio.pageWidth, b!!.second, 2f / view.zoom)
        }

        val whole = view.zoom
        main { view.setFrame(top = 60f, fillWidth = true) }
        assertSpans("switched on", 0, 0f, 1280f)
        assertTrue("larger than the whole page", view.zoom > whole)

        val y0 = view.panY
        drag(dx = -260f, dy = 0f)
        assertSpans("after a drag to the side", 0, 0f, 1280f)
        assertEquals(y0, view.panY, 1f)
        drag(dx = 90f, dy = -240f)
        assertSpans("after a drag up", 0, 0f, 1280f)
        assertTrue("it scrolls", view.panY < y0 - 180f)

        // The next page has another width. It spans the screen too.
        main { view.scrollToPage(1) }
        assertSpans("the narrower page", 1, 0f, 1280f)
        main { view.scrollToPage(2) }
        assertSpans("the wider page", 2, 0f, 1280f)
        main { view.scrollToPage(0) }

        // Thumbnails at a side take their room, and a turn of the device changes the width.
        main { view.setFrame(top = 60f, left = 214f, fillWidth = true) }
        assertSpans("beside thumbnails", 0, 214f, 1280f)
        assertEquals("right below the bar at the top", 60f, view.panY, 0.01f)
        main { view.setFrame(top = 60f, fillWidth = true) }
        lay(800, 1280)
        assertSpans("turned", 0, 0f, 800f)
        lay(1280, 800)
        assertSpans("turned back", 0, 0f, 1280f)

        // Zoomed in it moves to the sides, but no edge comes in. It cannot be smaller than the screen.
        main { view.stepZoom(1.6f) }
        val wide = view.zoom
        drag(dx = 900f, dy = 0f)
        main { assertEquals("no gap at the left", 0f, view.screenToPageCoords(1f, 400f)!!.second, 2f / view.zoom) }
        repeat(4) { drag(dx = -900f, dy = 0f) }
        main { assertEquals("no gap at the right", 1240f, view.screenToPageCoords(1279f, 400f)!!.second, 2f / view.zoom) }
        assertEquals(wide, view.zoom, 0.001f)
        main { repeat(6) { view.stepZoom(0.6f) } }
        assertSpans("zoomed out as far as it goes", 0, 0f, 1280f)

        main { view.setFrame(top = 60f) }
        assertTrue("the whole page again, with room beside it", view.zoom < wide && view.screenToPageCoords(1f, 400f)!!.second < 0f)
        lay(1000, 1280)
        main { assertEquals("still in the middle after a turn", 620f, view.screenToPageCoords(500f, 400f)!!.second, 2f / view.zoom) }
    }

    /** Short pages in full screen: the one that was opened or jumped to is the current one, whatever comes below it. */
    @Test
    fun test27_shortFullScreenPages_stayTheCurrentOne() {
        val view = createMeasuredCanvas((0..2).map { PageData(id = "short-$it", index = it, aspectRatio = AspectRatioOption.TABLET_16_10.id) })
        var current = 0
        main {
            view.onVisiblePageChanged = { current = it }
            view.setFrame(top = 60f, fillWidth = true, corners = 40f)
        }
        view.lay(800, 1280)
        assertEquals("opened at the first page", 0, current)
        for (page in listOf(1, 2, 0)) {
            main { view.scrollToPage(page) }
            val (id, _, y) = main { view.screenToPageCoords(400f, 61f)!! }
            assertEquals("page $page begins right below the bar", "short-$page", id)
            assertEquals("page $page begins right below the bar", 0f, y, 2f / view.zoom)
            for (dy in listOf(-60f, 60f)) {
                view.drag(0f, dy)
                assertEquals("page $page after a nudge of $dy", page, current)
            }
        }

        // Zoomed in, what is in the middle stays there when thumbnails open and close beside it.
        main {
            view.resetView()
            view.stepZoom(1.6f)
        }
        view.drag(500f, 0f)
        fun placeAt(x: Float) = main { view.screenToPageCoords(x, 300f)!!.second }
        val middle = placeAt(400f)
        assertTrue("the left part of the page: $middle", middle < 600f)
        main { view.setFrame(top = 60f, left = 214f, fillWidth = true, corners = 40f) }
        assertEquals("beside the thumbnails", middle, placeAt(214f + 293f), 3f)
        main { view.setFrame(top = 60f, fillWidth = true, corners = 40f) }
        assertEquals("without them", middle, placeAt(400f), 3f)

        // The first page can be pulled down from under the second bar.
        main {
            view.resetView()
            view.scrollToPage(0)
        }
        view.drag(0f, 420f)
        assertEquals(100f, view.panY, 1f)
        assertEquals(0, current)
    }

    /** A look at the thumbnails doesn't lose the place, not even at the end of the last page. */
    @Test
    fun test28_closingTheThumbnails_returnsToTheSamePlace() {
        val view = createMeasuredCanvas(listOf(PageData(id = "end", index = 0)))
        fun frame(left: Float = 0f, right: Float = 0f) = main { view.setFrame(top = 60f, left = left, right = right, fillWidth = true, corners = 40f) }
        frame()
        view.lay(800, 1280)
        view.drag(0f, -420f)
        val place = main { view.panY }
        assertTrue("at the end of the page: $place", place < -150f)
        frame(left = 214f)
        frame(right = 214f)
        frame()
        assertEquals("back where it was", place, main { view.panY }, 0.5f)

        // Whoever scrolls beside the thumbnails is not thrown back.
        frame(left = 214f)
        view.drag(0f, 200f)
        frame()
        val scrolled = main { view.panY }
        assertTrue("$scrolled after scrolling up from $place", scrolled > place + 100f)
    }

    /** The pen wrote on the page that comes into view below. Nothing leaps, whatever is touched next, and undo goes by that page. */
    @Test
    fun test29_afterWritingFurtherDown_nothingLeaps() {
        val view = createMeasuredCanvas((0..2).map { PageData(id = "leap-$it", index = it, aspectRatio = AspectRatioOption.A4.id) })
        var current = 0
        main {
            view.onVisiblePageChanged = { current = it }
            view.setFrame(top = 60f, fillWidth = true, corners = 40f)
        }
        view.lay(800, 1280)
        view.drag(0f, -190f)
        val (_, _, readAtLine) = main { view.screenToPageCoords(400f, 560f)!! }
        assertEquals("the first page is being read", "leap-0", main { view.screenToPageCoords(400f, 560f)!!.first })
        val penY = 1240f
        assertEquals("the next one begins below", "leap-1", main { view.screenToPageCoords(400f, penY)!!.first })

        val t = SystemClock.uptimeMillis()
        main {
            fun pen(after: Long, action: Int, x: Float) =
                view.dispatchTouchEvent(pointerEvent(t, t + after, action, listOf(Triple(0, x, penY)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            pen(0L, MotionEvent.ACTION_DOWN, 300f)
            for (i in 1..6) pen(i * 8L, MotionEvent.ACTION_MOVE, 300f + i * 20f)
            pen(60L, MotionEvent.ACTION_UP, 420f)
        }
        assertEquals("written on the second page", 1, current)
        fun assertSamePlace(what: String) {
            val (id, _, y) = main { view.screenToPageCoords(400f, 560f)!! }
            assertEquals("$what: page", "leap-0", id)
            assertEquals("$what: place", readAtLine, y, 2f)
            assertEquals("$what: current page", 1, current)
        }
        Thread.sleep(600L)
        // Just enough to count as a scroll, but nothing has moved by then
        val slip = ViewConfiguration.get(ctx).scaledTouchSlop * 0.55f * 1.05f / 1.4142f
        view.drag(slip, slip)
        assertSamePlace("a finger that hardly moves")
        main { view.setFrame(top = 60f, left = 214f, fillWidth = true, corners = 40f) }
        assertEquals("beside the thumbnails", 1, current)
        main { view.setFrame(top = 60f, fillWidth = true, corners = 40f) }
        assertSamePlace("a look at the thumbnails")
        main { view.resetView() }
        assertSamePlace("reset")
        val middle = main { view.screenToPageCoords(400f, 670f)!!.third }
        main { view.stepZoom(1.18f) }
        assertEquals("the zoom button keeps the middle", middle, main { view.screenToPageCoords(400f, 670f)!!.third }, 2f)
        assertEquals("the zoom button keeps the page", 1, current)
    }

    /** What is written at the top of a full-screen page comes to rest below the bars, also below the small ones in the corners. */
    @Test
    fun test30_theFirstLineRestsBelowTheBars() {
        // The bar at the top is solid down to 60: a page begins below it. The second bar floats over the next 40 pixels.
        // 800 pixels for 1240 units: a unit is 0.645 pixels.
        fun opened(firstLineAt: Float?): StylusCanvasView {
            val strokes = if (firstLineAt == null) emptyList() else listOf(strokeOf("first", (0..5).map { (200f + it * 20f) to firstLineAt }, 1000L))
            val view = createMeasuredCanvas(listOf(PageData(id = "rest", index = 0, aspectRatio = AspectRatioOption.A4.id, content = PageContent(strokes = strokes))))
            main { view.setFrame(top = 60f, fillWidth = true, corners = 40f) }
            view.lay(800, 1280)
            main { view.scrollToPage(0) }
            return view
        }
        fun restsWith(firstLineAt: Float?) = opened(firstLineAt).let { main { it.panY } }
        assertEquals("nothing is written", 60f, restsWith(null), 1f)
        assertEquals("far enough down", 60f, restsWith(400f), 1f)
        assertEquals("just below the second bar", 60f, restsWith(120f), 1f)
        assertEquals("the second bar would cover it", 100f, restsWith(20f), 1f)

        // A second bar that comes only floats over the page. What is being read stays where it is.
        val view = opened(120f)
        main { view.setFrame(top = 60f, fillWidth = true, corners = 80f) }
        assertEquals("the page stays while the second bar comes", 60f, main { view.panY }, 1f)
        view.drag(0f, -300f)
        val scrolled = main { view.panY }
        main {
            view.setFrame(top = 60f, fillWidth = true, corners = 40f)
            view.setFrame(top = 60f, fillWidth = true, corners = 80f)
        }
        assertEquals("a page that was scrolled stays", scrolled, main { view.panY }, 0.01f)
    }

    /** A page that has another width than the others comes or goes. The one that is being read stays where it is. */
    @Test
    fun test31_aWiderPageComesAndGoes_theOneBeingReadStays() {
        val narrow = (0..1).map { PageData(id = "narrow-$it", index = it, aspectRatio = AspectRatioOption.A4.id) }
        val wide = PageData(id = "wide", index = 2, aspectRatio = AspectRatioOption.A4_LAND.id)
        val view = createMeasuredCanvas(narrow)
        main { view.setFrame(top = 60f, fillWidth = true, corners = 40f) }
        view.lay(800, 1280)
        main { view.stepZoom(1.6f) }
        view.drag(-500f, -100f)
        val (id, x, y) = main { view.screenToPageCoords(400f, 400f)!! }
        assertEquals("narrow-0", id)
        for ((what, pages) in listOf("with the wide page" to narrow + wide, "without it" to narrow)) {
            main { view.pages = pages }
            val now = main { view.screenToPageCoords(400f, 400f)!! }
            assertEquals("$what: page", id, now.first)
            assertEquals("$what: across", x, now.second, 1.5f)
            assertEquals("$what: down", y, now.third, 1.5f)
        }
    }

    /** The pen comes down while a finger still scrolls. The page spans the width by then, and stays put under the pen. */
    @Test
    fun test32_aPenThatEndsAScroll_findsThePageSettled() {
        val sizes = listOf(AspectRatioOption.A4, AspectRatioOption.A4_LAND, AspectRatioOption.A4)
        val view = createMeasuredCanvas(sizes.mapIndexed { i, size -> PageData(id = "size-$i", index = i, aspectRatio = size.id) })
        var written: InkStroke? = null
        main {
            view.onStrokeFinished = { _, stroke -> written = stroke }
            view.setFrame(top = 60f, fillWidth = true, corners = 40f)
        }
        view.lay(800, 1280)
        val t = SystemClock.uptimeMillis()
        fun send(after: Long, action: Int, vararg at: Pair<Float, Float>) = view.dispatchTouchEvent(
            pointerEvent(
                t, t + after, action, at.mapIndexed { i, (x, y) -> Triple(i, x, y) },
                listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_STYLUS).take(at.size),
            ),
        )
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        val finger = 200f to 200f
        main {
            send(0L, MotionEvent.ACTION_DOWN, 200f to 1000f)
            for (i in 1..8) send(i * 16L, MotionEvent.ACTION_MOVE, 200f to 1000f - i * 100f)
            send(140L, MotionEvent.ACTION_POINTER_DOWN or second, finger, 300f to 700f)
            for (i in 1..6) send(140L + i * 8L, MotionEvent.ACTION_MOVE, finger, (300f + i * 20f) to 700f)
            send(200L, MotionEvent.ACTION_POINTER_UP or second, finger, 420f to 700f)
            send(220L, MotionEvent.ACTION_UP, finger)
        }
        Thread.sleep(420L)
        val left = main { view.screenToPageCoords(1f, 700f)!! }
        val right = main { view.screenToPageCoords(799f, 700f)!! }
        assertEquals("the wide page", "size-1", left.first)
        assertEquals("from its left edge", 0f, left.second, 2f / view.zoom)
        assertEquals("to its right edge", AspectRatioOption.A4_LAND.pageWidth, right.second, 2f / view.zoom)
        val (_, x, y) = main { view.screenToPageCoords(300f, 700f)!! }
        val first = written!!.points.first()
        assertEquals("the ink is where the pen came down", x, first.x, 1f)
        assertEquals(y, first.y, 1f)
    }

    /** With the eraser, "Select", "Text" and drawing fingers, one finger works like the pen. Two still move a full-screen page, without a trace. */
    @Test
    fun test33_twoFingersMoveAFullScreenPage_withEveryTool() {
        val line = strokeOf("kept", (0..20).map { (300f + it * 20f) to 500f }, 1000L)
        val view = createMeasuredCanvas(listOf(PageData(id = "tall", index = 0, content = PageContent(strokes = listOf(line)))))
        val traces = mutableListOf<String>()
        main {
            view.onStrokeFinished = { _, _ -> traces += "stroke" }
            view.onBeforeEraseMutation = { traces += "undo step" }
            view.onEraseContentUpdated = { _, _, _, _ -> traces += "erased" }
            view.onLassoMultiFinished = { _, strokes, _, _ -> if (strokes.isNotEmpty()) traces += "selected" }
            view.onCanvasTapForNewText = { _, _, _ -> traces += "text" }
            view.onTwoFingerUndo = { traces += "undone" }
            view.setFrame(top = 60f, fillWidth = true, corners = 40f)
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        fun swipe(fingers: Int) {
            val y = main { view.panY + 500f * view.zoom }
            val t = SystemClock.uptimeMillis()
            fun send(after: Long, action: Int, count: Int, dy: Float) = view.dispatchTouchEvent(
                pointerEvent(t, t + after, action, (0 until count).map { Triple(it, 420f + it * 160f, y + dy) }, List(count) { MotionEvent.TOOL_TYPE_FINGER }),
            )
            main {
                send(0L, MotionEvent.ACTION_DOWN, 1, 0f)
                if (fingers == 2) send(40L, MotionEvent.ACTION_POINTER_DOWN or second, 2, 0f)
                for (i in 1..8) send(40L + i * 16L, MotionEvent.ACTION_MOVE, fingers, -25f * i)
                if (fingers == 2) send(184L, MotionEvent.ACTION_POINTER_UP or second, 2, -200f)
                send(200L, MotionEvent.ACTION_UP, 1, -200f)
            }
            Thread.sleep(420L)
        }
        for ((what, choose) in listOf<Pair<String, () -> Unit>>(
            "the eraser" to { view.activeTool = EditorTool.ERASER },
            "Select" to { view.activeTool = EditorTool.LASSO },
            "Text" to { view.activeTool = EditorTool.TEXT },
            "drawing fingers" to { view.activeTool = EditorTool.BALLPOINT; view.drawWithFingers = true },
        )) {
            main { choose(); view.scrollToPage(0) }
            val before = main { view.panY }
            swipe(fingers = 2)
            assertTrue("$what: from $before to ${main { view.panY }}", main { view.panY } < before - 120f)
            assertEquals(what, emptyList<String>(), traces)
        }

        main { view.drawWithFingers = false; view.activeTool = EditorTool.ERASER; view.scrollToPage(0) }
        val before = main { view.panY }
        swipe(fingers = 1)
        assertEquals("one finger erases, as before", listOf("undo step", "erased"), traces)
        assertEquals("and moves nothing", before, main { view.panY }, 0.5f)
    }

    /** In the normal view only scrolling changes the current page. Undo, paste and paper go by it, and it may be the one written on last. */
    @Test
    fun test34_turningTheTablet_keepsTheCurrentPage() {
        val view = createMeasuredCanvas((0..1).map { PageData(id = "turn-$it", index = it, aspectRatio = AspectRatioOption.A4.id) })
        var current = 0
        main {
            view.onVisiblePageChanged = { current = it }
            view.setFrame(top = 60f)
        }
        view.lay(800, 1280)
        main { view.resetView() }
        view.drag(0f, -480f)
        assertEquals("the second page begins below the middle", "turn-0", main { view.screenToPageCoords(400f, 560f)!!.first })
        val penY = 1000f
        assertEquals("turn-1", main { view.screenToPageCoords(400f, penY)!!.first })
        val t = SystemClock.uptimeMillis()
        main {
            fun pen(after: Long, action: Int, x: Float) =
                view.dispatchTouchEvent(pointerEvent(t, t + after, action, listOf(Triple(0, x, penY)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            pen(0L, MotionEvent.ACTION_DOWN, 300f)
            for (i in 1..6) pen(i * 8L, MotionEvent.ACTION_MOVE, 300f + i * 20f)
            pen(60L, MotionEvent.ACTION_UP, 420f)
        }
        assertEquals("written on the second page", 1, current)
        view.lay(1280, 800)
        assertEquals("on its side", 1, current)
        view.lay(800, 1280)
        assertEquals("and back", 1, current)
    }

    @Test
    fun test35_twoFingersOnAFullScreenPage_touchNothingOnIt() {
        val content = PageContent(
            texts = listOf(BeautifiedTextItem(id = "word", text = "Word", x = 420f, baselineY = 540f, fontSize = 110f)),
            shapes = listOf(ShapeItem(id = "box", left = 800f, top = 440f, right = 1000f, bottom = 560f)),
        )
        val view = createMeasuredCanvas((0..1).map { PageData(id = "p$it", index = it, aspectRatio = AspectRatioOption.A4.id, content = content) })
        view.lay(800, 1280)
        val seen = mutableListOf<String>()
        var current = 0
        var movedBy = 0f
        var steps = 0
        var mostAtOnce = 0
        main {
            view.onVisiblePageChanged = { current = it }
            view.onSelectTextItem = { _, id -> seen += "text $id" }
            view.onSelectShapeItem = { _, id -> seen += "shape $id" }
            view.onTextDoubleTapped = { _, _ -> seen += "opened" }
            view.onLassoMultiFinished = { _, _, _, _ -> seen += "lasso" }
            view.onMoveSelection = { _, dx, _, commit -> movedBy += dx; steps++; if (commit) seen += "let go" }
            view.onShapeConnectTargetPicked = { _, id -> seen += "connected to $id" }
            view.onEraseContentUpdated = { _, _, _, _ -> seen += "erased" }
            view.onColorPicked = { seen += "color" }
            view.onTwoFingerUndo = { seen += "undone on page ${current + 1}" }
            view.setFrame(top = 60f, fillWidth = true, corners = 40f)
        }

        /**
         * What comes of a finger that lands at (x, y), counted from the top of the first page, alone or with a second one
         * right after it. In a flick both land moving, and the first one is well on its way when the second one comes.
         */
        fun touch(fingers: Int, x: Float, y: Float, dx: Float = 0f, dy: Float = 0f, flick: Boolean = false): List<String> {
            seen.clear()
            val (sx, sy) = main { view.panX + x * view.zoom to view.panY + y * view.zoom }
            val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
            val t = SystemClock.uptimeMillis()
            fun send(after: Long, action: Int, count: Int, part: Float) {
                steps = 0
                view.dispatchTouchEvent(
                    pointerEvent(t, t + after, action, (0 until count).map { Triple(it, sx + it * 90f + dx * part, sy + dy * part) }, List(count) { MotionEvent.TOOL_TYPE_FINGER }),
                )
                mostAtOnce = maxOf(mostAtOnce, steps)
            }
            main {
                val ahead = if (flick) 3 else 0
                send(0L, MotionEvent.ACTION_DOWN, 1, 0f)
                for (i in 1..ahead) send(i * 9L, MotionEvent.ACTION_MOVE, 1, i / 8f)
                if (fingers == 2) send(30L, MotionEvent.ACTION_POINTER_DOWN or second, 2, ahead / 8f)
                if (dx != 0f || dy != 0f) for (i in ahead + 1..8) send(30L + i * 16L, MotionEvent.ACTION_MOVE, fingers, i / 8f)
                if (fingers == 2) send(170L, MotionEvent.ACTION_POINTER_UP or second, 2, 1f)
                send(180L, MotionEvent.ACTION_UP, 1, 1f)
            }
            Thread.sleep(420L)
            return seen.toList()
        }

        val nothing = emptyList<String>()
        for ((what, choose) in listOf<Pair<String, () -> Unit>>(
            "Select" to { view.activeTool = EditorTool.LASSO },
            "connecting" to { view.connectingFromShapeId = "other"; view.selectionPageId = "p0" },
            "the color picker" to { view.connectingFromShapeId = null; view.selectionPageId = null; view.activeTool = EditorTool.EYEDROPPER },
        )) {
            main { choose(); view.scrollToPage(0) }
            val before = main { view.panY }
            assertEquals("$what: a swipe", nothing, touch(2, 460f, 500f, dy = -200f))
            assertTrue("$what: from $before to ${main { view.panY }}", main { view.panY } < before - 120f)
            main { view.scrollToPage(0) }
            assertEquals("$what: a flick", nothing, touch(2, 460f, 500f, dy = -320f, flick = true))
            assertTrue("$what: from $before to ${main { view.panY }}", main { view.panY } < before - 120f)
            main { view.scrollToPage(0) }
            // Two taps on a text with one finger can open it.
            repeat(2) { assertEquals("$what: a tap", listOf("undone on page 1"), touch(2, 460f, 500f)) }
        }

        // The first of the two may land on another page. What they undo is on the current one, whatever the tool.
        for (tool in listOf(EditorTool.ERASER, EditorTool.LASSO, EditorTool.BALLPOINT)) {
            main { view.activeTool = tool; view.scrollToPage(0) }
            val nearTheEnd = main { (view.height - 40f - view.panY) / view.zoom }
            assertEquals("p1", main { view.screenToPageCoords(400f, view.height - 40f)!!.first })
            assertEquals("$tool", listOf("undone on page 1"), touch(2, 460f, nearTheEnd))
        }

        // One finger does what it always did.
        main { view.activeTool = EditorTool.LASSO }
        val rest = main { view.panY }
        assertEquals(listOf("text word", "let go"), touch(1, 460f, 500f))
        movedBy = 0f
        assertEquals(listOf("shape box", "let go"), touch(1, 900f, 500f, dx = -160f))
        assertEquals("all the way, from where the finger came down", -160f / main { view.zoom }, movedBy, 1f)
        movedBy = 0f
        assertEquals(listOf("shape box", "let go"), touch(1, 900f, 500f, dx = 8f))
        assertEquals("a short way, too", 8f / main { view.zoom }, movedBy, 0.1f)
        assertTrue("each step saves the page, and $mostAtOnce came at once", mostAtOnce <= 2)
        assertEquals(listOf("text null", "shape null", "lasso"), touch(1, 200f, 900f, dx = 90f, dy = 60f))
        main { view.connectingFromShapeId = "other"; view.selectionPageId = "p0" }
        assertEquals(listOf("connected to box"), touch(1, 900f, 500f))
        main { view.connectingFromShapeId = null; view.selectionPageId = null; view.activeTool = EditorTool.EYEDROPPER }
        assertEquals(listOf("color"), touch(1, 900f, 500f))
        assertEquals("the page has not moved", rest, main { view.panY }, 0.5f)

        // A pen beside two fingers picks the color where it lifts itself, no matter who leaves first, and nothing is undone.
        val blue = 0xFF3355FFL
        val line = ShapeItem(id = "line", kind = ShapeKind.LINE.id, left = 600f, top = 500f, right = 800f, bottom = 500f, strokeColorArgb = blue, strokeWidth = 60f)
        main {
            view.pages = view.pages.map { it.copy(content = PageContent(shapes = listOf(line))) }
            view.onColorPicked = { seen += if (it == blue) "blue" else "another color" }
        }
        for (penFirst in listOf(true, false)) {
            seen.clear()
            main {
                val t = SystemClock.uptimeMillis()
                fun send(after: Long, action: Int, index: Int, vararg down: Int) = view.dispatchTouchEvent(
                    pointerEvent(
                        t, t + after, action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        down.map { Triple(it, view.panX + listOf(200f, 300f, 700f)[it] * view.zoom, view.panY + 500f * view.zoom) },
                        down.map { if (it == 2) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER },
                    ),
                )
                send(0L, MotionEvent.ACTION_DOWN, 0, 0)
                send(40L, MotionEvent.ACTION_POINTER_DOWN, 1, 0, 1)
                send(140L, MotionEvent.ACTION_POINTER_DOWN, 2, 0, 1, 2)
                if (penFirst) {
                    send(200L, MotionEvent.ACTION_POINTER_UP, 2, 0, 1, 2)
                    send(230L, MotionEvent.ACTION_POINTER_UP, 1, 0, 1)
                    send(240L, MotionEvent.ACTION_UP, 0, 0)
                } else {
                    send(170L, MotionEvent.ACTION_POINTER_UP, 0, 0, 1, 2)
                    send(180L, MotionEvent.ACTION_POINTER_UP, 0, 1, 2)
                    send(200L, MotionEvent.ACTION_UP, 0, 2)
                }
            }
            assertEquals("the pen leaves ${if (penFirst) "first" else "last"}", listOf("blue"), seen.toList())
        }
    }

    @Test
    fun test15_squareAroundWordStaysAsInk_notLetterD() = runBlocking {
        val engine = BeautifyEngine(ctx)
        assertTrue(engine.ensureModelReady("en-US"))

        val word = BeautifiedTextItem(
            id = "w-hello",
            text = "hello",
            x = 200f,
            baselineY = 240f,
            fontSize = 48f,
            inkRightX = 360f,
            inkHeight = 52f,
        )

        // 1. Single-stroke square drawn around "hello" (even slightly open at corner!)
        val boxPts = mutableListOf<Pair<Float, Float>>()
        for (i in 0..5) boxPts.add((175f + i * 42f) to 175f)       // top
        for (i in 1..4) boxPts.add(385f to (175f + i * 24f))       // right
        for (i in 1..5) boxPts.add((385f - i * 42f) to 271f)       // bottom
        for (i in 1..3) boxPts.add(175f to (271f - i * 24f))       // left (slightly open!)
        val singleBox = strokeOf("box-1", boxPts, 2000L)

        val singleRes = engine.recognizeAndBuildReplacements(listOf(singleBox), listOf(word), "en-US", "caveat", PaperTemplate.GRID)
        assertTrue("Single-stroke square around word MUST stay ink (got ${singleRes.map { it.textItem.text }})", singleRes.isEmpty())

        // 2. Two-stroke rectangle drawn around "hello" (top+right, then bottom+left)
        val topRight = strokeOf("box-tr", (0..5).map { (175f + it * 42f) to 175f } + (1..4).map { 385f to (175f + it * 24f) }, 3000L)
        val botLeft = strokeOf("box-bl", (0..5).map { (385f - it * 42f) to 271f } + (1..4).map { 175f to (271f - it * 24f) }, 3300L)
        val multiRes = engine.recognizeAndBuildReplacements(listOf(topRight, botLeft), listOf(word), "en-US", "caveat", PaperTemplate.GRID)
        assertTrue("Multi-stroke square around word MUST stay ink (got ${multiRes.map { it.textItem.text }})", multiRes.isEmpty())

        engine.close()
    }

    @Test
    fun test16_shapeWordGroupingAndSmartArrows() = runBlocking {
        val engine = BeautifyEngine(ctx)

        val hello = BeautifiedTextItem(
            id = "w-hello",
            text = "hello",
            x = 200f,
            baselineY = 238f,
            fontSize = 48f,
            inkRightX = 360f,
            inkHeight = 52f,
        )
        val world = BeautifiedTextItem(
            id = "w-world",
            text = "world",
            x = 585f,
            baselineY = 238f,
            fontSize = 48f,
            inkRightX = 745f,
            inkHeight = 52f,
        )
        val note = BeautifiedTextItem(
            id = "w-note",
            text = "note",
            x = 200f,
            baselineY = 520f,
            fontSize = 48f,
            inkRightX = 330f,
            inkHeight = 52f,
        )

        // 1. Single-stroke square around "hello" -> attaches as RECTANGLE + shared groupId
        val rectPts = mutableListOf<Pair<Float, Float>>()
        for (i in 0..5) rectPts.add((175f + i * 42f) to 175f)
        for (i in 1..4) rectPts.add(385f to (175f + i * 24f))
        for (i in 1..5) rectPts.add((385f - i * 42f) to 271f)
        for (i in 1..4) rectPts.add(175f to (271f - i * 24f))
        val singleRect = strokeOf("att-rect", rectPts, 1000L)

        val r1 = engine.recognizeAndBuildSmartContent(listOf(singleRect), listOf(hello, world, note), emptyList(), "en-US", "caveat", PaperTemplate.GRID, detectShapes = true)
        assertTrue("Square around word must NOT become text", r1.textReplacements.isEmpty())
        assertEquals("Expected 1 rectangle attachment", 1, r1.attachments.size)
        val att1 = r1.attachments.first()
        assertEquals(ShapeKind.RECTANGLE.id, att1.addedShape.kind)
        assertNotNull("Attached shape must have groupId", att1.addedShape.groupId)
        assertEquals("Word & shape must share identical groupId", att1.addedShape.groupId, att1.updatedText?.groupId)
        val helloBox = att1.addedShape
        val updatedHello = requireNotNull(att1.updatedText)

        // 2. Single-stroke circle around "world" -> attaches as CIRCLE + shared groupId
        val circlePts = (0..24).map { i ->
            val a = i * (2.0 * Math.PI / 24.0)
            (665f + cos(a).toFloat() * 115f) to (223f + sin(a).toFloat() * 68f)
        }
        val singleCircle = strokeOf("att-circle", circlePts, 2000L)
        val r2 = engine.recognizeAndBuildSmartContent(listOf(singleCircle), listOf(updatedHello, world, note), listOf(helloBox), "en-US", "caveat", PaperTemplate.GRID, detectShapes = true)
        assertTrue(r2.textReplacements.isEmpty())
        assertEquals(1, r2.attachments.size)
        val att2 = r2.attachments.first()
        assertEquals(ShapeKind.CIRCLE.id, att2.addedShape.kind)
        assertNotNull(att2.addedShape.groupId)
        assertEquals(att2.addedShape.groupId, att2.updatedText?.groupId)
        val worldCircle = att2.addedShape
        val updatedWorld = requireNotNull(att2.updatedText)

        // 3. Two-stroke L+L rectangle around "note" -> attaches as RECTANGLE + shared groupId
        val l1 = strokeOf("att-l1", (0..5).map { (170f + it * 38f) to 460f } + (1..4).map { 360f to (460f + it * 24f) }, 3000L)
        val l2 = strokeOf("att-l2", (0..5).map { (360f - it * 38f) to 556f } + (1..4).map { 170f to (556f - it * 24f) }, 3300L)
        val r3 = engine.recognizeAndBuildSmartContent(listOf(l1, l2), listOf(updatedHello, updatedWorld, note), listOf(helloBox, worldCircle), "en-US", "caveat", PaperTemplate.GRID, detectShapes = true)
        assertTrue(r3.textReplacements.isEmpty())
        assertEquals(1, r3.attachments.size)
        assertEquals(ShapeKind.RECTANGLE.id, r3.attachments.first().addedShape.kind)
        assertEquals(r3.attachments.first().addedShape.groupId, r3.attachments.first().updatedText?.groupId)

        // 4. Drawn arrow linking "hello" box -> "world" circle (shaft + arrowhead chevron)
        val shaft = strokeOf("arr-shaft", (0..8).map { (380f + it * 20f) to 223f }, 4000L)
        val head = strokeOf("arr-head", listOf(524f to 206f, 540f to 223f, 524f to 240f), 4250L)
        val r4 = engine.recognizeAndBuildSmartContent(listOf(shaft, head), listOf(updatedHello, updatedWorld), listOf(helloBox, worldCircle), "en-US", "caveat", PaperTemplate.GRID, detectShapes = true)
        assertTrue("Arrow must NOT become text", r4.textReplacements.isEmpty())
        assertEquals(1, r4.attachments.size)
        val arrow = r4.attachments.first().addedShape
        assertEquals(ShapeKind.ARROW.id, arrow.kind)
        assertEquals(helloBox.id, arrow.fromShapeId)
        assertEquals(worldCircle.id, arrow.toShapeId)
        assertEquals(helloBox.right, arrow.left, 1f)
        assertEquals(worldCircle.left, arrow.right, 1f)

        // 5. Move "world" circle below "hello" box -> arrow re-routes from horizontal to vertical bottom->top!
        val movedWorld = worldCircle.copy(
            left = worldCircle.left - 385f,
            right = worldCircle.right - 385f,
            top = worldCircle.top + 340f,
            bottom = worldCircle.bottom + 340f,
        )
        val rerouted = DiagramLogic.updateConnectedArrows(listOf(helloBox, movedWorld, arrow))
        val newArrow = rerouted.first { it.id == arrow.id }
        assertEquals(DiagramLogic.shapeRect(helloBox).centerX, newArrow.left, 1f)
        assertEquals(DiagramLogic.shapeRect(helloBox).bottom, newArrow.top, 1f)
        assertEquals(DiagramLogic.shapeRect(movedWorld).centerX, newArrow.right, 1f)
        assertEquals(DiagramLogic.shapeRect(movedWorld).top, newArrow.bottom, 1f)

        // 6. Editing grouped word resizes its attached frame & keeps arrows glued
        val longerHello = updatedHello.copy(text = "hello everyone")
        val expandedBounds = com.noteflow.pad.model.FloatRect(200f, 195f, 520f, 255f)
        val afterResize = DiagramLogic.resizeAttachedFramesForText(rerouted, longerHello, expandedBounds)
        val resizedHelloBox = afterResize.first { it.id == helloBox.id }
        assertTrue("Frame must widen for longer text", resizedHelloBox.right > helloBox.right + 100f)
        val arrowAfterResize = afterResize.first { it.id == arrow.id }
        assertEquals(DiagramLogic.shapeRect(resizedHelloBox).centerX, arrowAfterResize.left, 1f)

        // 7. Deleting "hello" box detaches dangling fromShapeId safely
        val afterDelete = DiagramLogic.updateConnectedArrows(afterResize.filterNot { it.id == helloBox.id })
        val detachedArrow = afterDelete.first { it.id == arrow.id }
        assertEquals(null, detachedArrow.fromShapeId)
        assertEquals(worldCircle.id, detachedArrow.toShapeId)

        engine.close()
    }

    @Test
    fun test17_lassoSelectsBeautifiedText_andFreeShapeDrawAndResize() {
        val t1 = BeautifiedTextItem(
            id = "t-only",
            text = "Hello",
            x = 220f,
            baselineY = 260f,
            fontSize = 52f,
            inkRightX = 360f,
            inkHeight = 48f,
        )
        val tGrouped = BeautifiedTextItem(
            id = "t-grp",
            text = "Core",
            x = 520f,
            baselineY = 260f,
            fontSize = 52f,
            inkRightX = 640f,
            inkHeight = 48f,
            groupId = "grp-1",
        )
        val shGrouped = ShapeItem(
            id = "sh-grp",
            kind = ShapeKind.RECTANGLE.id,
            left = 490f,
            top = 195f,
            right = 680f,
            bottom = 295f,
            groupId = "grp-1",
        )
        val st1 = strokeOf("st-1", listOf(220f to 360f, 340f to 365f), 1000L)
        val pg = PageData(
            id = "pg-lasso",
            index = 0,
            paperColor = PaperColor.WHITE.id,
            paperTemplate = PaperTemplate.GRID.id,
            content = PageContent(strokes = listOf(st1), texts = listOf(t1, tGrouped), shapes = listOf(shGrouped)),
        )
        val view = createMeasuredCanvas(listOf(pg), zoomLocked = false)
        view.activeTool = EditorTool.LASSO

        // Compute screen mapping helper matching StylusCanvasView's centered viewport
        fun toScreen(px: Float, py: Float): Pair<Float, Float> =
            (view.panX + px * view.zoom) to (view.panY + py * view.zoom)

        fun runLassoLoop(pointsDoc: List<Pair<Float, Float>>) {
            val t0 = SystemClock.uptimeMillis()
            inst.runOnMainSync {
                val (sx0, sy0) = toScreen(pointsDoc.first().first, pointsDoc.first().second)
                view.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, sx0, sy0)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
                pointsDoc.drop(1).forEachIndexed { idx, (px, py) ->
                    val (sx, sy) = toScreen(px, py)
                    view.dispatchTouchEvent(pointerEvent(t0, t0 + (idx + 1) * 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, sx, sy)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
                }
                val (sxl, syl) = toScreen(pointsDoc.last().first, pointsDoc.last().second)
                view.dispatchTouchEvent(pointerEvent(t0, t0 + pointsDoc.size * 16L, MotionEvent.ACTION_UP, listOf(Triple(0, sxl, syl)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            }
        }

        var lastStrokes = emptySet<String>()
        var lastTexts = emptySet<String>()
        var lastShapes = emptySet<String>()
        view.onLassoMultiFinished = { _, s, t, sh ->
            lastStrokes = s; lastTexts = t; lastShapes = sh
        }

        // 1. Lasso loop around beautified text ONLY (zero ink strokes!)
        runLassoLoop(listOf(180f to 180f, 400f to 180f, 400f to 300f, 180f to 300f, 180f to 180f))
        assertEquals("Lasso MUST select beautified text even with 0 strokes", setOf("t-only"), lastTexts)
        assertTrue(lastStrokes.isEmpty())
        assertTrue(lastShapes.isEmpty())

        // 2. Lasso loop around mixed text + ink stroke
        runLassoLoop(listOf(180f to 180f, 400f to 180f, 400f to 400f, 180f to 400f, 180f to 180f))
        assertEquals(setOf("t-only"), lastTexts)
        assertEquals(setOf("st-1"), lastStrokes)

        // 3. Lasso loop starting outside and sweeping around the grouped word auto-expands to its attached rectangle!
        // On the line of the box it would take hold of the box, so it starts further out.
        runLassoLoop(listOf(430f to 140f, 600f to 140f, 600f to 345f, 430f to 345f, 430f to 140f))
        assertTrue("Grouped word must be selected", "t-grp" in lastTexts)
        assertTrue("Attached shape must auto-expand with grouped word", "sh-grp" in lastShapes)

        // 4. Free-create shape draw mode captures exact dragged dimensions (not a static box!)
        var drawnArgs: FloatArray? = null
        var drawnKind: ShapeKind? = null
        var strokesRecorded = 0
        view.onStrokeFinished = { _, _ -> strokesRecorded++ }
        view.onShapeDrawn = { _, kind, x0, y0, x1, y1 ->
            drawnKind = kind
            drawnArgs = floatArrayOf(x0, y0, x1, y1)
        }
        view.drawingShapeKind = ShapeKind.RECTANGLE
        val ts = SystemClock.uptimeMillis()
        val (dsx, dsy) = toScreen(160f, 520f)
        val (dex, dey) = toScreen(480f, 690f)
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(ts, ts, MotionEvent.ACTION_DOWN, listOf(Triple(0, dsx, dsy)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(ts, ts + 40L, MotionEvent.ACTION_MOVE, listOf(Triple(0, dex, dey)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(ts, ts + 80L, MotionEvent.ACTION_UP, listOf(Triple(0, dex, dey)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        assertEquals(ShapeKind.RECTANGLE, drawnKind)
        val drawn = requireNotNull(drawnArgs)
        assertEquals(160f, drawn[0], 3f)
        assertEquals(520f, drawn[1], 3f)
        assertEquals(480f, drawn[2], 3f)
        assertEquals(690f, drawn[3], 3f)
        assertEquals("Drawing shape must NOT record ink stroke", 0, strokesRecorded)

        // 5. Dragging BR corner handle of selected shape resizes freely!
        view.drawingShapeKind = null
        view.selectionPageId = pg.id
        view.selectedShapeId = "sh-grp"
        view.selectedShapeIds = setOf("sh-grp")
        var resizedRect: FloatArray? = null
        view.onResizeShape = { _, sId, nl, nt, nr, nb, _ ->
            if (sId == "sh-grp") resizedRect = floatArrayOf(nl, nt, nr, nb)
        }
        val tr = SystemClock.uptimeMillis()
        val (hx, hy) = toScreen(680f, 295f)
        val (hnx, hny) = toScreen(810f, 380f)
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(tr, tr, MotionEvent.ACTION_DOWN, listOf(Triple(0, hx, hy)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(tr, tr + 30L, MotionEvent.ACTION_MOVE, listOf(Triple(0, hnx, hny)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(tr, tr + 60L, MotionEvent.ACTION_UP, listOf(Triple(0, hnx, hny)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        val resized = requireNotNull(resizedRect) { "Dragging BR corner handle must trigger onResizeShape" }
        assertEquals(490f, resized[0], 3f)
        assertEquals(195f, resized[1], 3f)
        assertEquals(810f, resized[2], 3f)
        assertEquals(380f, resized[3], 3f)
    }

    @Test
    fun test18_partialEraser_slicesStrokesAndBeautifiedText() {
        // 1. Long horizontal ink stroke sliced vertically right through the middle -> 2 surviving pieces!
        val longLine = strokeOf("line-1", listOf(100f to 200f, 500f to 200f), 1000L)
        val dot = strokeOf("dot-1", listOf(300f to 420f), 1100L)
        val contentInk = PageContent(strokes = listOf(longLine, dot))

        val rSlice = EraserEngine.eraseAlongSegment(ctx, contentInk, 300f, 150f, 300f, 250f, radius = 18f)
        assertTrue("Eraser crossing middle of stroke must change content", rSlice.changed)
        assertEquals("Slicing the middle must produce 2 surviving line pieces (plus untouched dot)", 3, rSlice.content.strokes.size)
        val pieces = rSlice.content.strokes.filter { it.id != "dot-1" }.sortedBy { it.rawBounds().left }
        assertEquals(2, pieces.size)
        assertEquals(100f, pieces[0].rawBounds().left, 2f)
        assertTrue("Left piece must stop near 280f (got ${pieces[0].rawBounds().right})", pieces[0].rawBounds().right in 274f..286f)
        assertTrue("Right piece must resume near 320f (got ${pieces[1].rawBounds().left})", pieces[1].rawBounds().left in 314f..326f)
        assertEquals(500f, pieces[1].rawBounds().right, 2f)

        // 2. Dot hit directly is removed cleanly without touching the line pieces
        val rDot = EraserEngine.eraseAlongSegment(ctx, rSlice.content, 300f, 420f, 300f, 420f, radius = 14f)
        assertTrue(rDot.changed)
        assertEquals(2, rDot.content.strokes.size)
        assertTrue(rDot.content.strokes.none { it.id == "dot-1" })

        // 3. Beautified text TRUE pixel-level erasing: wiping across ONLY the top half of "HELLO"
        //    must keep the letter item intact and erase ONLY top pixels while bottom pixels stay opaque!
        val word = BeautifiedTextItem(
            id = "txt-hello",
            text = "HELLO",
            x = 100f,
            baselineY = 300f,
            fontSize = 80f,
            colorArgb = 0xFFFFFFFFL,
            fontId = "dm_sans",
            bold = true,
        )
        val tb = com.noteflow.pad.engine.PageRenderer.textBounds(ctx, word)
        val topEraseY = tb.top + tb.height * 0.22f
        val rPixelTop = EraserEngine.eraseAlongSegment(
            ctx,
            PageContent(texts = listOf(word)),
            tb.left - 10f, topEraseY,
            tb.right + 10f, topEraseY,
            radius = tb.height * 0.26f,
            mode = EraserMode.PIXEL,
        )
        assertTrue("Pixel eraser crossing top of 'HELLO' must record mask", rPixelTop.changed)
        assertEquals("Pixel eraser must NOT delete the text item", 1, rPixelTop.content.texts.size)
        val maskedWord = rPixelTop.content.texts.first()
        assertTrue("Masked text must carry eraserPaths", maskedWord.eraserPaths.isNotEmpty())
        assertEquals("Original letters stay intact in text model", "HELLO", maskedWord.text)

        // Render masked word onto a transparent software bitmap and inspect actual top vs bottom pixels!
        val bmp = Bitmap.createBitmap(520, 200, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(0f, -180f)
        com.noteflow.pad.engine.PageRenderer.drawTextItem(ctx, c, maskedWord, selected = false)
        var topOpaque = 0
        var bottomOpaque = 0
        val topCheckY = (topEraseY - 180f).toInt().coerceIn(0, 199)
        // Check right above baseline (300f) inside the lower stems of uppercase "HELLO" (descent below 300 is blank!)
        val botCheckY = (word.baselineY - 10f - 180f).toInt().coerceIn(0, 199)
        for (px in (tb.left.toInt().coerceAtLeast(0))..(tb.right.toInt().coerceAtMost(519))) {
            if (android.graphics.Color.alpha(bmp.getPixel(px, topCheckY)) > 100) topOpaque++
            if (android.graphics.Color.alpha(bmp.getPixel(px, botCheckY)) > 100) bottomOpaque++
        }
        bmp.recycle()
        assertEquals("Erased top band MUST have zero visible pixels (got $topOpaque)", 0, topOpaque)
        assertTrue("Bottom band of SAME letters MUST remain visible (got $bottomOpaque px)", bottomOpaque > 20)

        // 4. Full pixel wipe + pruneFullyErasedTexts removes invisible empty word cleanly
        val shortWord = BeautifiedTextItem(id = "txt-hi", text = "hi", x = 200f, baselineY = 640f, fontSize = 48f, fontId = "dm_sans")
        val rFull = EraserEngine.eraseAlongSegment(ctx, PageContent(texts = listOf(shortWord)), 190f, 620f, 290f, 620f, radius = 40f, mode = EraserMode.PIXEL)
        assertTrue(rFull.changed)
        val (pruned, prunedIds) = EraserEngine.pruneFullyErasedTexts(ctx, rFull.content, rFull.touchedTextIds)
        assertTrue("Fully erased word must be pruned on ACTION_UP", pruned.texts.isEmpty())
        assertTrue("txt-hi" in prunedIds)

        // 5. Verify StylusCanvasView batches 10 drag moves & commits ONCE on ACTION_UP (zero mid-drag lag!)
        val pg = PageData(id = "pg-er", index = 0, paperColor = PaperColor.WHITE.id, paperTemplate = PaperTemplate.GRID.id, content = PageContent(strokes = listOf(longLine), texts = listOf(shortWord)))
        val view = createMeasuredCanvas(listOf(pg), zoomLocked = false)
        view.activeTool = EditorTool.ERASER
        view.strokeWidth = 20f
        var undoSnapshots = 0
        var commitCount = 0
        var lastUpdatedContent: PageContent? = null
        view.onBeforeEraseMutation = { undoSnapshots++ }
        view.onEraseContentUpdated = { _, c2, _, _ ->
            commitCount++
            lastUpdatedContent = c2
        }

        val t0 = SystemClock.uptimeMillis()
        val sx = view.panX + 300f * view.zoom
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, sx, view.panY + 150f * view.zoom)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            for (step in 1..10) {
                view.dispatchTouchEvent(pointerEvent(t0, t0 + step * 8L, MotionEvent.ACTION_MOVE, listOf(Triple(0, sx, view.panY + (150f + step * 12f) * view.zoom)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            }
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 96L, MotionEvent.ACTION_UP, listOf(Triple(0, sx, view.panY + 270f * view.zoom)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        assertEquals("One eraser drag must record exactly 1 Undo snapshot", 1, undoSnapshots)
        assertEquals("One eraser drag must commit to Compose/disk EXACTLY ONCE on UP (got $commitCount)", 1, commitCount)
        val after = requireNotNull(lastUpdatedContent)
        assertEquals("Canvas eraser swipe must slice horizontal line into 2 pieces", 2, after.strokes.size)
        assertEquals("Untouched text must remain intact", 1, after.texts.size)
    }

    @Test
    fun test19_miCanvasTools_rulerSnap_strokeEraser_andDragRuler() {
        // 1. Stroke eraser mode deletes ENTIRE hit stroke & ENTIRE hit beautified text item (Mi Canvas parity!)
        val longLine = strokeOf("line-full", listOf(100f to 200f, 500f to 200f), 1000L)
        val otherLine = strokeOf("line-keep", listOf(100f to 420f, 500f to 420f), 1050L)
        val phrase = BeautifiedTextItem(id = "txt-full", text = "hello world", x = 120f, baselineY = 320f, fontSize = 48f, fontId = "dm_sans")
        val content = PageContent(strokes = listOf(longLine, otherLine), texts = listOf(phrase))

        val rStroke = EraserEngine.eraseAlongSegment(ctx, content, 300f, 175f, 300f, 225f, radius = 14f, mode = EraserMode.STROKE)
        assertTrue(rStroke.changed)
        assertEquals("Stroke eraser must remove entire hit stroke, keeping untouched line", listOf("line-keep"), rStroke.content.strokes.map { it.id })
        assertEquals("Untouched text must survive", 1, rStroke.content.texts.size)

        val rTextWhole = EraserEngine.eraseAlongSegment(ctx, rStroke.content, 160f, 300f, 175f, 305f, radius = 10f, mode = EraserMode.STROKE)
        assertTrue(rTextWhole.changed)
        assertTrue("Stroke eraser touching 1 letter must remove entire text item", rTextWhole.content.texts.isEmpty())

        // 2. Ruler angle snapping matches Mi Canvas 0/45/90/135/180 detents
        assertEquals(0f, RulerGeometry.snapAngleDeg(1.8f), 0.01f)
        assertEquals(45f, RulerGeometry.snapAngleDeg(43.2f), 0.01f)
        assertEquals(90f, RulerGeometry.snapAngleDeg(88.5f), 0.01f)
        assertEquals(-45f, RulerGeometry.snapAngleDeg(-46.5f), 0.01f)
        assertEquals(27f, RulerGeometry.snapAngleDeg(27f), 0.01f)

        // 3. Stylus drawing near a visible 0° Ruler edge magnetically snaps into a razor-straight line!
        val pg = PageData(id = "pg-ruler", index = 0, paperColor = PaperColor.WHITE.id, paperTemplate = PaperTemplate.GRID.id)
        val view = createMeasuredCanvas(listOf(pg), zoomLocked = false)
        view.activeTool = EditorTool.BALLPOINT
        val ruler = RulerState(visible = true, centerX = 640f, centerY = 500f, angleDeg = 0f, length = 900f, halfThickness = 50f)
        view.rulerState = ruler
        var captured: InkStroke? = null
        view.onStrokeFinished = { _, s -> captured = s }

        // Draw slightly wavy line near the BOTTOM edge (y = 550f in doc space)
        val t0 = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            val sx0 = view.panX + 350f * view.zoom
            val sy0 = view.panY + 562f * view.zoom
            view.dispatchTouchEvent(pointerEvent(t0, t0, MotionEvent.ACTION_DOWN, listOf(Triple(0, sx0, sy0)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            for (step in 1..6) {
                val wobble = if (step % 2 == 0) 24f else -14f
                val sx = view.panX + (350f + step * 80f) * view.zoom
                val sy = view.panY + (550f + wobble) * view.zoom
                view.dispatchTouchEvent(pointerEvent(t0, t0 + step * 18L, MotionEvent.ACTION_MOVE, listOf(Triple(0, sx, sy)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            }
            val sxe = view.panX + 830f * view.zoom
            val sye = view.panY + 570f * view.zoom
            view.dispatchTouchEvent(pointerEvent(t0, t0 + 130L, MotionEvent.ACTION_UP, listOf(Triple(0, sxe, sye)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        val straight = requireNotNull(captured) { "Drawing along ruler edge must produce a stroke" }
        assertTrue(straight.points.size >= 3)
        straight.points.forEach { pt ->
            assertEquals("Every point MUST snap cleanly to ruler bottom edge y=550f (got ${pt.y})", 550f, pt.y, 1.5f)
        }

        // 4. Dragging inside the Ruler body translates the ruler WITHOUT drawing ink!
        var rulerUpdates = 0
        view.onRulerChanged = { rulerUpdates++ }
        val beforeCx = view.rulerState.centerX
        val beforeCy = view.rulerState.centerY
        val tr = SystemClock.uptimeMillis()
        val rx0 = view.panX + 640f * view.zoom
        val ry0 = view.panY + 500f * view.zoom
        val rx1 = view.panX + 760f * view.zoom
        val ry1 = view.panY + 620f * view.zoom
        captured = null
        inst.runOnMainSync {
            view.dispatchTouchEvent(pointerEvent(tr, tr, MotionEvent.ACTION_DOWN, listOf(Triple(0, rx0, ry0)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(tr, tr + 30L, MotionEvent.ACTION_MOVE, listOf(Triple(0, rx1, ry1)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
            view.dispatchTouchEvent(pointerEvent(tr, tr + 60L, MotionEvent.ACTION_UP, listOf(Triple(0, rx1, ry1)), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        }
        assertTrue("Dragging ruler body must update ruler position", rulerUpdates >= 1)
        assertTrue("Ruler centerX must shift right", view.rulerState.centerX > beforeCx + 80f)
        assertTrue("Ruler centerY must shift down", view.rulerState.centerY > beforeCy + 80f)
        assertEquals("Dragging ruler body MUST NOT draw ink", null, captured)
    }

    @Test
    fun test20_shapeLinksToNormalCanvasInkStrokes() = runBlocking {
        // 3 normal un-beautified handwritten strokes ("hi") inside (200..360, 200..290)
        val ink1 = strokeOf("ink-h1", listOf(220f to 205f, 220f to 280f), 1000L)
        val ink2 = strokeOf("ink-h2", listOf(220f to 245f, 255f to 245f, 260f to 280f), 1100L)
        val ink3 = strokeOf("ink-i1", listOf(295f to 240f, 295f to 280f), 1200L)
        val hugeDivider = strokeOf("ink-divider", listOf(40f to 245f, 920f to 245f), 900L)
        val outsideStroke = strokeOf("ink-out", listOf(620f to 220f, 700f to 260f), 950L)
        val allInk = listOf(ink1, ink2, ink3, hugeDivider, outsideStroke)

        // 1. DiagramLogic.findWrappedStrokesForShape matches ONLY the 3 wrapped ink strokes
        val rectShape = ShapeItem(
            id = "sh-wrap-rect",
            kind = ShapeKind.RECTANGLE.id,
            left = 180f,
            top = 180f,
            right = 340f,
            bottom = 305f,
        )
        val wrapped = DiagramLogic.findWrappedStrokesForShape(rectShape, allInk)
        assertEquals(
            "Rectangle must link ONLY the 3 wrapped ink strokes (excluding divider & outside)",
            setOf("ink-h1", "ink-h2", "ink-i1"),
            wrapped.map { it.id }.toSet(),
        )

        val circleShape = rectShape.copy(id = "sh-wrap-circle", kind = ShapeKind.CIRCLE.id)
        val wrappedCircle = DiagramLogic.findWrappedStrokesForShape(circleShape, allInk)
        assertEquals(setOf("ink-h1", "ink-h2", "ink-i1"), wrappedCircle.map { it.id }.toSet())

        // 2. BeautifyEngine single-stroke box around normal canvas ink attaches Shape + updatedStrokes sharing groupId!
        val engine = BeautifyEngine(ctx)
        val boxPts = mutableListOf<Pair<Float, Float>>()
        for (i in 0..5) boxPts.add((180f + i * 32f) to 180f)
        for (i in 1..4) boxPts.add(340f to (180f + i * 31f))
        for (i in 1..5) boxPts.add((340f - i * 32f) to 304f)
        for (i in 1..4) boxPts.add(180f to (304f - i * 31f))
        val singleBox = strokeOf("hand-box-ink", boxPts, 2000L)

        val rSingle = engine.recognizeAndBuildSmartContent(
            pendingStrokes = listOf(singleBox),
            existingTexts = emptyList(),
            existingShapes = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
            existingCanvasStrokes = allInk,
            detectShapes = true,
        )
        assertTrue("Box around normal ink must NOT become text", rSingle.textReplacements.isEmpty())
        assertEquals("Expected 1 attachment for box over normal ink", 1, rSingle.attachments.size)
        val att = rSingle.attachments.first()
        assertEquals(ShapeKind.RECTANGLE.id, att.addedShape.kind)
        val gId = requireNotNull(att.addedShape.groupId) { "Attached shape must have groupId" }
        assertEquals(setOf("ink-h1", "ink-h2", "ink-i1"), att.updatedStrokes.map { it.id }.toSet())
        assertTrue("All wrapped ink strokes must inherit shape groupId", att.updatedStrokes.all { it.groupId == gId })

        // 3. Multi-stroke L+L box drawn around normal canvas ink also attaches cleanly!
        val l1 = strokeOf("hand-l1", (0..5).map { (180f + it * 32f) to 180f } + (1..4).map { 340f to (180f + it * 31f) }, 3000L)
        val l2 = strokeOf("hand-l2", (0..5).map { (340f - it * 32f) to 304f } + (1..4).map { 180f to (304f - it * 31f) }, 3300L)
        val rMulti = engine.recognizeAndBuildSmartContent(
            pendingStrokes = listOf(l1, l2),
            existingTexts = emptyList(),
            existingShapes = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
            existingCanvasStrokes = allInk,
            detectShapes = true,
        )
        assertTrue(rMulti.textReplacements.isEmpty())
        assertEquals(1, rMulti.attachments.size)
        assertEquals(ShapeKind.RECTANGLE.id, rMulti.attachments.first().addedShape.kind)
        assertEquals(
            setOf("ink-h1", "ink-h2", "ink-i1"),
            rMulti.attachments.first().updatedStrokes.map { it.id }.toSet(),
        )
        assertTrue(rMulti.attachments.first().updatedStrokes.all { it.groupId == rMulti.attachments.first().addedShape.groupId })

        // 4. Circle drawn around normal canvas ink attaches as CIRCLE!
        val circlePts = (0..24).map { i ->
            val a = i * (2.0 * Math.PI / 24.0)
            (260f + cos(a).toFloat() * 105f) to (245f + sin(a).toFloat() * 75f)
        }
        val handCircle = strokeOf("hand-circle-ink", circlePts, 4000L)
        val rCirc = engine.recognizeAndBuildSmartContent(
            pendingStrokes = listOf(handCircle),
            existingTexts = emptyList(),
            existingShapes = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
            existingCanvasStrokes = allInk,
            detectShapes = true,
        )
        assertTrue(rCirc.textReplacements.isEmpty())
        assertEquals(1, rCirc.attachments.size)
        assertEquals(ShapeKind.CIRCLE.id, rCirc.attachments.first().addedShape.kind)
        assertEquals(setOf("ink-h1", "ink-h2", "ink-i1"), rCirc.attachments.first().updatedStrokes.map { it.id }.toSet())

        // 5. Beautifying already-grouped ink strokes later MUST preserve their groupId onto the BeautifiedTextItem!
        assertTrue(engine.ensureModelReady("en-US"))
        val groupedHi = listOf(
            ink1.copy(groupId = "grp-keep-me"),
            ink2.copy(groupId = "grp-keep-me"),
            ink3.copy(groupId = "grp-keep-me"),
        )
        val rBeautifyGrouped = engine.recognizeAndBuildSmartContent(
            pendingStrokes = groupedHi,
            existingTexts = emptyList(),
            existingShapes = listOf(rectShape.copy(groupId = "grp-keep-me")),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
            existingCanvasStrokes = listOf(outsideStroke),
        )
        assertTrue("Expected grouped ink to beautify into text", rBeautifyGrouped.textReplacements.isNotEmpty())
        assertEquals(
            "Beautified text MUST keep attached shape's groupId",
            "grp-keep-me",
            rBeautifyGrouped.textReplacements.first().textItem.groupId,
        )

        // 6. Same-batch normal ink + hand-drawn box attaches shape AND keeps groupId after beautification!
        val rBatch = engine.recognizeAndBuildSmartContent(
            pendingStrokes = listOf(ink1, ink2, ink3, singleBox),
            existingTexts = emptyList(),
            existingShapes = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
            existingCanvasStrokes = emptyList(),
            detectShapes = true,
        )
        assertEquals("Same-batch box must attach as shape", 1, rBatch.attachments.size)
        assertTrue("Same-batch ink must still beautify", rBatch.textReplacements.isNotEmpty())
        assertEquals(
            "Same-batch beautified text & shape MUST share groupId",
            rBatch.attachments.first().addedShape.groupId,
            rBatch.textReplacements.first().textItem.groupId,
        )

        engine.close()
    }

    @Test
    fun test21_bookCoverPhotoPersistenceAndSinglePageCanvas() {
        val store = com.noteflow.pad.data.LocalStore(ctx)
        val bookId = "book-cover-test-${System.currentTimeMillis()}"
        val book = NotebookMeta(
            id = bookId,
            title = "Polity Book",
            colorHex = "#7F1D1D",
            coverStyle = "classic",
            coverIcon = "school",
            paperTemplate = PaperTemplate.LINED.id,
            paperColor = PaperColor.CREAM.id,
        )
        store.upsertNotebook(book)

        // Generate a tiny real JPEG bitmap -> Base64 -> save as custom book cover photo -> reload -> delete!
        val bmp = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.rgb(34, 139, 102))
        val baos = java.io.ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, baos)
        val b64 = android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP)
        bmp.recycle()

        store.saveNotebookCoverImage(bookId, b64)
        val loaded = store.loadNotebookCoverBitmap(bookId)
        assertNotNull("Saved custom book cover photo must reload cleanly", loaded)
        assertEquals(120, loaded!!.width)
        assertEquals(160, loaded.height)
        loaded.recycle()

        store.deleteNotebookCoverImage(bookId)
        assertEquals("Removed cover photo must return null", null, store.loadNotebookCoverBitmap(bookId))

        // Both types of standalone sheet must keep their tools when reopened.
        val canvasId = "canvas-test-${System.currentTimeMillis()}"
        val canvasMeta = NoteMeta(
            id = canvasId,
            notebookId = null,
            title = "Architecture Sketch",
            paperTemplate = PaperTemplate.BLANK.id,
            paperColor = PaperColor.BLACK.id,
            pageCount = 1,
            autoBeautify = false,
        )
        store.upsertNote(canvasMeta)
        val reloadedCanvas = store.getNote(canvasId)
        assertNotNull(reloadedCanvas)
        assertEquals(null, reloadedCanvas!!.notebookId)
        assertEquals(1, reloadedCanvas.pageCount)
        assertEquals(false, reloadedCanvas.autoBeautify)
        assertFalse(reloadedCanvas.singlePageNote)
        val sheet = NoteMeta(singlePageNote = true, autoBeautify = false, paperTemplate = PaperTemplate.LINED.id)
        store.upsertNote(sheet)
        val reloadedSheet = store.getNote(sheet.id)!!
        assertEquals(null, reloadedSheet.notebookId)
        assertTrue(reloadedSheet.singlePageNote)
        assertFalse(reloadedSheet.autoBeautify)
        assertEquals(1, reloadedSheet.pageCount)
        assertEquals(bookId, store.loadNotebooks().first().id)

        // Cleanup test records
        store.saveNotebooks(store.loadNotebooks().filterNot { it.id == bookId })
        store.saveNotes(store.loadNotes().filterNot { it.id == canvasId || it.id == sheet.id })
        store.deleteNotePages(canvasId)
    }

    @Test
    fun test22_uiVsVlAndUVDisambiguation() = runBlocking {
        val engine = BeautifyEngine(ctx)
        assertTrue("ML Kit en-US must be ready", engine.ensureModelReady("en-US"))

        // 1. Unit-level geometry verification: rounded `u` vs sharp `v`
        val uWithRetrace = strokeOf(
            "u-retrace",
            listOf(
                100f to 140f, 100f to 165f, 102f to 186f, 110f to 198f, 122f to 202f,
                134f to 198f, 142f to 186f, 144f to 165f, 144f to 140f,
                144f to 166f, 145f to 190f, 148f to 202f,
            ),
            baseTime = 100L,
        )
        val uOpen = strokeOf(
            "u-open",
            listOf(
                100f to 140f, 101f to 168f, 104f to 188f, 112f to 199f, 124f to 202f,
                136f to 199f, 144f to 188f, 147f to 168f, 148f to 140f,
            ),
            baseTime = 100L,
        )
        val sharpV = strokeOf(
            "v-sharp",
            listOf(
                100f to 140f, 108f to 160f, 116f to 180f, 124f to 202f,
                132f to 180f, 140f to 160f, 148f to 140f,
            ),
            baseTime = 100L,
        )

        val uRetraceShape = HandwritingDisambiguator.classifyUV(uWithRetrace)
        val uOpenShape = HandwritingDisambiguator.classifyUV(uOpen)
        val vShape = HandwritingDisambiguator.classifyUV(sharpV)
        Log.i("NoteFlowDeepTest", "UV uRetrace=$uRetraceShape uOpen=$uOpenShape sharpV=$vShape")
        assertTrue("Expected uRetrace to favor u: $uRetraceShape", uRetraceShape.isConfidentU)
        assertTrue("Expected uOpen to favor u: $uOpenShape", uOpenShape.isConfidentU)
        assertTrue("Expected sharpV to favor v: $vShape", vShape.isConfidentV)

        // 2. End-to-end real ML Kit: "ui" (upright, dotted i) -> "ui"
        val iStem = strokeOf("i-stem", listOf(172f to 144f, 172f to 172f, 172f to 200f), baseTime = 420L)
        val iDot = strokeOf("i-dot", listOf(172f to 122f, 173f to 124f), baseTime = 560L)
        val resUi = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(uWithRetrace, iStem, iDot),
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        val uiGot = resUi.firstOrNull()?.textItem?.text.orEmpty()
        Log.i("NoteFlowDeepTest", "CASE ui (upright+retrace+dot) => '$uiGot' alts=${resUi.firstOrNull()?.alternatives}")
        assertTrue("Expected 'ui', got '$uiGot' alts=${resUi.firstOrNull()?.alternatives}", uiGot.equals("ui", ignoreCase = true))

        // 3. End-to-end real ML Kit: italic-slanted "ui" (16 deg right lean, no retrace!) -> "ui"
        fun italicize(s: InkStroke, shear: Float = 0.28f): InkStroke =
            s.copy(points = s.points.map { p -> p.copy(x = p.x - (p.y - 170f) * shear) })
        val resUiItalic = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(italicize(uOpen), italicize(iStem), italicize(iDot)),
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        val uiItalicGot = resUiItalic.firstOrNull()?.textItem?.text.orEmpty()
        Log.i("NoteFlowDeepTest", "CASE ui (italic 16deg+open+dot) => '$uiItalicGot' alts=${resUiItalic.firstOrNull()?.alternatives}")
        assertTrue("Expected 'ui' for italic, got '$uiItalicGot' alts=${resUiItalic.firstOrNull()?.alternatives}", uiItalicGot.equals("ui", ignoreCase = true))

        // 4. End-to-end real ML Kit: fast sloppy "ui" with NO dot, short x-height stem -> "ui" (NOT "vl"!)
        val resUiNoDot = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(uOpen, iStem),
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        val uiNoDotGot = resUiNoDot.firstOrNull()?.textItem?.text.orEmpty()
        Log.i("NoteFlowDeepTest", "CASE ui (open+noDot) => '$uiNoDotGot' alts=${resUiNoDot.firstOrNull()?.alternatives}")
        assertTrue("Expected 'ui' (not vl!), got '$uiNoDotGot' alts=${resUiNoDot.firstOrNull()?.alternatives}", uiNoDotGot.equals("ui", ignoreCase = true))

        val lateDot = engine.recognizeAndBuildReplacements(
            listOf(iDot), listOf(resUiNoDot.single().textItem), "en-US", "caveat", PaperTemplate.GRID,
        ).single()
        assertEquals(resUiNoDot.single().textItem.id, lateDot.replacedTextId)
        assertEquals(setOf(iDot.id), lateDot.consumedStrokeIds)
        assertEquals(listOf(uOpen, iStem, iDot), lateDot.textItem.sourceStrokes)

        // 5. End-to-end real ML Kit: sharp "v" + tall undotted "l" -> stays "vl" (no false rewrite!)
        val tallL = strokeOf("tall-l", listOf(172f to 104f, 172f to 152f, 172f to 200f), baseTime = 420L)
        val resVl = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(sharpV, tallL),
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        val vlGot = resVl.firstOrNull()?.textItem?.text.orEmpty()
        Log.i("NoteFlowDeepTest", "CASE vl (sharpV+tallL) => '$vlGot' alts=${resVl.firstOrNull()?.alternatives}")
        assertTrue("Expected genuine 'vl' to stay 'vl', got '$vlGot' alts=${resVl.firstOrNull()?.alternatives}", vlGot.equals("vl", ignoreCase = true))

        // 6. End-to-end real ML Kit: sharp "v" + dotted "i" -> "vi"
        val resVi = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(sharpV, iStem, iDot),
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        val viGot = resVi.firstOrNull()?.textItem?.text.orEmpty()
        Log.i("NoteFlowDeepTest", "CASE vi (sharpV+dot) => '$viGot' alts=${resVi.firstOrNull()?.alternatives}")
        assertTrue("Expected 'vi', got '$viGot' alts=${resVi.firstOrNull()?.alternatives}", viGot.equals("vi", ignoreCase = true))

        // 7. End-to-end real ML Kit: rounded "u" + tall undotted "l" -> "ul"
        val resUl = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(uOpen, tallL),
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        val ulGot = resUl.firstOrNull()?.textItem?.text.orEmpty()
        Log.i("NoteFlowDeepTest", "CASE ul (uOpen+tallL) => '$ulGot' alts=${resUl.firstOrNull()?.alternatives}")
        assertTrue("Expected 'ul', got '$ulGot' alts=${resUl.firstOrNull()?.alternatives}", ulGot.equals("ul", ignoreCase = true))

        // 8. End-to-end real ML Kit: rounded "u" + sharp "v" -> check individual classification inside reranker!
        val resSingleU = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(uOpen),
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        val resSingleV = engine.recognizeAndBuildReplacements(
            pendingStrokes = listOf(sharpV),
            existingTexts = emptyList(),
            languageTag = "en-US",
            fontId = "caveat",
            template = PaperTemplate.GRID,
        )
        val gotU = resSingleU.firstOrNull()?.textItem?.text.orEmpty()
        val gotV = resSingleV.firstOrNull()?.textItem?.text.orEmpty()
        Log.i("NoteFlowDeepTest", "CASE single u='$gotU' single v='$gotV'")
        assertTrue("Expected single 'u', got '$gotU'", gotU.equals("u", ignoreCase = true))
        assertTrue("Expected single 'v', got '$gotV'", gotV.equals("v", ignoreCase = true))
    }

    @Test
    fun test23_resizeLassoMaintainsWordGapsMasksFramesAndUndo() {
        val first = BeautifiedTextItem(
            text = "hello", x = 100f, baselineY = 150f, fontSize = 40f, groupId = "group",
            sourceStrokes = listOf(strokeOf("ink", listOf(100f to 110f, 120f to 140f), 100L)),
            eraserPaths = listOf(TextEraserPath(5f, listOf(110f), listOf(140f))),
        )
        val second = BeautifiedTextItem(
            text = "world", x = PageRenderer.textBounds(ctx, first).right + 15f,
            baselineY = first.baselineY, fontSize = 40f, groupId = "group",
        )
        val next = BeautifiedTextItem(text = "again", baselineY = 206f, x = 100f, fontSize = 40f)
        val other = BeautifiedTextItem(text = "untouched", baselineY = 500f, fontSize = 32f)
        val frame = ShapeItem(groupId = "group", kind = ShapeKind.RECTANGLE.id)
        val original = PageContent(texts = listOf(second, first, next, other), shapes = listOf(frame))
        val ids = setOf(first.id, second.id, next.id)
        val history = UndoHistory()
        history.record(original)
        fun scaling(page: PageContent) = SelectionScaling(ctx, page, ids, 1240f, 1754f, rule = null)
        val bigger = scaling(original).by(1.1f)
        val (right, left, below, untouched) = bigger.texts
        assertEquals(other, untouched)
        assertEquals(first.sourceStrokes, left.sourceStrokes)
        assertEquals(44f, left.fontSize, 0.01f)
        assertEquals(44f, right.fontSize, 0.01f)
        assertEquals("the space grows with the words", 16.5f, right.x - PageRenderer.textBounds(ctx, left).right, 0.01f)
        assertEquals(111f, left.eraserPaths.single().xs.single(), 0.01f)
        assertEquals(139f, left.eraserPaths.single().ys.single(), 0.01f)
        assertTrue(below.baselineY > next.baselineY)
        assertTrue(bigger.shapes.single().right > PageRenderer.textBounds(ctx, right).right)
        val smaller = scaling(bigger).by(1 / 1.1f)
        assertEquals(second.x, smaller.texts.first().x, 0.01f)
        assertEquals(next.baselineY, smaller.texts[2].baselineY, 0.01f)
        assertEquals(40f, smaller.texts[1].fontSize, 0.01f)
        assertEquals(original, history.undo(bigger))
        assertEquals(bigger, history.redo(original))
        assertEquals(20f, scaling(original).by(0.1f).texts.first().fontSize, 0.01f)
        assertEquals(140f, scaling(original).by(3.5f).texts.first().fontSize, 0.01f)

        val mixed = original.copy(texts = listOf(first.copy(fontSize = 84f), next.copy(fontSize = 24f), other))
        val reset = scaling(mixed).standard()
        assertEquals(TextSizing.defaultSize(ctx, first.fontId), reset.texts.first().fontSize, 0.01f)
        assertEquals(reset.texts.first().fontSize, reset.texts[1].fontSize, 0.01f)
        assertEquals(other, reset.texts.last())
        assertTrue(reset === scaling(reset).standard())
    }

    @Test
    fun test36_onlyTheSelectedTextChangesItsSize() {
        val rule = PageRenderer.RULED_SPACING
        fun word(id: String, text: String, x: Float, line: Int) =
            BeautifiedTextItem(id = id, text = text, x = x, baselineY = 10 * rule + line * rule, fontSize = 50f, createdAt = 5L)
        fun right(item: BeautifiedTextItem) = PageRenderer.textBounds(ctx, item).right
        val call = word("call", "Call", 120f, 0)
        val me = word("me", "me", right(call) + 14f, 0)
        val later = word("later", "later", right(me) + 14f, 0)
        val price = word("price", "20", 900f, 0)
        val milk = word("milk", "Buy milk", 120f, 1)
        val page = PageContent(texts = listOf(call, me, later, price, milk))
        fun resized(ids: Set<String>, factor: Float, ruled: Boolean = true) =
            SelectionScaling(ctx, page, ids, 1240f, 1754f, rule.takeIf { ruled }).by(factor).texts.associateBy { it.id }

        val one = resized(setOf("me"), 1.5f)
        assertEquals(75f, one.getValue("me").fontSize, 0.01f)
        assertEquals("it begins where it was", me.x, one.getValue("me").x, 0.01f)
        assertEquals("the words behind it make room", 14f, one.getValue("later").x - right(one.getValue("me")), 0.05f)
        assertEquals("but keep their size and their time", later, one.getValue("later").copy(x = later.x, inkRightX = later.inkRightX))
        for (item in listOf(call, price, milk)) assertEquals("${item.text} stays as it is", item, one.getValue(item.id))
        assertEquals("smaller again, as before", me.x, SelectionScaling(ctx, page.copy(texts = one.values.toList()), setOf("me"), 1240f, 1754f, rule).by(1 / 1.5f).texts.first { it.id == "me" }.x, 0.01f)

        val both = setOf("call", "me", "later", "milk")
        val large = resized(both, 1.8f)
        assertEquals("the first line stays on its rule", call.baselineY, large.getValue("call").baselineY, 0.01f)
        val down = (large.getValue("milk").baselineY - milk.baselineY) / rule
        assertTrue("the next one goes to a later rule: $down", down >= 1f && abs(down - down.roundToInt()) < 0.001f)
        assertEquals("a column stays", price, large.getValue("price"))
        assertEquals("smaller text stays on its lines", milk.baselineY, resized(both, 0.6f).getValue("milk").baselineY, 0.01f)
        val free = resized(both, 1.8f, ruled = false)
        assertEquals("without rules the lines spread out with the text", milk.baselineY + 0.8f * rule, free.getValue("milk").baselineY, 0.5f)

        val huge = resized(both, 20f)
        assertTrue("it never leaves the page", huge.values.filter { it.id in both }.all { right(it) <= 1240f - TextSizing.PAGE_EDGE + 0.2f })
        assertEquals("and keeps one size", 1, huge.values.filter { it.id in both }.map { (it.fontSize * 10).roundToInt() }.distinct().size)
        assertEquals("nothing is selected", page, SelectionScaling(ctx, page, setOf("gone"), 1240f, 1754f, rule).by(2f))
    }

    @Test
    fun test24_handwritingNeverBecomesADiagramByDefault() = runBlocking {
        val engine = BeautifyEngine(ctx)
        assertTrue(engine.ensureModelReady("en-US"))
        val prior = BeautifiedTextItem(text = "i", x = 136f, baselineY = 160f, fontSize = 38f)
        val circle = strokeOf("round", (0..36).map {
            val angle = it * Math.PI / 18
            (150f + 46f * cos(angle).toFloat()) to (145f + 45f * sin(angle).toFloat())
        }, 100L)
        val stem = strokeOf("stem", listOf(100f to 100f, 100f to 180f), 100L)
        val bowl = strokeOf("bowl", listOf(100f to 100f, 155f to 102f, 174f to 115f, 178f to 140f,
            172f to 167f, 150f to 178f, 100f to 180f), 400L)
        val dot = strokeOf("dot", listOf(153f to 134f, 154f to 135f), 50L)
        val top = ShapeItem(left = 40f, top = 20f, right = 155f, bottom = 90f)
        val bottom = ShapeItem(left = 40f, top = 190f, right = 155f, bottom = 260f)
        suspend fun cases(diagrams: Boolean) = listOf(
            "round-over-letter" to engine.recognizeAndBuildSmartContent(listOf(circle), listOf(prior), emptyList(), "en-US", "caveat", PaperTemplate.LINED, detectShapes = diagrams),
            "round-over-ink" to engine.recognizeAndBuildSmartContent(listOf(circle), emptyList(), emptyList(), "en-US", "caveat", PaperTemplate.BLANK, listOf(dot), detectShapes = diagrams),
            "two-part-D" to engine.recognizeAndBuildSmartContent(listOf(stem, bowl), listOf(prior), emptyList(), "en-US", "caveat", PaperTemplate.GRID, detectShapes = diagrams),
            "stem-between-frames" to engine.recognizeAndBuildSmartContent(listOf(stem), emptyList(), listOf(top, bottom), "en-US", "caveat", PaperTemplate.DOTTED, detectShapes = diagrams),
            "large-O" to engine.recognizeAndBuildSmartContent(listOf(circle), emptyList(), emptyList(), "en-US", "caveat", PaperTemplate.LINED, detectShapes = diagrams),
        )
        try {
            for (enabled in listOf(false, true)) {
                for ((label, output) in cases(enabled)) {
                    Log.i("NoteFlowDeepTest", "diagrams=$enabled $label shapes=${output.attachments.size} words=${output.textReplacements.size}")
                    assertTrue("$label became a diagram", output.attachments.isEmpty())
                    assertTrue("$label did not reach text recognition", output.textReplacements.isNotEmpty())
                    val expected = when (label) {
                        "two-part-D" -> setOf("stem", "bowl")
                        "stem-between-frames" -> setOf("stem")
                        else -> setOf("round")
                    }
                    assertEquals(label, expected, output.textReplacements.flatMap { it.textItem.sourceStrokes }.map { it.id }.toSet())
                }
            }
        } finally {
            engine.close()
        }
    }

    @Test
    fun test25_multiWordDisambiguationSpacingAndNumbers() = runBlocking {
        val engine = BeautifyEngine(ctx)
        assertTrue("ML Kit en-US must be ready", engine.ensureModelReady("en-US"))
        try {
            // 1. Two-digit number "10" must not be penalized into letters ("lo"/"io")
            val one = strokeOf("one", listOf(100f to 110f, 100f to 150f, 100f to 190f), 100L)
            val zero = strokeOf(
                "zero",
                (0..24).map { idx ->
                    val a = idx * Math.PI / 12
                    (148f + 24f * cos(a).toFloat()) to (150f + 40f * sin(a).toFloat())
                },
                320L,
            )
            val numRes = engine.recognizeAndBuildReplacements(
                listOf(one, zero), emptyList(), "en-US", "caveat", PaperTemplate.LINED,
            )
            val gotNum = numRes.joinToString(" ") { it.textItem.text }
            Log.i("NoteFlowDeepTest", "CASE number 10 => '$gotNum'")
            assertEquals("10", gotNum)

            // 2. Multi-word line "hi ui" (wider gap so sequential placement doesn't bloat)
            val hStroke = strokeOf(
                "h",
                listOf(80f to 102f, 80f to 152f, 80f to 200f, 82f to 164f, 94f to 150f, 110f to 154f, 114f to 176f, 114f to 200f),
                1000L,
            )
            val i1Stem = strokeOf("i1", listOf(138f to 146f, 138f to 200f), 1320L)
            val i1Dot = strokeOf("i1d", listOf(138f to 124f, 140f to 126f), 1460L)
            val uStroke = strokeOf(
                "u",
                listOf(
                    220f to 142f, 221f to 170f, 225f to 190f, 234f to 200f, 246f to 202f,
                    258f to 198f, 265f to 186f, 268f to 166f, 269f to 142f,
                    270f to 170f, 271f to 200f,
                ),
                1700L,
            )
            val i2Stem = strokeOf("i2", listOf(296f to 146f, 296f to 200f), 2100L)
            val i2Dot = strokeOf("i2d", listOf(296f to 124f, 298f to 126f), 2240L)

            val multiRes = engine.recognizeAndBuildReplacements(
                listOf(hStroke, i1Stem, i1Dot, uStroke, i2Stem, i2Dot),
                emptyList(),
                "en-US",
                "caveat",
                PaperTemplate.LINED,
            )
            Log.i(
                "NoteFlowDeepTest",
                "CASE multi-word => ${multiRes.map { it.textItem.text to it.textItem.alternatives }}",
            )
            assertEquals("Expected 2 words for 'hi ui'", 2, multiRes.size)
            assertTrue("Expected 'hi', got '${multiRes[0].textItem.text}'", multiRes[0].textItem.text.equals("hi", ignoreCase = true))
            assertTrue("Expected 'ui', got '${multiRes[1].textItem.text}'", multiRes[1].textItem.text.equals("ui", ignoreCase = true))
            assertTrue("Expected non-empty alternatives stored on item", multiRes[0].textItem.alternatives.isNotEmpty())
            assertEquals(multiRes[0].textItem.baselineY, multiRes[1].textItem.baselineY, 0.5f)
            val gapAfterHi = multiRes[1].textItem.x - PageRenderer.textBounds(ctx, multiRes[0].textItem).right
            assertTrue("Expected natural positive space after 'hi', got $gapAfterHi", gapAfterHi in 6f..90f)

            // 3. Continuation batch near existing item on same ruled row should align baselines
            val firstWord = multiRes[0].textItem.copy(createdAt = 1L) // old enough not to merge as continuation word
            val okO = strokeOf(
                "o",
                (0..24).map { idx ->
                    val a = idx * Math.PI / 12
                    (380f + 22f * cos(a).toFloat()) to (172f + 26f * sin(a).toFloat())
                },
                5000L,
            )
            val okK1 = strokeOf("k1", listOf(422f to 112f, 422f to 156f, 422f to 200f), 5300L)
            val okK2 = strokeOf("k2", listOf(452f to 148f, 424f to 172f, 454f to 200f), 5500L)
            val contRes = engine.recognizeAndBuildReplacements(
                listOf(okO, okK1, okK2),
                listOf(firstWord),
                "en-US",
                "caveat",
                PaperTemplate.LINED,
            )
            assertTrue("Expected second batch result", contRes.isNotEmpty())
            assertEquals(firstWord.baselineY, contRes.first().textItem.baselineY, 1.0f)
        } finally {
            engine.close()
        }
    }

    private fun strokeOf(id: String, xy: List<Pair<Float, Float>>, baseTime: Long): InkStroke {
        val pts = xy.mapIndexed { idx, (x, y) ->
            StrokePoint(x = x, y = y, pressure = 0.65f, t = baseTime + idx * 18L)
        }
        return InkStroke(
            id = id,
            tool = EditorTool.BALLPOINT.name,
            colorArgb = 0xFFF0F0F2,
            width = 4f,
            alpha = 1f,
            points = pts,
            createdAt = baseTime,
        )
    }
}
