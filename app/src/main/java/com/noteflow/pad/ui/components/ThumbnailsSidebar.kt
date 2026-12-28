package com.noteflow.pad.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.engine.PageRenderer
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.ChapterInfo
import com.noteflow.pad.model.NotebookChapters
import com.noteflow.pad.model.PageData
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.SuminekoBrand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The page makes room for this much when it is full screen. */
val ThumbnailsSidebarWidth = 214.dp

/**
 * All pages of a note, along the left or the right edge of the screen: to open, add, copy, move, delete and bookmark them, and to
 * give each its own size, color and pattern. [topInset] stays free at the top, for bars that float over the sidebar.
 */
@Composable
fun ThumbnailsSidebar(
    pages: List<PageData>,
    fallbackAspectRatio: String,
    currentPageIndex: Int,
    bookmarkedPageIds: Set<String>,
    dockRight: Boolean,
    onToggleDock: () -> Unit,
    onClose: () -> Unit,
    onSelectPage: (Int) -> Unit,
    onEditPage: (Int) -> Unit,
    onAddPage: (chapterId: String?) -> Unit,
    onAddUnlimitedCanvas: (chapterId: String?) -> Unit = {},
    onAddChapter: () -> Unit,
    onRenameChapter: (ChapterInfo) -> Unit,
    onDeleteChapter: (ChapterInfo) -> Unit,
    onMovePage: (fromIdx: Int, toIdx: Int) -> Unit,
    onDuplicatePage: (Int) -> Unit,
    onDeletePage: (Int) -> Unit,
    onToggleBookmark: (String) -> Unit,
    modifier: Modifier = Modifier,
    topInset: Dp = 0.dp,
) {
    var filterBookmarksOnly by remember { mutableStateOf(false) }
    var showReorderBar by remember { mutableStateOf(false) }
    var collapsedChapterIds by remember { mutableStateOf(emptySet<String>()) }
    val listState = rememberLazyListState()
    var scrolledOnce by remember { mutableStateOf(false) }

    // Not remembered: the list of pages stays the same object while pages are added, deleted or moved in it.
    val chapters = NotebookChapters.chaptersOf(pages)
    val hasChapters = chapters.isNotEmpty()
    val displayed = pages.withIndex().map { (idx, pg) -> idx to pg }
        .filter { !filterBookmarksOnly || it.second.id in bookmarkedPageIds }
    val currentChapterId = pages.getOrNull(currentPageIndex)?.content?.chapterId?.takeIf { it.isNotBlank() }

    // Keep the active page (and its chapter header if it leads the chapter) in view when opening or switching pages.
    val activeListIndex = run {
        if (displayed.isEmpty()) return@run -1
        if (!hasChapters) return@run displayed.indexOfFirst { it.first == currentPageIndex }
        var pos = 0
        val ungrouped = displayed.filter { it.second.content.chapterId.isNullOrBlank() }
        if (ungrouped.isNotEmpty()) {
            val headerPos = pos++
            if ("general" !in collapsedChapterIds) {
                ungrouped.forEachIndexed { i, (pageIdx, _) ->
                    if (pageIdx == currentPageIndex) return@run if (i == 0) headerPos else pos
                    pos++
                }
            }
        }
        for (chapter in chapters) {
            val chapterPages = displayed.filter { it.second.content.chapterId == chapter.id }
            if (filterBookmarksOnly && chapterPages.isEmpty()) continue
            val headerPos = pos++
            if (chapter.id !in collapsedChapterIds) {
                chapterPages.forEachIndexed { i, (pageIdx, _) ->
                    if (pageIdx == currentPageIndex) return@run if (i == 0) headerPos else pos
                    pos++
                }
            }
        }
        -1
    }
    LaunchedEffect(currentPageIndex, hasChapters, filterBookmarksOnly) {
        if (activeListIndex < 0) return@LaunchedEffect
        val alreadyVisible = listState.layoutInfo.visibleItemsInfo.any { it.index == activeListIndex }
        if (!scrolledOnce) {
            scrolledOnce = true
            if (activeListIndex > 0) listState.scrollToItem(activeListIndex)
        } else if (!alreadyVisible) {
            listState.animateScrollToItem(activeListIndex)
        }
    }

    Surface(
        modifier = modifier
            .width(ThumbnailsSidebarWidth)
            .fillMaxHeight(),
        color = NoteFlowColors.ToolbarDark,
        contentColor = NoteFlowColors.TextPrimary,
    ) {
        Row {
            if (dockRight) EdgeLine()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                    .padding(top = topInset),
            ) {
                val thinLine = NoteFlowColors.CardBorder.copy(alpha = 0.2f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 2.dp),
                ) {
                    BarButton(
                        LinenIcons.Edit, "Edit current page", width = 36.dp,
                        onClick = { onEditPage(currentPageIndex.coerceIn(0, pages.lastIndex)) },
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .align(Alignment.CenterVertically),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        FittedText(
                            "Thumbnails",
                            color = NoteFlowColors.TextPrimary,
                            fontSize = 17.sp,
                            fontFamily = NoteFlowFonts.Title,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 22.sp,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .alignByBaseline(),
                        )
                        Text(
                            displayed.size.toString(),
                            color = NoteFlowColors.TextSecondary,
                            fontFamily = NoteFlowFonts.Label,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            maxLines = 1,
                            modifier = Modifier
                                .padding(start = 5.dp)
                                .alignByBaseline(),
                        )
                    }
                    BarButton(LinenIcons.Close, "Close thumbnails", width = 36.dp, onClick = onClose)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    BarButton(
                        LinenIcons.Pages, "All pages", width = 38.dp, iconSize = 18.dp, open = !filterBookmarksOnly && !showReorderBar,
                        onClick = {
                            filterBookmarksOnly = false
                            showReorderBar = false
                        },
                    )
                    BarButton(
                        if (filterBookmarksOnly) LinenIcons.Bookmarked else LinenIcons.Bookmark,
                        "Bookmarked pages", width = 38.dp, iconSize = 18.dp, open = filterBookmarksOnly,
                        onClick = { filterBookmarksOnly = !filterBookmarksOnly },
                    )
                    BarButton(LinenIcons.PageAdd, "Add page", width = 36.dp, iconSize = 18.dp, onClick = { onAddPage(currentChapterId) })
                    BarButton(LinenIcons.CanvasExpand, "Add unlimited canvas", width = 36.dp, iconSize = 18.dp, onClick = { onAddUnlimitedCanvas(currentChapterId) })
                    BarButton(LinenIcons.ChapterAdd, "New chapter", width = 36.dp, iconSize = 18.dp, onClick = onAddChapter)
                    BarButton(
                        LinenIcons.Reorder, "Reorder pages", width = 38.dp, iconSize = 18.dp, open = showReorderBar,
                        onClick = { showReorderBar = !showReorderBar },
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = thinLine)

                if (displayed.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "No bookmarked pages yet",
                            color = NoteFlowColors.TextSecondary,
                            fontFamily = NoteFlowFonts.Body,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = if (hasChapters) 8.dp else 10.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (!hasChapters) {
                            items(displayed, key = { pair -> pair.second.id }) { (pageIdx, page) ->
                                ThumbnailPageCard(
                                    pageNumber = pageIdx + 1,
                                    page = page,
                                    ratio = page.effectiveAspectRatio(fallbackAspectRatio),
                                    isActive = pageIdx == currentPageIndex,
                                    isBookmarked = page.id in bookmarkedPageIds,
                                    canMoveUp = pageIdx > 0,
                                    canMoveDown = pageIdx < pages.lastIndex,
                                    canDelete = pages.size > 1,
                                    showReorderBar = showReorderBar,
                                    onSelect = { onSelectPage(pageIdx) },
                                    onEdit = { onEditPage(pageIdx) },
                                    onToggleBookmark = { onToggleBookmark(page.id) },
                                    onMoveUp = { onMovePage(pageIdx, pageIdx - 1) },
                                    onMoveDown = { onMovePage(pageIdx, pageIdx + 1) },
                                    onDuplicate = { onDuplicatePage(pageIdx) },
                                    onDelete = { onDeletePage(pageIdx) },
                                )
                            }
                        } else {
                            // Keep ungrouped pages under a subtle "General" section, then each chapter block.
                            val ungrouped = displayed.filter { it.second.content.chapterId.isNullOrBlank() }
                            if (ungrouped.isNotEmpty()) {
                                item(key = "chapter_general_hdr") {
                                    val generalActive = currentChapterId == null
                                    val generalCollapsed = "general" in collapsedChapterIds
                                    ChapterHeaderRow(
                                        title = "General",
                                        count = ungrouped.size,
                                        isSelected = generalActive,
                                        collapsed = generalCollapsed,
                                        onSelectChapter = {
                                            if (!generalActive) {
                                                collapsedChapterIds = collapsedChapterIds - "general"
                                                onSelectPage(ungrouped.first().first)
                                            } else {
                                                collapsedChapterIds = if (generalCollapsed) {
                                                    collapsedChapterIds - "general"
                                                } else {
                                                    collapsedChapterIds + "general"
                                                }
                                            }
                                        },
                                        onToggleCollapse = {
                                            collapsedChapterIds = if (generalCollapsed) {
                                                collapsedChapterIds - "general"
                                            } else {
                                                collapsedChapterIds + "general"
                                            }
                                        },
                                        onAddPage = { onAddPage(null) },
                                        onAddUnlimitedCanvas = { onAddUnlimitedCanvas(null) },
                                        addLabel = "Add ungrouped page",
                                    )
                                }
                                if ("general" !in collapsedChapterIds) {
                                    items(ungrouped, key = { pair -> pair.second.id }) { (pageIdx, page) ->
                                        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp)) {
                                            ThumbnailPageCard(
                                                pageNumber = pageIdx + 1,
                                                page = page,
                                                ratio = page.effectiveAspectRatio(fallbackAspectRatio),
                                                isActive = pageIdx == currentPageIndex,
                                                isBookmarked = page.id in bookmarkedPageIds,
                                                canMoveUp = NotebookChapters.canMoveWithinGroup(pages, pageIdx, -1),
                                                canMoveDown = NotebookChapters.canMoveWithinGroup(pages, pageIdx, +1),
                                                canDelete = pages.size > 1,
                                                showReorderBar = showReorderBar,
                                                onSelect = { onSelectPage(pageIdx) },
                                                onEdit = { onEditPage(pageIdx) },
                                                onToggleBookmark = { onToggleBookmark(page.id) },
                                                onMoveUp = { onMovePage(pageIdx, pageIdx - 1) },
                                                onMoveDown = { onMovePage(pageIdx, pageIdx + 1) },
                                                onDuplicate = { onDuplicatePage(pageIdx) },
                                                onDelete = { onDeletePage(pageIdx) },
                                            )
                                        }
                                    }
                                }
                            }
                            chapters.forEach { chapter ->
                                val chapterPages = displayed.filter { it.second.content.chapterId == chapter.id }
                                if (filterBookmarksOnly && chapterPages.isEmpty()) return@forEach
                                val collapsed = chapter.id in collapsedChapterIds
                                val chapterActive = currentChapterId == chapter.id
                                item(key = "chapter_hdr_${chapter.id}") {
                                    ChapterHeaderRow(
                                        title = chapter.title,
                                        count = chapterPages.size,
                                        isSelected = chapterActive,
                                        collapsed = collapsed,
                                        onSelectChapter = {
                                            if (!chapterActive && chapterPages.isNotEmpty()) {
                                                collapsedChapterIds = collapsedChapterIds - chapter.id
                                                onSelectPage(chapterPages.first().first)
                                            } else {
                                                collapsedChapterIds = if (collapsed) collapsedChapterIds - chapter.id else collapsedChapterIds + chapter.id
                                            }
                                        },
                                        onToggleCollapse = {
                                            collapsedChapterIds = if (collapsed) collapsedChapterIds - chapter.id else collapsedChapterIds + chapter.id
                                        },
                                        onAddPage = {
                                            collapsedChapterIds = collapsedChapterIds - chapter.id
                                            onAddPage(chapter.id)
                                        },
                                        onAddUnlimitedCanvas = {
                                            collapsedChapterIds = collapsedChapterIds - chapter.id
                                            onAddUnlimitedCanvas(chapter.id)
                                        },
                                        addLabel = "Add page to ${chapter.title}",
                                        menuOptionsLabel = "${chapter.title} options",
                                        onRename = { onRenameChapter(chapter) },
                                        onDelete = { onDeleteChapter(chapter) },
                                    )
                                }
                                if (!collapsed) {
                                    items(chapterPages, key = { pair -> pair.second.id }) { (pageIdx, page) ->
                                        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp)) {
                                            ThumbnailPageCard(
                                                pageNumber = pageIdx + 1,
                                                page = page,
                                                ratio = page.effectiveAspectRatio(fallbackAspectRatio),
                                                isActive = pageIdx == currentPageIndex,
                                                isBookmarked = page.id in bookmarkedPageIds,
                                                canMoveUp = NotebookChapters.canMoveWithinGroup(pages, pageIdx, -1),
                                                canMoveDown = NotebookChapters.canMoveWithinGroup(pages, pageIdx, +1),
                                                canDelete = pages.size > 1,
                                                showReorderBar = showReorderBar,
                                                onSelect = { onSelectPage(pageIdx) },
                                                onEdit = { onEditPage(pageIdx) },
                                                onToggleBookmark = { onToggleBookmark(page.id) },
                                                onMoveUp = { onMovePage(pageIdx, pageIdx - 1) },
                                                onMoveDown = { onMovePage(pageIdx, pageIdx + 1) },
                                                onDuplicate = { onDuplicatePage(pageIdx) },
                                                onDelete = { onDeletePage(pageIdx) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = thinLine)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 2.dp),
                ) {
                    BarButton(
                        LinenIcons.Copy, "Duplicate current page", width = 36.dp,
                        modifier = Modifier.align(Alignment.CenterStart),
                        onClick = { onDuplicatePage(currentPageIndex.coerceIn(0, pages.lastIndex)) },
                    )
                    InkButton(
                        if (dockRight) "Left" else "Right", onClick = onToggleDock,
                        modifier = Modifier.align(Alignment.CenterEnd), style = InkButtonStyle.QUIET, height = 34.dp,
                    )
                    // On top, because large text makes the button beside it reach this far.
                    BarButton(LinenIcons.PageAdd, "Add new page", width = 44.dp, modifier = Modifier.align(Alignment.Center), onClick = { onAddPage(currentChapterId) })
                }
            }
            if (!dockRight) EdgeLine()
        }
    }
}

