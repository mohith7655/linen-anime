package com.noteflow.pad.engine

import android.content.Context
import com.noteflow.pad.R

/**
 * Common English words with school, office and tech terms, and casual ones with short forms and names.
 *
 * The recognizer often finds "togathan" and "together" about equally likely. This decides between such readings.
 * The only words it adds are those that look the same on paper.
 */
internal class Vocabulary(private val words: Set<String>) {
    /** How odd a reading looks: 0 when all of it is known, and about 1 for each word that is not. */
    fun oddness(text: String): Float = text.split(' ').sumOf { oddnessOfToken(it).toDouble() }.toFloat()

    private fun oddnessOfToken(token: String): Float {
        var odd = 0f
        for (part in token.replace('’', '\'').trim { !it.isLetterOrDigit() }.split('-', '/', '&', '.')) {
            if (part.none { it.isLetter() }) continue
            // "10am", "2nd", "v2"
            val letters = part.trim { it.isDigit() }
            odd += when {
                letters != part -> if (letters.length == 1 || letters in ORDINALS || isKnown(letters.lowercase())) 0f else 1f
                part.length == 1 -> if (part.lowercase() in "ai") 0f else if (part[0].isLowerCase()) 0.6f else 0.25f
                !isKnown(part.lowercase()) -> when {
                    isStretched(part.lowercase()) -> STRETCHED
                    // A capital often starts a name, and no list has them all.
                    else -> (if (part[0].isUpperCase()) 0.7f else 1f) + if (isTwoWords(part)) TWO_WORDS else 0f
                }
                // Capitals in the middle of a word are misread small letters.
                part.drop(1).any { it.isUpperCase() } && part.any { it.isLowerCase() } -> 0.7f
                else -> 0f
            }
        }
        return odd
    }

    /**
     * "yoo", "heyyy" and "sooo" are words with a letter drawn out, and "hahahaha" is a longer laugh.
     * People write them like that on purpose. Nobody draws out two letters of a word, or the first one.
     */
    private fun isStretched(word: String): Boolean {
        if (LAUGH.matches(word)) return true
        if (!word.all { it.isLetter() }) return false
        var from = 1
        while (from < word.length) {
            var to = from + 1
            while (to < word.length && word[to] == word[from]) to++
            val isOne = word[from] != word[0] || from > 1
            if (isOne && (1..minOf(to - from - 1, 2)).any { isKnown(word.removeRange(from + it, to)) }) return true
            from = to
        }
        return false
    }

    /**
     * Known words that look just like the unknown ones in [text]: "dude" for "clucle", "hello" for "he11o".
     * A number may be meant as it is.
     */
    fun lookAlikes(text: String): List<String> {
        val tokens = text.split(' ')
        return tokens.flatMapIndexed { i, token ->
            if (oddness(token) <= STRETCHED || token.none { it.isLetter() }) return@flatMapIndexed emptyList()
            val once = redrawn(token)
            (once + once.flatMapTo(HashSet(), ::redrawn) - token).filter { oddness(it) <= STRETCHED }
                .map { word -> tokens.mapIndexed { at, other -> if (at == i) word else other }.joinToString(" ") }
        }
    }

    /** The same shapes, with one of them taken for other letters. */
    private fun redrawn(word: String): Set<String> = LOOK_ALIKES.flatMapTo(HashSet()) { (seen, meant) ->
        word.indices.filter { word.startsWith(seen, it) }.map { word.replaceRange(it, it + seen.length, meant) }
    }

    /** "willbe", "keywest" and "LaJolla" are words that were written close together. */
    private fun isTwoWords(word: String): Boolean {
        if (!word.startsWith("Mc") && !word.startsWith("Mac") && word.zipWithNext().any { (a, b) -> a.isLowerCase() && b.isUpperCase() }) return true
        val text = word.lowercase()
        return text.length >= 6 && (2..text.length - 2).any { i -> isKnown(text.take(i)) && isKnown(text.drop(i)) }
    }

    fun isKnown(word: String): Boolean = word in words || word.length >= 4 && isInflected(word)

    private fun isInflected(word: String): Boolean {
        fun ends(suffix: String, shortest: Int = 2) = word.endsWith(suffix) && word.length - suffix.length >= shortest
        fun stem(suffix: String) = word.dropLast(suffix.length).let { s ->
            s in words || "${s}e" in words || s.length > 2 && s[s.length - 1] == s[s.length - 2] && s.dropLast(1) in words ||
                s.endsWith('i') && "${s.dropLast(1)}y" in words
        }
        return when {
            ends("'s") -> isKnown(word.dropLast(2))
            ends("s'") -> isKnown(word.dropLast(1))
            ends("s") && !word.endsWith("ss") && (word.dropLast(1) in words || word.length > 5 && isKnown(word.dropLast(1))) -> true
            ends("es") && stem("es") -> true
            ENDINGS.any { ends(it) && stem(it) } || NOUN_ENDINGS.any { ends(it, 3) && stem(it) } -> true
            ends("ly", 3) && (word.dropLast(1) + "e" in words) -> true
            word.length > 5 && word.startsWith("un") -> isKnown(word.drop(2))
            word.length > 6 && word.startsWith("re") -> isKnown(word.drop(2))
            else -> false
        }
    }

    companion object {
        /** Two words without the space cost more than one that is just unknown. */
        private const val TWO_WORDS = 0.8f

        /** Hardly odd at all. */
        const val STRETCHED = 0.2f

        /** What sloppy letters are taken for, and what they are. */
        private val LOOK_ALIKES = listOf(
            "cl" to "d", "ci" to "a", "co" to "w", "cu" to "w", "ii" to "u", "li" to "h",
            "0" to "o", "1" to "l", "1" to "i", "I" to "l", "|" to "l", "/" to "l", "5" to "s", "9" to "g", "6" to "b", "2" to "z",
        )

        private val LAUGH = Regex("(ha|he){2,}h?")
        private val ORDINALS = setOf("st", "nd", "rd", "th")
        private val ENDINGS = listOf("ing", "ed", "er", "est", "ers", "ly")
        private val NOUN_ENDINGS = listOf("ness", "ment", "less", "ful", "able")

        @Volatile private var shared: Vocabulary? = null

        fun load(context: Context): Vocabulary = shared ?: synchronized(this) {
            shared ?: Vocabulary(
                listOf(R.raw.english_words, R.raw.casual_words).flatMapTo(HashSet(20_000)) { id ->
                    context.resources.openRawResource(id).bufferedReader().use { wordsIn(it.readText()) }
                },
            ).also { shared = it }
        }

        /** The words of a list. Its headings start with "#". */
        fun wordsIn(list: String): List<String> =
            list.lines().filterNot { it.startsWith("#") }.flatMap { it.split(' ') }.filter { it.isNotBlank() }
    }
}
