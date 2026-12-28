package com.noteflow.pad.engine

import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.ShapeItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InkContrastTest {

    @Test
    fun whiteToBlackConvertsDarkInkAndKeepsColoredAndHighlighter() {
        val blackStroke = InkStroke(tool = EditorTool.BALLPOINT.name, colorArgb = 0xFF111111)
        val redStroke = InkStroke(tool = EditorTool.BALLPOINT.name, colorArgb = 0xFFFF4726)
        val highlighter = InkStroke(tool = EditorTool.HIGHLIGHTER.name, colorArgb = 0x80111111)
        val text = BeautifiedTextItem(text = "Hello", colorArgb = 0xFF1A1A1F, sourceStrokes = listOf(blackStroke))
        val shape = ShapeItem(strokeColorArgb = 0xFF000000)

        val result = InkContrast.adaptContentInkForPaper(
            content = PageContent(
                strokes = listOf(blackStroke, redStroke, highlighter),
                texts = listOf(text),
                shapes = listOf(shape),
            ),
            targetPaper = PaperColor.BLACK,
        )

        assertEquals(3, result.changedCount)
        assertEquals(PaperColor.BLACK.defaultInkArgb, result.content.strokes[0].colorArgb)
        assertEquals(0xFFFF4726L, result.content.strokes[1].colorArgb)
        assertEquals(0x80111111L, result.content.strokes[2].colorArgb)
        assertEquals(PaperColor.BLACK.defaultInkArgb, result.content.texts[0].colorArgb)
        assertEquals(PaperColor.BLACK.defaultInkArgb, result.content.texts[0].sourceStrokes[0].colorArgb)
        assertEquals(PaperColor.BLACK.defaultInkArgb, result.content.shapes[0].strokeColorArgb)
    }

    @Test
    fun blackToWhiteConvertsWhiteInkAndPreservesAccentColors() {
        val whiteStroke = InkStroke(tool = EditorTool.BALLPOINT.name, colorArgb = 0xFFFFFBF0)
        val cobaltStroke = InkStroke(tool = EditorTool.BALLPOINT.name, colorArgb = 0xFF1F5BFF)
        val text = BeautifiedTextItem(text = "World", colorArgb = 0xFFF0F0F2)

        val result = InkContrast.adaptContentInkForPaper(
            content = PageContent(
                strokes = listOf(whiteStroke, cobaltStroke),
                texts = listOf(text),
            ),
            targetPaper = PaperColor.WHITE,
        )

        assertEquals(2, result.changedCount)
        assertEquals(PaperColor.WHITE.defaultInkArgb, result.content.strokes[0].colorArgb)
        assertEquals(0xFF1F5BFFL, result.content.strokes[1].colorArgb)
        assertEquals(PaperColor.WHITE.defaultInkArgb, result.content.texts[0].colorArgb)
    }

    /** What was written in slate and clay is not all white on dark paper, nor all black when the page is white again. */
    @Test
    fun theInksOfTheDesignKeepTheirColorOnTheOtherPaper() {
        val inks = LinenInks.all - LinenInks.Sumi
        assertEquals(5, inks.size)
        val written = PageContent(
            strokes = inks.map { InkStroke(tool = EditorTool.BALLPOINT.name, colorArgb = it.onLight) },
            shapes = inks.map { ShapeItem(strokeColorArgb = it.onLight) },
        )
        val dark = InkContrast.adaptContentInkForPaper(written, PaperColor.BLACK)
        assertEquals(10, dark.changedCount)
        assertEquals(inks.map { it.onBlack }, dark.content.strokes.map { it.colorArgb })
        assertEquals(inks.map { it.onBlack }, dark.content.shapes.map { it.strokeColorArgb })
        assertEquals("choosing the same paper again changes nothing", 0, InkContrast.adaptContentInkForPaper(dark.content, PaperColor.BLACK).changedCount)

        for (light in listOf(PaperColor.WHITE, PaperColor.CREAM)) {
            assertEquals(inks.map { it.onLight }, InkContrast.adaptContentInkForPaper(dark.content, light).content.strokes.map { it.colorArgb })
        }
        assertEquals(0, InkContrast.adaptContentInkForPaper(written, PaperColor.WHITE).changedCount)
    }

    /** Four palettes for each paper, with an ink for each of the three roles that can be told apart and read on that paper. */
    @Test
    fun everyPaperHasFourPalettesThatCanBeReadOnIt() {
        fun light(argb: Long): Double {
            val (r, g, b) = listOf(16, 8, 0).map { shift ->
                val c = ((argb shr shift) and 0xFF) / 255.0
                if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        for (paper in PaperColor.entries) {
            val palettes = LinenInks.palettesFor(paper)
            assertEquals("$paper", 4, palettes.size)
            val inks = palettes.flatMap { it.inks }
            assertEquals("$paper: three inks in each", List(4) { LinenInks.quick.size }, palettes.map { it.inks.size })
            assertEquals("$paper: no color twice", 12, inks.map { it.argb }.toSet().size)
            assertEquals("$paper: no name twice", 12, inks.map { it.label }.toSet().size)
            for (ink in inks) {
                val (dark, bright) = listOf(light(ink.argb), light(paper.bgArgb)).sorted()
                val contrast = (bright + 0.05) / (dark + 0.05)
                assertEquals("${ink.label} is opaque", 0xFFL, ink.argb shr 24)
                assertTrue("${ink.label} on $paper: $contrast", contrast >= 2.7)
            }
        }
    }

    @Test
    fun defaultRolePalettesMatchWhiteBlackAndCreamPaperAndAdaptAcrossPapers() {
        assertEquals(listOf(0xFF163A70L, 0xFF0F5E36L, 0xFFD32F2FL), LinenInks.defaultsFor(PaperColor.WHITE))
        assertEquals(listOf(0xFFFFFFFFL, 0xFFFFE57FL, 0xFFFF3D9AL), LinenInks.defaultsFor(PaperColor.BLACK))
        assertEquals(listOf(0xFF432818L, 0xFF23532AL, 0xFF801830L), LinenInks.defaultsFor(PaperColor.CREAM))

        val whitePage = PageContent(
            strokes = LinenInks.defaultsFor(PaperColor.WHITE).map { InkStroke(tool = EditorTool.BALLPOINT.name, colorArgb = it) },
        )
        val onBlack = InkContrast.adaptContentInkForPaper(whitePage, PaperColor.BLACK)
        assertEquals(LinenInks.defaultsFor(PaperColor.BLACK), onBlack.content.strokes.map { it.colorArgb })

        val onCream = InkContrast.adaptContentInkForPaper(onBlack.content, PaperColor.CREAM)
        assertEquals(LinenInks.defaultsFor(PaperColor.CREAM), onCream.content.strokes.map { it.colorArgb })

        val backToWhite = InkContrast.adaptContentInkForPaper(onCream.content, PaperColor.WHITE)
        assertEquals(LinenInks.defaultsFor(PaperColor.WHITE), backToWhite.content.strokes.map { it.colorArgb })
    }
}
