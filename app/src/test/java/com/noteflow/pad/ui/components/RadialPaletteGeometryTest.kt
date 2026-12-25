package com.noteflow.pad.ui.components

import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.ui.components.RadialPaletteGeometry as Ring
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadialPaletteGeometryTest {
    private val r = 300f

    /** What is at [deg] and [far] radii from the center. */
    private fun at(deg: Float, far: Float, sliding: Boolean): RadialHit {
        val a = Math.toRadians(deg.toDouble())
        return Ring.hitTest((cos(a) * far * r).toFloat(), (sin(a) * far * r).toFloat(), r, presetCount = 3, sliding = sliding)
    }

    private fun bothWays(check: (sliding: Boolean) -> Unit) = listOf(false, true).forEach(check)

    @Test fun everythingIsFoundWhereItIsDrawn() = bothWays { sliding ->
        assertEquals(RadialHit.Center, at(0f, 0f, sliding))
        assertEquals(RadialHit.Center, at(77f, Ring.HOLE - 0.02f, sliding))
        assertEquals(listOf(EditorTool.BALLPOINT, EditorTool.HIGHLIGHTER, EditorTool.ERASER), Ring.TOOLS.map { it.first })
        for ((tool, deg) in Ring.TOOLS) assertEquals(RadialHit.ToolWedge(tool), at(deg, Ring.TOOL_AT, sliding))
        for (i in 0..2) assertEquals(RadialHit.CustomPreset(i), at(Ring.inkAngle(i), Ring.INK_AT, sliding))
        Ring.SHAPES.forEachIndexed { i, kind -> assertEquals(RadialHit.ShapeChoice(kind), at(Ring.shapeAngle(i), Ring.SHAPE_AT, sliding)) }
    }

    @Test fun theHandCoversNothing() = bothWays { sliding ->
        // It holds the pen from the lower right.
        for (deg in -14..48) for (far in listOf(0.5f, 0.7f, 1.2f, 1.9f)) assertEquals("$deg, $far", RadialHit.None, at(deg.toFloat(), far, sliding))
        for (i in Ring.SHAPES.indices) assertTrue(cos(Math.toRadians(Ring.shapeAngle(i).toDouble())) < -0.8)
        val heights = Ring.SHAPES.indices.map { sin(Math.toRadians(Ring.shapeAngle(it).toDouble())) }
        assertEquals("from top to bottom", heights.sorted(), heights)
    }

    @Test fun nothingIsWhereNothingIsDrawn() = bothWays { sliding ->
        assertEquals(RadialHit.None, at(90f, 2.4f, sliding))
        assertEquals(RadialHit.None, at(180f, 2.4f, sliding))
        assertEquals("fewer inks than places", RadialHit.None, Ring.hitTest(0f, 0.7f * r, r, presetCount = 1, sliding = sliding))
    }

    @Test fun aQuickFlickIsEnoughForAPenButATapMustHit() {
        for ((tool, deg) in Ring.TOOLS) {
            assertEquals(RadialHit.ToolWedge(tool), at(deg, 1.6f, sliding = true))
            assertEquals(RadialHit.None, at(deg, 1.6f, sliding = false))
        }
        assertEquals(RadialHit.ShapeChoice(ShapeKind.TRIANGLE), at(180f, 1.9f, sliding = true))
        assertEquals(RadialHit.None, at(180f, 1.9f, sliding = false))
    }

    @Test fun whatIsHighlightedIsWhatIsPicked() = bothWays { sliding ->
        val all = Ring.TOOLS.map { RadialHit.ToolWedge(it.first) } + (0..2).map { RadialHit.CustomPreset(it) } +
            Ring.SHAPES.map { RadialHit.ShapeChoice(it) }
        for (hit in all) {
            val (from, sweep) = Ring.sectorOf(hit)!!
            for (part in listOf(0.03f, 0.5f, 0.97f)) {
                val deg = from + sweep * part
                assertEquals("$hit at $deg", hit, at(deg, 0.8f, sliding))
            }
        }
        // They do not overlap.
        for (deg in -180..179) {
            val here = all.count { hit ->
                val (from, sweep) = Ring.sectorOf(hit)!!
                listOf(deg - 360f, deg.toFloat(), deg + 360f).any { it > from + 0.01f && it < from + sweep - 0.01f }
            }
            assertTrue("$here things at $deg", here <= 1)
        }
    }

    @Test fun theWholeRingIsOnTheScreenWhereverThePenIs() {
        for ((w, h) in listOf(3200f to 1950f, 2136f to 3000f, 1100f to 1900f)) {
            for (i in 0..20) for (k in 0..20) {
                val center = Ring.place(w * i / 20, h * k / 20, w, h, r)
                val corner = Ring.corner(center, r)
                assertTrue("$center in $w x $h", corner.x >= -0.01f && corner.y >= -0.01f && center.x + r <= w && center.y + r <= h)
            }
            val middle = Ring.place(w / 2, h / 2, w, h, r)
            assertEquals("it opens around the pen", w / 2 to h / 2, middle.x to middle.y)
            assertEquals("at the right edge it only moves in as far as it has to", w - 1.06f * r, Ring.place(w, h / 2, w, h, r).x, 0.5f)
        }
    }
}