/** The ink line along the edge that touches the page. */
@Composable
private fun EdgeLine() = Box(Modifier.width(2.dp).fillMaxHeight().background(NoteFlowColors.CardBorder))

/** A page under its name. The buttons in its corners edit it, open its menu and bookmark it. */
@Composable
private fun ThumbnailPageCard(
    pageNumber: Int,
    page: PageData,
    ratio: AspectRatioOption,
    isActive: Boolean,
    isBookmarked: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canDelete: Boolean,
    showReorderBar: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onToggleBookmark: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }

    val targetAspect = (ratio.pageWidth / ratio.pageHeight).coerceIn(0.65f, 1.65f)
    val bmp by produceState<Bitmap?>(
        initialValue = null,
        key1 = page.id,
        key2 = "${page.updatedAt}_${page.paperColor}_${page.paperTemplate}_${ratio.id}_${page.isUnlimitedCanvas}",
    ) {
        // Initial thumbnail renders immediately on open; rapid in-progress strokes coalesce smoothly.
        if (value != null) delay(180L)
        value = withContext(Dispatchers.Default) {
            runCatching {
                val tw = 320
                val th = (tw * ratio.pageHeight / ratio.pageWidth).toInt().coerceIn(190, 460)
                PageRenderer.renderThumbnail(
                    context = context,
                    page = page,
                    aspectRatio = ratio,
                    widthPx = tw,
                    heightPx = th,
                )
            }.getOrNull()
        }
    }

    // What lies on the page goes by its paper, not by the theme.
    val paper = PaperColor.fromId(page.paperColor)
    val onBlack = paper == PaperColor.BLACK
    val ink = if (onBlack) SuminekoBrand.Foam else SuminekoBrand.Ink
    val inkLine = ink.copy(alpha = 0.6f)
    val sheet = (if (onBlack) SuminekoBrand.Cacao else SuminekoBrand.Milk).copy(alpha = 0.92f)
    val accent = if (onBlack) SuminekoBrand.Caramel else SuminekoBrand.Cocoa
    val softAccent = if (onBlack) SuminekoBrand.Ember else SuminekoBrand.Latte

    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            val cardWidthModifier = if (canDelete) {
                Modifier.weight(1f)
            } else {
                Modifier.fillMaxWidth(if (targetAspect > 1.05f) 1f else 0.86f)
            }
            Column(
                modifier = cardWidthModifier
                    .clip(shape)
                    .clickable(onClick = onSelect),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Page $pageNumber",
                    color = if (isActive) NoteFlowColors.TextPrimary else NoteFlowColors.TextSecondary,
                    fontFamily = NoteFlowFonts.Label,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    maxLines = 1,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .then(if (isActive) Modifier.choice(selected = true, cornerRadius = 8.dp) else Modifier)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(targetAspect)
                        .border(
                            width = if (isActive) 2.5.dp else 1.5.dp,
                            color = if (isActive) NoteFlowColors.AccentBlue else NoteFlowColors.CardBorder.copy(alpha = 0.35f),
                            shape = shape,
                        )
                        // The paper ends under the outline, or it would shine through at the edge.
                        .padding(1.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color(paper.bgArgb)),
                ) {
                    bmp?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    if (page.isUnlimitedCanvas) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(5.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(sheet)
                                .border(1.2.dp, inkLine, RoundedCornerShape(6.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(LinenIcons.CanvasExpand, contentDescription = null, tint = ink, modifier = Modifier.size(10.dp))
                            Text(
                                "CANVAS",
                                color = ink,
                                fontFamily = NoteFlowFonts.Label,
                                fontWeight = FontWeight.Bold,
                                fontSize = 8.5.sp,
                                lineHeight = 11.sp,
                                maxLines = 1,
                            )
                        }
                    }

                    PageBadge(
                        icon = if (isBookmarked) LinenIcons.Bookmarked else LinenIcons.Bookmark,
                        label = if (isBookmarked) "Remove bookmark" else "Bookmark page",
                        tint = if (isBookmarked) accent else ink.copy(alpha = 0.55f),
                        fill = if (isBookmarked) softAccent else Color.Transparent,
                        line = if (isBookmarked) accent else Color.Transparent,
                        onClick = onToggleBookmark,
                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                    )
                    PageBadge(
                        icon = LinenIcons.Edit,
                        label = "Edit page $pageNumber",
                        tint = ink,
                        fill = sheet,
                        line = inkLine,
                        onClick = onEdit,
                        modifier = Modifier.align(Alignment.BottomStart).padding(5.dp),
                    )
                    Box(modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)) {
                        PageBadge(
                            icon = LinenIcons.MoreHorizontal,
                            label = "Page $pageNumber options",
                            tint = ink,
                            fill = sheet,
                            line = inkLine,
                            onClick = { menuExpanded = true },
                        )
                        PaperMenu(expanded = menuExpanded, onDismiss = { menuExpanded = false }) {
                            PaperMenuItem("Edit size, color & pattern", LinenIcons.Edit, onClick = { menuExpanded = false; onEdit() })
                            if (canMoveUp) {
                                PaperMenuItem("Move up", LinenIcons.ArrowUp, onClick = { menuExpanded = false; onMoveUp() })
                            }
                            if (canMoveDown) {
                                PaperMenuItem("Move down", LinenIcons.ArrowDown, onClick = { menuExpanded = false; onMoveDown() })
                            }
                            PaperMenuItem("Duplicate page", LinenIcons.Copy, onClick = { menuExpanded = false; onDuplicate() })
                            if (canDelete) {
                                PaperMenuItem("Delete page", LinenIcons.Delete, onClick = { menuExpanded = false; onDelete() }, danger = true)
                            }
                        }
                    }
                }
            }
            if (canDelete) {
                PageSideDeleteButton(
                    pageNumber = pageNumber,
                    onClick = onDelete,
                )
            }
        }

        if (showReorderBar) {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ReorderButton(LinenIcons.ArrowUp, "Move page up", onClick = onMoveUp, enabled = canMoveUp)
                ReorderButton(LinenIcons.ArrowDown, "Move page down", onClick = onMoveDown, enabled = canMoveDown)
                if (canDelete) ReorderButton(LinenIcons.Delete, "Delete page", onClick = onDelete, danger = true)
            }
        }
    }
}

