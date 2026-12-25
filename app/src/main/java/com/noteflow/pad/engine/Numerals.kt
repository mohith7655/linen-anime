package com.noteflow.pad.engine

import com.noteflow.pad.model.InkStroke
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Tells numbers from the letters that look like them.
 *
 * A "1" is often a plain bar, just like "l" and "I", and the reader leans towards words: it takes "Chapter 5" for "Chapters"
 * and "Lesson 9" for "Lesson g". Only the place where something stands, and how tall it is, can settle that.
 */
internal object Numerals {
    /** Words that people number, as in "Chapter 1". */
    private val HEADINGS = setOf(
        "chapter", "chap", "ch", "unit", "part", "section", "sec", "lesson", "page", "pg", "day", "week", "step", "module", "topic",
        "question", "ques", "exercise", "example", "figure", "fig", "table", "volume", "vol", "class", "grade", "level", "phase",
        "round", "room", "test", "quiz", "lecture", "lec", "assignment", "problem", "scene", "version", "task", "semester", "sem",
        "experiment", "activity", "session", "paragraph", "stage", "season", "episode", "slide", "sheet", "appendix",
    )

    /** What often follows the word "I". */
    private val AFTER_I = setOf(
        "am", "have", "had", "was", "will", "would", "can", "can't", "cannot", "could", "couldn't", "should", "shall", "may", "might", "must",
        "do", "don't", "did", "didn't", "think", "thought", "know", "knew", "want", "wanted", "wanna", "need", "needed", "like", "liked", "love",
        "loved", "hate", "see", "saw", "go", "went", "got", "gotta", "get", "feel", "felt", "said", "say", "just", "also", "really", "never",
        "always", "only", "still", "already", "hope", "wish", "guess", "mean", "meant", "made", "make", "took", "take", "found", "find",
        "believe", "remember", "forgot", "understand", "agree", "won't", "wouldn't", "shouldn't", "haven't", "hadn't", "wasn't", "bought",
        "wrote", "write", "learned", "learnt", "study", "studied", "work", "worked", "live", "lived", "eat", "ate", "used", "use", "call",
        "called", "ask", "asked", "told", "tell", "keep", "kept", "left", "came", "come", "look", "looked", "tried", "try", "started",
        "finished", "missed", "met", "enjoy", "enjoyed", "ran", "run", "sat", "sit", "read", "slept", "sleep", "stood", "stand", "spoke", "speak",
        "spent", "spend", "paid", "pay", "lost", "lose", "won", "win", "sent", "send", "gave", "give", "brought", "bring", "held", "hold", "heard",
        "hear", "put", "set", "let", "fell", "fall", "grew", "drew", "draw", "drove", "drive", "drank", "drink", "rode", "ride", "broke", "chose",
        "choose", "play", "watch", "help", "care", "check", "talk", "walk", "wait", "start", "stop", "wear", "wore", "visit", "promise", "prefer",
        "suppose", "doubt", "swear", "teach", "taught", "learn", "listen", "follow", "seem", "miss", "even", "often", "usually", "sometimes",
        "actually", "finally", "now", "not", "dont", "cant", "wont", "didnt", "ain't", "too",
    )

    /** Words that join two sentences, so that "I" may come next, or that end in "I", as in "you and I". */
    private val BEFORE_I = setOf("and", "that", "when", "if", "so", "but", "because", "while", "as", "what", "how", "where", "than", "then", "why", "am", "do", "can", "should", "will")

    /** Words that come behind a number, but not behind "I". */
    private val AFTER_NUMBER = setOf("to", "or", "of", "by", "more", "less", "is", "hour", "hours", "day", "days", "week", "month", "year", "minute", "time", "x")

    /** Words between two numbers. */
    private val BETWEEN = setOf("to", "of", "or", "and", "by", "x", "-", "+", "=")

    /** Units that belong right behind their number. */
    private val UNITS = setOf("am", "pm", "st", "nd", "rd", "th", "kg", "km", "cm", "mm", "ml", "gb", "mb", "kb", "tb", "hr", "hrs", "min", "mins", "sec", "secs", "px", "dp", "pt", "ft", "in", "lb", "lbs", "oz", "kw", "hz", "ms")

    /** Signs that a bar is taken for. */
    private const val BARS = "1lIi|/\\!,.'’`)(-"

