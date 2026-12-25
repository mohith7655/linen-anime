package com.noteflow.pad.engine

import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PaperColor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Automatically adapts dark/light ink colors when a page switches between
 * Light paper (White / Cream) and Dark paper (Dark) so notes always stay visible.
 *
 * - Switching to Dark paper: black/very dark neutral ink → warm white (`PaperColor.BLACK.defaultInkArgb`).
 * - Switching to Light paper: white/very light neutral ink → jet ink (`PaperColor.WHITE.defaultInkArgb`).
 * - The gray and muted inks of the design become their twin for the other paper ([LinenInks]).
 * - Colored inks (red, cobalt, green, yellow, etc.) and highlighters are left untouched.
 */
object InkContrast {

    data class Result(
        val content: PageContent,
        val changedCount: Int,
    )

    fun adaptContentInkForPaper(
        content: PageContent,
        targetPaper: PaperColor,
    ): Result {
        val toDark = targetPaper == PaperColor.BLACK
        var count = 0

        fun remap(argb: Long): Long {
            val next = adaptColorArgbForPaper(argb, targetPaper)
            if (next != argb) count++
            return next
        }

        val strokes = content.strokes.map { st ->
            if (st.tool == EditorTool.HIGHLIGHTER.name) {
                st
            } else {
                val c = remap(st.colorArgb)
                if (c != st.colorArgb) st.copy(colorArgb = c) else st
            }
        }

        val texts = content.texts.map { item ->
            val c = remap(item.colorArgb)
            val mappedSource = if (item.sourceStrokes.isEmpty()) {
                item.sourceStrokes
            } else {
                item.sourceStrokes.map { st ->
                    if (st.tool == EditorTool.HIGHLIGHTER.name) {
                        st
                    } else {
                        val sc = adaptColorArgbForPaper(st.colorArgb, targetPaper)
                        if (sc != st.colorArgb) st.copy(colorArgb = sc) else st
                    }
                }
            }
            if (c != item.colorArgb || mappedSource !== item.sourceStrokes) {
                item.copy(colorArgb = c, sourceStrokes = mappedSource)
            } else {
                item
            }
        }

        val shapes = content.shapes.map { sh ->
            val c = remap(sh.strokeColorArgb)
            if (c != sh.strokeColorArgb) sh.copy(strokeColorArgb = c) else sh
        }

        return if (count == 0) {
            Result(content, 0)
        } else {
            Result(
                content = content.copy(strokes = strokes, texts = texts, shapes = shapes),
                changedCount = count,
            )
        }
    }

    fun adaptColorArgbForPaper(argb: Long, targetPaper: PaperColor): Long {
        val alpha = (argb.toInt() ushr 24) and 0xFF
        if (alpha == 0) return argb
        val fullOpaque = 0xFF000000L or (argb and 0x00FFFFFFL)
        LinenInks.adaptRoleForPaper(fullOpaque, targetPaper)?.let { mapped ->
            return (alpha.toLong() shl 24) or (mapped and 0x00FFFFFFL)
        }
        return adaptColorArgb(argb, targetPaper == PaperColor.BLACK)
    }

    fun adaptColorArgb(argb: Long, toDarkPaper: Boolean): Long {
        val c = argb.toInt()
        val alpha = (c ushr 24) and 0xFF
        if (alpha == 0) return argb
        // By their brightness alone they would all become the same white, and then the same black on the way back.
        if (argb != LinenInks.Sumi.on(!toDarkPaper)) {
            val twin = LinenInks.adapt(argb, toDarkPaper)
            if (twin != argb) return twin
        }
        val r = ((c ushr 16) and 0xFF) / 255.0
        val g = ((c ushr 8) and 0xFF) / 255.0
        val b = (c and 0xFF) / 255.0
        val lum = 0.2126 * linearize(r) + 0.7152 * linearize(g) + 0.0722 * linearize(b)
        val cMax = max(r, max(g, b))
        val cMin = min(r, min(g, b))
        val delta = cMax - cMin
        val light = (cMax + cMin) * 0.5
        val sat = if (delta == 0.0) 0.0 else delta / (1.0 - kotlin.math.abs(2.0 * light - 1.0))

        return if (toDarkPaper) {
            val isDarkNeutral = lum < 0.14 || (sat < 0.30 && lum < 0.30) || lum < 0.045
            if (isDarkNeutral) {
                ((alpha.toLong() shl 24) or (PaperColor.BLACK.defaultInkArgb and 0x00FFFFFFL))
            } else {
                argb
            }
        } else {
            val isLightNeutral = lum > 0.72 || (sat < 0.30 && lum > 0.58) || lum > 0.92
            if (isLightNeutral) {
                ((alpha.toLong() shl 24) or (PaperColor.WHITE.defaultInkArgb and 0x00FFFFFFL))
            } else {
                argb
            }
        }
    }

    private fun linearize(channel: Double): Double =
        if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
}
