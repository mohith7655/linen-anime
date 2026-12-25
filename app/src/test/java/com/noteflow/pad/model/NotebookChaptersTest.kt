package com.noteflow.pad.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotebookChaptersTest {
    private fun page(id: String, index: Int, chId: String? = null, chTitle: String? = null) = PageData(
        id = id,
        index = index,
        content = PageContent(chapterId = chId, chapterTitle = chTitle),
        updatedAt = 100L + index,
    )

    @Test
    fun extractsChaptersInOrderAndIgnoresUngroupedPages() {
        val pages = listOf(
            page("p0", 0),
            page("p1", 1, "c1", "Polity"),
            page("p2", 2, "c1", "Polity"),
            page("p3", 3, "c2", "Economy"),
        )
        val chapters = NotebookChapters.chaptersOf(pages)
        assertEquals(2, chapters.size)
        assertEquals(ChapterInfo("c1", "Polity", listOf(1, 2)), chapters[0])
        assertEquals(ChapterInfo("c2", "Economy", listOf(3)), chapters[1])
    }

    @Test
    fun insertIndexKeepsChaptersAndUngroupedPagesContiguous() {
        val pages = listOf(
            page("p0", 0),
            page("p1", 1, "c1", "Polity"),
            page("p2", 2, "c1", "Polity"),
            page("p3", 3, "c2", "Economy"),
        )
        assertEquals(1, NotebookChapters.insertIndexFor(pages, null))
        assertEquals(3, NotebookChapters.insertIndexFor(pages, "c1"))
        assertEquals(4, NotebookChapters.insertIndexFor(pages, "c2"))
        assertEquals(4, NotebookChapters.insertIndexFor(pages, "c-new"))
    }

    @Test
    fun movePageToChapterReordersAndReindexesCleanly() {
        val pages = listOf(
            page("p0", 0),
            page("p1", 1, "c1", "Polity"),
            page("p2", 2, "c2", "Economy"),
            page("p3", 3, "c2", "Economy"),
        )
        val moved = NotebookChapters.movePageToChapter(pages, "p0", "c2", "Economy", now = 999L)!!
        assertEquals(listOf("p1", "p2", "p3", "p0"), moved.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), moved.map { it.index })
        assertEquals("c2", moved.last().content.chapterId)
        assertEquals("Economy", moved.last().content.chapterTitle)

        // No-op when already in target chapter
        assertNull(NotebookChapters.movePageToChapter(moved, "p0", "c2", "Economy"))
    }

    @Test
    fun canMoveWithinGroupBlocksCrossingChapterBoundaries() {
        val pages = listOf(
            page("p0", 0),
            page("p1", 1, "c1", "Polity"),
            page("p2", 2, "c1", "Polity"),
            page("p3", 3, "c2", "Economy"),
        )
        assertFalse(NotebookChapters.canMoveWithinGroup(pages, 1, -1))
        assertTrue(NotebookChapters.canMoveWithinGroup(pages, 1, +1))
        assertTrue(NotebookChapters.canMoveWithinGroup(pages, 2, -1))
        assertFalse(NotebookChapters.canMoveWithinGroup(pages, 2, +1))
    }

    @Test
    fun preserveMetadataAndCanvasLabelWork() {
        val live = page("p1", 0, "c1", "Fundamental Rights").copy(aspectRatio = AspectRatioOption.A5.id)
        val cleared = NotebookChapters.preserveMetadata(PageContent(), live)
        assertEquals("c1", cleared.chapterId)
        assertEquals("Fundamental Rights", cleared.chapterTitle)
        assertEquals(AspectRatioOption.A5.id, cleared.aspectRatio)
        assertFalse(cleared.unlimitedCanvas)
        assertEquals("Fundamental Rights · Page 2", NotebookChapters.canvasPageLabel(live, 2))
        assertEquals("Page 3", NotebookChapters.canvasPageLabel(page("p3", 2), 3))

        val canvasLive = live.copy(content = live.content.copy(unlimitedCanvas = true))
        val clearedCanvas = NotebookChapters.preserveMetadata(PageContent(), canvasLive)
        assertTrue(clearedCanvas.unlimitedCanvas)
        assertEquals("Fundamental Rights · Page 2 · Unlimited Canvas", NotebookChapters.canvasPageLabel(canvasLive, 2))
    }

    @Test
    fun visiblePagesForScopesStrictlyToSelectedChapterOrGeneral() {
        // Without chapters, all pages show together on the vertical canvas.
        val flat = listOf(page("g1", 0), page("g2", 1))
        assertEquals(listOf("g1", "g2"), NotebookChapters.visiblePagesFor(flat, 0).map { it.id })
        assertEquals(listOf("g1", "g2"), NotebookChapters.visiblePagesFor(flat, 1).map { it.id })

        // With chapters, General shows only ungrouped pages and each chapter shows only its own pages.
        val grouped = listOf(
            page("g1", 0),
            page("g2", 1),
            page("c1-p1", 2, "c1", "Chapter 25"),
            page("c1-p2", 3, "c1", "Chapter 25"),
            page("c2-p1", 4, "c2", "Chapter 26"),
        )
        assertEquals(listOf("g1", "g2"), NotebookChapters.visiblePagesFor(grouped, 0).map { it.id })
        assertEquals(listOf("g1", "g2"), NotebookChapters.visiblePagesFor(grouped, 1).map { it.id })
        assertEquals(listOf("c1-p1", "c1-p2"), NotebookChapters.visiblePagesFor(grouped, 2).map { it.id })
        assertEquals(listOf("c1-p1", "c1-p2"), NotebookChapters.visiblePagesFor(grouped, 3).map { it.id })
        assertEquals(listOf("c2-p1"), NotebookChapters.visiblePagesFor(grouped, 4).map { it.id })
    }
}