/** Direct delete button placed beside each page in the notebook Thumbnails panel view. */
@Composable
private fun PageSideDeleteButton(
    pageNumber: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .padding(top = 18.dp)
            .size(30.dp)
            .clip(CircleShape)
            .background(NoteFlowColors.CardBg)
            .border(1.5.dp, NoteFlowColors.DangerRed.copy(alpha = 0.55f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = LinenIcons.Delete,
            contentDescription = "Delete page $pageNumber",
            tint = NoteFlowColors.DangerRed,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** A round button in a corner of a page. */
@Composable
private fun PageBadge(
    icon: ImageVector,
    label: String,
    tint: Color,
    fill: Color,
    line: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(fill)
            .border(1.5.dp, line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
    }
}

/** A button in the row below a page, while pages are being moved. */
@Composable
private fun ReorderButton(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true, danger: Boolean = false) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(34.dp)) {
        Icon(
            icon,
            contentDescription = label,
            tint = when {
                danger -> NoteFlowColors.DangerRed
                enabled -> NoteFlowColors.TextPrimary
                else -> NoteFlowColors.TextMuted.copy(alpha = 0.38f)
            },
            modifier = Modifier.size(18.dp),
        )
    }
}

/** Collapsible chapter header inside the Thumbnails sidebar, with quick add-page and rename/delete menu. */
@Composable
private fun ChapterHeaderRow(
    title: String,
    count: Int,
    isSelected: Boolean,
    collapsed: Boolean,
    onSelectChapter: () -> Unit,
    onToggleCollapse: () -> Unit,
    onAddPage: () -> Unit,
    onAddUnlimitedCanvas: (() -> Unit)? = null,
    addLabel: String,
    menuOptionsLabel: String? = null,
    onRename: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isSelected) NoteFlowColors.AccentBlueSoft else NoteFlowColors.CardBg)
            .border(
                if (isSelected) 2.dp else 1.5.dp,
                if (isSelected) NoteFlowColors.AccentBlue else NoteFlowColors.CardBorder.copy(alpha = 0.7f),
                shape,
            )
            .padding(start = 3.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onToggleCollapse),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (collapsed) LinenIcons.ChevronRight else LinenIcons.ChevronDown,
                contentDescription = if (collapsed) "Expand $title" else "Collapse $title",
                tint = NoteFlowColors.TextSecondary,
                modifier = Modifier.size(14.dp),
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClick = onSelectChapter)
                .padding(horizontal = 2.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                color = NoteFlowColors.TextPrimary,
                fontFamily = NoteFlowFonts.Body,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                lineHeight = 14.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                text = "$count",
                color = if (isSelected) NoteFlowColors.TextPrimary else NoteFlowColors.TextMuted,
                fontFamily = NoteFlowFonts.Label,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.5.sp,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onAddPage),
            contentAlignment = Alignment.Center,
        ) {
            Icon(LinenIcons.Plus, contentDescription = addLabel, tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(15.dp))
        }
        if (onRename != null && onDelete != null) {
            Box {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { menuExpanded = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        LinenIcons.More,
                        contentDescription = menuOptionsLabel ?: "$title options",
                        tint = NoteFlowColors.TextSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                }
                PaperMenu(expanded = menuExpanded, onDismiss = { menuExpanded = false }) {
                    PaperMenuItem("Add page here", LinenIcons.PageAdd, onClick = { menuExpanded = false; onAddPage() })
                    if (onAddUnlimitedCanvas != null) {
                        PaperMenuItem("Add unlimited canvas", LinenIcons.CanvasExpand, onClick = { menuExpanded = false; onAddUnlimitedCanvas() })
                    }
                    PaperMenuItem("Rename chapter", LinenIcons.Edit, onClick = { menuExpanded = false; onRename() })
                    PaperMenuItem("Delete chapter", LinenIcons.Delete, onClick = { menuExpanded = false; onDelete() }, danger = true)
                }
            }
        }
    }
}

