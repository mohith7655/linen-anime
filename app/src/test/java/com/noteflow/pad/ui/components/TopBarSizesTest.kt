package com.noteflow.pad.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noteflow.pad.model.EditorTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopBarSizesTest {
    private val tools = listOf(
        EditorTool.BALLPOINT, EditorTool.PENCIL, EditorTool.FOUNTAIN, EditorTool.HIGHLIGHTER, EditorTool.BRUSH,
        EditorTool.AI_PEN, EditorTool.LASSO, EditorTool.ERASER, EditorTool.RULER,
    )

    private fun sizes(width: Int) = TopBarSizes(width.dp, tools, colors = 3)

    /** What the tools, the colors and the gaps between them take up. */
    private fun TopBarSizes.figures(): Dp = tools.fold(0.dp) { sum, t -> sum + tool(t) } + color * 3 + TopBarSizes.BEFORE_COLORS

    private fun TopBarSizes.ends(): Dp = back + toggle + button * 4 + end

    @Test
    fun onTheTabletEverythingFitsNextToEachOther() {
        // Upright and on its side, at the usual and at the smaller display size
        for (width in listOf(777, 949, 1163, 1422)) {
            val s = sizes(width)
            assertFalse("Nothing scrolls at $width", s.scrolls)
            val used = s.start + s.figures() + s.ends()
            assertTrue("$used of $width dp", used <= width.dp + 0.1.dp)
            for (tool in tools) assertTrue("${tool.label} at $width: ${s.tool(tool)}", s.tool(tool) >= 31.dp)
            assertTrue("The colors at $width: ${s.color}", s.color >= 31.dp)
        }
    }

    @Test
    fun inANarrowWindowTheToolsScrollAndTheButtonsStay() {
        for (width in listOf(320, 393, 480, 572)) {
            val s = sizes(width)
            assertTrue("The tools scroll at $width", s.scrolls)
            assertEquals("They begin right after the arrow", 0.dp, s.start)
            assertTrue("There is room left for some at $width", width.dp - s.ends() >= 70.dp)
        }
    }

    @Test
    fun theToolsStandApartOnAWideScreenButNotTooFar() {
        val s = sizes(2000)
        assertTrue("${s.tool(EditorTool.BALLPOINT)}", s.tool(EditorTool.BALLPOINT) <= 50.dp)
        assertTrue("They stand in the middle", s.start > 100.dp)
    }
}
