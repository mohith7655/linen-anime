package com.noteflow.pad.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.noteflow.pad.model.EditorTool
import com.noteflow.pad.model.EraserMode
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.inkShadow
import com.noteflow.pad.ui.theme.outlinedPaper
import kotlin.math.PI
import kotlin.math.sin

/** Sizes of the bar across the top, and of the second bar that floats over the page below it. */
object EditorBars {
    val SIDE = 10.dp
    val GAP = 8.dp

    /** The bar across the top follows the theme, like the one of the library. The strip with the clock above it has its color. */
    val TOP_BAR_HEIGHT = 62.dp

    /** The ink line along the lower edge of that bar. The tools stand on it. */
    val TOP_BAR_LINE = 2.dp

    /** The second bar has a large pill and two small ones below it. Panels start in one of these rows too. */
    val HEIGHT = 48.dp
    val PADDING = 8.dp
    val SMALL_HEIGHT = 32.dp
    val SECOND_ROW = TOP_BAR_HEIGHT + GAP
    val THIRD_ROW = SECOND_ROW + HEIGHT + GAP
    val BELOW_SECOND_BAR = THIRD_ROW + SMALL_HEIGHT + GAP

    private val SMALL_SIDE = 22.dp
    private val MIN_SLOT = 30.dp
    private val MAX_SLOT = 36.dp

    /** The width of each of the [places] in the large pill, so that all fit into [room] if they can. Otherwise they scroll. */
    fun slot(room: Dp, places: Int): Dp = ((room - PADDING * 2) / places).coerceIn(MIN_SLOT, MAX_SLOT)

    /** The small pills stand a little further in than the large one, if [width] leaves room for that. */
    fun smallSide(width: Dp): Dp = if (width < 420.dp) SIDE else SMALL_SIDE
}

/**
 * How the bar across the top divides its [width] between "back", the [tools] with the [colors] behind them, the button for the
 * second bar, and four buttons on the right. The ends keep their size and the gaps between the tools take up the rest.
 */
class TopBarSizes(width: Dp, tools: List<EditorTool>, colors: Int) {
    private val places = tools.size + colors
    private val figures = tools.fold(0.dp) { sum, tool -> sum + BarTools.widthOf(tool).dp } + COLOR * colors + BEFORE_COLORS
    private val small = width < figures + ROOMY_ENDS + MIN_GAP * places

    val back = if (small) 46.dp else 57.dp
    val button = if (small) 38.dp else 45.5.dp
    val end = if (small) 4.dp else 6.dp
    val toggle = if (small) 32.dp else 36.dp

    private val middle = width - back - button * 4 - end
    private val free = middle - toggle - figures

    /** The room that a tool or color takes up besides its own width. */
    private val gap = when {
        free - MARGINS >= USUAL_GAP * places -> minOf((free - MARGINS) / places, MAX_GAP)
        free >= MIN_GAP * places -> minOf(free / places, USUAL_GAP)
        else -> USUAL_GAP
    }

    /** Whether the tools don't fit next to each other. Then they scroll sideways. */
    val scrolls = free < MIN_GAP * places

    /** The room before the first tool. The tools and colors stand in the middle, unless the button behind them needs that room. */
    val start = if (scrolls) 0.dp else {
        val spare = free - gap * places
        minOf((spare + toggle) / 2, maxOf(spare - 5.5.dp, spare / 2))
    }

    val color = COLOR + gap

    fun tool(tool: EditorTool): Dp = BarTools.widthOf(tool).dp + gap

    internal companion object {
        val BEFORE_COLORS = 11.dp
        private val COLOR = 14.dp
        private val MARGINS = 36.5.dp
        private val MIN_GAP = 18.dp
        private val USUAL_GAP = 22.dp
        private val MAX_GAP = 34.dp

        /** Everything in a bar with enough room except its tools and colors. */
        private val ROOMY_ENDS = 57.dp + 45.5.dp * 4 + 6.dp + 36.dp
    }
}

/** For controls that float over the page: the pen never writes through them, not even between their buttons. */
fun Modifier.overPage(): Modifier = pointerInput(Unit) {}

/**
 * Two quick taps on a free spot of a bar. As on the page, what counts is when the finger came and went, not when the app gets
 * around to it. So it also works at the moment when a page is being saved.
 */
