package com.noteflow.pad.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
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
    const val DOTTED_SPACING = 44f

    private val bitmapCache = object : LruCache<String, Bitmap>(24) {}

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
        lassoPath: Path? = null,
        drawPaperBoundary: Boolean = true,
    ) {
        drawBackground(canvas, pageWidth, pageHeight, template, paperColor, drawPaperBoundary)

        // 1. Embedded images
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (img in content.images) {
            val bmp = decodeCachedBitmap(img.id, img.jpegBase64) ?: continue
            canvas.drawBitmap(bmp, null, RectF(img.x, img.y, img.x + img.width, img.y + img.height), imgPaint)
        }

        // 2. Highlighters first so crisp ink & beautified text sit cleanly on top
        for (stroke in content.strokes) {
            if (stroke.tool == EditorTool.HIGHLIGHTER.name) {
                drawStroke(canvas, stroke, selected = stroke.id in selectedStrokeIds)
            }
        }
        if (liveStroke != null && liveStroke.tool == EditorTool.HIGHLIGHTER.name) {
            drawStroke(canvas, liveStroke, selected = false)
        }

        // 3. Geometric shapes
        val allSelShapes = if (selectedShapeId != null) selectedShapeIds + selectedShapeId else selectedShapeIds
        for (shape in content.shapes) {
            drawShape(canvas, shape, selected = shape.id in allSelShapes)
        }

        // 4. Ink strokes (non-highlighter)
        for (stroke in content.strokes) {
            if (stroke.tool != EditorTool.HIGHLIGHTER.name) {
                drawStroke(canvas, stroke, selected = stroke.id in selectedStrokeIds)
            }
        }
        if (liveStroke != null && liveStroke.tool != EditorTool.HIGHLIGHTER.name) {
            drawStroke(canvas, liveStroke, selected = false)
        }

        // 5. Auto-beautified / typed text
        val allSelTexts = if (selectedTextId != null) selectedTextIds + selectedTextId else selectedTextIds
        for (item in content.texts) {
            drawTextItem(context, canvas, item, selected = item.id in allSelTexts)
        }

        // 6. Active Auto-Beautify shimmer frames around strokes being recognized
        if (recognizingBoxes.isNotEmpty()) {
            val glowAlpha = (90 + (recognizingPulse * 110f)).toInt().coerceIn(60, 220)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF3B82F6.toInt()
                alpha = (18 + recognizingPulse * 26f).toInt()
                style = Paint.Style.FILL
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF60A5FA.toInt()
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
                color = 0xFF60A5FA.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
            }
            val lassoFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF3B82F6.toInt()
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
        val bgPaint = Paint().apply {
            color = paperColor.bgArgb.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, pageWidth, pageHeight, bgPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = paperColor.lineArgb.toInt()
            strokeWidth = 1.4f
        }

        when (template) {
            PaperTemplate.BLANK -> Unit
            PaperTemplate.GRID -> {
                var x = GRID_SPACING
                while (x < pageWidth) {
                    canvas.drawLine(x, 0f, x, pageHeight, linePaint)
                    x += GRID_SPACING
                }
                var y = GRID_SPACING
                while (y < pageHeight) {
                    canvas.drawLine(0f, y, pageWidth, y, linePaint)
                    y += GRID_SPACING
                }
            }
            PaperTemplate.LINED -> {
                var y = RULED_SPACING * 2f
                while (y < pageHeight - RULED_SPACING * 0.5f) {
                    canvas.drawLine(36f, y, pageWidth - 36f, y, linePaint)
                    y += RULED_SPACING
                }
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

        if (drawBoundary) {
            val borderPaint = Paint().apply {
                color = if (paperColor == PaperColor.BLACK) 0xFF282622.toInt() else 0xFFD0D4DC.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
            }
            canvas.drawRect(0f, 0f, pageWidth, pageHeight, borderPaint)
        }
    }

    fun drawStroke(canvas: Canvas, stroke: InkStroke, selected: Boolean) {
        val pts = stroke.points
        if (pts.isEmpty()) return

        val tool = runCatching { EditorTool.valueOf(stroke.tool) }.getOrDefault(EditorTool.BALLPOINT)
        val alphaInt = (stroke.alpha.coerceIn(0.05f, 1f) * 255f).toInt()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = if (tool == EditorTool.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = stroke.colorArgb.toInt()
            alpha = alphaInt
            strokeWidth = stroke.width
        }

        if (tool == EditorTool.RAINBOW && pts.size >= 2) {
            val b = stroke.rawBounds()
            paint.shader = LinearGradient(
                b.left, b.top, b.right.coerceAtLeast(b.left + 80f), b.bottom.coerceAtLeast(b.top + 40f),
                intArrayOf(
                    0xFFFF5F6D.toInt(),
                    0xFFFFC371.toInt(),
                    0xFF34D399.toInt(),
                    0xFF38BDF8.toInt(),
                    0xFFA78BFA.toInt(),
                    0xFFF472B6.toInt(),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            paint.alpha = alphaInt
        }

        if (pts.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(pts[0].x, pts[0].y, (stroke.width * 0.55f).coerceAtLeast(1.2f), paint)
        } else if (tool == EditorTool.FOUNTAIN || tool == EditorTool.BRUSH) {
            if (tool == EditorTool.BRUSH) {
                // Mi Canvas Watercolor Brush: soft translucent wet outer bleed + rich inner pigment core!
                val haloPaint = Paint(paint).apply {
                    alpha = (alphaInt * 0.24f).toInt().coerceIn(10, 90)
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val corePaint = Paint(paint).apply {
                    alpha = (alphaInt * 0.72f).toInt().coerceIn(24, 210)
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                var lastX = pts[0].x
                var lastY = pts[0].y
                for (i in 1 until pts.size) {
                    val p0 = pts[i - 1]
                    val p1 = pts[i]
                    val midX = (p0.x + p1.x) * 0.5f
                    val midY = (p0.y + p1.y) * 0.5f
                    val pr = ((p0.pressure + p1.pressure) * 0.5f).coerceIn(0.08f, 1f)
                    val dist = hypot(p1.x - p0.x, p1.y - p0.y)
                    val speedFactor = 1f - (dist / 48f).coerceIn(0f, 0.28f)
                    val w = (stroke.width * (0.45f + 1.55f * pr) * speedFactor).coerceAtLeast(1.2f)
                    val segPath = Path().apply {
                        moveTo(lastX, lastY)
                        quadTo(p0.x, p0.y, midX, midY)
                    }
                    haloPaint.strokeWidth = w * 1.48f
                    corePaint.strokeWidth = w * 0.88f
                    canvas.drawPath(segPath, haloPaint)
                    canvas.drawPath(segPath, corePaint)
                    lastX = midX
                    lastY = midY
                }
                val last = pts.last()
                canvas.drawLine(lastX, lastY, last.x, last.y, haloPaint)
                canvas.drawLine(lastX, lastY, last.x, last.y, corePaint)
            } else {
                // Mi Canvas Fountain / Ink Pen: crisp pressure + velocity calligraphy nib contrast
                var lastX = pts[0].x
                var lastY = pts[0].y
                val segPaint = Paint(paint)
                for (i in 1 until pts.size) {
                    val p0 = pts[i - 1]
                    val p1 = pts[i]
                    val midX = (p0.x + p1.x) * 0.5f
                    val midY = (p0.y + p1.y) * 0.5f
                    val pr = ((p0.pressure + p1.pressure) * 0.5f).coerceIn(0.08f, 1f)
                    val dist = hypot(p1.x - p0.x, p1.y - p0.y)
                    val speedFactor = (1f - (dist / 38f).coerceIn(0f, 0.38f))
                    segPaint.strokeWidth = (stroke.width * (0.42f + 1.18f * pr) * speedFactor).coerceAtLeast(0.75f)
                    val segPath = Path().apply {
                        moveTo(lastX, lastY)
                        quadTo(p0.x, p0.y, midX, midY)
                    }
                    canvas.drawPath(segPath, segPaint)
                    lastX = midX
                    lastY = midY
                }
                val last = pts.last()
                canvas.drawLine(lastX, lastY, last.x, last.y, segPaint)
            }
        } else if (tool == EditorTool.HIGHLIGHTER) {
            // Mi Canvas Chisel Marker: crisp flat angled bevel strokes behind ink
            val chiselPaint = Paint(paint).apply {
                style = Paint.Style.FILL
                alpha = (alphaInt * 0.92f).toInt().coerceIn(22, 140)
            }
            val halfW = stroke.width * 0.52f
            val bevelDx = halfW * 0.34f
            val bevelDy = -halfW * 0.94f
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val q = Path().apply {
                    moveTo(p0.x + bevelDx, p0.y + bevelDy)
                    lineTo(p1.x + bevelDx, p1.y + bevelDy)
                    lineTo(p1.x - bevelDx, p1.y - bevelDy)
                    lineTo(p0.x - bevelDx, p0.y - bevelDy)
                    close()
                }
                canvas.drawPath(q, chiselPaint)
            }
        } else if (tool == EditorTool.PENCIL) {
            // Mi Canvas Graphite Pencil: authentic tilt-reactive flat-lead shading + grainy edge
            val avgTilt = (pts.map { it.tilt }.average().toFloat()).coerceIn(0f, 1.1f)
            val tiltFactor = ((avgTilt - 0.18f) / 0.85f).coerceIn(0f, 1f)
            val path = Path()
            path.moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val midX = (p0.x + p1.x) * 0.5f
                val midY = (p0.y + p1.y) * 0.5f
                path.quadTo(p0.x, p0.y, midX, midY)
            }
            path.lineTo(pts.last().x, pts.last().y)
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
            val path = Path()
            path.moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val midX = (p0.x + p1.x) * 0.5f
                val midY = (p0.y + p1.y) * 0.5f
                path.quadTo(p0.x, p0.y, midX, midY)
            }
            val last = pts.last()
            path.lineTo(last.x, last.y)
            canvas.drawPath(path, paint)
        }

        if (selected) {
            val b = stroke.bounds().expand(6f)
            val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF60A5FA.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 2f
                pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
            }
            canvas.drawRoundRect(RectF(b.left, b.top, b.right, b.bottom), 6f, 6f, selPaint)
        }
    }

    fun drawShape(canvas: Canvas, shape: ShapeItem, selected: Boolean) {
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
                color = 0xFF60A5FA.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 2.2f
                pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
            }
            canvas.drawRoundRect(RectF(l - 10f, t - 10f, r + 10f, b + 10f), 10f, 10f, selPaint)
        }
    }

    fun textPaintFor(context: Context, item: BeautifiedTextItem): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = NoteFlowFonts.androidTypeface(context, item.fontId, item.bold)
            textSize = item.fontSize.coerceIn(14f, 180f)
            color = item.colorArgb.toInt()
            alpha = (item.alpha.coerceIn(0.1f, 1f) * 255f).toInt()
        }

    fun textBounds(context: Context, item: BeautifiedTextItem): FloatRect {
        val paint = textPaintFor(context, item)
        val lines = item.text.split("\n")
        val fm = paint.fontMetrics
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

    fun drawTextItem(context: Context, canvas: Canvas, item: BeautifiedTextItem, selected: Boolean) {
        if (item.text.isEmpty()) return
        val paint = textPaintFor(context, item)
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
        if (selected) {
            val b = textBounds(context, item).expand(10f)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF3B82F6.toInt()
                alpha = 22
                style = Paint.Style.FILL
            }
            val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF60A5FA.toInt()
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
        val scale = minOf(widthPx / aspectRatio.pageWidth, heightPx / (aspectRatio.pageWidth * (heightPx.toFloat() / widthPx)))
        canvas.save()
        canvas.scale(scale, scale)
        val template = PaperTemplate.fromId(page.paperTemplate)
        val paperColor = PaperColor.fromId(page.paperColor)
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