    /** What the "1" of "Q1" is taken for. "Al" and "Hi" are words. */
    private const val FOR_ONE = "I'’|/!"

    private val DIGITS = mapOf(
        'l' to '1', 'I' to '1', 'i' to '1', '|' to '1', '/' to '1', '\\' to '1', '!' to '1', ',' to '1', '\'' to '1', '’' to '1', '.' to '1', 'z' to '2', 'Z' to '2',
        's' to '5', 'S' to '5', 'b' to '6', 'g' to '9', 'q' to '9', 'o' to '0', 'O' to '0', 'D' to '0', '?' to '7', '>' to '7',
    )

    /** Where a word stands. */
    enum class Place {
        /** Behind a word like "Chapter", where a number comes. */
        NUMBERED,

        /** Before a word like "of", or in "1 to 9", where a number is likely. */
        COUNTED,

        /** With nothing before or after it. */
        ALONE,

        /** Before a word that people use with "I", or behind "you and". */
        SPEAKER,

        /** Before any other word. That is "1 apple" more often than "I". */
        BEFORE_THING,
        AMONG_WORDS,
    }

    fun isHeading(word: String): Boolean = word.trim { !it.isLetterOrDigit() }.lowercase() in HEADINGS

    /** @param before the row up to the word in question, and [next] the word behind it. */
    fun placeOf(before: String, next: String?): Place {
        val words = before.split(' ').filter { it.isNotBlank() }
        val last = words.lastOrNull()
        return when {
            last == null && next == null -> Place.ALONE
            // "Day 1 was great", but "the part I liked".
            last != null && isHeading(last) && (next == null || words.size == 1) -> Place.NUMBERED
            next != null && next.lowercase().replace('’', '\'').let { it in AFTER_I || it.length > 4 && it.endsWith("ed") } -> Place.SPEAKER
            next?.lowercase() in AFTER_NUMBER || last?.lowercase() in BETWEEN && words.getOrNull(words.size - 2)?.all { it.isDigit() } == true -> Place.COUNTED
            last?.lowercase() in BEFORE_I -> Place.SPEAKER
            next != null && next.length > 1 -> Place.BEFORE_THING
            else -> Place.AMONG_WORDS
        }
    }

    /** The number that [text] looks like, or null if it has a letter that looks like no digit. */
    fun digitsFor(text: String): String? =
        if (text.isEmpty()) null else text.map { if (it.isDigit()) it else DIGITS[it] ?: return null }.joinToString("")

    /** Whether a "1" can follow this letter, as in "Q1". But "SI" is more likely "51", "EI" is "El" as in "El Camino", and "UI", "VI" and "XI" stay. */
    private fun isLabel(letter: Char, isKnown: (String) -> Boolean) =
        letter.isLetter() && letter !in DIGITS && letter !in "EeUuVvXx" && !isKnown(letter + "l")

    /** Whether this ink is one plain bar: a "1", an "I" or an "l", and nothing else. */
    fun isBar(ink: List<InkStroke>): Boolean {
        val points = ink.singleOrNull()?.points ?: return false
        if (points.size < 2) return false
        val dx = points.last().x - points.first().x
        val dy = points.last().y - points.first().y
        val length = hypot(dx, dy)
        if (length < 8f || abs(dx) > 0.65f * abs(dy)) return false
        // The hand may tremble and bend a little, but it does not turn back.
        val furthest = points.maxOf { abs((it.x - points.first().x) * dy - (it.y - points.first().y) * dx) / length }
        val way = points.zipWithNext().sumOf { (a, b) -> hypot(b.x - a.x, b.y - a.y).toDouble() }
        return furthest <= 0.09f * length && way <= 1.2f * length
    }

    /**
     * A reading with a number that was taken for a part of the word next to it.
     *
     * @param words its words, of which the one [at] this place is the number.
     */
    class Split(val text: String, val at: Int, val kind: Kind, val words: List<String> = text.split(' ')) {
        enum class Kind {
            /** Digits next to letters. */
            CERTAIN,

            /** Something like "Chapter/", which is no word, but can be "Chapter 1". */
            BEHIND_HEADING,

            /** Something like "Lintro" or "land" behind a heading, which can be "1 intro" and "1 and". */
            BEFORE_WORD,

            /** Something like "Chapters", which is a word, but can also be "Chapter 5". */
            PLURAL,

