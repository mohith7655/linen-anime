package com.noteflow.pad.engine

import android.content.Context
import android.graphics.pdf.PdfDocument
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.NoteMeta
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import java.io.File
import java.io.FileOutputStream

/**
 * Generates crisp multi-page PDF copies of notes locally using Android's native PdfDocument.
 * Zero paid cloud services — ready for both Share Sheet and direct Google Drive upload!
 */
object PdfExporter {
    fun exportToFile(
        context: Context,
        note: NoteMeta,
        pages: List<PageData>,
        targetDir: File = File(context.filesDir, "pdfs"),
    ): File {
        targetDir.mkdirs()
        val safeName = note.title
            .replace(Regex("[\\\\/:*?\"<>|]"), "-")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(80)
            .ifEmpty { "Untitled Note" }
        val outFile = File(targetDir, "${safeName}_${note.id.take(6)}.pdf")

        val ordered = if (pages.isEmpty()) listOf(PageData(paperTemplate = note.paperTemplate, paperColor = note.paperColor, aspectRatio = note.aspectRatio))
        else pages.sortedBy { it.index }

        val pdf = PdfDocument()
        try {
            ordered.forEachIndexed { idx, page ->
                if (page.isUnlimitedCanvas) {
                    val vp = PageRenderer.unlimitedInlineViewport(context, page.content, 1240f, 1754f)
                    val pdfW = if (vp.width > vp.height) 792 else 612
                    val scale = pdfW / vp.width.coerceAtLeast(1f)
                    val pdfH = (vp.height * scale).toInt().coerceIn(420, 4200)
                    val pageInfo = PdfDocument.PageInfo.Builder(pdfW, pdfH, idx + 1).create()
                    val pdfPage = pdf.startPage(pageInfo)
                    val canvas = pdfPage.canvas
                    canvas.save()
                    canvas.scale(scale, scale)
                    canvas.translate(-vp.left, -vp.top)
                    val tmpl = PaperTemplate.fromId(page.paperTemplate)
                    val pc = PaperColor.fromId(page.paperColor)
                    PageRenderer.drawUnlimitedBackground(canvas, vp.left, vp.top, vp.right, vp.bottom, tmpl, pc)
                    PageRenderer.renderPage(
                        context = context,
                        canvas = canvas,
                        pageWidth = vp.width,
                        pageHeight = vp.height,
                        template = tmpl,
                        paperColor = pc,
                        content = page.content,
                        drawPaperBoundary = false,
                        drawPaperBackground = false,
                    )
                    canvas.restore()
                    pdf.finishPage(pdfPage)
                    return@forEachIndexed
                }
                val ratio = page.effectiveAspectRatio(note.aspectRatio)
                // Expand page height dynamically for "Unlimited" notes so nothing ever clips!
                var maxY = ratio.pageHeight
                if (ratio == AspectRatioOption.UNLIMITED) {
                    page.content.strokes.forEach { maxY = maxOf(maxY, it.bounds().bottom + 140f) }
                    page.content.texts.forEach { maxY = maxOf(maxY, it.baselineY + it.fontSize * 2.5f + 140f) }
                    page.content.shapes.forEach { maxY = maxOf(maxY, maxOf(it.top, it.bottom) + 140f) }
                    page.content.images.forEach { maxY = maxOf(maxY, it.y + it.height + 140f) }
                }

                // True Portrait vs Landscape PDF page points (Letter/A4 comfort)
                val pdfW = if (ratio.pageWidth > ratio.pageHeight) 792 else 612
                val scale = pdfW / ratio.pageWidth
                val pdfH = (maxY * scale).toInt().coerceIn(420, 4200)

                val pageInfo = PdfDocument.PageInfo.Builder(pdfW, pdfH, idx + 1).create()
                val pdfPage = pdf.startPage(pageInfo)
                val canvas = pdfPage.canvas
                canvas.save()
                canvas.scale(scale, scale)
                PageRenderer.renderPage(
                    context = context,
                    canvas = canvas,
                    pageWidth = ratio.pageWidth,
                    pageHeight = maxY,
                    template = PaperTemplate.fromId(page.paperTemplate),
                    paperColor = PaperColor.fromId(page.paperColor),
                    content = page.content,
                    drawPaperBoundary = false,
                )
                canvas.restore()
                pdf.finishPage(pdfPage)
            }

            FileOutputStream(outFile).use { fos ->
                pdf.writeTo(fos)
            }
        } finally {
            pdf.close()
        }
        return outFile
    }

    fun sanitizedDriveFileName(title: String): String {
        val clean = title
            .replace(Regex("[\\\\/:*?\"<>|]"), "-")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(90)
            .ifEmpty { "Untitled Note" }
        return "$clean.pdf"
    }
}
