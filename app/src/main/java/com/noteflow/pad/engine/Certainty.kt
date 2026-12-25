package com.noteflow.pad.engine

import com.noteflow.pad.model.BeautifiedTextItem
import kotlin.math.roundToInt

/** Below this, in percent, almost every second reading is wrong. That covers four of five misread words on whole pages, and three of five elsewhere. */
private const val SURE = 80

/** Nothing the reader says is entirely certain, or impossible. */
private fun percent(chance: Float) = (chance * 100f).roundToInt().coerceIn(1, 99)

/** How sure the reader was of this text, in percent. Null for text that was typed or picked by hand. */
val BeautifiedTextItem.certainty: Int? get() = chances[text]?.let(::percent)

/** Whether the reader may well be wrong. */
val BeautifiedTextItem.isDoubtful: Boolean get() = (certainty ?: 100) < SURE

/** What else the text may say, each with its chance in percent. The same word with other capitals has no chance of its own. */
val BeautifiedTextItem.otherReadings: List<Pair<String, Int?>>
    get() = (alternatives - text).map { other ->
        other to chances[other]?.takeIf { ReadingVote.wordOf(other) != ReadingVote.wordOf(text) }?.let(::percent)
    }

/** The text as the user says it reads. From now on it stays like that. What the reader had made of it is still on offer. */
fun BeautifiedTextItem.corrected(to: String): BeautifiedTextItem =
    copy(text = to, alternatives = (listOf(text) + alternatives - to).distinct().take(MOST_READINGS - 1), chances = emptyMap(), createdAt = 0L)
