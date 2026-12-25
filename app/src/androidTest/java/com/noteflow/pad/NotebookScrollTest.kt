package com.noteflow.pad

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.model.StrokePoint
import com.noteflow.pad.model.TextEraserPath
import com.noteflow.pad.model.UserPrefs
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies momentum fling scrolling and hardware RenderNode rendering on dense multi-page notebooks. */
class NotebookScrollTest {
    private fun densePage(idx: Int): PageData {
        val template = when (idx % 3) {
            0 -> PaperTemplate.DOTTED
            1 -> PaperTemplate.GRID
            else -> PaperTemplate.LINED
        }
        val color = when (idx % 3) {
            0 -> PaperColor.WHITE
            1 -> PaperColor.CREAM
            else -> PaperColor.BLACK
        }
        val ink = color.defaultInkArgb
        val tools = listOf(
            EditorTool.BALLPOINT,
            EditorTool.FOUNTAIN,
            EditorTool.BRUSH,
            EditorTool.PENCIL,
            EditorTool.HIGHLIGHTER,
            EditorTool.AI_PEN,
        )
        val strokes = (0 until 42).map { s ->
            val tool = tools[s % tools.size]
            val baseY = 140f + (s / 3) * 105f
            val baseX = 110f + (s % 3) * 340f
            val pts = (0 until 18).map { p ->
                StrokePoint(
                    x = baseX + p * 16f,
                    y = baseY + sin((p + s) * 0.55f) * 18f,
                    pressure = 0.35f + (p % 5) * 0.14f,
                    t = p * 8L,
                    tilt = if (tool == EditorTool.PENCIL) 0.55f else 0.2f,
                )
            }
            InkStroke(
                id = "st-$idx-$s",
                tool = tool.name,
                colorArgb = if (tool == EditorTool.HIGHLIGHTER) 0xFFFFE066 else ink,
                width = tool.defaultWidth,
                alpha = tool.defaultAlpha,
                points = pts,
            )
        }
        val texts = listOf(
            BeautifiedTextItem(
                id = "tx-$idx-1",
                text = "Page ${idx + 1} · ${template.label} ${color.label}",
                x = 120f,
                baselineY = 110f,
                fontSize = 48f,
                colorArgb = ink,
                eraserPaths = if (idx == 0) listOf(TextEraserPath(radius = 12f, xs = listOf(180f, 195f), ys = listOf(96f, 102f))) else emptyList(),
            ),
            BeautifiedTextItem(
                id = "tx-$idx-2",
                text = "Smooth multi-page scrolling check",
                x = 120f,
                baselineY = 1580f,
                fontSize = 38f,
                colorArgb = ink,
            ),
        )
        val shapes = listOf(
            ShapeItem(
                id = "sh-$idx-1",
                kind = ShapeKind.ROUNDED_RECT.id,
                left = 860f,
                top = 1520f,
                right = 1120f,
                bottom = 1620f,
                strokeColorArgb = ink,
                strokeWidth = 3.5f,
            )
        )
        return PageData(
            id = "scroll-p-$idx",
            index = idx,
            paperTemplate = template.id,
            paperColor = color.id,
            content = PageContent(strokes = strokes, texts = texts, shapes = shapes),
            updatedAt = 1000L + idx,
        )
    }

