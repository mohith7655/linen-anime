package com.noteflow.pad.engine

import com.noteflow.pad.model.RulerState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Pure geometry helpers for Mi Canvas's interactive Ruler straightedge tool:
 *  - Magnetic angle snapping at 0°, ±45°, ±90°, ±135°, ±180°
 *  - Hit-testing ruler body (drag to move) and end rotation knobs (drag to rotate)
 *  - Magnetic edge snapping + projection for laser-straight lines along either edge
 */
object RulerGeometry {
    private val SNAP_ANGLES = floatArrayOf(-180f, -135f, -90f, -45f, 0f, 45f, 90f, 135f, 180f)
    const val SNAP_ANGLE_TOL_DEG = 3.5f

    fun normalizeDeg(raw: Float): Float {
        var a = raw % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }

    fun snapAngleDeg(rawDeg: Float): Float {
        val norm = normalizeDeg(rawDeg)
        for (target in SNAP_ANGLES) {
            if (abs(norm - target) <= SNAP_ANGLE_TOL_DEG) {
                return if (target == -180f) 180f else target
            }
        }
        return norm
    }

    /** Transforms page point (px, py) into ruler-local (lx along length, ly perpendicular). */
    fun toLocal(ruler: RulerState, px: Float, py: Float): Pair<Float, Float> {
        val rad = -ruler.angleDeg * (PI / 180.0)
        val dx = px - ruler.centerX
        val dy = py - ruler.centerY
        val lx = (dx * cos(rad) - dy * sin(rad)).toFloat()
        val ly = (dx * sin(rad) + dy * cos(rad)).toFloat()
        return lx to ly
    }

    /** Transforms ruler-local (lx, ly) back into page space (px, py). */
    fun toPage(ruler: RulerState, lx: Float, ly: Float): Pair<Float, Float> {
        val rad = ruler.angleDeg * (PI / 180.0)
        val px = ruler.centerX + (lx * cos(rad) - ly * sin(rad)).toFloat()
        val py = ruler.centerY + (lx * sin(rad) + ly * cos(rad)).toFloat()
        return px to py
    }

    fun isInsideBody(ruler: RulerState, px: Float, py: Float): Boolean {
        if (!ruler.visible) return false
        val (lx, ly) = toLocal(ruler, px, py)
        return abs(lx) <= ruler.length * 0.5f - 28f && abs(ly) <= ruler.halfThickness - 4f
    }

    /** Returns true if touching either circular rotation knob near the two ruler ends. */
    fun hitRotationKnob(ruler: RulerState, px: Float, py: Float, zoom: Float): Boolean {
        if (!ruler.visible) return false
        val halfLen = ruler.length * 0.5f
        val leftKnob = toPage(ruler, -halfLen + 36f, 0f)
        val rightKnob = toPage(ruler, halfLen - 36f, 0f)
        val tol = maxOf(34f, 28f / zoom)
        return hypot(px - leftKnob.first, py - leftKnob.second) <= tol ||
            hypot(px - rightKnob.first, py - rightKnob.second) <= tol
    }

    /**
     * Checks if stylus start point lies near the top (-1f) or bottom (+1f) straightedge of the ruler.
     * Returns `-1f` (top edge), `+1f` (bottom edge), or `0f` (not snapping).
     */
    fun detectSnapEdge(ruler: RulerState, px: Float, py: Float, snapTol: Float = 54f): Float {
        if (!ruler.visible) return 0f
        val (lx, ly) = toLocal(ruler, px, py)
        val halfLen = ruler.length * 0.5f + 24f
        if (abs(lx) > halfLen) return 0f
        val dTop = abs(ly - (-ruler.halfThickness))
        val dBot = abs(ly - ruler.halfThickness)
        return when {
            dTop <= snapTol && dTop <= dBot -> -1f
            dBot <= snapTol -> 1f
            else -> 0f
        }
    }

    /** Projects any page coordinate onto the locked ruler edge (-1f top / +1f bottom). */
    fun projectOntoEdge(ruler: RulerState, edgeSign: Float, px: Float, py: Float): Pair<Float, Float> {
        val (lx, _) = toLocal(ruler, px, py)
        val halfLen = ruler.length * 0.5f
        val clampedLx = lx.coerceIn(-halfLen, halfLen)
        return toPage(ruler, clampedLx, edgeSign * ruler.halfThickness)
    }

    fun formatAngle(angleDeg: Float): String {
        val rounded = kotlin.math.round(normalizeDeg(angleDeg)).toInt()
        val display = if (rounded == -180) 180 else rounded
        return "${display}°"
    }
}
