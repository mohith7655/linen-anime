package com.noteflow.pad.ui.screens

import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.InkStroke
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Ink that is waiting for the next pause to be read, for as long as converting is switched on.
 * Main-thread queue. Pen-down may cancel recognition at any suspension point.
 */
internal class PendingHandwriting {
    private val pages = linkedMapOf<String, MutableSet<String>>()

    /** What the last batch of a page left as ink. A stem or a bar means nothing until the rest of the letter is there. */
    private val unread = mutableMapOf<String, Set<String>>()

    fun add(pageId: String, stroke: InkStroke): Boolean {
        if (stroke.tool == EditorTool.HIGHLIGHTER.name) return false
        pages.getOrPut(pageId) { linkedSetOf() } += stroke.id
        return true
    }

    fun clear() {
        pages.clear()
        unread.clear()
    }

    fun clear(pageId: String) {
        pages.remove(pageId)
        unread.remove(pageId)
    }

    fun remove(pageId: String, ids: Set<String>) {
        unread.computeIfPresent(pageId) { _, left -> left - ids }
        val strokes = pages[pageId] ?: return
        strokes.removeAll(ids)
        if (strokes.isEmpty()) pages.remove(pageId)
    }

    /**
     * Retire only completed batches. A stale page snapshot gets a fresh read after the next pause.
     *
     * [recognize] gets the page, the new ink, and what the batch before that has left. It removes what it has converted.
     */
    suspend fun drain(pauseMs: Long, recognize: suspend (String, Set<String>, Set<String>) -> Boolean) {
        while (pages.isNotEmpty()) {
            delay(pauseMs)
            for (pageId in pages.keys.toList()) {
                val batch = pages[pageId]?.toSet() ?: continue
                val completed = recognize(pageId, batch, unread[pageId].orEmpty())
                currentCoroutineContext().ensureActive()
                if (!completed) continue
                val left = pages[pageId]?.intersect(batch).orEmpty()
                remove(pageId, batch)
                unread[pageId] = left
            }
        }
    }
}
