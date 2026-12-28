package com.noteflow.pad.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.Base64
import android.util.LruCache
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.ui.theme.NoteFlowFonts
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Shared high-craft Android Canvas renderer used identically by:
 * 1) The live 120Hz Xiaomi Pad 8 stylus canvas
 * 2) Library note thumbnail previews
 * 3) Multi-page native PdfDocument exports uploaded to Google Drive
 */
object PageRenderer {
    const val GRID_SPACING = 48f
    const val RULED_SPACING = 56f

    /** Rows of writing that are closer together than this share of the rule spacing do not follow the rules. */
    const val NOT_RULED = 0.7f
    const val DOTTED_SPACING = 44f

    private val bitmapCache = object : LruCache<String, Bitmap>(24) {}
    private val templateGeometryCache = ConcurrentHashMap<String, FloatArray>()
    private val scratchPath = ThreadLocal.withInitial { Path() }
    private val scratchHighlighterPath = ThreadLocal.withInitial { Path() }
    private val scratchRect = ThreadLocal.withInitial { RectF() }
    private val scratchPaint = ThreadLocal.withInitial { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val scratchBgPaint = ThreadLocal.withInitial { Paint() }
    private val scratchHaloPaint = ThreadLocal.withInitial { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val scratchCorePaint = ThreadLocal.withInitial { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val scratchTextPaint = ThreadLocal.withInitial { Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG) }
    private val scratchImagePaint = ThreadLocal.withInitial { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    private val scratchDotsBuffer = ThreadLocal.withInitial { FloatArray(4096) }
    private val toolByName: Map<String, EditorTool> = EditorTool.entries.associateBy { it.name }

    private class WidthRun(val path: Path, val width: Float)

    private class CachedStrokePath(
        val path: Path,
        val pointsRef: List<com.noteflow.pad.model.StrokePoint>,
        val pointCount: Int,
        val strokeWidth: Float,
        val bounds: FloatRect,
        val avgTilt: Float,
        val widthRuns: List<WidthRun>? = null,
        val highlighterPath: Path? = null,
    )
    private val strokePathCache = object : LruCache<String, CachedStrokePath>(2048) {}

    private fun buildWidthRuns(
        pts: List<com.noteflow.pad.model.StrokePoint>,
        baseStrokeWidth: Float,
        isBrush: Boolean,
    ): List<WidthRun> {
        if (pts.size < 2) return emptyList()
        val runs = ArrayList<WidthRun>(12)
        var lastX = pts[0].x
        var lastY = pts[0].y
        var curPath: Path? = null
        var curW = -1f
        for (i in 1 until pts.size) {
            val p0 = pts[i - 1]
            val p1 = pts[i]
            val midX = (p0.x + p1.x) * 0.5f
            val midY = (p0.y + p1.y) * 0.5f
            val pr = ((p0.pressure + p1.pressure) * 0.5f).coerceIn(0.08f, 1f)
            val dist = hypot(p1.x - p0.x, p1.y - p0.y)
            val w = if (isBrush) {
                val speedFactor = 1f - (dist / 48f).coerceIn(0f, 0.28f)
                (baseStrokeWidth * (0.45f + 1.55f * pr) * speedFactor).coerceAtLeast(1.2f)
            } else {
                val speedFactor = 1f - (dist / 38f).coerceIn(0f, 0.38f)
                (baseStrokeWidth * (0.42f + 1.18f * pr) * speedFactor).coerceAtLeast(0.75f)
            }
            val tol = maxOf(0.18f, curW * 0.055f)
            if (curPath == null || kotlin.math.abs(w - curW) > tol) {
                curPath = Path().apply { moveTo(lastX, lastY) }
                curW = w
                runs.add(WidthRun(curPath, curW))
            }
            curPath.quadTo(p0.x, p0.y, midX, midY)
            lastX = midX
            lastY = midY
        }
        val last = pts.last()
        if (curPath != null) {
            curPath.lineTo(last.x, last.y)
        }
        return runs
    }

    /**
     * One highlighter is one chisel-shaped path, not one draw call per sample. This keeps the
     * same bevel while turning a 25-sample stroke from 25 GPU paints into a single one.
     */
    private fun appendHighlighterPath(path: Path, pts: List<com.noteflow.pad.model.StrokePoint>, strokeWidth: Float) {
        if (pts.size < 2) return
        val halfW = strokeWidth * 0.52f
        val bevelDx = halfW * 0.34f
        val bevelDy = -halfW * 0.94f
        for (i in 1 until pts.size) {
            val p0 = pts[i - 1]
            val p1 = pts[i]
            path.moveTo(p0.x + bevelDx, p0.y + bevelDy)
            path.lineTo(p1.x + bevelDx, p1.y + bevelDy)
            path.lineTo(p1.x - bevelDx, p1.y - bevelDy)
            path.lineTo(p0.x - bevelDx, p0.y - bevelDy)
            path.close()
        }
    }

    private fun cachedStrokeGeometry(stroke: InkStroke): CachedStrokePath {
        val pts = stroke.points
        strokePathCache.get(stroke.id)?.let { cached ->
            if (cached.pointsRef === pts && cached.pointCount == pts.size && cached.strokeWidth == stroke.width) return cached
        }
        val tool = resolveTool(stroke.tool)
        val isVarWidth = tool == EditorTool.FOUNTAIN || tool == EditorTool.BRUSH
        val path = Path()
        var tiltSum = 0f
        var highlighterPath: Path? = null
        if (tool == EditorTool.HIGHLIGHTER) {
            for (p in pts) tiltSum += p.tilt
            highlighterPath = Path().also { appendHighlighterPath(it, pts, stroke.width) }
        } else if (!isVarWidth && pts.isNotEmpty()) {
            path.moveTo(pts[0].x, pts[0].y)
            tiltSum += pts[0].tilt
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                tiltSum += p1.tilt
                path.quadTo(p0.x, p0.y, (p0.x + p1.x) * 0.5f, (p0.y + p1.y) * 0.5f)
            }
            val last = pts.last()
            path.lineTo(last.x, last.y)
        } else if (pts.isNotEmpty()) {
            for (i in pts.indices) tiltSum += pts[i].tilt
        }
        val avgTilt = if (pts.isEmpty()) 0f else (tiltSum / pts.size).coerceIn(0f, 1.1f)
        val runs = if (isVarWidth && pts.size >= 2) {
            buildWidthRuns(pts, stroke.width, isBrush = tool == EditorTool.BRUSH)
        } else null
        return CachedStrokePath(
            path = path,
            pointsRef = pts,
            pointCount = pts.size,
            strokeWidth = stroke.width,
            bounds = stroke.bounds(),
            avgTilt = avgTilt,
            widthRuns = runs,
            highlighterPath = highlighterPath,
        ).also { strokePathCache.put(stroke.id, it) }
    }

    private fun resolveTool(name: String): EditorTool = toolByName[name] ?: EditorTool.BALLPOINT

    private fun cachedGridLines(pageWidth: Float, pageHeight: Float): FloatArray {
        val key = "g:${pageWidth.toInt()}x${pageHeight.toInt()}"
        templateGeometryCache[key]?.let { return it }
        val cols = ((pageWidth - 0.001f) / GRID_SPACING).toInt().coerceAtLeast(0)
        val rows = ((pageHeight - 0.001f) / GRID_SPACING).toInt().coerceAtLeast(0)
        val pts = FloatArray((cols + rows) * 4)
        var i = 0
        var x = GRID_SPACING
        while (x < pageWidth) {
            pts[i++] = x; pts[i++] = 0f; pts[i++] = x; pts[i++] = pageHeight
            x += GRID_SPACING
        }
        var y = GRID_SPACING
        while (y < pageHeight) {
            pts[i++] = 0f; pts[i++] = y; pts[i++] = pageWidth; pts[i++] = y
            y += GRID_SPACING
        }
        return pts.copyOf(i).also { if (templateGeometryCache.size < 32) templateGeometryCache[key] = it }
    }

    private fun cachedRuledLines(pageWidth: Float, pageHeight: Float): FloatArray {
        val key = "r:${pageWidth.toInt()}x${pageHeight.toInt()}"
        templateGeometryCache[key]?.let { return it }
        val rows = (pageHeight / RULED_SPACING).toInt().coerceAtLeast(0)
        val pts = FloatArray(rows * 4)
        var i = 0
        var y = RULED_SPACING * 2f
        val endY = pageHeight - RULED_SPACING * 0.5f
        while (y < endY) {
            pts[i++] = 36f; pts[i++] = y; pts[i++] = pageWidth - 36f; pts[i++] = y
            y += RULED_SPACING
        }
        return pts.copyOf(i).also { if (templateGeometryCache.size < 32) templateGeometryCache[key] = it }
    }

    private fun cachedDotPoints(pageWidth: Float, pageHeight: Float): FloatArray {
        val key = "d:${pageWidth.toInt()}x${pageHeight.toInt()}"
        templateGeometryCache[key]?.let { return it }
        val cols = (pageWidth / DOTTED_SPACING).toInt().coerceAtLeast(0)
        val rows = (pageHeight / DOTTED_SPACING).toInt().coerceAtLeast(0)
        val pts = FloatArray(cols * rows * 2)
        var i = 0
        var y = DOTTED_SPACING
        while (y < pageHeight) {
            var x = DOTTED_SPACING
            while (x < pageWidth) {
                pts[i++] = x; pts[i++] = y
                x += DOTTED_SPACING
            }
            y += DOTTED_SPACING
        }
        return pts.copyOf(i).also { if (templateGeometryCache.size < 32) templateGeometryCache[key] = it }
    }

    private fun decodeCachedBitmap(id: String, jpegBase64: String): Bitmap? {
        if (jpegBase64.isBlank()) return null
        bitmapCache.get(id)?.let { if (!it.isRecycled) return it }
        return runCatching {
            val bytes = Base64.decode(jpegBase64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also {
                bitmapCache.put(id, it)
            }
        }.getOrNull()
    }

    /**
     * Renders base static layers (Layers 0..3: paper background & template, embedded images,
     * dry highlighters, and geometric shapes).
     */
    fun renderBaseLayers(
        canvas: Canvas,
        pageWidth: Float,
        pageHeight: Float,
        template: PaperTemplate,
        paperColor: PaperColor,
        content: PageContent,
        liveHighlighterStroke: InkStroke? = null,
        selectedStrokeIds: Set<String> = emptySet(),
        selectedShapeId: String? = null,
        selectedShapeIds: Set<String> = emptySet(),
        drawPaperBoundary: Boolean = true,
        drawPaperBackground: Boolean = true,
        visibleTop: Float = Float.NEGATIVE_INFINITY,
        visibleBottom: Float = Float.POSITIVE_INFINITY,
    ) {
        if (drawPaperBackground) {
            drawBackground(canvas, pageWidth, pageHeight, template, paperColor, drawPaperBoundary)
        }
        val darkPaper = paperColor == PaperColor.BLACK
        val cull = visibleTop.isFinite() && visibleBottom.isFinite()

        // 1. Embedded images
        if (content.images.isNotEmpty()) {
            val imgPaint = scratchImagePaint.get()!!
            val rect = scratchRect.get()!!
            for (img in content.images) {
                if (cull && (img.y + img.height < visibleTop || img.y > visibleBottom)) continue
                val bmp = decodeCachedBitmap(img.id, img.jpegBase64) ?: continue
                rect.set(img.x, img.y, img.x + img.width, img.y + img.height)
                canvas.drawBitmap(bmp, null, rect, imgPaint)
            }
        }

        // 2. Highlighters first so crisp ink & beautified text sit cleanly on top
        for (stroke in content.strokes) {
            if (stroke.tool == EditorTool.HIGHLIGHTER.name) {
                if (cull) {
                    val b = cachedStrokeGeometry(stroke).bounds
                    if (b.bottom < visibleTop || b.top > visibleBottom) continue
                }
                drawStroke(canvas, stroke, selected = stroke.id in selectedStrokeIds, darkPaper = darkPaper)
            }
        }
        if (liveHighlighterStroke != null && liveHighlighterStroke.tool == EditorTool.HIGHLIGHTER.name) {
            drawStroke(canvas, liveHighlighterStroke, selected = false, darkPaper = darkPaper, cacheable = false)
        }

        // 3. Geometric shapes
        val allSelShapes = if (selectedShapeId != null) selectedShapeIds + selectedShapeId else selectedShapeIds
        for (shape in content.shapes) {
            if (cull) {
                val top = minOf(shape.top, shape.bottom) - shape.strokeWidth - 16f
                val bottom = maxOf(shape.top, shape.bottom) + shape.strokeWidth + 16f
                if (bottom < visibleTop || top > visibleBottom) continue
            }
            drawShape(canvas, shape, selected = shape.id in allSelShapes, darkPaper = darkPaper)
        }
    }

    /**
     * Renders static dry-ink layers (Layers 0..4: paper background & template, embedded images,
     * dry highlighters, geometric shapes, and dry non-highlighter ink strokes) into an offscreen
     * page cache or live canvas.
     */
    fun renderDryLayers(
        canvas: Canvas,
        pageWidth: Float,
        pageHeight: Float,
        template: PaperTemplate,
        paperColor: PaperColor,
        content: PageContent,
        liveHighlighterStroke: InkStroke? = null,
        selectedStrokeIds: Set<String> = emptySet(),
        selectedShapeId: String? = null,
        selectedShapeIds: Set<String> = emptySet(),
        drawPaperBoundary: Boolean = true,
        drawPaperBackground: Boolean = true,
        visibleTop: Float = Float.NEGATIVE_INFINITY,
        visibleBottom: Float = Float.POSITIVE_INFINITY,
    ) {
        renderBaseLayers(
            canvas = canvas,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            template = template,
            paperColor = paperColor,
            content = content,
            liveHighlighterStroke = liveHighlighterStroke,
            selectedStrokeIds = selectedStrokeIds,
            selectedShapeId = selectedShapeId,
            selectedShapeIds = selectedShapeIds,
            drawPaperBoundary = drawPaperBoundary,
            drawPaperBackground = drawPaperBackground,
            visibleTop = visibleTop,
            visibleBottom = visibleBottom,
        )
        val darkPaper = paperColor == PaperColor.BLACK
        val cull = visibleTop.isFinite() && visibleBottom.isFinite()

        // 4. Ink strokes (non-highlighter)
        for (stroke in content.strokes) {
            if (stroke.tool != EditorTool.HIGHLIGHTER.name) {
                if (cull) {
                    val b = cachedStrokeGeometry(stroke).bounds
                    if (b.bottom < visibleTop || b.top > visibleBottom) continue
                }
                drawStroke(canvas, stroke, selected = stroke.id in selectedStrokeIds, darkPaper = darkPaper)
            }
        }
    }

    /** Renders Layer 5 (beautified/typed text) independently for GPU RenderNode caching. */
    fun renderTextLayer(
        context: Context,
        canvas: Canvas,
        content: PageContent,
        paperColor: PaperColor,
        selectedTextId: String? = null,
        selectedTextIds: Set<String> = emptySet(),
        visibleTop: Float = Float.NEGATIVE_INFINITY,
        visibleBottom: Float = Float.POSITIVE_INFINITY,
    ) {
        val darkPaper = paperColor == PaperColor.BLACK
        val cull = visibleTop.isFinite() && visibleBottom.isFinite()
        val allSelTexts = if (selectedTextId != null) selectedTextIds + selectedTextId else selectedTextIds
        for (item in content.texts) {
            if (cull) {
                val top = item.baselineY - item.fontSize * 1.4f
                val linesCount = item.text.count { it == '\n' } + 1
                val bottom = item.baselineY + item.fontSize * (1.4f * linesCount)
                if (bottom < visibleTop || top > visibleBottom) continue
            }
            drawTextItem(context, canvas, item, selected = item.id in allSelTexts, darkPaper = darkPaper)
        }
    }

    /** Renders Layer 5 (beautified/typed text) and Layer 6 (transient overlays) on top of dry & wet ink. */
    fun renderTextAndOverlays(
        context: Context,
        canvas: Canvas,
        content: PageContent,
        paperColor: PaperColor,
        selectedTextId: String? = null,
        selectedTextIds: Set<String> = emptySet(),
        recognizingBoxes: List<FloatRect> = emptyList(),
        recognizingPulse: Float = 0f,
        askedTextId: String? = null,
        lassoPath: Path? = null,
        visibleTop: Float = Float.NEGATIVE_INFINITY,
        visibleBottom: Float = Float.POSITIVE_INFINITY,
    ) {
        val darkPaper = paperColor == PaperColor.BLACK
        renderTextLayer(
            context = context,
            canvas = canvas,
            content = content,
            paperColor = paperColor,
            selectedTextId = selectedTextId,
            selectedTextIds = selectedTextIds,
            visibleTop = visibleTop,
            visibleBottom = visibleBottom,
        )
        drawTransientOverlays(
            context = context,
            canvas = canvas,
            content = content,
            darkPaper = darkPaper,
            askedTextId = askedTextId,
            recognizingBoxes = recognizingBoxes,
            recognizingPulse = recognizingPulse,
            lassoPath = lassoPath,
        )
    }

    fun renderPage(
        context: Context,
        canvas: Canvas,
        pageWidth: Float,
        pageHeight: Float,
        template: PaperTemplate,
        paperColor: PaperColor,
        content: PageContent,
        liveStroke: InkStroke? = null,
        selectedStrokeIds: Set<String> = emptySet(),
        selectedTextId: String? = null,
        selectedShapeId: String? = null,
        selectedTextIds: Set<String> = emptySet(),
        selectedShapeIds: Set<String> = emptySet(),
        recognizingBoxes: List<FloatRect> = emptyList(),
        recognizingPulse: Float = 0f,
        askedTextId: String? = null,
        lassoPath: Path? = null,
        drawPaperBoundary: Boolean = true,
        drawPaperBackground: Boolean = true,
        visibleTop: Float = Float.NEGATIVE_INFINITY,
        visibleBottom: Float = Float.POSITIVE_INFINITY,
    ) {
        val darkPaper = paperColor == PaperColor.BLACK
        renderDryLayers(
            canvas = canvas,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            template = template,
            paperColor = paperColor,
            content = content,
            liveHighlighterStroke = liveStroke?.takeIf { it.tool == EditorTool.HIGHLIGHTER.name },
            selectedStrokeIds = selectedStrokeIds,
            selectedShapeId = selectedShapeId,
            selectedShapeIds = selectedShapeIds,
            drawPaperBoundary = drawPaperBoundary,
            drawPaperBackground = drawPaperBackground,
            visibleTop = visibleTop,
            visibleBottom = visibleBottom,
        )
        if (liveStroke != null && liveStroke.tool != EditorTool.HIGHLIGHTER.name) {
            drawStroke(canvas, liveStroke, selected = false, darkPaper = darkPaper, cacheable = false)
        }
        renderTextAndOverlays(
            context = context,
            canvas = canvas,
            content = content,
            paperColor = paperColor,
            selectedTextId = selectedTextId,
            selectedTextIds = selectedTextIds,
            recognizingBoxes = recognizingBoxes,
            recognizingPulse = recognizingPulse,
            askedTextId = askedTextId,
            lassoPath = lassoPath,
            visibleTop = visibleTop,
            visibleBottom = visibleBottom,
        )
    }

    internal fun drawTransientOverlays(
        context: Context,
        canvas: Canvas,
        content: PageContent,
        darkPaper: Boolean,
        askedTextId: String?,
        recognizingBoxes: List<FloatRect>,
        recognizingPulse: Float,
        lassoPath: Path?,
    ) {
        // The word that is asked about gets a dashed line, drawn like the marks of a spell checker
        if (askedTextId != null) content.texts.firstOrNull { it.id == askedTextId }?.let { item ->
            val y = item.baselineY + item.fontSize * 0.3f
            canvas.drawLine(item.x, y, item.x + textPaintFor(context, item).measureText(item.text), y, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (darkPaper) 0xFFD8968A.toInt() else 0xFF9A4A3C.toInt()
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeWidth = (item.fontSize * 0.06f).coerceIn(2.5f, 7f)
                pathEffect = DashPathEffect(floatArrayOf(strokeWidth * 2.2f, strokeWidth * 2.4f), 0f)
            })
        }

        // 6. Active Auto-Beautify shimmer frames around strokes being recognized
        if (recognizingBoxes.isNotEmpty()) {
            val glowAlpha = (90 + (recognizingPulse * 110f)).toInt().coerceIn(60, 220)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = markOn(darkPaper)
                alpha = (18 + recognizingPulse * 26f).toInt()
                style = Paint.Style.FILL
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = markOn(darkPaper)
                alpha = glowAlpha
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                pathEffect = DashPathEffect(floatArrayOf(12f, 8f), recognizingPulse * 20f)
            }
            for (box in recognizingBoxes) {
                val padded = RectF(box.left - 12f, box.top - 10f, box.right + 12f, box.bottom + 10f)
                canvas.drawRoundRect(padded, 14f, 14f, fillPaint)
                canvas.drawRoundRect(padded, 14f, 14f, borderPaint)
            }
        }

        // 7. Active Lasso freehand path
        if (lassoPath != null) {
            val lassoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = markOn(darkPaper)
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
            }
            val lassoFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = markOn(darkPaper)
                alpha = 26
                style = Paint.Style.FILL
            }
            canvas.drawPath(lassoPath, lassoFill)
            canvas.drawPath(lassoPath, lassoPaint)
        }
    }

    fun drawBackground(
        canvas: Canvas,
        pageWidth: Float,
        pageHeight: Float,
        template: PaperTemplate,
        paperColor: PaperColor,
        drawBoundary: Boolean,
    ) {
        val bgPaint = scratchBgPaint.get()!!.apply {
            reset()
            color = paperColor.bgArgb.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, pageWidth, pageHeight, bgPaint)

        val linePaint = scratchPaint.get()!!.apply {
            reset()
            flags = Paint.ANTI_ALIAS_FLAG
            color = paperColor.lineArgb.toInt()
            strokeWidth = 1.4f
        }

        when (template) {
            PaperTemplate.BLANK -> Unit
            PaperTemplate.GRID -> {
                canvas.drawLines(cachedGridLines(pageWidth, pageHeight), linePaint)
            }
            PaperTemplate.LINED -> {
                canvas.drawLines(cachedRuledLines(pageWidth, pageHeight), linePaint)
                // Classic subtle margin line matching notebook paper
                val marginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = when (paperColor) {
                        PaperColor.BLACK -> 0x44C2414B
                        PaperColor.CREAM -> 0x55D97777
                        PaperColor.WHITE -> 0x55EF8A8A
                    }
                    strokeWidth = 1.8f
                }
                canvas.drawLine(128f, 0f, 128f, pageHeight, marginPaint)
            }
            PaperTemplate.DOTTED -> {
                if (canvas.isHardwareAccelerated) {
                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = paperColor.lineArgb.toInt()
                        strokeWidth = 4.4f
                        strokeCap = Paint.Cap.ROUND
                    }
                    canvas.drawPoints(cachedDotPoints(pageWidth, pageHeight), dotPaint)
                } else {
                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = paperColor.lineArgb.toInt()
                        style = Paint.Style.FILL
                    }
                    var y = DOTTED_SPACING
                    while (y < pageHeight) {
                        var x = DOTTED_SPACING
                        while (x < pageWidth) {
                            canvas.drawCircle(x, y, 2.2f, dotPaint)
                            x += DOTTED_SPACING
                        }
                        y += DOTTED_SPACING
                    }
                }
            }
        }

        if (drawBoundary) canvas.drawRect(0f, 0f, pageWidth, pageHeight, edgePaint(paperColor))
    }

    /** Union bounding box of all strokes, texts, shapes, and images on [content]. */
    fun contentBounds(context: Context, content: PageContent): FloatRect {
        val rects = mutableListOf<FloatRect>()
        content.strokes.forEach { s ->
            val b = s.bounds()
            if (!b.isEmpty) rects += b
        }
        content.texts.forEach { t ->
            if (t.text.isNotBlank()) {
                val b = textBounds(context, t)
                if (!b.isEmpty) rects += b
            }
        }
        content.shapes.forEach { sh ->
            val b = DiagramLogic.shapeRect(sh).expand(sh.strokeWidth)
            if (!b.isEmpty) rects += b
        }
        content.images.forEach { img ->
            rects += FloatRect(img.x, img.y, img.x + img.width, img.y + img.height)
        }
        return FloatRect.unionAll(rects)
    }

    /**
     * Framing rectangle in canvas coordinates shown inside an unmaximized inline page card (or thumbnail/PDF) of [cardWidth] x [cardHeight].
     * Stays 1:1 at (0, 0, cardWidth, cardHeight) while content fits there, and expands uniformly to frame all 2D canvas work when wider/taller.
     */
    fun unlimitedInlineViewport(context: Context, content: PageContent, cardWidth: Float, cardHeight: Float): FloatRect {
        val base = FloatRect(0f, 0f, cardWidth, cardHeight)
        val cb = contentBounds(context, content)
        if (cb.isEmpty) return base
        val padded = cb.expand(72f)
        if (padded.left >= 0f && padded.top >= 0f && padded.right <= cardWidth && padded.bottom <= cardHeight) {
            return base
        }
        val targetAspect = cardWidth / cardHeight.coerceAtLeast(1f)
        var w = maxOf(cardWidth, padded.width)
        var h = maxOf(cardHeight, padded.height)
        if (w / h > targetAspect) {
            h = w / targetAspect
        } else {
            w = h * targetAspect
        }
        val cx = padded.centerX
        val cy = padded.centerY
        return FloatRect(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f)
    }

    /** Draws seamless infinite paper background & pattern across arbitrary 2D world bounds [left]..[right], [top]..[bottom]. */
    fun drawUnlimitedBackground(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        template: PaperTemplate,
        paperColor: PaperColor,
    ) {
        val bgPaint = scratchBgPaint.get()!!.apply {
            reset()
            color = paperColor.bgArgb.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRect(left, top, right, bottom, bgPaint)

        val linePaint = scratchPaint.get()!!.apply {
            reset()
            flags = Paint.ANTI_ALIAS_FLAG
            color = paperColor.lineArgb.toInt()
            strokeWidth = 1.4f
        }
        val spanW = (right - left).coerceAtLeast(1f)
        val spanH = (bottom - top).coerceAtLeast(1f)
        when (template) {
            PaperTemplate.BLANK -> Unit
            PaperTemplate.GRID -> {
                val step = if (maxOf(spanW, spanH) / GRID_SPACING > 220f) GRID_SPACING * 4f else GRID_SPACING
                var buf = scratchDotsBuffer.get()!!
                var count = 0
                var x = kotlin.math.floor(left / step) * step
                while (x <= right) {
                    if (count + 4 > buf.size) {
                        buf = buf.copyOf(buf.size * 2)
                        scratchDotsBuffer.set(buf)
                    }
                    buf[count++] = x
                    buf[count++] = top
                    buf[count++] = x
                    buf[count++] = bottom
                    x += step
                }
                var y = kotlin.math.floor(top / step) * step
                while (y <= bottom) {
                    if (count + 4 > buf.size) {
                        buf = buf.copyOf(buf.size * 2)
                        scratchDotsBuffer.set(buf)
                    }
                    buf[count++] = left
                    buf[count++] = y
                    buf[count++] = right
                    buf[count++] = y
                    y += step
                }
                if (count > 0) canvas.drawLines(buf, 0, count, linePaint)
            }
            PaperTemplate.LINED -> {
                val step = if (spanH / RULED_SPACING > 220f) RULED_SPACING * 4f else RULED_SPACING
                var buf = scratchDotsBuffer.get()!!
                var count = 0
                var y = kotlin.math.floor(top / step) * step
                while (y <= bottom) {
                    if (count + 4 > buf.size) {
                        buf = buf.copyOf(buf.size * 2)
                        scratchDotsBuffer.set(buf)
                    }
                    buf[count++] = left
                    buf[count++] = y
                    buf[count++] = right
                    buf[count++] = y
                    y += step
                }
                if (count > 0) canvas.drawLines(buf, 0, count, linePaint)
            }
            PaperTemplate.DOTTED -> {
                val step = if (maxOf(spanW, spanH) / DOTTED_SPACING > 180f) DOTTED_SPACING * 2f else DOTTED_SPACING
                if (canvas.isHardwareAccelerated) {
                    val dotPaint = linePaint.apply {
                        strokeWidth = 4.4f
                        strokeCap = Paint.Cap.ROUND
                    }
                    var buf = scratchDotsBuffer.get()!!
                    var count = 0
                    var y = kotlin.math.floor(top / step) * step
                    while (y <= bottom) {
                        var x = kotlin.math.floor(left / step) * step
                        while (x <= right) {
                            if (count + 2 > buf.size) {
                                buf = buf.copyOf(buf.size * 2)
                                scratchDotsBuffer.set(buf)
                            }
                            buf[count++] = x
                            buf[count++] = y
                            x += step
                        }
                        y += step
                    }
                    if (count > 0) canvas.drawPoints(buf, 0, count, dotPaint)
                } else {
                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = paperColor.lineArgb.toInt()
                        style = Paint.Style.FILL
                    }
                    var y = kotlin.math.floor(top / step) * step
                    while (y <= bottom) {
                        var x = kotlin.math.floor(left / step) * step
                        while (x <= right) {
                            canvas.drawCircle(x, y, 2.2f, dotPaint)
                            x += step
                        }
                        y += step
                    }
                }
            }
        }
    }

    /** The edge of the paper on the screen. It is all that tells a cream page from the cream around it. */
    fun edgePaint(paperColor: PaperColor): Paint = Paint().apply {
        color = if (paperColor == PaperColor.BLACK) 0xFF3D342B.toInt() else 0xFFDFD1B2.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    /** Cocoa, for marks on the paper that are not a part of it: what is selected, circled or being read. */
    private fun markOn(darkPaper: Boolean): Int = if (darkPaper) 0xFFD6A576.toInt() else 0xFF8A5A36.toInt()

    fun drawStroke(
        canvas: Canvas,
        stroke: InkStroke,
        selected: Boolean,
        darkPaper: Boolean = false,
        cacheable: Boolean = true,
    ) {
        val pts = stroke.points
        if (pts.isEmpty()) return

        val tool = resolveTool(stroke.tool)
        val alphaInt = (stroke.alpha.coerceIn(0.05f, 1f) * 255f).toInt()

        val paint = scratchPaint.get()!!.apply {
            reset()
            flags = Paint.ANTI_ALIAS_FLAG
            style = Paint.Style.STROKE
            strokeCap = if (tool == EditorTool.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = stroke.colorArgb.toInt()
            alpha = alphaInt
            strokeWidth = stroke.width
        }

        if (stroke.isRainbow) paint.shader = RainbowInk.shader(darkPaper)
        val segPath = scratchPath.get()!!
        val useCache = cacheable

        if (pts.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(pts[0].x, pts[0].y, (stroke.width * 0.55f).coerceAtLeast(1.2f), paint)
        } else if (tool == EditorTool.FOUNTAIN || tool == EditorTool.BRUSH) {
            val cachedRuns = if (useCache) cachedStrokeGeometry(stroke).widthRuns else null
            if (tool == EditorTool.BRUSH) {
                // Mi Canvas Watercolor Brush: soft translucent wet outer bleed + rich inner pigment core!
                val haloPaint = scratchHaloPaint.get()!!.apply {
                    set(paint)
                    alpha = (alphaInt * 0.24f).toInt().coerceIn(10, 90)
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val corePaint = scratchCorePaint.get()!!.apply {
                    set(paint)
                    alpha = (alphaInt * 0.72f).toInt().coerceIn(24, 210)
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                if (cachedRuns != null) {
                    for (run in cachedRuns) {
                        haloPaint.strokeWidth = run.width * 1.48f
                        corePaint.strokeWidth = run.width * 0.88f
                        canvas.drawPath(run.path, haloPaint)
                        canvas.drawPath(run.path, corePaint)
                    }
                } else {
                    val liveRuns = buildWidthRuns(pts, stroke.width, isBrush = true)
                    for (run in liveRuns) {
                        haloPaint.strokeWidth = run.width * 1.48f
                        corePaint.strokeWidth = run.width * 0.88f
                        canvas.drawPath(run.path, haloPaint)
                        canvas.drawPath(run.path, corePaint)
                    }
                }
            } else {
                // Mi Canvas Fountain / Ink Pen: crisp pressure + velocity calligraphy nib contrast
                val runs = cachedRuns ?: buildWidthRuns(pts, stroke.width, isBrush = false)
                for (run in runs) {
                    paint.strokeWidth = run.width
                    canvas.drawPath(run.path, paint)
                }
            }
        } else if (tool == EditorTool.HIGHLIGHTER) {
            // Mi Canvas Chisel Marker: crisp flat angled bevel strokes behind ink
            val cachedPath = if (useCache) cachedStrokeGeometry(stroke).highlighterPath else null
            val highlighterPath = cachedPath ?: scratchHighlighterPath.get()!!.also {
                it.rewind()
                appendHighlighterPath(it, pts, stroke.width)
            }
            paint.style = Paint.Style.FILL
            paint.alpha = (alphaInt * 0.92f).toInt().coerceAtLeast(22)
            canvas.drawPath(highlighterPath, paint)
        } else if (tool == EditorTool.PENCIL) {
            // Mi Canvas Graphite Pencil: authentic tilt-reactive flat-lead shading + grainy edge
            val cached = if (useCache) cachedStrokeGeometry(stroke) else null
            val path = cached?.path ?: segPath.apply {
                rewind()
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    val p0 = pts[i - 1]
                    val p1 = pts[i]
                    quadTo(p0.x, p0.y, (p0.x + p1.x) * 0.5f, (p0.y + p1.y) * 0.5f)
                }
                lineTo(pts.last().x, pts.last().y)
            }
            val avgTilt = cached?.avgTilt ?: run {
                var s = 0f
                for (i in pts.indices) s += pts[i].tilt
                (s / pts.size).coerceIn(0f, 1.1f)
            }
            val tiltFactor = ((avgTilt - 0.18f) / 0.85f).coerceIn(0f, 1f)
            val baseW = stroke.width * (1f + tiltFactor * 2.1f)
            paint.strokeWidth = baseW
            paint.alpha = (alphaInt * (0.86f - tiltFactor * 0.34f)).toInt().coerceIn(22, 235)
            canvas.drawPath(path, paint)
            // Soft graphite grain offset passes simulating tilted lead on paper tooth
            paint.alpha = (alphaInt * (0.28f + tiltFactor * 0.22f)).toInt().coerceIn(14, 130)
            paint.strokeWidth = baseW * 1.45f
            canvas.save()
            canvas.translate(0.9f + tiltFactor * 1.6f, 0.7f + tiltFactor * 1.2f)
            canvas.drawPath(path, paint)
            canvas.restore()
            paint.alpha = (alphaInt * 0.20f).toInt().coerceIn(10, 80)
            paint.strokeWidth = (baseW * 0.65f).coerceAtLeast(1f)
            canvas.save()
            canvas.translate(-0.7f, -0.5f)
            canvas.drawPath(path, paint)
            canvas.restore()
        } else {
            val path = if (useCache) cachedStrokeGeometry(stroke).path else segPath.apply {
                rewind()
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    val p0 = pts[i - 1]
                    val p1 = pts[i]
                    quadTo(p0.x, p0.y, (p0.x + p1.x) * 0.5f, (p0.y + p1.y) * 0.5f)
                }
                lineTo(pts.last().x, pts.last().y)
            }
            canvas.drawPath(path, paint)
        }

        if (selected) {
            val b = stroke.bounds().expand(6f)
            val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = markOn(darkPaper)
                style = Paint.Style.STROKE
                strokeWidth = 2f
                pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
            }
            canvas.drawRoundRect(RectF(b.left, b.top, b.right, b.bottom), 6f, 6f, selPaint)
        }
    }

    fun drawShape(canvas: Canvas, shape: ShapeItem, selected: Boolean, darkPaper: Boolean = false) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = shape.strokeColorArgb.toInt()
            alpha = (shape.alpha.coerceIn(0.1f, 1f) * 255f).toInt()
            strokeWidth = shape.strokeWidth
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val kind = ShapeKind.fromId(shape.kind)
        val l = minOf(shape.left, shape.right)
        val r = maxOf(shape.left, shape.right)
        val t = minOf(shape.top, shape.bottom)
        val b = maxOf(shape.top, shape.bottom)

        when (kind) {
            ShapeKind.RECTANGLE -> canvas.drawRect(l, t, r, b, paint)
            ShapeKind.ROUNDED_RECT -> canvas.drawRoundRect(RectF(l, t, r, b), 20f, 20f, paint)
            ShapeKind.CIRCLE -> canvas.drawOval(RectF(l, t, r, b), paint)
            ShapeKind.LINE -> canvas.drawLine(shape.left, shape.top, shape.right, shape.bottom, paint)
            ShapeKind.ARROW -> {
                canvas.drawLine(shape.left, shape.top, shape.right, shape.bottom, paint)
                val angle = atan2((shape.bottom - shape.top).toDouble(), (shape.right - shape.left).toDouble())
                val headLen = (shape.strokeWidth * 5.2f).coerceIn(16f, 34f)
                val a1 = angle + PI * 0.82
                val a2 = angle - PI * 0.82
                val x1 = shape.right + (cos(a1) * headLen).toFloat()
                val y1 = shape.bottom + (sin(a1) * headLen).toFloat()
                val x2 = shape.right + (cos(a2) * headLen).toFloat()
                val y2 = shape.bottom + (sin(a2) * headLen).toFloat()
                canvas.drawLine(shape.right, shape.bottom, x1, y1, paint)
                canvas.drawLine(shape.right, shape.bottom, x2, y2, paint)
            }
            ShapeKind.TRIANGLE -> {
                val p = Path().apply {
                    moveTo((l + r) * 0.5f, t)
                    lineTo(r, b)
                    lineTo(l, b)
                    close()
                }
                canvas.drawPath(p, paint)
            }
        }

        if (selected) {
            val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = markOn(darkPaper)
                style = Paint.Style.STROKE
                strokeWidth = 2.2f
                pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
            }
            canvas.drawRoundRect(RectF(l - 10f, t - 10f, r + 10f, b + 10f), 10f, 10f, selPaint)
        }
    }

    private fun configureScratchTextPaint(context: Context, item: BeautifiedTextItem): Paint =
        scratchTextPaint.get()!!.apply {
            reset()
            flags = Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG
            typeface = NoteFlowFonts.androidTypeface(context, item.fontId, item.bold)
            textSize = item.fontSize.coerceIn(14f, TextSizing.MAX)
            color = item.colorArgb.toInt()
            alpha = (item.alpha.coerceIn(0.1f, 1f) * 255f).toInt()
        }

    fun textPaintFor(context: Context, item: BeautifiedTextItem): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = NoteFlowFonts.androidTypeface(context, item.fontId, item.bold)
            textSize = item.fontSize.coerceIn(14f, TextSizing.MAX)
            color = item.colorArgb.toInt()
            alpha = (item.alpha.coerceIn(0.1f, 1f) * 255f).toInt()
        }

    fun textBounds(context: Context, item: BeautifiedTextItem): FloatRect {
        val paint = configureScratchTextPaint(context, item)
        val fm = paint.fontMetrics
        if ('\n' !in item.text) {
            val w = paint.measureText(item.text.ifEmpty { " " })
            return FloatRect(item.x, item.baselineY + fm.ascent, item.x + w.coerceAtLeast(24f), item.baselineY + fm.descent)
        }
        val lines = item.text.split("\n")
        val lineHeight = (fm.descent - fm.ascent) * 1.18f
        var maxWidth = 0f
        for (line in lines) {
            val w = paint.measureText(line.ifEmpty { " " })
            if (w > maxWidth) maxWidth = w
        }
        val top = item.baselineY + fm.ascent
        val bottom = item.baselineY + fm.descent + lineHeight * (lines.size - 1).coerceAtLeast(0)
        return FloatRect(item.x, top, item.x + maxWidth.coerceAtLeast(24f), bottom)
    }

    fun drawTextItem(
        context: Context,
        canvas: Canvas,
        item: BeautifiedTextItem,
        selected: Boolean,
        darkPaper: Boolean = false,
    ) {
        if (item.text.isEmpty()) return
        val paint = configureScratchTextPaint(context, item)
        if (item.rainbow) paint.shader = RainbowInk.shader(darkPaper)
        if (item.eraserPaths.isEmpty() && '\n' !in item.text) {
            canvas.drawText(item.text, item.x, item.baselineY, paint)
        } else {
            val fm = paint.fontMetrics
            val lineHeight = (fm.descent - fm.ascent) * 1.18f
            val lines = item.text.split("\n")
            if (item.eraserPaths.isEmpty()) {
                lines.forEachIndexed { idx, line ->
                    canvas.drawText(line, item.x, item.baselineY + idx * lineHeight, paint)
                }
            } else {
            val tb = textBounds(context, item).expand(12f)
            val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            fun renderMaskedInto(target: Canvas) {
                lines.forEachIndexed { idx, line ->
                    target.drawText(line, item.x, item.baselineY + idx * lineHeight, paint)
                }
                for (ep in item.eraserPaths) {
                    if (ep.xs.isEmpty()) continue
                    if (ep.xs.size == 1) {
                        clearPaint.style = Paint.Style.FILL
                        target.drawCircle(ep.xs[0], ep.ys[0], ep.radius, clearPaint)
                    } else {
                        clearPaint.style = Paint.Style.STROKE
                        clearPaint.strokeWidth = ep.radius * 2f
                        val p = Path().apply {
                            moveTo(ep.xs[0], ep.ys[0])
                            for (i in 1 until ep.xs.size) lineTo(ep.xs[i], ep.ys[i])
                        }
                        target.drawPath(p, clearPaint)
                    }
                }
            }
            if (canvas.isHardwareAccelerated) {
                val saveId = canvas.saveLayer(tb.left, tb.top, tb.right, tb.bottom, null)
                renderMaskedInto(canvas)
                canvas.restoreToCount(saveId)
            } else {
                // Software / PDF export fallback: mask onto a tight ARGB_8888 bitmap so PDF viewers
                // NEVER draw black boxes from PorterDuff.Mode.CLEAR!
                val scale = minOf(2f, 1024f / maxOf(tb.width, tb.height).coerceAtLeast(1f))
                val bw = (tb.width * scale).toInt().coerceIn(2, 1024)
                val bh = (tb.height * scale).toInt().coerceIn(2, 1024)
                val off = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                val offCanvas = Canvas(off)
                offCanvas.scale(scale, scale)
                offCanvas.translate(-tb.left, -tb.top)
                renderMaskedInto(offCanvas)
                canvas.drawBitmap(off, null, RectF(tb.left, tb.top, tb.right, tb.bottom), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                off.recycle()
            }
            }
        }
        if (selected) {
            val b = textBounds(context, item).expand(10f)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = markOn(darkPaper)
                alpha = 22
                style = Paint.Style.FILL
            }
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = markOn(darkPaper)
                style = Paint.Style.STROKE
                strokeWidth = 2.4f
                pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
            }
            canvas.drawRoundRect(RectF(b.left, b.top, b.right, b.bottom), 10f, 10f, fill)
            canvas.drawRoundRect(RectF(b.left, b.top, b.right, b.bottom), 10f, 10f, border)
        }
    }

    fun renderThumbnail(
        context: Context,
        page: PageData,
        aspectRatio: AspectRatioOption,
        widthPx: Int = 480,
        heightPx: Int = 320,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val template = PaperTemplate.fromId(page.paperTemplate)
        val paperColor = PaperColor.fromId(page.paperColor)
        if (page.isUnlimitedCanvas) {
            val vp = unlimitedInlineViewport(context, page.content, aspectRatio.pageWidth, aspectRatio.pageWidth * (heightPx.toFloat() / widthPx))
            val scale = minOf(widthPx / vp.width, heightPx / vp.height)
            canvas.save()
            canvas.scale(scale, scale)
            canvas.translate(-vp.left, -vp.top)
            drawUnlimitedBackground(canvas, vp.left, vp.top, vp.right, vp.bottom, template, paperColor)
            renderPage(
                context = context,
                canvas = canvas,
                pageWidth = vp.width,
                pageHeight = vp.height,
                template = template,
                paperColor = paperColor,
                content = page.content,
                drawPaperBoundary = false,
                drawPaperBackground = false,
            )
            canvas.restore()
            return bmp
        }
        val scale = minOf(widthPx / aspectRatio.pageWidth, heightPx / (aspectRatio.pageWidth * (heightPx.toFloat() / widthPx)))
        canvas.save()
        canvas.scale(scale, scale)
        renderPage(
            context = context,
            canvas = canvas,
            pageWidth = widthPx / scale,
            pageHeight = heightPx / scale,
            template = template,
            paperColor = paperColor,
            content = page.content,
            drawPaperBoundary = false,
        )
        canvas.restore()
        return bmp
    }
}
