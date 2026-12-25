package com.noteflow.pad.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TextSizeChoiceTest {
    @Test fun aSizeIsKeptAsANumber() {
        val size = TextSizeChoice(38.5f)
        assertEquals(size, TextSizeChoice.fromId(size.id))
        assertEquals(TextSizeChoice.MATCH, TextSizeChoice.fromId(TextSizeChoice.MATCH.id))
    }

    @Test fun earlierSizesStillWork() {
        val sizes = listOf("small", "medium", "large").map { TextSizeChoice.fromId(it).capHeight!! }
        assertEquals(sizes.sorted().distinct(), sizes)
        assertEquals(TextSizeChoice.ORDINARY, sizes[1], 0f)
    }

    @Test fun nonsenseMeansAsWritten() {
        for (id in listOf(null, "", "huge", "NaN", "Infinity")) assertEquals(TextSizeChoice.MATCH, TextSizeChoice.fromId(id))
        assertEquals(TextSizeChoice.LARGEST, TextSizeChoice.fromId("5000").capHeight!!, 0f)
        assertEquals(TextSizeChoice.SMALLEST, TextSizeChoice.fromId("-3").capHeight!!, 0f)
    }
}