    private fun twoFingerFlick(h: EditorHarness, startY: Float, endY: Float, steps: Int = 6, stepMs: Long = 8L) {
        val cx = h.onMain { h.canvas.width * 0.5f }
        val dx = 90f
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float, t: Long, count: Int) {
            val props = Array(count) { i ->
                MotionEvent.PointerProperties().apply {
                    id = i
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val coords = Array(count) { i ->
                MotionEvent.PointerCoords().apply {
                    x = if (i == 0) cx - dx else cx + dx
                    this.y = y
                    pressure = 0.5f
                    size = 0.04f
                    touchMajor = 12f
                    touchMinor = 10f
                }
            }
            val ev = MotionEvent.obtain(down, t, action, count, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try {
                h.inst.uiAutomation.injectInputEvent(ev, true)
            } finally {
                ev.recycle()
            }
        }
        send(MotionEvent.ACTION_DOWN, startY, down, 1)
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), startY, down + 4, 2)
        for (s in 1..steps) {
            val y = startY + (endY - startY) * (s.toFloat() / steps)
            SystemClock.sleep(stepMs)
            send(MotionEvent.ACTION_MOVE, y, SystemClock.uptimeMillis(), 2)
        }
        SystemClock.sleep(stepMs)
        send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), endY, SystemClock.uptimeMillis(), 2)
        send(MotionEvent.ACTION_UP, endY, SystemClock.uptimeMillis() + 4, 1)
    }

    @Test
    fun singleAndTwoFingerFlicksCoastSmoothlyAcrossDensePages() {
        val pages = (0 until 8).map(::densePage)
        val note = NoteMeta(
            id = "scroll-bench-note",
            notebookId = "scroll-bench-nb",
            title = "Dense Scroll Test",
            paperTemplate = PaperTemplate.DOTTED.id,
            paperColor = PaperColor.WHITE.id,
            pageCount = pages.size,
            autoBeautify = false,
        )

        EditorHarness().use { h ->
            h.open(note, pages, prefs = UserPrefs(autoBeautify = false, fullScreenPage = false), portrait = false)
            val startPanY = h.onMain { h.canvas.panY }
            val cx = h.onMain { h.canvas.width * 0.5f }
            val hPx = h.onMain { h.canvas.height.toFloat() }
            h.screenshot("scroll-initial-page1")

            // 1. Fast 1-finger upward flick must keep coasting after finger lift.
            val t0 = SystemClock.uptimeMillis()
            val startY = hPx * 0.78f
            val endY = hPx * 0.25f
            h.inject(MotionEvent.ACTION_DOWN, cx, startY, t0, MotionEvent.TOOL_TYPE_FINGER)
            for (s in 1..6) {
                SystemClock.sleep(8)
                h.inject(MotionEvent.ACTION_MOVE, cx, startY + (endY - startY) * (s / 6f), t0, MotionEvent.TOOL_TYPE_FINGER)
            }
            SystemClock.sleep(8)
            h.inject(MotionEvent.ACTION_UP, cx, endY, t0, MotionEvent.TOOL_TYPE_FINGER)

            val panAtLift = h.onMain { h.canvas.panY }
            SystemClock.sleep(1500)
            val panAfterCoast = h.onMain { h.canvas.panY }
            val coastDelta1 = panAtLift - panAfterCoast
            Log.i("ScrollBench", "1F flick: start=$startPanY lift=$panAtLift after=$panAfterCoast coast=$coastDelta1")
            assertTrue("1-finger flick must coast smoothly after lift (coast=${coastDelta1}px)", coastDelta1 > 400f)
            h.screenshot("scroll-after-1finger-flick")

            // 2. Catching a fling with a tap stops momentum right away.
            h.onMain { h.canvas.scrollToPage(0) }
            h.settle(200)
            val catchStart = h.onMain { h.canvas.panY }
            val t1 = SystemClock.uptimeMillis()
            h.inject(MotionEvent.ACTION_DOWN, cx, startY, t1, MotionEvent.TOOL_TYPE_FINGER)
            for (s in 1..6) {
                SystemClock.sleep(8)
                h.inject(MotionEvent.ACTION_MOVE, cx, startY + (endY - startY) * (s / 6f), t1, MotionEvent.TOOL_TYPE_FINGER)
            }
            h.inject(MotionEvent.ACTION_UP, cx, endY, t1, MotionEvent.TOOL_TYPE_FINGER)
            SystemClock.sleep(90)
            h.tap(cx, hPx * 0.5f, tool = MotionEvent.TOOL_TYPE_FINGER, holdMs = 30)
            val panOnStop = h.onMain { h.canvas.panY }
            SystemClock.sleep(600)
            val panLater = h.onMain { h.canvas.panY }
            Log.i("ScrollBench", "Catch fling: before=$catchStart onStop=$panOnStop later=$panLater")
            assertTrue("Tapping must stop active fling immediately (drift=${abs(panLater - panOnStop)}px)", abs(panLater - panOnStop) < 20f)

            // 3. Fast 2-finger flick upward also coasts smoothly.
            h.onMain { h.canvas.scrollToPage(0) }
            h.settle(200)
            val before2F = h.onMain { h.canvas.panY }
            twoFingerFlick(h, startY = hPx * 0.78f, endY = hPx * 0.25f)
            val lift2F = h.onMain { h.canvas.panY }
            SystemClock.sleep(1500)
            val after2F = h.onMain { h.canvas.panY }
            val coast2F = lift2F - after2F
            Log.i("ScrollBench", "2F flick: before=$before2F lift=$lift2F after=$after2F coast=$coast2F")
            assertTrue("2-finger flick must coast smoothly after lift (coast=${coast2F}px)", coast2F > 400f)
            h.screenshot("scroll-after-2finger-flick")

            // Capture hardware frame timing stats while the process is still alive.
            val gfxPfd = h.inst.uiAutomation.executeShellCommand("dumpsys gfxinfo com.noteflow.pad.anime framestats")
            val gfxLines = android.os.ParcelFileDescriptor.AutoCloseInputStream(gfxPfd).bufferedReader().readLines()
            val gfxSummary = gfxLines.filter {
                it.contains("Total frames") || it.contains("Janky frames") || it.contains("50th") ||
                    it.contains("90th") || it.contains("95th") || it.contains("99th")
            }.joinToString(" | ")
            Log.i("ScrollBench", "GFX: $gfxSummary")
            val csvIdx = gfxLines.indexOfFirst { it.startsWith("Flags,") }
            if (csvIdx >= 0) {
                val headers = gfxLines[csvIdx].split(",")
                fun col(name: String) = headers.indexOf(name)
                val iIntended = col("IntendedVsync")
                val iDrawStart = col("DrawStart")
                val iSyncStart = col("SyncStart")
                val iIssue = col("IssueDrawCommandsStart")
                val iSwap = col("SwapBuffers")
                val iTotal = col("FrameCompleted")
                if (iIntended >= 0 && iDrawStart >= 0 && iSyncStart >= 0 && iIssue >= 0 && iSwap >= 0 && iTotal >= 0) {
                    val sample = gfxLines.drop(csvIdx + 1).takeWhile { it.isNotBlank() && !it.startsWith("---") }
                        .mapNotNull { line ->
                            val c = line.split(",")
                            if (c.size <= maxOf(iIntended, iDrawStart, iSyncStart, iIssue, iSwap, iTotal)) return@mapNotNull null
                            val intended = c[iIntended].toLongOrNull() ?: return@mapNotNull null
                            val drawStart = c[iDrawStart].toLongOrNull() ?: return@mapNotNull null
                            val syncStart = c[iSyncStart].toLongOrNull() ?: return@mapNotNull null
                            val issue = c[iIssue].toLongOrNull() ?: return@mapNotNull null
                            val swap = c[iSwap].toLongOrNull() ?: return@mapNotNull null
                            val total = c[iTotal].toLongOrNull() ?: return@mapNotNull null
                            if (intended <= 0 || total <= intended) return@mapNotNull null
                            doubleArrayOf(
                                (syncStart - drawStart) / 1e6,
                                (issue - syncStart) / 1e6,
                                (swap - issue) / 1e6,
                                (total - intended) / 1e6,
                            )
                        }
                    if (sample.isNotEmpty()) {
                        fun med(i: Int) = sample.map { it[i] }.sorted()[sample.size / 2]
                        Log.i("ScrollBench", "STAGES (n=${sample.size}) median ms: ui=${"%.1f".format(med(0))} sync=${"%.1f".format(med(1))} rtDraw=${"%.1f".format(med(2))} total=${"%.1f".format(med(3))}")
                    }
                }
            }
        }

        // 4. Full-screen page mode: fast flick coasts smoothly and settles cleanly at 100% width.
        EditorHarness().use { h ->
            h.open(note, pages, prefs = UserPrefs(autoBeautify = false, fullScreenPage = true), portrait = false)
            val cx = h.onMain { h.canvas.width * 0.5f }
            val hPx = h.onMain { h.canvas.height.toFloat() }
            val t2 = SystemClock.uptimeMillis()
            val startY = hPx * 0.78f
            val endY = hPx * 0.22f
            h.inject(MotionEvent.ACTION_DOWN, cx, startY, t2, MotionEvent.TOOL_TYPE_FINGER)
            for (s in 1..6) {
                SystemClock.sleep(8)
                h.inject(MotionEvent.ACTION_MOVE, cx, startY + (endY - startY) * (s / 6f), t2, MotionEvent.TOOL_TYPE_FINGER)
            }
            h.inject(MotionEvent.ACTION_UP, cx, endY, t2, MotionEvent.TOOL_TYPE_FINGER)
            val liftFull = h.onMain { h.canvas.panY }
            SystemClock.sleep(1600)
            val afterFull = h.onMain { h.canvas.panY }
            val fullZoom = h.onMain { h.canvas.shownZoom }
            Log.i("ScrollBench", "FullScreen flick: lift=$liftFull after=$afterFull coast=${liftFull - afterFull} shownZoom=$fullZoom")
            h.screenshot("scroll-fullscreen-settled")
            assertTrue("Full-screen flick must coast smoothly (coast=${liftFull - afterFull}px)", liftFull - afterFull > 400f)
            assertTrue("Full-screen zoom must settle to 100% (got $fullZoom)", abs(fullZoom - 1f) < 0.02f)
        }
    }
}