            /** A word that nobody uses, and that is one without its first or last letter. */
            POSSIBLE,

            /** A letter and a digit without a space, as in "Q1". */
            JOINED,
        }
    }

    /**
     * What [text] says when one of its words is a word and a number. "Chapter5", "2of5" and "buy6" are certain to have one.
     * "Chapters" and "Chapter/" may have one, and only the ink can tell.
     */
    fun splits(text: String, isKnown: (String) -> Boolean): List<Split> {
        val tokens = text.split(' ')
        return tokens.flatMapIndexed { i, token ->
            fun with(vararg parts: String) = (tokens.take(i) + parts + tokens.drop(i + 1)).joinToString(" ")
            val found = mutableListOf<Split>()
            val parts = PARTS.findAll(token).map { it.value }.toList()
            if (parts.size in 2..3 && parts.joinToString("") == token && parts.all { it[0].isDigit() || it.length >= 2 && it.lowercase() !in UNITS && isKnown(it.lowercase()) })
                found += Split(with(*parts.toTypedArray()), i + 1, Split.Kind.CERTAIN)
            // "Q1" is often taken for "Q'".
            else if (token.length == 2 && token[1] in FOR_ONE && isLabel(token[0], isKnown)) {
                found += Split(with(token.take(1) + "1"), i + 1, Split.Kind.JOINED, tokens.take(i) + token.take(1) + "1" + tokens.drop(i + 1))
            } else {
                // The number may be hidden in the last one or two letters, or in the first one of a word that nobody uses.
                for (n in 1..2) {
                    val word = token.dropLast(n)
                    if (word.length < 2 || !word.last().isLetter() || !isHeading(word) && (n > 1 || isKnown(token.lowercase()) || !isKnown(word.lowercase()))) continue
                    // A comma behind any other word is just that, an "i" may still get its dot, and "mooo" is drawn out on purpose.
                    if (!isHeading(word) && (token.last() !in "/|" && !token.last().isLetter() || token.last() == 'i' || !word.all { it.isLetter() } || token.last() == word.last())) continue
                    digitsFor(token.takeLast(n))?.let { found += Split(with(word, it), i + 1, if (!isHeading(word)) Split.Kind.POSSIBLE else if (token.last() in "szSZ") Split.Kind.PLURAL else Split.Kind.BEHIND_HEADING) }
                }
                val word = token.drop(1)
                if (i == 1 && isHeading(tokens[0]) && token[0] in "lLI|/" && word.length >= 2 && word.all { it.isLowerCase() } && (isKnown(word) || !isKnown(token)))
                    found += Split(with("1", word), i, Split.Kind.BEFORE_WORD)
                // "6 of", but not "6 um".
                else if (token[0] in "bl|/" && (word.length >= 3 || word in BETWEEN) && word.all { it.isLowerCase() } && word !in UNITS && isKnown(word) && !isKnown(token))
                    digitsFor(token.take(1))?.let { found += Split(with(it, word), i, Split.Kind.POSSIBLE) }
            }
            found
        }
    }

    /**
     * What the ink of a word looks like.
     *
     * @param isEven whether all of its letters are equally tall and stand on one line, as digits do.
     * @param isSmall whether it is no taller than the small letters around it.
     * @param hasDot whether there is a dot above one of its letters.
     */
    class Look(val strokes: Int, val isEven: Boolean, val isSmall: Boolean, val hasDot: Boolean)

    /** Settles whether a word is a number. It comes with its readings, the best first. */
    fun settle(scores: Map<String, Float>, ink: List<InkStroke>, place: Place, look: Look, isKnown: (String) -> Boolean): Map<String, Float> {
        val top = scores.keys.firstOrNull() ?: return scores
        val best = scores.getValue(top)
        if (isBar(ink)) return bar(scores, best, place)
        val better = numberFor(top, scores, place, look, isKnown) ?: wordFor(top, scores, isKnown) ?: return scores
        return (scores + mapOf(better to best, top to best - LEAD)).sorted()
    }

