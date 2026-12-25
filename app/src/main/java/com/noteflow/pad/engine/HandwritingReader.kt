package com.noteflow.pad.engine

import com.noteflow.pad.model.InkStroke
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Reads handwriting several times, each time tidied up in another way, and settles on what most readings agree on. */
internal class HandwritingReader(private val recognizer: InkRecognizer, private val vocabulary: Vocabulary) {
    /** Readings of the same ink with their scores, best first. */
    class Reading(val scores: Map<String, Float>, private val vote: ReadingVote) {
        val texts: List<String> = scores.keys.toList()
        val best: String? get() = texts.firstOrNull()

        /** The same readings with another one on top. */
        fun preferring(text: String) = Reading(mapOf(text to scores.values.first()) + (scores - text), vote)

        /** The words of the best reading, each with what other readings of the same length have in its place. */
        val words: List<Map<String, Float>> by lazy {
            val count = best?.split(' ')?.size ?: return@lazy emptyList()
            val slots = List(count) { linkedMapOf<String, Float>() }
            for ((text, score) in scores) {
                val tokens = text.split(' ')
                if (tokens.size == count) tokens.forEachIndexed { i, token -> slots[i].merge(token, score, ::maxOf) }
            }
            slots
        }

        /** What every way of reading put first in the place of each of the [words], or null where they do not agree. */
        val agreed: List<String?> by lazy { best?.let(vote::agreed).orEmpty() }
    }

    private enum class Pass(val weight: Float, val ruled: Boolean, val tidy: (InkLine) -> InkLine) {
        UPRIGHT(1f, false, { it.levelled().upright() }),
        NATURAL(0.7f, true, { it.levelled() }),
        STEADY(0.7f, false, { it.levelled().straightened().upright().smoothed().evenPaced() }),
        SMOOTH(0.5f, false, { it.smoothed() }),
    }

    /** True for ordinary words and names, also with a letter drawn out as in "yoo". */
    fun isKnown(text: String): Boolean = vocabulary.oddness(text) <= Vocabulary.STRETCHED

    /** Reads [ink] as it is on the page: one or more words after the text [before] it. */
    suspend fun read(ink: List<InkStroke>, before: String): Reading {
        val line = InkLine.of(ink)
        val vote = ReadingVote(vocabulary, ink)
        for (pass in Pass.entries) {
            currentCoroutineContext().ensureActive()
            vote.add(pass.weight, recognize(pass.tidy(line), before, pass.ruled))
        }
        return Reading(vote.scores(), vote)
    }

    /**
     * Reads a single word, and looks at the shapes of letters that are easily mixed up, such as "u" and "v" or "i" and "l".
     *
     * @param known what the word was read as in its row, with the scores of those readings.
     * @param xHeight height of the small letters around the word, if known.
     * @return readings with their scores, best first.
     */
    suspend fun readWord(ink: List<InkStroke>, before: String, xHeight: Float?, known: Map<String, Float> = emptyMap()): Map<String, Float> {
        val reading = read(ink, before)
        if (known.isEmpty()) return asWritten(ink, byShape(ink, reading.scores, xHeight), reading.agreed.singleOrNull())
        val scores = LinkedHashMap(known)
        val best = known.keys.first().lowercase()
        for ((text, score) in reading.scores) {
            // In a row, a word is hardly ever something completely different. Only single letters are worth a closer look.
            if (text !in known && WordTail.distance(text.lowercase(), best) > maxOf(1, best.length / 2)) continue
            scores[text] = (scores[text] ?: 0f) + score * WORD_SHARE
        }
        return byShape(ink, scores, xHeight).mapValues { it.value / (1f + WORD_SHARE) }
    }

    /** Ranks readings of one word by the shapes of its letters. */
    suspend fun byShape(ink: List<InkStroke>, scores: Map<String, Float>, xHeight: Float?): Map<String, Float> {
        val clusters = HandwritingDisambiguator.clusterIntoGlyphs(ink)
        val ranked = HandwritingDisambiguator.rescore(scores, clusters, externalXHeight = xHeight, isWord = ::isKnown)
        val top = ranked.keys.firstOrNull() ?: return emptyMap()
        if (clusters.size !in 2..3 || isKnown(top) || !HandwritingDisambiguator.isSuspectShortToken(top)) return ranked
        // Something like "vl" is rarely what was meant. Read its letters one by one.
        var combined = listOf("" to 0f)
        for (cluster in clusters) {
            val letters = linkedMapOf<String, Float>()
            recognize(InkLine.of(cluster.allStrokes), "", ruled = true).forEachIndexed { rank, raw ->
                val letter = raw.trim()
                if (letter.length == 1 && letter[0].isLetterOrDigit()) letters.merge(letter, 1f / (2f + rank), Float::plus)
            }
            if (letters.isEmpty()) return ranked
            val best = HandwritingDisambiguator.rerankCandidates(letters, listOf(cluster), externalXHeight = xHeight).take(3)
            combined = combined.flatMap { (start, score) -> best.map { start + it.lowercase() to score + (letters[it] ?: 0.1f) } }
                .sortedByDescending { it.second }.take(9)
        }
        val more = LinkedHashMap(scores)
        for ((word, score) in combined) {
            val text = if (top.all { it.isUpperCase() }) word.uppercase() else word
            more[text] = (more[text] ?: 0f) + score * 0.24f
        }
        return HandwritingDisambiguator.rescore(more, clusters, externalXHeight = xHeight, isWord = ::isKnown)
    }