fun Modifier.onDoubleTap(key: Any?, onDoubleTap: () -> Unit): Modifier = pointerInput(key) {
    var tappedAt = 0L
    var tappedSpot = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown()
        val up = waitForUpOrCancellation()
        val isTap = up != null && up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
        val isSecond = isTap && down.uptimeMillis - tappedAt <= viewConfiguration.doubleTapTimeoutMillis &&
            (down.position - tappedSpot).getDistance() <= 44.dp.toPx()
        tappedAt = if (isTap && !isSecond) up.uptimeMillis else 0L
        tappedSpot = down.position
        if (isSecond) onDoubleTap()
    }
}

/**
 * The bar across the top. Its ends stay where they are. Where there is not enough room for the [tools] they scroll, and what
 * comes [afterTools] stays in sight.
 */
@Composable
fun TopBar(
    sizes: TopBarSizes,
    modifier: Modifier = Modifier,
    back: @Composable () -> Unit,
    tools: @Composable RowScope.() -> Unit,
    afterTools: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) = CompositionLocalProvider(LocalContentColor provides NoteFlowColors.TextPrimary) {
    val bar = NoteFlowColors.ToolbarDark
    val line = NoteFlowColors.CardBorder
    Row(
        modifier
            .fillMaxWidth()
            .height(EditorBars.TOP_BAR_HEIGHT)
            .background(bar)
            .drawWithContent {
                drawContent()
                val thick = EditorBars.TOP_BAR_LINE.toPx()
                drawRect(line, Offset(0f, size.height - thick), Size(size.width, thick))
            }
            .overPage(),
    ) {
        back()
        Row(Modifier.weight(1f).fillMaxHeight()) {
            Spacer(Modifier.width(sizes.start))
            val scroll = rememberScrollState()
            Row(Modifier.weight(1f, fill = false).fillMaxHeight().fadesWhereMore(scroll, bar).horizontalScroll(scroll), content = tools)
            afterTools()
        }
        actions()
        Spacer(Modifier.width(sizes.end))
    }
}

/** What scrolls fades into the [bar] at an edge behind which there is more. */
private fun Modifier.fadesWhereMore(scroll: ScrollState, bar: Color): Modifier = drawWithContent {
    drawContent()
    val room = 22.dp.toPx()
    // Not Color.Transparent, which is black and would leave a shadow on a light bar.
    val nothing = bar.copy(alpha = 0f)
    val leftToRight = layoutDirection == LayoutDirection.Ltr
    if (if (leftToRight) scroll.canScrollBackward else scroll.canScrollForward) {
        drawRect(Brush.horizontalGradient(listOf(bar, nothing), endX = room), size = Size(room, size.height))
    }
    if (if (leftToRight) scroll.canScrollForward else scroll.canScrollBackward) {
        val from = size.width - room
        drawRect(Brush.horizontalGradient(listOf(nothing, bar), startX = from, endX = size.width), Offset(from, 0f), Size(room, size.height))
    }
}

/** A tool in the bar across the top. It stands on the lower edge of the bar, and the one in use rises. */
@Composable
fun ToolButton(
    tool: EditorTool,
    selected: Boolean,
    inkColor: Color,
    eraserMode: EraserMode,
    onClick: () -> Unit,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val inUse by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.58f, stiffness = 420f), label = "tool_in_use")
    val onDark = NoteFlowColors.isDark
    Canvas(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = tool.label
                this.selected = selected
            },
    ) {
        val dp = density
        val tip = Offset(size.width / 2f, size.height - (BarTools.REST + (BarTools.RAISED - BarTools.REST) * inUse) * dp)
        clipRect {
            withTransform({
                translate(tip.x, tip.y)
                scale(dp, dp, pivot = Offset.Zero)
            }) { drawBarTool(tool, inkColor, inUse, onDark, eraserMode) }
        }
    }
}

/** How far down the colors stand in the bar across the top, and the button behind them. */
private val COLORS_AT = 38.dp

/** One of the three colors. Tapping the one in use opens the color picker. */
@Composable
fun InkOrbButton(
    color: Color,
    selected: Boolean,
    description: String,
    onClick: () -> Unit,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val inUse by animateFloatAsState(if (selected) 1f else 0f, tween(160), label = "color_in_use")
    val onDark = NoteFlowColors.isDark
    val ring = NoteFlowColors.AccentBlue
    Canvas(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = description
                this.selected = selected
            },
    ) {
        drawBarColor(Offset(size.width / 2f, COLORS_AT.toPx()), radius = 9.9.dp.toPx(), color, inUse, ring, onDark)
    }
}

