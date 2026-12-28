package com.noteflow.pad

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.ui.components.StylusCanvasView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The writing hand is allowed to land before, during and after the pen without moving the page or leaving ink. */
class PalmGuardTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = inst.targetContext

    private fun canvas(zoomLocked: Boolean = false): StylusCanvasView {
        lateinit var view: StylusCanvasView
        inst.runOnMainSync {
            view = StylusCanvasView(ctx).apply {
                pages = listOf(
                    PageData(
                        id = "palm-page-1", index = 0,
                        paperColor = PaperColor.WHITE.id, paperTemplate = PaperTemplate.BLANK.id,
                        aspectRatio = AspectRatioOption.A4.id,
                    ),
                    PageData(
                        id = "palm-page-2", index = 1,
                        paperColor = PaperColor.WHITE.id, paperTemplate = PaperTemplate.BLANK.id,
                        aspectRatio = AspectRatioOption.A4.id,
                    ),
                )
                aspectRatio = AspectRatioOption.A4
                drawWithFingers = false
                twoFingerUndo = false
                activeTool = EditorTool.BALLPOINT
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

    private fun event(
        down: Long, at: Long, action: Int,
        coords: List<Triple<Int, Float, Float>>,
        tools: List<Int>,
        majors: List<Float> = List(coords.size) { 12f },
        sizes: List<Float> = List(coords.size) { 0.04f },
    ): MotionEvent {
        val props = Array(coords.size) { i ->
            MotionEvent.PointerProperties().apply { id = coords[i].first; toolType = tools[i] }
        }
        val points = Array(coords.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = coords[i].second
                y = coords[i].third
                pressure = .65f
                touchMajor = majors[i]
                touchMinor = majors[i] * .8f
                size = sizes[i]
            }
        }
        return MotionEvent.obtain(down, at, action, coords.size, props, points, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    @Test
    fun palmWithNoSizeInformationIsPutBackWhenThePenArrives() {
        val view = canvas()
        val startX = main { view.panX }
        val startY = main { view.panY }
        val startZoom = main { view.zoom }
        var strokes = 0
        main { view.onStrokeFinished = { _, _ -> strokes++ } }
        val t = SystemClock.uptimeMillis()
        val finger = MotionEvent.TOOL_TYPE_FINGER
        val pen = MotionEvent.TOOL_TYPE_STYLUS
        main {
            // Android/HyperOS often reports size=1, touchMajor=0 for every finger. This palm therefore
            // looks like an ordinary finger until it has moved a few pixels and the pen joins.
            view.dispatchTouchEvent(event(t, t, MotionEvent.ACTION_DOWN, listOf(Triple(0, 610f, 520f)), listOf(finger), listOf(0f), listOf(1f)))
            for (i in 1..6) {
                view.dispatchTouchEvent(
                    event(t, t + i * 12L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 610f + i * 2f, 520f + i * 1.5f)), listOf(finger), listOf(0f), listOf(1f))
                )
            }
            val downPen = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            view.dispatchTouchEvent(
                event(
                    t, t + 90L, downPen,
                    listOf(Triple(0, 622f, 529f), Triple(1, 320f, 250f)),
                    listOf(finger, pen), listOf(0f, 4f), listOf(1f, .01f),
                )
            )
            for (i in 1..6) {
                view.dispatchTouchEvent(
                    event(
                        t, t + 90L + i * 16L, MotionEvent.ACTION_MOVE,
                        listOf(Triple(0, 622f + i * 1.5f, 529f + i), Triple(1, 320f + i * 24f, 250f + i * 4f)),
                        listOf(finger, pen), listOf(0f, 4f), listOf(1f, .01f),
                    )
                )
            }
            val liftPen = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            view.dispatchTouchEvent(
                event(
                    t, t + 205L, liftPen,
                    listOf(Triple(0, 631f, 535f), Triple(1, 464f, 274f)),
                    listOf(finger, pen), listOf(0f, 4f), listOf(1f, .01f),
                )
            )
            view.dispatchTouchEvent(
                event(t, t + 220L, MotionEvent.ACTION_UP, listOf(Triple(0, 631f, 535f)), listOf(finger), listOf(0f), listOf(1f))
            )
        }
        assertEquals("the pen still writes one uninterrupted stroke", 1, strokes)
        assertEquals("a resting palm before the pen must not leave the page shifted", startX, main { view.panX }, 0.01f)
        assertEquals("a resting palm before the pen must not scroll", startY, main { view.panY }, 0.01f)
        assertEquals("a resting palm before the pen must not zoom", startZoom, main { view.zoom }, 0.001f)
    }

    @Test
    fun fingerLeftBehindByTheWritingHandCannotStartANavigationGesture() {
        val view = canvas()
        val startX = main { view.panX }
        val startY = main { view.panY }
        val startZoom = main { view.zoom }
        val t = SystemClock.uptimeMillis()
        val finger = MotionEvent.TOOL_TYPE_FINGER
        val pen = MotionEvent.TOOL_TYPE_STYLUS
        main {
            view.dispatchTouchEvent(event(t, t, MotionEvent.ACTION_DOWN, listOf(Triple(0, 350f, 280f)), listOf(pen), listOf(4f), listOf(.01f)))
            view.dispatchTouchEvent(event(t, t + 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 390f, 286f)), listOf(pen), listOf(4f), listOf(.01f)))
            view.dispatchTouchEvent(
                event(
                    t, t + 28L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    listOf(Triple(0, 420f, 290f), Triple(1, 760f, 520f)),
                    listOf(pen, finger), listOf(4f, 12f), listOf(.01f, .04f),
                )
            )
            // The pen lifts first. A palm is still on the glass.
            view.dispatchTouchEvent(
                event(
                    t, t + 44L, MotionEvent.ACTION_POINTER_UP,
                    listOf(Triple(0, 450f, 295f), Triple(1, 760f, 520f)),
                    listOf(pen, finger), listOf(4f, 12f), listOf(.01f, .04f),
                )
            )
            // Another finger arrives while that palm is down. It is not a fresh gesture.
            view.dispatchTouchEvent(
                event(
                    t, t + 70L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    listOf(Triple(1, 760f, 520f), Triple(2, 880f, 520f)),
                    listOf(finger, finger),
                )
            )
            for (i in 1..4) {
                view.dispatchTouchEvent(
                    event(
                        t, t + 70L + i * 16L, MotionEvent.ACTION_MOVE,
                        listOf(Triple(1, 760f, 520f - i * 22f), Triple(2, 880f, 520f - i * 22f)),
                        listOf(finger, finger),
                    )
                )
            }
            view.dispatchTouchEvent(
                event(
                    t, t + 144L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    listOf(Triple(1, 760f, 432f), Triple(2, 880f, 432f)),
                    listOf(finger, finger),
                )
            )
            view.dispatchTouchEvent(event(t, t + 160L, MotionEvent.ACTION_UP, listOf(Triple(1, 760f, 432f)), listOf(finger)))
        }
        assertEquals("leftover hand must not drift the page sideways", startX, main { view.panX }, 0.01f)
        assertEquals("leftover hand must not scroll", startY, main { view.panY }, 0.01f)
        assertEquals("leftover hand must not pinch", startZoom, main { view.zoom }, 0.001f)
    }

    @Test
    fun aFingerThatArrivesJustAfterThePenWaitsForThePalmGuard() {
        val view = canvas()
        var strokes = 0
        main { view.onStrokeFinished = { _, _ -> strokes++ } }
        val t = SystemClock.uptimeMillis()
        val pen = MotionEvent.TOOL_TYPE_STYLUS
        val finger = MotionEvent.TOOL_TYPE_FINGER
        main {
            view.dispatchTouchEvent(event(t, t, MotionEvent.ACTION_DOWN, listOf(Triple(0, 300f, 260f)), listOf(pen)))
            view.dispatchTouchEvent(event(t, t + 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 370f, 270f)), listOf(pen)))
            view.dispatchTouchEvent(event(t, t + 32L, MotionEvent.ACTION_UP, listOf(Triple(0, 370f, 270f)), listOf(pen)))
        }
        assertEquals(1, strokes)
        SystemClock.sleep(180L)
        val before = main { view.panY }
        val tf = SystemClock.uptimeMillis()
        main {
            view.dispatchTouchEvent(event(tf, tf, MotionEvent.ACTION_DOWN, listOf(Triple(0, 640f, 500f)), listOf(finger)))
            for (i in 1..6) {
                view.dispatchTouchEvent(event(tf, tf + i * 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 640f, 500f - i * 25f)), listOf(finger)))
            }
            view.dispatchTouchEvent(event(tf, tf + 112L, MotionEvent.ACTION_UP, listOf(Triple(0, 640f, 350f)), listOf(finger)))
        }
        assertEquals("a palm-sized arrival soon after the pen must not scroll", before, main { view.panY }, 0.01f)
        assertEquals("it must not leave ink either", 1, strokes)
        SystemClock.sleep(900L)
        val after = main { view.panY }
        val ts = SystemClock.uptimeMillis()
        main {
            view.dispatchTouchEvent(event(ts, ts, MotionEvent.ACTION_DOWN, listOf(Triple(0, 640f, 500f)), listOf(finger)))
            for (i in 1..6) {
                view.dispatchTouchEvent(event(ts, ts + i * 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 640f, 500f - i * 25f)), listOf(finger)))
            }
            view.dispatchTouchEvent(event(ts, ts + 112L, MotionEvent.ACTION_UP, listOf(Triple(0, 640f, 350f)), listOf(finger)))
        }
        assertTrue("once the guard is over, the same finger scrolls normally", main { view.panY } < after - 40f)
    }

    @Test
    fun aPalmThatRestsForAWhileBeforeThePenStillGetsPutBack() {
        val view = canvas()
        val startX = main { view.panX }
        val startY = main { view.panY }
        val startZoom = main { view.zoom }
        var strokes = 0
        main { view.onStrokeFinished = { _, _ -> strokes++ } }
        val t = SystemClock.uptimeMillis()
        val finger = MotionEvent.TOOL_TYPE_FINGER
        val pen = MotionEvent.TOOL_TYPE_STYLUS
        main {
            view.dispatchTouchEvent(event(t, t, MotionEvent.ACTION_DOWN, listOf(Triple(0, 610f, 520f)), listOf(finger), listOf(0f), listOf(1f)))
            // The hand rests for almost a second and drifts a few pixels while the pen is picked up.
            for (i in 1..24) {
                view.dispatchTouchEvent(
                    event(
                        t, t + i * 40L, MotionEvent.ACTION_MOVE,
                        listOf(Triple(0, 610f + i * 1.2f, 520f + i * 0.9f)),
                        listOf(finger), listOf(0f), listOf(1f),
                    )
                )
            }
            val downPen = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            view.dispatchTouchEvent(
                event(
                    t, t + 960L, downPen,
                    listOf(Triple(0, 638.8f, 541.6f), Triple(1, 320f, 250f)),
                    listOf(finger, pen), listOf(0f, 4f), listOf(1f, .01f),
                )
            )
            for (i in 1..5) {
                view.dispatchTouchEvent(
                    event(
                        t, t + 960L + i * 16L, MotionEvent.ACTION_MOVE,
                        listOf(Triple(0, 638.8f + i, 541.6f), Triple(1, 320f + i * 24f, 250f + i * 4f)),
                        listOf(finger, pen), listOf(0f, 4f), listOf(1f, .01f),
                    )
                )
            }
            view.dispatchTouchEvent(
                event(
                    t, t + 1040L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    listOf(Triple(0, 643.8f, 541.6f), Triple(1, 440f, 270f)),
                    listOf(finger, pen), listOf(0f, 4f), listOf(1f, .01f),
                )
            )
            view.dispatchTouchEvent(event(t, t + 1056L, MotionEvent.ACTION_UP, listOf(Triple(0, 643.8f, 541.6f)), listOf(finger), listOf(0f), listOf(1f)))
        }
        assertEquals("the pen still writes one uninterrupted stroke", 1, strokes)
        assertEquals("a resting palm must not leave the page shifted sideways", startX, main { view.panX }, 0.01f)
        assertEquals("a resting palm must not leave the page scrolled", startY, main { view.panY }, 0.01f)
        assertEquals("a resting palm must not change zoom", startZoom, main { view.zoom }, 0.001f)
    }

    @Test
    fun aPalmThatExpandsMidDragUndoesItsSmallScroll() {
        val view = canvas()
        val startX = main { view.panX }
        val startY = main { view.panY }
        val startZoom = main { view.zoom }
        val t = SystemClock.uptimeMillis()
        val finger = MotionEvent.TOOL_TYPE_FINGER
        main {
            view.dispatchTouchEvent(event(t, t, MotionEvent.ACTION_DOWN, listOf(Triple(0, 520f, 440f)), listOf(finger), listOf(0f), listOf(1f)))
            for (i in 1..10) {
                view.dispatchTouchEvent(
                    event(t, t + i * 16L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 520f + i * 3f, 440f + i * 2f)), listOf(finger), listOf(0f), listOf(1f))
                )
            }
            // The first samples had no usable contact size. Once the contact is clearly a palm,
            // the little scroll it caused must be rolled back, not merely stopped where it is.
            view.dispatchTouchEvent(
                event(t, t + 180L, MotionEvent.ACTION_MOVE, listOf(Triple(0, 550f, 460f)), listOf(finger), listOf(300f), listOf(.9f))
            )
            view.dispatchTouchEvent(
                event(t, t + 200L, MotionEvent.ACTION_UP, listOf(Triple(0, 550f, 460f)), listOf(finger), listOf(300f), listOf(.9f))
            )
        }
        assertEquals("a growing palm contact must undo its sideways drift", startX, main { view.panX }, 0.01f)
        assertEquals("a growing palm contact must undo its vertical drift", startY, main { view.panY }, 0.01f)
        assertEquals("a growing palm contact must not change zoom", startZoom, main { view.zoom }, 0.001f)
    }

    @Test
    fun aTwoFingerGestureUndoesItsPanWhenOnePointerIsFoundToBeAPalm() {
        val view = canvas()
        val startX = main { view.panX }
        val startY = main { view.panY }
        val startZoom = main { view.zoom }
        val t = SystemClock.uptimeMillis()
        val finger = MotionEvent.TOOL_TYPE_FINGER
        main {
            view.dispatchTouchEvent(event(t, t, MotionEvent.ACTION_DOWN, listOf(Triple(0, 520f, 420f)), listOf(finger), listOf(0f), listOf(1f)))
            view.dispatchTouchEvent(
                event(
                    t, t + 24L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    listOf(Triple(0, 520f, 420f), Triple(1, 760f, 420f)),
                    listOf(finger, finger), listOf(0f, 0f), listOf(1f, 1f),
                )
            )
            for (i in 1..12) {
                view.dispatchTouchEvent(
                    event(
                        t, t + 24L + i * 16L, MotionEvent.ACTION_MOVE,
                        listOf(Triple(0, 520f - i * 4f, 420f), Triple(1, 760f - i * 4f, 420f)),
                        listOf(finger, finger), listOf(0f, 0f), listOf(1f, 1f),
                    )
                )
            }
            view.dispatchTouchEvent(
                event(
                    t, t + 240L, MotionEvent.ACTION_MOVE,
                    listOf(Triple(0, 472f, 420f), Triple(1, 712f, 420f)),
                    listOf(finger, finger), listOf(0f, 300f), listOf(1f, .9f),
                )
            )
            view.dispatchTouchEvent(
                event(
                    t, t + 260L, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    listOf(Triple(0, 472f, 420f), Triple(1, 712f, 420f)),
                    listOf(finger, finger), listOf(0f, 300f), listOf(1f, .9f),
                )
            )
            view.dispatchTouchEvent(event(t, t + 280L, MotionEvent.ACTION_UP, listOf(Triple(0, 472f, 420f)), listOf(finger), listOf(0f), listOf(1f)))
        }
        assertEquals("a palm joining a two-finger scroll must undo its sideways pan", startX, main { view.panX }, 0.01f)
        assertEquals("a palm joining a two-finger scroll must undo its vertical pan", startY, main { view.panY }, 0.01f)
        assertEquals("a palm joining a two-finger scroll must restore the zoom", startZoom, main { view.zoom }, 0.001f)
    }
}
