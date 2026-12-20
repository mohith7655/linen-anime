package com.noteflow.pad.model

/**
 * Bounded atomic undo/redo stack for PageContent.
 * Replacing handwritten strokes with beautified text pushes a single entry,
 * so one Undo tap (or two-finger tap) instantly brings back the original ink.
 */
class UndoHistory(private val maxEntries: Int = 80) {
    private val undoStack = ArrayDeque<PageContent>()
    private val redoStack = ArrayDeque<PageContent>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    fun record(previous: PageContent) {
        if (undoStack.lastOrNull() == previous) return
        undoStack.addLast(previous)
        if (undoStack.size > maxEntries) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo(current: PageContent): PageContent? {
        if (undoStack.isEmpty()) return null
        val prev = undoStack.removeLast()
        redoStack.addLast(current)
        if (redoStack.size > maxEntries) redoStack.removeFirst()
        return prev
    }

    fun redo(current: PageContent): PageContent? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        undoStack.addLast(current)
        if (undoStack.size > maxEntries) undoStack.removeFirst()
        return next
    }
}
