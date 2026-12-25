package com.noteflow.pad.engine

/**
 * Compares words with the letters in some ink, each read by itself.
 *
 * Single letters are read far worse than words, but they do not lean towards words that are more common.
 *
 * @param letters what each group of strokes may be, from left to right, with the likeliest first.
 * @param openness how far open each group is, if it is a single stroke. See [HandwritingDisambiguator.openness].
 */
internal class LetterFit(letters: List<List<String>>, openness: List<Float?> = letters.map { null }) {
    private val letters = letters.zip(openness) { candidates, open ->
        val scores = mutableMapOf<String, Float>()
        candidates.forEachIndexed { rank, raw ->
            val text = raw.simple()
            if (text.isNotEmpty()) scores.putIfAbsent(text, 1f / (1f + 0.5f * rank))
        }
        // The more a ring is closed, the less it can be a "u".
        val closed = closed(open)
        if (closed > 0f) scores["u"] = (scores["u"] ?: 0f) * (1f - closed) - closed
        scores
    }

    /** How well [text] fits, from 0 to 1. */
    fun of(text: String): Float {
        val word = text.simple()
        if (word.isEmpty() || letters.isEmpty()) return 0f
        // The best way to share out what is left of the word among the groups that are left.
        var rest = FloatArray(word.length + 1) { if (it == word.length) 0f else IMPOSSIBLE }
        for (scores in letters.asReversed()) {
            val next = rest
            rest = FloatArray(word.length + 1) { from ->
                // A group may be no letter at all, or more than one.
                (from + 1..word.length).fold(next[from]) { best, to ->
                    maxOf(best, (scores[word.substring(from, to)] ?: 0f) * (to - from) + next[to])
                }
            }
        }
        return maxOf(rest[0], 0f) / word.length
    }

    /**
     * How much better the letters fit [text] than the word [over], from -1 to 1 for each letter in which they differ.
     * Null if one of them has another number of letters than there are groups, or [text] has a letter that nothing here looks like.
     */
    fun gain(text: String, over: String): Float? {
        val new = text.simple()
        val old = over.simple()
        if (new.length != letters.size || old.length != letters.size) return null
        fun fit(at: Int, letter: Char) = letters[at][letter.toString()] ?: 0f
        if (new.indices.any { fit(it, new[it]) < POSSIBLE }) return null
        return new.indices.filter { new[it] != old[it] }.map { fit(it, new[it]) - fit(it, old[it]) }.sum()
    }

    companion object {
        private const val IMPOSSIBLE = -9f

        /** Among the first five things that a group may be. */
        private const val POSSIBLE = 0.3f

        /** Nine out of ten people's "o"s are less open than 0.3, and hardly any "u" is. */
        private const val RING = 0.25f
        private const val BOWL = 0.42f

        /** From 0 for a shape that is open like a "u" to 1 for a ring. */
        fun closed(openness: Float?): Float = if (openness == null) 0f else ((BOWL - openness) / (BOWL - RING)).coerceIn(0f, 1f)

        /** By itself, a "0" looks like an "o", and a "1" like an "l". */
        private val SAME_SHAPE = mapOf(
            '0' to 'o', '|' to 'l', '1' to 'l', '/' to 'l', '\\' to 'l', '!' to 'l', '5' to 's', '$' to 's',
            '2' to 'z', '9' to 'g', '6' to 'b', '(' to 'c',
        )

        /** Large and small letters count the same, except that an "I" is a plain bar and says nothing about an "i" with its dot. */
        private fun String.simple(): String =
            map { SAME_SHAPE[it] ?: it }.filter { it.isLetterOrDigit() }.joinToString("") { if (it == 'I') "I" else it.lowercase() }
    }
}