/** Compact chip selector for assigning a page to a chapter (or leaving it ungrouped). */
@Composable
internal fun ChapterChoices(
    chapters: List<ChapterInfo>,
    selectedChapterId: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ChapterChoiceChip("None", selected = selectedChapterId == null, onClick = { onSelect(null) })
        chapters.forEach { ch ->
            ChapterChoiceChip(ch.title, selected = selectedChapterId == ch.id, onClick = { onSelect(ch.id) })
        }
    }
}

@Composable
private fun ChapterChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .choice(selected, cornerRadius = 10.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) NoteFlowColors.TextPrimary else NoteFlowColors.TextSecondary,
            fontFamily = NoteFlowFonts.Body,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Size, paper color and pattern of one page. It says so when ink will change color to stay visible on the new paper. */
@Composable
fun EditPageFormatDialog(
    pageNumber: Int,
    page: PageData,
    fallbackAspectRatio: String,
    chapters: List<ChapterInfo> = emptyList(),
    onDismiss: () -> Unit,
    onApply: (color: PaperColor, template: PaperTemplate, ratio: AspectRatioOption, chapterId: String?, unlimitedCanvas: Boolean) -> Unit,
) {
    val initialColor = PaperColor.fromId(page.paperColor)
    var selColor by remember(page.id) { mutableStateOf(initialColor) }
    var selTemplate by remember(page.id) { mutableStateOf(PaperTemplate.fromId(page.paperTemplate)) }
    var selRatio by remember(page.id) { mutableStateOf(page.effectiveAspectRatio(fallbackAspectRatio)) }
    var selChapterId by remember(page.id) { mutableStateOf(page.content.chapterId?.takeIf { it.isNotBlank() }) }
    var selUnlimited by remember(page.id) { mutableStateOf(page.isUnlimitedCanvas) }

    val crossingLightDark = (initialColor == PaperColor.BLACK) != (selColor == PaperColor.BLACK)
    val hasInk = page.content.strokes.isNotEmpty() || page.content.texts.isNotEmpty() || page.content.shapes.isNotEmpty()

    PaperDialog(
        title = if (selUnlimited) "Edit Unlimited Canvas $pageNumber" else "Edit Page $pageNumber",
        onDismiss = onDismiss,
        confirm = { InkButton("Apply", onClick = { onApply(selColor, selTemplate, selRatio, selChapterId, selUnlimited) }) },
        dismiss = { InkButton("Cancel", onClick = onDismiss, style = InkButtonStyle.QUIET) },
    ) {
        ScrollingPanel(horizontal = 0.dp, vertical = 0.dp) {
            Text(
                "Changes apply only to Page $pageNumber.",
                color = NoteFlowColors.TextSecondary,
                fontFamily = NoteFlowFonts.Body,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
            )
            DialogLabel("Page type", Modifier.padding(top = 12.dp, bottom = 7.dp))
            Segments(modifier = Modifier.fillMaxWidth()) {
                Segment("Standard Page", selected = !selUnlimited, height = 34.dp) { selUnlimited = false }
                Segment("Unlimited Canvas", selected = selUnlimited, height = 34.dp) { selUnlimited = true }
            }
            if (chapters.isNotEmpty()) {
                DialogLabel("Chapter", Modifier.padding(top = 14.dp, bottom = 7.dp))
                ChapterChoices(chapters = chapters, selectedChapterId = selChapterId, onSelect = { selChapterId = it })
            }
            DialogLabel("Paper color", Modifier.padding(top = 14.dp, bottom = 7.dp))
            PaperColorChoices(selColor, onSelect = { selColor = it })
            if (crossingLightDark && hasInk) {
                Text(
                    text = if (selColor == PaperColor.BLACK) {
                        "Black ink on this page will automatically switch to white for visibility."
                    } else {
                        "White ink on this page will automatically switch to black for visibility."
                    },
                    color = NoteFlowColors.TextPrimary,
                    fontFamily = NoteFlowFonts.Body,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(NoteFlowColors.AccentBlueSoft)
                        .border(1.5.dp, NoteFlowColors.AccentBlue, RoundedCornerShape(10.dp))
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                )
            }
            DialogLabel("Paper pattern", Modifier.padding(top = 14.dp, bottom = 7.dp))
            PaperTemplateChoices(
                selTemplate,
                selColor,
                onSelect = { selTemplate = it },
                landscape = !selUnlimited && selRatio.pageWidth > selRatio.pageHeight,
            )
            if (!selUnlimited) {
                DialogLabel("Paper size & orientation", Modifier.padding(top = 14.dp, bottom = 7.dp))
                PaperSizeChoices(selRatio, onSelect = { selRatio = it })
            }
        }
    }
}
