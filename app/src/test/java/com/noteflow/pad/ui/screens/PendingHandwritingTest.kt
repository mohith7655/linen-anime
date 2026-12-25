package com.noteflow.pad.ui.screens

import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.InkStroke
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingHandwritingTest {
    @Test
    fun penDownDuringRecognitionPreservesUnfinishedBatchAndOtherPages() = runBlocking {
        val queue = PendingHandwriting()
        queue.add("one", InkStroke(id = "finished"))
        queue.add("two", InkStroke(id = "stem"))
        queue.add("three", InkStroke(id = "other"))
        val started = mutableListOf<String>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            queue.drain(0) { page, _, _ ->
                started.add(page)
                if (page == "two") awaitCancellation()
                true
            }
        }
        job.cancelAndJoin()
        assertEquals(listOf("one", "two"), started)
        queue.add("two", InkStroke(id = "dot"))
        val retried = mutableListOf<Pair<String, Set<String>>>()
        queue.drain(0) { page, ids, _ ->
            retried.add(page to ids)
            true
        }
        assertEquals(listOf("two" to setOf("stem", "dot"), "three" to setOf("other")), retried)
    }

    @Test
    fun staleReadRetriesSurvivingInkAndSkipsClearedPages() = runBlocking {
        val queue = PendingHandwriting()
        queue.add("a", InkStroke(id = "kept"))
        queue.add("a", InkStroke(id = "erased"))
        queue.add("b", InkStroke(id = "deleted"))
        val reads = mutableListOf<Set<String>>()
        queue.drain(0) { page, ids, _ ->
            assertEquals("a", page)
            reads.add(ids)
            if (reads.size == 1) {
                queue.remove("a", setOf("erased"))
                queue.clear("b")
                false
            } else true
        }
        assertEquals(listOf(setOf("kept", "erased"), setOf("kept")), reads)
    }

    @Test
    fun switchingOffDropsAllInkIncludingTheRainbowPen() = runBlocking {
        val queue = PendingHandwriting()
        assertTrue(queue.add("a", InkStroke(id = "regular")))
        assertTrue(queue.add("a", InkStroke(id = "rainbow", tool = EditorTool.AI_PEN.name)))
        assertTrue(queue.add("b", InkStroke(id = "other page")))
        queue.clear()
        queue.drain(0) { _, ids, _ -> throw AssertionError("still waiting: $ids") }
    }

    @Test
    fun highlightsAreNeverRead() {
        assertFalse(PendingHandwriting().add("a", InkStroke(tool = EditorTool.HIGHLIGHTER.name)))
    }

    /** After a pause in the middle of a letter, its first stroke is read again with the rest. */
    @Test
    fun unreadInkIsHandedToTheNextBatchOnce() = runBlocking {
        val queue = PendingHandwriting()
        val reads = mutableListOf<Pair<Set<String>, Set<String>>>()
        suspend fun write(vararg ids: String, converted: Set<String> = emptySet()) {
            ids.forEach { queue.add("a", InkStroke(id = it)) }
            queue.drain(0) { page, batch, unread ->
                reads.add(batch to unread)
                queue.remove(page, converted)
                true
            }
        }
        write("word", "stem", converted = setOf("word"))
        write("bar", converted = setOf("stem", "bar"))
        write("sketch")
        write("next", converted = setOf("next"))
        write("last")
        queue.remove("a", setOf("last"))
        write("after erasing")
        assertEquals(
            listOf(
                setOf("word", "stem") to emptySet(), setOf("bar") to setOf("stem"), setOf("sketch") to emptySet(),
                setOf("next") to setOf("sketch"), setOf("last") to emptySet(), setOf("after erasing") to emptySet<String>(),
            ), reads,
        )
        queue.clear("a")
        write("on a cleared page")
        assertEquals(emptySet<String>(), reads.last().second)
    }

    /** The pause is a setting. The rainbow pen used to have a shorter one of its own. */
    @Test
    fun everyPenWaitsForTheSamePause() = runBlocking {
        val queue = PendingHandwriting()
        queue.add("a", InkStroke(id = "rainbow", tool = EditorTool.AI_PEN.name))
        var read = false
        val job = launch {
            queue.drain(1_100) { _, _, _ ->
                read = true
                true
            }
        }
        delay(950)
        assertFalse(read)
        job.join()
        assertTrue(read)
    }
}