    /**
     * Lets the letters speak, each read by itself. Whole words are read far better, but with a leaning towards common ones:
     * "yoo" would become "you", no matter how round its last letter is.
     *
     * @param agreed what every way of reading the word put first, if that was the same. It may have lost to a more common word.
     */
    suspend fun asWritten(ink: List<InkStroke>, scores: Map<String, Float>, agreed: String?): Map<String, Float> {
        val best = scores.keys.firstOrNull() ?: return scores
        val overruled = agreed?.takeIf { ReadingVote.wordOf(it) != ReadingVote.wordOf(best) }
        val outvoted = overruled?.takeIf { text -> text.count { it.isLetterOrDigit() } <= SHORT && best !in vocabulary.lookAlikes(text) }
        val settled = settleByLetters(ink, scores, outvoted)
        val word = settled.keys.first()
        if (overruled == null || ReadingVote.wordOf(word) == ReadingVote.wordOf(overruled)) return settled
        // Nothing that goes against every single reading is sure.
        val score = settled.getValue(word) - DOUBT
        return if (score > (settled[overruled] ?: 0f)) settled.with(overruled, score) else settled
    }

    private suspend fun settleByLetters(ink: List<InkStroke>, scores: Map<String, Float>, outvoted: String?): Map<String, Float> {
        val best = scores.keys.first()
        val top = scores.getValue(best)
        val clusters = HandwritingDisambiguator.clusterIntoGlyphs(ink)
        val openness = clusters.map { it.allStrokes.singleOrNull()?.let(HandwritingDisambiguator::openness) }
        val rivals = if (best.length == clusters.size) rivals(best, scores, openness) else emptyMap()
        if (outvoted == null && rivals.isEmpty()) return scores

        val letters = LetterFit(readLetters(ink, clusters), openness)
        if (outvoted != null && letters.of(outvoted) - letters.of(best) >= CLEARLY_BETTER) return scores.with(outvoted, top + 0.1f)
        val (rival, lead) = rivals.mapNotNull { (text, score) -> letters.gain(text, over = best)?.let { text to score - top + it } }.maxByOrNull { it.second } ?: return scores
        // When it is close, the word stays, but no longer for sure.
        val score = if (lead > CLEAR_LEAD) top + 0.1f else top - 0.05f + minOf(lead, 0f) / 3f
        return if (score > (scores[rival] ?: 0f)) scores.with(rival, score) else scores
    }

    /** Known words with as many letters as [best], as far as their letters could make up for a lower score. */
    private fun rivals(best: String, scores: Map<String, Float>, openness: List<Float?>): Map<String, Float> {
        // A word like "yoo" is sometimes not even among its own readings.
        val ringed = best.mapIndexed { i, letter -> if (letter == 'u' && LetterFit.closed(openness[i]) > 0f) 'o' else letter }.joinToString("")
        val all = if (ringed in scores) scores else scores + (ringed to scores.values.last())
        return all.filter { (text, score) ->
            text.length == best.length && ' ' !in text && isKnown(text) &&
                scores.getValue(best) - score < 2f * text.indices.count { !text[it].equals(best[it], ignoreCase = true) }
        }
    }

    private fun Map<String, Float>.with(text: String, score: Float): Map<String, Float> =
        (this + (text to score)).entries.sortedByDescending { it.value }.associate { it.key to it.value }

    /** Reads every letter by itself, as large as it is in its word and at the same height. */
    private suspend fun readLetters(ink: List<InkStroke>, clusters: List<HandwritingDisambiguator.GlyphCluster>): List<List<String>> {
        val word = InkLine.of(ink).levelled().upright().scaledTo(InkRecognizer.HEIGHT)
        return clusters.map { cluster ->
            currentCoroutineContext().ensureActive()
            val letter = InkLine(word.only(cluster.allStrokes.map { it.id }))
            recognizer.recognize(letter.centeredOn(letter.left, 0f), "", ruled = true)
        }
    }

    private suspend fun recognize(line: InkLine, before: String, ruled: Boolean): List<String> =
        if (line.strokes.isEmpty()) emptyList() else recognizer.recognize(line.scaledTo(InkRecognizer.HEIGHT), before, ruled)

    fun close() = recognizer.close()

    companion object {
        /** How much a word on its own counts, next to what it was read as in its row. */
        private const val WORD_SHARE = 0.5f

        /** How much better the letters have to fit one word than another. */
        private const val CLEARLY_BETTER = 0.15f

        /** With more letters than this, a word that is almost an ordinary one hardly ever is something else. */
        private const val SHORT = 3

        /** How far ahead a word has to be, with its letters taken into account. */
        private const val CLEAR_LEAD = 0.2f

        /** Two times out of three, a word is right although every reading said something else. */
        private const val DOUBT = 0.12f
    }
}