/** A button at one of the ends of the bar across the top. Its icon stands in the middle, or [shift] to the right of it. */
@Composable
fun TopBarButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    width: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    open: Boolean = false,
    tint: Color = NoteFlowColors.TextPrimary,
    shift: Dp = 0.dp,
) {
    Box(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            // The icons stand below the middle, as the tools do.
            .padding(start = 1.dp, end = 1.dp, top = 15.dp, bottom = 5.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (open) NoteFlowColors.AccentBlueSoft else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) tint else NoteFlowColors.TextMuted.copy(alpha = 0.5f), modifier = Modifier.offset(x = shift).size(24.dp))
    }
}

/** The small button behind the third color, which shows and hides the second bar. */
@Composable
fun SecondBarToggleButton(
    expanded: Boolean,
    onClick: () -> Unit,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(top = COLORS_AT - TOGGLE_SIZE / 2),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .size(TOGGLE_SIZE)
                .clip(CircleShape)
                .background(if (expanded) NoteFlowColors.TextPrimary else NoteFlowColors.CardBg)
                .border(1.dp, if (expanded) NoteFlowColors.TextPrimary else NoteFlowColors.TextMuted, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (expanded) LinenIcons.ChevronUp else LinenIcons.ChevronDown,
                contentDescription = if (expanded) "Hide second bar" else "Show second bar",
                tint = if (expanded) NoteFlowColors.ToolbarDark else NoteFlowColors.TextPrimary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

private val TOGGLE_SIZE = 22.dp

/** A bar with round ends that floats over the page. It [scrolls] sideways where its buttons need more room than there is. */
@Composable
fun FloatingPill(
    modifier: Modifier = Modifier,
    height: Dp = EditorBars.HEIGHT,
    padding: Dp = EditorBars.PADDING,
    scrolls: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .height(height)
            .inkShadow(NoteFlowColors.ShadowColor, height / 2)
            .overPage()
            .outlinedPaper(NoteFlowColors.PopoverBg, NoteFlowColors.PopoverBorder, height / 2)
            // What scrolls ends below the middle of the outline. At its edge it would shine through on a dark page.
            .then(if (scrolls) Modifier.padding(horizontal = 1.dp).clip(RoundedCornerShape(height / 2)).horizontalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = if (scrolls) padding - 1.dp else padding),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * Switches converting on and off, with the page button, the font and other options one tap away. In a cocoa frame while on,
 * crossed out while off. The wand waves while handwriting is being read.
 */
@Composable
fun BeautifyButton(
    on: Boolean,
    busy: Boolean,
    optionsOpen: Boolean,
    onSwitch: (Boolean) -> Unit,
    onOptions: () -> Unit,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .padding(horizontal = 1.dp, vertical = 5.dp)
            .clip(shape)
            .background(if (on || optionsOpen) NoteFlowColors.AccentBlueSoft else Color.Transparent)
            .border(if (on || optionsOpen) 2.dp else 1.5.dp, if (on || optionsOpen) NoteFlowColors.AccentBlue else NoteFlowColors.Divider, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .weight(1.2f)
                .fillMaxHeight()
                .toggleable(value = on, role = Role.Switch, onValueChange = onSwitch)
                .semantics { contentDescription = "Beautify as I write" },
            contentAlignment = Alignment.Center,
        ) {
            val wand = if (on) LinenIcons.Wand else LinenIcons.WandOff
            val tint = if (on) NoteFlowColors.TextPrimary else NoteFlowColors.TextMuted
            if (busy) {
                val phase by rememberInfiniteTransition(label = "wand").animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(durationMillis = 900, easing = LinearEasing), RepeatMode.Restart),
                    label = "wand_phase",
                )
                Icon(wand, null, tint = tint, modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = 14f * sin(phase * 2f * PI.toFloat()) })
            } else {
                Icon(wand, null, tint = tint, modifier = Modifier.size(20.dp))
            }
        }
        Box(
            Modifier
                .width(1.5.dp)
                .height(18.dp)
                .background(if (on || optionsOpen) NoteFlowColors.AccentBlue.copy(alpha = 0.35f) else NoteFlowColors.Divider),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clickable(role = Role.Button, onClick = onOptions),
            contentAlignment = Alignment.Center,
        ) {
            Icon(LinenIcons.ChevronDown, contentDescription = "Beautify options", tint = NoteFlowColors.TextSecondary, modifier = Modifier.size(18.dp))
        }
    }
}
