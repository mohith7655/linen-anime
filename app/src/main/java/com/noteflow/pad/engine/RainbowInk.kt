package com.noteflow.pad.engine

import android.graphics.LinearGradient
import android.graphics.Shader

/**
 * The ink of the rainbow pen. Its colours are fixed to the page, not to each stroke: a word written
 * in several strokes shows one continuous rainbow, nothing changes colour while the pen is moving,
 * and typed text keeps the colours the handwriting had.
 */
object RainbowInk {
    /** Page units until the colours start over. A handwritten word usually runs through two or three. */
    private const val PERIOD = 340f

    /** Drop per unit to the right, so that lines of writing below each other differ. */
    private const val SLOPE = 0.35f

    private val OnDarkPaper = intArrayOf(
        0xFFFF6B7A.toInt(), 0xFFFFB03A.toInt(), 0xFFFFE066.toInt(), 0xFF4ADE80.toInt(),
        0xFF38BDF8.toInt(), 0xFFA78BFA.toInt(), 0xFFF472B6.toInt(), 0xFFFF6B7A.toInt(),
    )

    /** Deeper shades: every one keeps a contrast of at least 3:1 on white paper. */
    private val OnLightPaper = intArrayOf(
        0xFFF43F5E.toInt(), 0xFFEA6A00.toInt(), 0xFF0E9F6E.toInt(),
        0xFF0E8FD6.toInt(), 0xFF8B5CF6.toInt(), 0xFFDB2E94.toInt(), 0xFFF43F5E.toInt(),
    )

    // Thumbnails and exports draw on background threads, and a shader is not safe to share between threads.
    private val shaders = ThreadLocal.withInitial { arrayOf(gradient(OnDarkPaper), gradient(OnLightPaper)) }

    /** The colours in order, from the first one back to it. */
    fun colors(darkPaper: Boolean): IntArray = (if (darkPaper) OnDarkPaper else OnLightPaper).copyOf()

    fun shader(darkPaper: Boolean): Shader = shaders.get()!![if (darkPaper) 0 else 1]

    /** The colours are equal along lines at right angles to (1, [SLOPE]). */
    private fun gradient(colors: IntArray): Shader {
        val length = 1f + SLOPE * SLOPE
        return LinearGradient(
            0f, 0f, PERIOD / length, PERIOD * SLOPE / length,
            colors, null, Shader.TileMode.REPEAT,
        )
    }
}
