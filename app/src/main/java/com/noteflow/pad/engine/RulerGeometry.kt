package com.noteflow.pad.engine

import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.RulerState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Where the ruler can be held, along its middle line and with 0 in its middle. The numbers are page units, but the parts are
 * made for the screen: they keep their size at every zoom.
 */
class RulerGrips(
    /** The outer edge of the handle at the left and at the right end. Null where there is none to see. */
    val left: Float?,
    val right: Float?,
    /** How long a handle is, and how far from its outer edge the middle of the rotation knob beside it is. */
    val endWidth: Float,
    val knobInset: Float,
    /** The part of the ruler that is on the screen. */
    val from: Float,
    val to: Float,
) {
    fun end(side: Float): Float? = if (side < 0f) left else right

    /** The middle of the rotation knob beside that end. */
    fun knob(side: Float): Float? = end(side)?.let { it - side * knobInset }
}

/**
 * Pure geometry helpers for the interactive Ruler ("scale") straightedge tool:
 *  - Magnetic angle snapping at 0°, ±45°, ±90°, ±135°, ±180°
 *  - Its two ends: a tap makes the ruler reach across the screen and back, pulling makes it longer or shorter
 *  - Hit-testing the ends, the rotation knobs (drag to rotate) and the body (drag to move)
 *  - Magnetic edge snapping + projection for laser-straight lines along either edge
 */
object RulerGeometry {
    private val SNAP_ANGLES = floatArrayOf(-180f, -135f, -90f, -45f, 0f, 45f, 90f, 135f, 180f)
    const val SNAP_ANGLE_TOL_DEG = 3.5f

    /** A pen that comes down this close to an edge draws along it, in page units. */
    const val SNAP_TOLERANCE = 54f
    const val DEFAULT_LENGTH = 960f
    const val MIN_LENGTH = 360f
    const val MAX_LENGTH = 16_000f

    // Sizes on the screen, in dp
    private const val END_WIDTH = 30f
    private const val KNOB_INSET = 64f
    private const val END_HEIGHT = 56f
    private const val LEAST_END_HEIGHT = 20f
    private const val SHORTEST_WHEN_SWITCHED_ON = 240f

    /** How much of the screen stays free beyond either end of a ruler that reaches across it. */
    private const val MARGIN = 6f

    /** How much of its way across the screen the ruler takes up when it is meant to lie in the middle of it. */
    private const val FITS = 0.8f

    /** A pen this close to the edge of the body, in page units, is there to draw along it. */
    private const val EDGE = 4f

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

    /** The part of the line through ([x], [y]) that lies in [area], measured from there. Null when the line misses it. */
    private fun lineIn(area: FloatRect, x: Float, y: Float, angleDeg: Float): ClosedFloatingPointRange<Float>? {
        val rad = angleDeg * (PI / 180.0)
        var from = Float.NEGATIVE_INFINITY
        var to = Float.POSITIVE_INFINITY
        fun cut(start: Float, step: Float, low: Float, high: Float): Boolean {
            if (abs(step) < 1e-4f) return start in low..high
            val a = (low - start) / step
            val b = (high - start) / step
            from = maxOf(from, minOf(a, b))
            to = minOf(to, maxOf(a, b))
            return true
        }
        val meets = cut(x, cos(rad).toFloat(), area.left, area.right) && cut(y, sin(rad).toFloat(), area.top, area.bottom)
        return if (meets && to > from) from..to else null
    }