    /** The number that was taken for [top], or null if that is right. */
    private fun numberFor(top: String, scores: Map<String, Float>, place: Place, look: Look, isKnown: (String) -> Boolean): String? {
        fun String.isNear(reach: Float) = scores[this]?.let { it >= scores.getValue(top) - reach } ?: false
        // "Q1" looks like "QI", but "AI" is a word.
        val numbered = top.take(1) + "1"
        if (top.length == 2 && top[0].isUpperCase() && top[1] in FOR_ONE && !isKnown(top) && isLabel(top[0], isKnown) && numbered.isNear(WIDE)) return numbered
        // An "i" with its dot is no "1".
        if (look.hasDot && top.any { it in "ij" }) return null
        val digits = digitsFor(top)?.takeIf { it != top } ?: return null
        val isNumber = when {
            top.length == 1 -> when (place) {
                // There is a "Section D" and a "part b", but no "Chapter s".
                Place.NUMBERED -> top != "D" && (top != "b" && !top[0].isUpperCase() || digits.isNear(if (top in "bI") EQUAL else WIDE))
                Place.COUNTED -> digits.isNear(WIDE)
                // By itself it can be anything. But only a "5" has a bar of its own at the top.
                Place.ALONE -> digits.isNear(if (top in "Ss" && look.strokes == 2) WIDE else EQUAL)
                else -> false
            }
            // Nobody ends a number with a slash. Behind a heading, two of them are "11".
            top.endsWith('/') && top.dropLast(1).all { it.isDigit() || it == '/' && place == Place.NUMBERED } -> true
            top.all { it.isDigit() || it == '/' } -> look.isEven && top.count { it == '/' } == 1 && digits.isNear(CLOSE)
            // In "So" and "go" one letter is smaller or hangs lower than the other, while the digits of "50" and "90" are alike.
            top.any { it.isLowerCase() } && top.all { it.isLetter() } && isKnown(top) ->
                look.isEven && digits.isNear(WIDE) && (isUneven(top) || place == Place.NUMBERED && !look.isSmall)
            // Roman numbers have their bars at the top and at the bottom, and the reader is sure of them.
            place == Place.NUMBERED -> top.none { it.isUpperCase() } || digits.isNear(WIDE)
            // "ooo" is something people say.
            else -> look.isEven && digits.isNear(WIDE) && top.any { it !in "oO" }
        }
        return digits.takeIf { isNumber }
    }

    /** The word that was taken for something like "0r", or null if there is none. */
    private fun wordFor(top: String, scores: Map<String, Float>, isKnown: (String) -> Boolean): String? {
        if (top.length < 2 || top[0] != '0' || !top.drop(1).all { it.isLowerCase() }) return null
        return scores.keys.firstOrNull { it.all(Char::isLetter) && isKnown(it) }?.takeIf { scores.getValue(it) >= scores.getValue(top) - WIDE }
    }

    /** Whether some letters of a word are taller than others, or hang below the line. */
    private fun isUneven(word: String): Boolean = word.map { if (it in "gjpqy") 0 else if (it in "aceimnorsuvwxz") 1 else 2 }.distinct().size > 1

    /** A plain bar is a "1" or an "I". No word is just an "l", and an "i" has a dot. */
    private fun bar(scores: Map<String, Float>, best: Float, place: Place): Map<String, Float> {
        val others = scores.filterKeys { it.length != 1 || it[0] !in BARS }.mapValues { minOf(it.value, best - LEAD) }
        val lead = when (place) {
            Place.NUMBERED, Place.COUNTED, Place.ALONE -> LEAD
            Place.SPEAKER -> -LEAD
            Place.BEFORE_THING -> ((scores["1"] ?: 0f) - (scores["I"] ?: 0f) + 2f * LEAD).coerceIn(-LEAD, LEAD)
            Place.AMONG_WORDS -> ((scores["1"] ?: 0f) - (scores["I"] ?: 0f) + LEAD).coerceIn(-LEAD, LEAD)
        }
        return (mapOf("1" to best + minOf(lead, 0f), "I" to best - maxOf(lead, 0f)) + others).sorted()
    }

    private fun Map<String, Float>.sorted(): Map<String, Float> = entries.sortedByDescending { it.value }.associate { it.key to it.value }

    private val PARTS = Regex("[A-Za-z]+|[0-9]+")

    /** How far ahead the likelier reading is. */
    private const val LEAD = 0.28f

    /** How much lower the score of a number may be to be taken seriously. */
    private const val EQUAL = 0.08f
    private const val CLOSE = 0.2f
    private const val WIDE = 0.4f
}
