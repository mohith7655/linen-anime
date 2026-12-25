package com.noteflow.pad.engine

import com.noteflow.pad.engine.TextSizing.NewRow
import com.noteflow.pad.engine.TextSizing.Used
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSizingTest {
    private fun settled(vararg rows: Pair<Float?, Int>, used: List<Used> = emptyList(), follows: Float? = null) =
        TextSizing.settle(rows.map { (written, letters) -> NewRow(written, letters, follows) }, used)

    private fun settle(vararg rows: Pair<Float?, Int>, used: List<Used> = emptyList()) = settled(*rows, used = used).rows

    @Test fun rowsOfAnOrdinaryHandGetOneSize() {
        val sizes = settle(52f to 20, 46f to 10, 43f to 4, 57f to 12)
        assertEquals(1, sizes.distinct().size)
        assertTrue("${sizes.first()}", sizes.first()!! in 48f..54f)
    }

    @Test fun aTitleAndSmallPrintKeepTheirSizes() {
        val sizes = settle(110f to 9, 42f to 20, 38f to 18, 46f to 3)
        assertEquals(110f, sizes[0]!!, 0f)
        assertEquals(1, sizes.drop(1).distinct().size)
        assertTrue("${sizes[1]}", sizes[1]!! in 38f..42f)
    }

    @Test fun textIsAsLargeAsItWasWritten() {
        // One word after another, all of them next to the first one
        val first = listOf(Used(size = 88f, written = 88f, letters = 5, fresh = true))
        for (size in listOf(24f, 36f, 52f, 64f, 120f, 180f)) {
            val word = settled(size to 5, used = first)
            assertEquals("written $size", listOf(size), word.rows)
            assertEquals("the other word stays", emptyMap<Float, Float>(), word.changed)
        }
    }

    @Test fun onlyWhatIsTallerAndWiderIsLarger() {
        val used = listOf(Used(size = 60f, written = 60f, letters = 30))
        fun next(size: Float, tall: Float) = TextSizing.settle(listOf(NewRow(size, 12, tall = tall)), used).rows.single()
        assertEquals("wide letters of the same height", 60f, next(size = 78f, tall = 61f))
        assertEquals("rather tall letters of the same width", 60f, next(size = 71f, tall = 84f))
        assertEquals("much taller letters", 78f, next(size = 78f, tall = 100f))
        assertEquals("larger letters", 78f, next(size = 78f, tall = 80f))
        assertEquals("smaller letters", 46f, next(size = 46f, tall = 44f))
        assertEquals("narrow letters of the same height", 60f, next(size = 46f, tall = 58f))
        assertEquals("very narrow letters of the same height", 40f, next(size = 40f, tall = 58f))
    }

    @Test fun aLineCountsAsAWhole() {
        // Its first word had taken the size of the text above, but with the second one the line is clearly larger.
        val above = listOf(Used(size = 60f, written = 60f, letters = 30))
        fun line(written: Float, now: Float, used: List<Used> = above) = TextSizing.settle(listOf(NewRow(written, 11, now = now)), used).rows.single()
        assertEquals(88f, line(written = 88f, now = 60f))
        assertEquals("the first word was only written large by chance", 60f, line(written = 66f, now = 80f))
        assertEquals("nearly as large as before", 60f, line(written = 56f, now = 60f, used = emptyList()))
        assertEquals("the first word was an odd one", 48f, line(written = 48f, now = 60f, used = emptyList()))
    }

    @Test fun laterTextTakesTheSizeOnThePage() {
        val used = listOf(Used(size = 40f, written = 40f, letters = 30))
        assertEquals(listOf(40f), settle(48f to 20, used = used))
        assertEquals("clearly larger", listOf(52f), settle(52f to 20, used = used))
        assertEquals("clearly smaller", listOf(30f), settle(30f to 20, used = used))
        assertEquals("a short word says less than a row", listOf(40f), settle(30f to 3, used = used))
        assertEquals("nearest of the sizes in use", listOf(70f), settle(64f to 20, used = listOf(Used(44f, 44f, 30), Used(70f, 70f, 5))))
        assertEquals("most text of this writing", listOf(44f), settle(43f to 20, used = listOf(Used(36f, 44f, 26), Used(44f, 45f, 90))))
        assertEquals("text that came out too large counts as it is", listOf(44f), settle(44f to 20, used = listOf(Used(70f, 48f, 30))))
    }

    @Test fun anOddFirstWordChangesWithTheNextOnes() {
        fun first(fresh: Boolean) = listOf(Used(size = 52f, written = 52f, letters = 3, fresh = fresh))
        val soon = settled(38f to 20, 40f to 20, used = first(fresh = true))
        assertEquals(listOf(40f, 40f), soon.rows)
        assertEquals(mapOf(52f to 40f), soon.changed)
        val later = settled(38f to 20, 40f to 20, used = first(fresh = false))
        assertEquals(listOf(40f, 40f), later.rows)
        assertEquals("text that has been there for longer stays as it is", emptyMap<Float, Float>(), later.changed)
        val finished = TextSizing.settle(
            listOf(NewRow(null, 0, follows = 60f, finishes = true)), listOf(Used(size = 60f, written = 40f, letters = 7, fresh = true)),
        )
        assertEquals("the rest of the word showed its size", mapOf(60f to 40f), finished.changed)
    }

    @Test fun textStaysAsItIsWhenAnotherWordIsWrittenNearby() {
        val first = Used(size = 112f, written = 113f, letters = 4, fresh = true).elsewhere()
        val large = Used(size = 154f, written = 164f, letters = 4, fresh = true).elsewhere()
        val nearby = Used(size = 112f, written = 150f, letters = 8, fresh = true)
        val word = settled(118f to 6, used = listOf(nearby, first, large))
        assertEquals("the word takes the size of the first text", listOf(112f), word.rows)
        assertEquals("the text next to it stays", emptyMap<Float, Float>(), word.changed)
        val more = settled(160f to 6, used = listOf(nearby, first), follows = 112f)
        assertEquals("more of the same text shows that it was larger", listOf(112f), more.changed.keys.toList())
        assertEquals(more.changed.values.toList(), more.rows)
    }

    @Test fun aRowKeepsItsSize() {
        val used = listOf(Used(40f, 40f, 30), Used(90f, 90f, 30))
        assertEquals(listOf(90f), settled(60f to 3, used = used, follows = 90f).rows)
        assertEquals("small print next to a title", listOf(30f), settled(30f to 12, used = listOf(Used(90f, 90f, 8)), follows = 90f).rows)
    }

    @Test fun tallLettersOnNarrowLinesGetSmallerText() {
        fun rows(vararg rooms: Float?) = rooms.map { NewRow(80f, 20, room = it) }
        assertEquals("nearly as tall as the lines are apart", List(3) { 80f }, TextSizing.settle(rows(null, 68f, 72f), emptyList()).rows)
        assertEquals(List(3) { 60f }, TextSizing.settle(rows(null, 50f, 54f), emptyList()).rows)
        assertEquals("one narrow line", List(5) { 80f }, TextSizing.settle(rows(null, 90f, 40f, 95f, 100f), emptyList()).rows)
        assertEquals("never tiny", List(2) { 48f }, TextSizing.settle(rows(null, 10f), emptyList()).rows)
        val fresh = listOf(Used(size = 80f, written = 80f, letters = 30, fresh = true))
        assertEquals("the text above gets smaller too", mapOf(80f to 54f), TextSizing.settle(rows(45f), fresh).changed)
        assertEquals("the new row can move down instead", listOf(80f), TextSizing.settle(rows(60f), fresh).rows)
        assertEquals("rows cannot move on ruled paper", mapOf(80f to 72f), TextSizing.settle(rows(60f), fresh, rule = 60f).changed)
        assertEquals("rows on every rule or every other one", List(3) { 72f }, TextSizing.settle(rows(60f, 88f, 100f), emptyList(), rule = 60f).rows)
        assertEquals("every other rule", List(3) { 80f }, TextSizing.settle(rows(140f, 130f, 150f), emptyList(), rule = 70f).rows)
        assertEquals("closer together than the rules", List(3) { 48f }, TextSizing.settle(rows(null, 40f, 40f), emptyList(), rule = 70f).rows)
    }

    @Test fun aSizeThatWasSetByHandStays() {
        fun chosen(lines: Int) = settled(44f to 9, 41f to 30, used = listOf(Used(size = 60f, written = 40f, letters = 8, chosen = true, fresh = true, lines = lines)))
        assertEquals("text goes on in its size", listOf(60f, 60f), chosen(lines = 2).rows)
        assertEquals("a title does not enlarge the text below", listOf(42f, 42f), chosen(lines = 1).rows)
        for (lines in 1..2) assertEquals(emptyMap<Float, Float>(), chosen(lines).changed)
    }

    @Test fun textElsewhereOnThePageOnlyCountsWhenItIsAsLarge() {
        val title = Used(size = 80f, written = 80f, letters = 12)
        assertEquals("the same writing", listOf(80f), settle(64f to 5, used = listOf(title)))
        assertEquals("another place", listOf(64f), settle(64f to 5, used = listOf(title.elsewhere())))
        assertEquals("nearly the same size", listOf(80f), settle(76f to 5, used = listOf(title.elsewhere())))
    }

    @Test fun textOnlyGrowsAsFarAsTheNextWordLetsIt() {
        fun word(widest: Float) = listOf(Used(size = 50f, written = 50f, letters = 3, fresh = true, widest = widest))
        fun next(widest: Float) = TextSizing.settle(listOf(NewRow(67f, 9)), word(widest)).changed
        assertTrue("${next(TextSizing.MAX)}", next(TextSizing.MAX).getValue(50f) >= 58f)
        assertEquals("a word stands right behind it", emptyMap<Float, Float>(), next(50f))
    }

    @Test fun sizesDoNotJumpFromRowToRow() {
        fun page(size: Float, vararg rooms: Float) = listOf(Used(size, written = 90f, letters = 24, fresh = true, lines = rooms.size + 1, rooms = rooms.toList()))
        fun next(used: List<Used>, room: Float) = TextSizing.settle(listOf(NewRow(90f, 6, room = room)), used)
        assertEquals("a wide gap below narrow rows", emptyMap<Float, Float>(), next(page(72f, 60f, 62f), 140f).changed)
        assertEquals("a narrow row below wide ones", emptyMap<Float, Float>(), next(page(90f, 90f, 100f), 50f).changed)
        assertEquals("most rows are narrow", mapOf(90f to 72f), next(page(90f, 60f, 60f), 90f).changed)
        assertEquals("text grows when its rows have space", mapOf(60f to 90f), next(page(60f, 100f, 90f), 140f).changed)
        assertEquals("one of its rows has none", emptyMap<Float, Float>(), next(page(60f, 100f, 50f), 140f).changed)
    }

    @Test fun anEmptyPageTakesTheWrittenSizeWithinLimits() {
        assertEquals(listOf(44f), settle(43.4f to 9))
        assertEquals(listOf(TextSizing.MIN), settle(9f to 9))
        assertEquals(listOf(TextSizing.MAX), settle(900f to 9))
        assertNull("only punctuation", settle(null to 0).single())
        assertEquals("huge text in another font", listOf(TextSizing.MAX), settle(380f to 9, used = listOf(Used(size = 400f, written = 400f, letters = 9))))
    }

    @Test fun theLookOfInkIsHowItsLinesAreSpreadOut() {
        val stem = listOf(InkLine.Point(10f, 0f, 0L), InkLine.Point(10f, 100f, 10L))
        val look = TextSizing.Look.of(listOf(stem))!!
        assertEquals(50f, look.middle, 0.01f)
        assertEquals(28.87f, look.spread, 0.01f)
        assertEquals(0f, look.width, 0f)
        val split = listOf(stem.first(), InkLine.Point(10f, 30f, 3L), stem.last())
        assertEquals("however many points a line has", look.spread, TextSizing.Look.of(listOf(split))!!.spread, 0.01f)
        assertNull("a dot", TextSizing.Look.of(listOf(listOf(stem.first()))))
    }
}