    /**
     * Where [ruler] can be held while [area] is the part of the paper on the screen and one dp is [dp] page units long.
     * An end that is off the screen has its handle at the edge of the screen, so that it can always be reached.
     */
    fun grips(ruler: RulerState, area: FloatRect, dp: Float): RulerGrips? {
        val line = lineIn(area, ruler.centerX, ruler.centerY, ruler.angleDeg) ?: return null
        val half = ruler.length * 0.5f
        val from = maxOf(-half, line.start)
        val to = minOf(half, line.endInclusive)
        if (to <= from) return null
        val knobInset = minOf(KNOB_INSET * dp, ruler.length * 0.3f)
        // With only a bit of the ruler left on the screen, there is just its own end to hold.
        val roomForBoth = to - from >= knobInset * 2.7f
        val firstPlace = line.start + MARGIN * dp
        val lastPlace = line.endInclusive - MARGIN * dp
        return RulerGrips(
            left = if (-half >= firstPlace - 0.01f) -half else firstPlace.takeIf { roomForBoth },
            right = if (half <= lastPlace + 0.01f) half else lastPlace.takeIf { roomForBoth },
            endWidth = minOf(END_WIDTH * dp, ruler.length * 0.16f),
            knobInset = knobInset,
            from = from,
            to = to,
        )
    }

    /** Half the height of the handle at an end. On a ruler that looks very thin it is higher than the ruler. */
    fun endHalfHeight(ruler: RulerState, dp: Float): Float =
        (ruler.halfThickness - 4f * dp).coerceAtMost(END_HEIGHT * dp * 0.5f).coerceAtLeast(LEAST_END_HEIGHT * dp * 0.5f)

    /**
     * Which end is meant by a touch at ([px], [py]): `-1f` the left one, `1f` the right one, `0f` neither.
     * A finger ([wide]) may also land beside it. A pen has to touch the handle, because next to the body it draws along it.
     */
    fun endAt(ruler: RulerState, grips: RulerGrips, px: Float, py: Float, dp: Float, wide: Boolean): Float {
        val (lx, ly) = toLocal(ruler, px, py)
        val across = if (wide) maxOf(ruler.halfThickness, 24f * dp) else maxOf(ruler.halfThickness - EDGE, endHalfHeight(ruler, dp))
        if (abs(ly) > across) return 0f
        val outward = (if (wide) 20f else 6f) * dp
        // Halfway to the knob at most
        val inward = minOf(grips.endWidth + (if (wide) 8f else 2f) * dp, (grips.endWidth + grips.knobInset - knobRadius(ruler, dp)) * 0.5f)
        return floatArrayOf(-1f, 1f).firstOrNull { side ->
            val end = grips.end(side)
            end != null && side * (lx - end) in -inward..outward
        } ?: 0f
    }

    fun knobRadius(ruler: RulerState, dp: Float): Float = minOf(10f * dp, ruler.halfThickness * 0.6f, ruler.length * 0.07f)

    /** Whether a touch at ([px], [py]) is meant for one of the two rotation knobs. */
    fun isOnKnob(ruler: RulerState, grips: RulerGrips, px: Float, py: Float, dp: Float, wide: Boolean): Boolean {
        val (lx, ly) = toLocal(ruler, px, py)
        val middle = (ruler.length * 0.5f - grips.knobInset) * 0.6f
        val reach = if (wide) minOf(22f * dp, middle) else minOf(16f * dp, middle, ruler.halfThickness - EDGE)
        return floatArrayOf(-1f, 1f).any { side -> grips.knob(side)?.let { hypot(lx - it, ly) <= reach } == true }
    }

    /** Whether a touch at ([px], [py]) is meant for the body of the ruler, to move it. */
    fun isOnBody(ruler: RulerState, px: Float, py: Float, dp: Float, wide: Boolean): Boolean {
        val (lx, ly) = toLocal(ruler, px, py)
        val across = ruler.halfThickness - EDGE
        return abs(lx) <= ruler.length * 0.5f && abs(ly) <= if (wide) maxOf(across, 16f * dp) else across
    }

