package com.noteflow.pad.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HighRefreshRateSelectionTest {
    @Test
    fun picksThePad8s144HzModeAtTheCurrentResolution() {
        val modes = listOf(
            DisplayModeChoice(3200, 2136, 60f, 1),
            DisplayModeChoice(3200, 2136, 120f, 2),
            DisplayModeChoice(3200, 2136, 144f, 3),
            DisplayModeChoice(2560, 1600, 144f, 4),
        )
        assertEquals(3, chooseHighRefreshMode(3200, 2136, modes)?.modeId)
    }

    @Test
    fun capsAt144AndDoesNotSelectALowerResolutionMode() {
        val modes = listOf(
            DisplayModeChoice(3200, 2136, 60f, 1),
            DisplayModeChoice(3200, 2136, 120f, 2),
            DisplayModeChoice(3200, 2136, 165f, 3),
            DisplayModeChoice(2560, 1600, 144f, 4),
        )
        assertEquals(2, chooseHighRefreshMode(3200, 2136, modes)?.modeId)
    }

    @Test
    fun leavesA60HzOnlyDisplayAlone() {
        val modes = listOf(DisplayModeChoice(3200, 2136, 60f, 1))
        assertNull(chooseHighRefreshMode(3200, 2136, modes))
    }
}
