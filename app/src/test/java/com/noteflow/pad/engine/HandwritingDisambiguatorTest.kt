package com.noteflow.pad.engine

import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Test

class HandwritingDisambiguatorTest {
    private fun poly(id: String, pts: List<Pair<Float, Float>>, tStart: Long = 1000L): InkStroke {
        return InkStroke(
            id = id,
            points = pts.mapIndexed { idx, (x, y) -> StrokePoint(x, y, 0.6f, tStart + idx * 12L) },
            createdAt = tStart,
        )
    }

    private fun clusterOf(body: InkStroke, dots: List<InkStroke> = emptyList()): HandwritingDisambiguator.GlyphCluster {
        return HandwritingDisambiguator.GlyphCluster(
            bodyStrokes = listOf(body),
            dotStrokes = dots,
            bodyBox = body.rawBounds(),
        )
    }

    @Test fun twoDigitNumbersAreNotPenalizedAgainstLetters() {
        val one = poly("one", listOf(100f to 100f, 100f to 160f))
        val zero = poly(
            "zero",
            listOf(130f to 100f, 160f to 100f, 165f to 130f, 160f to 160f, 130f to 160f, 125f to 130f, 130f to 100f),
        )
        val clusters = listOf(clusterOf(one), clusterOf(zero))
        val ranked10 = HandwritingDisambiguator.rerankCandidates(
            baseScores = mapOf("10" to 0.90f, "lo" to 0.86f, "io" to 0.88f),
            clusters = clusters,
        )
        assertEquals("10", ranked10.first())

        val secondOne = poly("one2", listOf(135f to 100f, 135f to 160f))
        val ranked11 = HandwritingDisambiguator.rerankCandidates(
            baseScores = mapOf("11" to 0.90f, "ii" to 0.84f),
            clusters = listOf(clusterOf(one), clusterOf(secondOne)),
        )
        assertEquals("11", ranked11.first())
    }

    @Test fun lettersThatSpellNothingAreANumberWhenEquallyTall() {
        val one = poly("one", listOf(100f to 100f, 100f to 160f))
        fun ring(top: Float) = poly("ring", listOf(130f to top, 160f to top, 160f to 160f, 130f to 160f, 130f to top))
        val scores = mapOf("lo" to 0.90f, "10" to 0.70f, "io" to 0.60f)
        fun best(scores: Map<String, Float>, top: Float) =
            HandwritingDisambiguator.rerankCandidates(scores, listOf(clusterOf(one), clusterOf(ring(top)))).first()

        assertEquals("10", best(scores, top = 100f))
        assertEquals("the o of a word is shorter than the l", "lo", best(scores, top = 128f))
        assertEquals("a real word stays a word", "so", best(mapOf("so" to 0.90f, "50" to 0.70f), top = 100f))
        assertEquals("only when it was read as a number, too", "lo", best(mapOf("lo" to 0.90f, "ko" to 0.70f), top = 100f))
    }

    @Test fun equalHeightVerticalStrokesDoNotTurnLlIntoIi() {
        val l1 = poly("l1", listOf(100f to 100f, 100f to 162f))
        val l2 = poly("l2", listOf(128f to 100f, 128f to 162f))
        val ranked = HandwritingDisambiguator.rerankCandidates(
            baseScores = mapOf("ll" to 0.90f, "ii" to 0.84f),
            clusters = listOf(clusterOf(l1), clusterOf(l2)),
        )
        assertEquals("ll", ranked.first())
    }

    @Test fun onlyWithoutAWordDoesATallStrokeHaveToBeAnL() {
        val v = clusterOf(poly("v", listOf(100f to 130f, 112f to 190f, 124f to 130f)))
        val tall = clusterOf(poly("tall", listOf(150f to 100f, 150f to 190f)))
        fun best(scores: Map<String, Float>, vararg words: String) =
            HandwritingDisambiguator.rescore(scores, listOf(v, tall), isWord = { it in words }).keys.first()

        val close = mapOf("vi" to 1.0f, "vl" to 0.4f, "v1" to 0.1f)
        assertEquals("vl", best(close))
        assertEquals("a version number says nothing about letters", "vl", best(close, "v1"))
        assertEquals("many people leave out the dot", "vi", best(close, "vi"))
        // A space between them makes no difference to the letters.
        assertEquals("v l", best(mapOf("v i" to 1.0f, "v l" to 0.4f)))
    }

    @Test fun dottedUiBeatsVlWithExternalXHeight() {
        val uStroke = poly(
            "u",
            listOf(
                100f to 118f, 102f to 140f, 108f to 156f, 120f to 160f, 132f to 156f,
                138f to 138f, 139f to 118f, 140f to 145f, 142f to 160f,
            ),
        )
        val iStem = poly("i", listOf(165f to 120f, 165f to 160f))
        val iDot = poly("dot", listOf(164f to 104f, 166f to 106f))
        val ranked = HandwritingDisambiguator.rerankCandidates(
            baseScores = mapOf("vl" to 0.94f, "ui" to 0.88f),
            clusters = listOf(clusterOf(uStroke), clusterOf(iStem, listOf(iDot))),
            externalXHeight = 40f,
        )
        assertEquals("ui", ranked.first())
    }
}
