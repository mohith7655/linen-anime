package com.noteflow.pad.engine

import android.app.Activity
import android.os.Build
import android.view.Display
import android.view.View

internal data class DisplayModeChoice(
    val width: Int,
    val height: Int,
    val refreshRate: Float,
    val modeId: Int,
)

/**
 * Chooses the best same-resolution mode at or below [HighRefreshRate.TARGET_HZ]. Keeping the
 * resolution is important: a 144 Hz mode with a different panel shape would briefly reflow the
 * page while the user is writing.
 */
internal fun chooseHighRefreshMode(
    activeWidth: Int,
    activeHeight: Int,
    modes: List<DisplayModeChoice>,
): DisplayModeChoice? {
    if (modes.isEmpty()) return null
    val sameShape = modes.filter { it.width == activeWidth && it.height == activeHeight }
    val candidates = if (sameShape.isNotEmpty()) sameShape else modes
    return candidates
        .filter { it.refreshRate in 61f..(HighRefreshRate.TARGET_HZ + 0.5f) }
        .maxByOrNull { it.refreshRate }
}

/**
 * Keeps Linen Anime on the fastest panel mode its window can use, up to the Xiaomi Pad 8's 144 Hz.
 * Without an explicit mode request, HyperOS can keep an ordinary app window at 60 Hz while
 * system-aware apps such as Mi Canvas continue to render at 144 Hz.
 */
object HighRefreshRate {
    /** The Xiaomi Pad 8 panel's peak rate. */
    const val TARGET_HZ = 144f

    private fun displayOf(activity: Activity): Display? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        }

    private fun highModeOf(display: Display): DisplayModeChoice? {
        val active = display.mode ?: return null
        return chooseHighRefreshMode(
            activeWidth = active.physicalWidth,
            activeHeight = active.physicalHeight,
            modes = display.supportedModes.map {
                DisplayModeChoice(it.physicalWidth, it.physicalHeight, it.refreshRate, it.modeId)
            },
        )
    }

    private fun applyWindowMode(activity: Activity, best: DisplayModeChoice) {
        val attrs = activity.window.attributes
        if (attrs.preferredDisplayModeId == best.modeId &&
            attrs.preferredRefreshRate == best.refreshRate
        ) return
        attrs.preferredDisplayModeId = best.modeId
        attrs.preferredRefreshRate = best.refreshRate
        activity.window.attributes = attrs
    }

    /**
     * Call when the activity is created. Android 15+ can otherwise let adaptive refresh rate
     * downshift this window; disabling that for our window keeps stylus and scroll motion smooth.
     */
    fun configureWindow(activity: Activity) {
        runCatching {
            val best = displayOf(activity)?.let(::highModeOf) ?: return
            // Only touch Android 15's adaptive-refresh controls on a panel that actually exposes
            // a 90/120/144 Hz mode. A 60 Hz-only device needs no special handling.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                runCatching { activity.window.setFrameRateBoostOnTouchEnabled(true) }
                runCatching { activity.window.setFrameRatePowerSavingsBalanced(false) }
            }
            applyWindowMode(activity, best)
        }
    }

    /** Call after focus or resume. Existing attributes are left alone when the best mode is already set. */
    fun requestWindowMode(activity: Activity) {
        runCatching {
            // Use the real mode id rather than a rounded refresh preference: Xiaomi exposes 144 Hz
            // as a display mode, and the id keeps the existing resolution while selecting that mode.
            val best = displayOf(activity)?.let(::highModeOf) ?: return
            applyWindowMode(activity, best)
        }
    }

    /**
     * Android 15's per-view frame-rate vote. An exact 144 Hz request avoids the platform HIGH
     * category, which some devices cap at 120 Hz. A 60 Hz-only display is left untouched so the
     * vote cannot schedule beyond the only mode it can present.
     */
    fun voteForCanvas(view: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        runCatching {
            val display = view.display ?: return
            val best = highModeOf(display) ?: return
            view.setRequestedFrameRate(best.refreshRate)
        }
    }
}
