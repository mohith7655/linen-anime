package com.noteflow.pad.model

/** A contiguous named section of pages inside a multi-page notebook. */
data class ChapterInfo(
    val id: String,
    val title: String,
    val pageIndices: List<Int>,
)

/** Clean helpers for grouping, placing, renaming, and removing notebook chapters stored inside [PageContent]. */
object NotebookChapters {
    /** Returns unique chapters in notebook order, ignoring pages without a chapter. */
    fun chaptersOf(pages: List<PageData>): List<ChapterInfo> {
        val grouped = LinkedHashMap<String, Pair<String, MutableList<Int>>>()
        pages.forEachIndexed { idx, page ->
            val id = page.content.chapterId?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
            val title = page.content.chapterTitle?.trim().takeUnless { it.isNullOrEmpty() } ?: "Untitled Chapter"
            val entry = grouped.getOrPut(id) { title to mutableListOf() }
            entry.second.add(idx)
        }
        return grouped.map { (id, pair) -> ChapterInfo(id = id, title = pair.first, pageIndices = pair.second) }
    }

    /** Normalized chapter title for a single page, or null if the page is ungrouped. */
    fun titleOf(page: PageData): String? {
        if (page.content.chapterId.isNullOrBlank()) return null
        return page.content.chapterTitle?.trim().takeUnless { it.isNullOrEmpty() } ?: "Untitled Chapter"
    }

    /**
     * Index where a newly added page for [chapterId] should be inserted so pages inside each chapter stay together.
     * When [chapterId] is null, inserts right after the last ungrouped page (before the first chapter block, if any)
     * unless chapters aren't in use yet, in which case it appends at the end.
     */
    fun insertIndexFor(pages: List<PageData>, chapterId: String?): Int {
        if (pages.isEmpty()) return 0
        if (!chapterId.isNullOrBlank()) {
            val lastInChapter = pages.indexOfLast { it.content.chapterId == chapterId }
            return if (lastInChapter >= 0) lastInChapter + 1 else pages.size
        }
        val firstChapterIdx = pages.indexOfFirst { !it.content.chapterId.isNullOrBlank() }
        if (firstChapterIdx < 0) return pages.size
        val lastUngroupedBefore = pages.subList(0, firstChapterIdx).indexOfLast { it.content.chapterId.isNullOrBlank() }
        return if (lastUngroupedBefore >= 0) lastUngroupedBefore + 1 else firstChapterIdx
    }

    /**
     * Reorders [pages] only as much as needed to move [pageId] cleanly into [targetChapterId] with [targetChapterTitle],
     * returning the new list (or null if the page is already in that chapter).
     */
    fun movePageToChapter(
        pages: List<PageData>,
        pageId: String,
        targetChapterId: String?,
        targetChapterTitle: String?,
        now: Long = System.currentTimeMillis(),
    ): List<PageData>? {
        val currentIdx = pages.indexOfFirst { it.id == pageId }
        if (currentIdx < 0) return null
        val page = pages[currentIdx]
        val cleanId = targetChapterId?.takeIf { it.isNotBlank() }
        val cleanTitle = if (cleanId == null) null else targetChapterTitle?.trim().takeUnless { it.isNullOrEmpty() } ?: "Untitled Chapter"
        if (page.content.chapterId == cleanId && page.content.chapterTitle == cleanTitle) return null

        val updated = page.copy(
            content = page.content.copy(chapterId = cleanId, chapterTitle = cleanTitle),
            updatedAt = now,
        )
        val without = pages.toMutableList().apply { removeAt(currentIdx) }
        val insertAt = insertIndexFor(without, cleanId).coerceIn(0, without.size)
        without.add(insertAt, updated)
        return without.mapIndexed { idx, p ->
            if (p.index == idx && p.id != pageId) p else p.copy(index = idx, updatedAt = if (p.id == pageId || p.index != idx) now else p.updatedAt)
        }
    }

    /** True when the page at [idx] can swap up/down without crossing out of its chapter block. */
    fun canMoveWithinGroup(pages: List<PageData>, idx: Int, delta: Int): Boolean {
        val target = idx + delta
        if (idx !in pages.indices || target !in pages.indices) return false
        return pages[idx].content.chapterId?.takeIf { it.isNotBlank() } ==
            pages[target].content.chapterId?.takeIf { it.isNotBlank() }
    }

    /** Preserves the live page's chapter and format metadata when restoring an undo/redo/clear snapshot. */
    fun preserveMetadata(snapshot: PageContent, live: PageData): PageContent = snapshot.copy(
        aspectRatio = live.aspectRatio ?: live.content.aspectRatio ?: snapshot.aspectRatio,
        chapterId = live.content.chapterId,
        chapterTitle = live.content.chapterTitle,
        unlimitedCanvas = live.content.unlimitedCanvas,
    )

    /**
     * Pages shown together on the editor canvas for the currently active page at [activePageIndex].
     * When chapters exist in [pages], scopes the vertical canvas strictly to the active chapter (or to ungrouped General pages
     * when the active page has no chapter) so scrolling never crosses into General or another chapter.
     */
    fun visiblePagesFor(pages: List<PageData>, activePageIndex: Int): List<PageData> {
        if (pages.isEmpty()) return emptyList()
        if (pages.none { !it.content.chapterId.isNullOrBlank() }) return pages.toList()
        val active = pages.getOrNull(activePageIndex.coerceIn(0, pages.lastIndex)) ?: pages.first()
        val activeChapterId = active.content.chapterId?.takeIf { it.isNotBlank() }
        return if (activeChapterId == null) {
            pages.filter { it.content.chapterId.isNullOrBlank() }
        } else {
            pages.filter { it.content.chapterId == activeChapterId }
        }
    }

    /** Concise single-line label for canvas page separators, e.g. `"Chapter 1 · Page 3"` or `"Page 3"`. */
    fun canvasPageLabel(page: PageData, pageNumber: Int): String {
        val suffix = if (page.isUnlimitedCanvas) " · Unlimited Canvas" else ""
        val ch = titleOf(page) ?: return "Page $pageNumber$suffix"
        val short = if (ch.length > 26) ch.take(25).trimEnd() + "…" else ch
        return "$short · Page $pageNumber$suffix"
    }
}
