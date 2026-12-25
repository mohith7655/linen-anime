package com.noteflow.pad.ui.components

import android.animation.ValueAnimator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.delay

private const val STEP_MS = 66L

/**
 * The time for everything in the toolbar that moves by itself. Such small movements need only a few steps a second,
 * and all of them take their steps in the same frame. Read it while drawing, never while composing.
 *
 * It stands still while [paused], as during a pen stroke, so that the ink gets all the time there is.
 */
@Composable
fun rememberIdleClock(paused: () -> Boolean): LongState {
    val clock = remember { mutableLongStateOf(0L) }
    val isPaused by rememberUpdatedState(paused)
    LaunchedEffect(Unit) {
        // Off when animations are removed in the system settings.
        if (!ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            delay(STEP_MS)
            // There are no frames in the background, so this waits there too.
            withFrameMillis { now ->
                if (!isPaused()) clock.longValue += (now - last).coerceAtMost(2 * STEP_MS)
                last = now
            }
        }
    }
    return clock
}

/** How far a movement that starts over every [periodMs] has got, from 0 to 1. */
internal fun LongState.phase(periodMs: Int): Float = (longValue % periodMs) / periodMs.toFloat()

/** A movement that takes [periodMs] from 0 to 1, and as long to go back. */
internal fun LongState.swing(periodMs: Int): Float = phase(2 * periodMs).let { if (it <= 0.5f) 2f * it else 2f - 2f * it }
