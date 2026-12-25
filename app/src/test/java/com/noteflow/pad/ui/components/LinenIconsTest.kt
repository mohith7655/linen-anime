package com.noteflow.pad.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** An icon is read from its path when it is first shown. A slip in one would only turn up there, as a crash. */
class LinenIconsTest {
    private val icons: Map<String, ImageVector> = LinenIcons::class.java.methods
        .filter { it.returnType == ImageVector::class.java && it.parameterCount == 0 }
        .associate { it.name.removePrefix("get") to it.invoke(LinenIcons) as ImageVector }

    @Test
    fun everyIconHasSomethingToDraw() {
        assertTrue("only ${icons.size} icons found", icons.size >= 60)
        icons.forEach { (name, icon) ->
            assertEquals(name, icon.name)
            val paths = icon.root.filterIsInstance<VectorPath>()
            assertTrue("$name is empty", paths.isNotEmpty())
            paths.forEach { assertTrue("$name has an empty path", it.pathData.size > 1) }
        }
    }

    @Test
    fun onlyArrowsAlongTheLineOfReadingTurnAround() {
        val turning = icons.filterValues { it.autoMirror }.keys
        assertEquals(setOf("Back", "Undo", "Redo", "BarBack", "BarUndo", "BarRedo", "ChevronLeft", "ChevronRight"), turning)
    }
}
