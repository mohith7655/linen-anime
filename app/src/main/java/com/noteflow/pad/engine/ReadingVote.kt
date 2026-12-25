package com.noteflow.pad.engine

import com.noteflow.pad.model.InkStroke
import kotlin.math.exp

/** How many readings are kept for each word, to pick from. */
internal const val MOST_READINGS = 4

/**
 * Settles on what some ink says, after it has been read in several ways.
 *
 * What most readings put first wins, unless something speaks against it: words that nobody uses, a space where the
 * ink has no gap, or a number whose digits do not stand in line.
 */
internal class ReadingVote(private val vocabulary: Vocabulary, private val ink: List<InkStroke>) {
    private val votes = linkedMapOf<String, Float>()
    private val firsts = mutableListOf<String?>()
    private val shapes by lazy { HandwritingSegmenter.letters(ink) }

    /** Counts one way of reading the ink. Its candidates come with the likeliest first. */
    fun add(weight: Float, candidates: List<String>) {
        val seen = mutableSetOf<String>()
        candidates.forEachIndexed { rank, raw ->
            val text = raw.trim().replace(BLANKS, " ")
            if (text.isNotEmpty() && seen.add(text)) votes.merge(text, weight / (2.5f + rank), Float::plus)
        }
        firsts += seen.firstOrNull()
    }

    /** All readings with their scores, the best first. */
    fun scores(): Map<String, Float> {
        val top = votes.maxByOrNull { it.value }?.key ?: return emptyMap()
        val votes = LinkedHashMap(votes)
        for ((text, vote) in this.votes) for (word in vocabulary.lookAlikes(text)) votes.merge(word, LOOK_ALIKE * vote, Float::plus)
        val glued = splitNumbers(votes)
        // In a longer row the words tell a lot about each other. One or two need a closer look.
        val isShort = top.count { it == ' ' } < 2
        val letters = if (isShort) shapes else null
        val oddness = votes.keys.associateWithTo(HashMap(), vocabulary::oddness)
        val first = firsts.firstOrNull()
        if (first != null && firsts.all { it.equals(first, ignoreCase = true) }) {
            val joined = withoutASpace(first)
            for (text in votes.keys) if (text.lowercase() in joined) oddness.merge(text, vocabulary.oddness(first), ::maxOf)
        }
        return votes.mapValues { (text, vote) ->
            val odd = oddness.getValue(text) * if (isShort) ODD_WORD else ODD_WORD_IN_ROW
            vote - odd - noise(text) * 0.12f - (if (text in glued) GLUED else 0f) - (letters?.let { 0.25f * missingGaps(it, text) + if (isUnevenNumber(it, text)) 0.4f else 0f } ?: 0f)
        }.entries.sortedByDescending { it.value }.associate { it.key to it.value }
    }

    /** For each word of [best], what every single reading put first in its place. Null where they differ. */
    fun agreed(best: String): List<String?> {
        val count = best.count { it == ' ' } + 1
        val tokens = firsts.map { it?.split(' ') }
        return List(count) { i ->
            val words = tokens.map { if (it?.size == count) it[i] else null }
            words.firstOrNull()?.takeIf { first -> words.all { it.equals(first, ignoreCase = true) } }
        }
    }

    /**
     * Adds readings with a number that was taken for the end of the word before it, such as "Chapter 5" for "Chapters",
     * if it stands apart like a number. The "s" of "Chapters" is closer to the other letters, and no taller. Returns what that speaks against.
     */
    private fun splitNumbers(votes: MutableMap<String, Float>): Set<String> {
        val glued = mutableSetOf<String>()
        // Two numbers can be hidden, as in "see1 to9".
        val open = ArrayDeque(this.votes.map { (text, vote) -> text to vote })
        while (open.isNotEmpty()) {
            val (text, vote) = open.removeFirst()
            for (split in Numerals.splits(text, vocabulary::isKnown)) if (standsApart(text, vote, split)) {
                votes.merge(split.text, vote, Float::plus)
                glued += text
                if (open.size < 60) open += split.text to vote
            }
        }
        return glued
    }

    /** Whether the ink has something that looks like the number of [split]. */
    private fun standsApart(text: String, vote: Float, split: Numerals.Split): Boolean {
        val number = shapes.part(split.words, split.at) ?: return false
        val apart = minOf(number.gap, 0.8f) - 0.5f * minOf(number.innerGap, 0.5f) + minOf(number.rise, 0.6f)
        // Commas are low, and letters like "g" hang down.
        val isOther = split.kind != Numerals.Split.Kind.CERTAIN && split.kind != Numerals.Split.Kind.JOINED &&
            (number.shapes > split.words[split.at].length || number.isDotted || number.rise < 0.1f || number.drop > 0.45f)
        return !isOther && when (split.kind) {
            Numerals.Split.Kind.CERTAIN -> number.gap >= 0.1f
            // With a wider gap before the letter before it, both are the number: "11" and not "l1".
            Numerals.Split.Kind.BEHIND_HEADING -> number.lastGap <= maxOf(0.3f, 1.3f * number.gap) && (apart >= 0.45f || number.gap >= 0.1f && Numerals.isBar(number.ink))
            Numerals.Split.Kind.BEFORE_WORD -> number.gap >= 0.25f && (Numerals.isBar(number.ink) || !vocabulary.isKnown(text.split(' ')[split.at]))
            Numerals.Split.Kind.PLURAL -> apart >= 0.72f && number.gap >= number.innerGap + 0.1f
            Numerals.Split.Kind.POSSIBLE -> number.rise >= 0.25f && number.gap >= maxOf(0.36f, number.innerGap + 0.1f) && !isWordElsewhere(text, vote, split)
            Numerals.Split.Kind.JOINED -> true
        }
    }