    /**
     * [ruler] with one end (`side = -1f` left or `1f` right) pulled to `(docX, docY)`. The other end stays at `(anchorX, anchorY)`.
     * [ahead] is how far beyond that point the end lies, because nobody takes a handle by its very edge.
     */
    fun resizeFromAnchor(
        ruler: RulerState,
        side: Float,
        anchorX: Float,
        anchorY: Float,
        docX: Float,
        docY: Float,
        ahead: Float = 0f,
    ): RulerState {
        val rad = ruler.angleDeg * (PI / 180.0)
        // From the end that stays toward the one that is pulled
        val dirX = side * cos(rad).toFloat()
        val dirY = side * sin(rad).toFloat()
        val length = ((docX - anchorX) * dirX + (docY - anchorY) * dirY + ahead).coerceIn(MIN_LENGTH, MAX_LENGTH)
        val centerX = anchorX + dirX * (length * 0.5f)
        val centerY = anchorY + dirY * (length * 0.5f)
        return ruler.copy(
            centerX = centerX,
            centerY = centerY,
            length = length,
            scaleOrigin = ruler.scaleOrigin - toLocal(ruler, centerX, centerY).first,
        )
    }

    /** [ruler] with its middle moved by [shift] along its own line, and another length. */
    private fun RulerState.along(shift: Float, length: Float): RulerState {
        val (x, y) = toPage(this, shift, 0f)
        return copy(centerX = x, centerY = y, length = length.coerceIn(MIN_LENGTH, MAX_LENGTH), scaleOrigin = scaleOrigin - shift)
    }

    /** Whether the ruler reaches from one edge of [area] to the other, or nearly so. Then a tap on an end makes it shorter again. */
    fun reachesAcross(ruler: RulerState, area: FloatRect, dp: Float): Boolean {
        val line = lineIn(area, ruler.centerX, ruler.centerY, ruler.angleDeg) ?: return false
        val half = ruler.length * 0.5f
        val across = line.endInclusive - line.start
        val seen = minOf(half, line.endInclusive) - maxOf(-half, line.start)
        return seen >= across * 0.92f - 2f * MARGIN * dp
    }

    /**
     * What a tap on an end does: the ruler grows until it reaches from one edge of [area] to the other. When it already does,
     * it goes back to the length it had. It stays on the same line, so whatever its edge was held to still fits.
     */
    fun tapEnd(ruler: RulerState, area: FloatRect, dp: Float): RulerState {
        val line = lineIn(area, ruler.centerX, ruler.centerY, ruler.angleDeg) ?: return ruler
        val across = line.endInclusive - line.start
        val full = across - 2f * MARGIN * dp
        if (full < MIN_LENGTH) return ruler
        val middle = (line.start + line.endInclusive) * 0.5f
        return if (reachesAcross(ruler, area, dp)) {
            ruler.along(middle, minOf(ruler.shortLength, across * FITS))
        } else {
            ruler.along(middle, full).copy(shortLength = ruler.length)
        }
    }

    /** [ruler] as it comes when it is switched on: in the middle of [area] and no longer than there is room for. */
    fun switchedOn(ruler: RulerState, area: FloatRect, dp: Float): RulerState {
        val shown = ruler.copy(visible = true, centerX = area.centerX, centerY = area.centerY)
        val across = lineIn(area, shown.centerX, shown.centerY, shown.angleDeg)?.let { it.endInclusive - it.start } ?: return shown
        val room = if (ruler.length > DEFAULT_LENGTH) across - 2f * MARGIN * dp else across * FITS
        val length = ruler.length.coerceAtLeast(SHORTEST_WHEN_SWITCHED_ON * dp).coerceAtMost(room)
        return shown.copy(length = length.coerceIn(MIN_LENGTH, MAX_LENGTH))
    }

    /**
     * Checks if stylus start point lies near the top (-1f) or bottom (+1f) straightedge of the ruler.
     * Returns `-1f` (top edge), `+1f` (bottom edge), or `0f` (not snapping).
     */
    fun detectSnapEdge(ruler: RulerState, px: Float, py: Float, snapTol: Float = SNAP_TOLERANCE): Float {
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