    /** Whether a likelier reading has an ordinary word in the place of the one that would be split: "use" for "usl", which is no "us 1". */
    private fun isWordElsewhere(text: String, vote: Float, split: Numerals.Split): Boolean {
        val words = text.split(' ')
        val at = words.indices.firstOrNull { words[it] != split.words[it] } ?: return false
        return votes.any { (other, others) -> others >= vote && other.split(' ').let { it.size == words.size && it[at] != words[at] && it[at].all(Char::isLetter) && vocabulary.isKnown(it[at]) } }
    }

    /** Signs that hardly anyone writes in notes, and digits inside words. Both come from sloppy letters. */
    private fun noise(text: String): Float =
        text.count { it in "|_~`^{}[]\\<>§" } * 1.6f + text.split(' ').count { word ->
            word.length <= 7 && word.any { it.isLetter() } && word.any { it.isDigit() }
        } * 0.9f

    /** How many spaces have no gap to show for them. A narrow gap counts in part. */
    private fun missingGaps(letters: HandwritingSegmenter.Letters, text: String): Float {
        val words = text.split(' ')
        if (words.size < 2) return 0f
        return letters.gaps(words).sumOf { gap -> (if (gap == null) 0.4f else ((0.42f - gap) * 3.2f).coerceIn(0f, 1.5f)).toDouble() }.toFloat()
    }

    /**
     * A text that every reading put first, with two of its words written as one that nobody uses. Such a word is not
     * better than the two: "La Jolla" is no "LaJolla" only because that is one unknown word instead of two.
     */
    private fun withoutASpace(text: String): Set<String> {
        val words = text.lowercase().split(' ')
        return words.indices.drop(1).filter { vocabulary.oddness(words[it - 1] + words[it]) > Vocabulary.STRETCHED }
            .mapTo(HashSet()) { i -> (words.take(i - 1) + (words[i - 1] + words[i]) + words.drop(i + 1)).joinToString(" ") }
    }

    /** Digits are equally tall and stand on one line. "goo" can look like "900", but its "g" hangs below the line. */
    private fun isUnevenNumber(letters: HandwritingSegmenter.Letters, text: String): Boolean {
        val digits = text.filterNot { it == ' ' }
        val boxes = letters.boxes
        if (digits.length < 2 || digits.length != boxes.size || !digits.all { it.isDigit() }) return false
        val limit = 0.38f * boxes.maxOf { it.height }
        return boxes.maxOf { it.top } - boxes.minOf { it.top } > limit || boxes.maxOf { it.bottom } - boxes.minOf { it.bottom } > limit
    }

    companion object {
        private val BLANKS = Regex("\\s+")

        /** What an unknown word costs a reading. The best of all readings gets about 1.2, the second best 0.8. */
        private const val ODD_WORD = 0.6f
        private const val ODD_WORD_IN_ROW = 0.45f

        /** What a word costs that has a number at its end. */
        private const val GLUED = 0.3f

        /** How much of the votes for a word go to one that looks the same. */
        private const val LOOK_ALIKE = 0.9f

        /** From scores to chances. Both numbers were fitted to the words of 23 writers, so that 90% means right nine times out of ten. */
        private const val SHARPNESS = 0.15f
        private const val NONE_OF_THEM = 0.3f

        /** How likely each of these readings is right, from 0 to 1. They add up to less than 1, for it may be none of them. */
        fun chances(scores: Map<String, Float>): Map<String, Float> {
            fun weight(score: Float) = exp(score / SHARPNESS)
            // "Hey" and "hey." are the same word.
            val words = scores.entries.groupBy { (text, _) -> wordOf(text) }.mapValues { (_, same) -> weight(same.maxOf { it.value }) }
            val total = words.values.sum() + weight(NONE_OF_THEM)
            return scores.mapValues { (text, _) -> words.getValue(wordOf(text)) / total }
        }

        /**
         * The readings worth keeping for a word that was read as [text], with their chances: other words, and one other
         * way to spell the same. What is unlikely and no word at all hardly ever turns out to be right.
         */
        fun worthKeeping(text: String, chances: Map<String, Float>, isKnown: (String) -> Boolean): Map<String, Float> {
            val (same, others) = (chances.keys - text).partition { wordOf(it) == wordOf(text) }
            val likely = others.distinctBy(::wordOf).filter { chances.getValue(it) >= 0.02f || isKnown(it) }
            return (listOf(text) + likely + same.take(1)).take(MOST_READINGS).associateWith { chances[it] ?: 0f }
        }

        /** Only the letters and digits of a text. */
        fun wordOf(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { text }
    }
}
