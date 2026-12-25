package com.noteflow.pad.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.PaperTheme
import com.noteflow.pad.ui.theme.paperSheet
import kotlinx.coroutines.launch

// What the panels of the editor have in common.

/** The sheet of paper that a panel is on, in the dark theme too. */
@Composable
internal fun PanelSheet(width: Dp, modifier: Modifier, content: @Composable () -> Unit) = PaperTheme {
    // Unlike a plain box, a surface keeps the pen and screen readers away from what it covers.
    Surface(modifier.width(width).paperSheet(18.dp), color = Color.Transparent, content = content)
}

/** The content of a panel, which scrolls where the screen is too low for it. An arrow shows that there is more below. */
@Composable
internal fun ScrollingPanel(horizontal: Dp, vertical: Dp, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    // A little empty space at the end is not worth an arrow.
    val sliver = with(LocalDensity.current) { 24.dp.toPx() }
    val hasMore by remember(scroll, sliver) {
        derivedStateOf { scroll.maxValue != Int.MAX_VALUE && scroll.maxValue - scroll.value > sliver }
    }
    // With margins it fills a whole sheet. The fade then ends where the paper does, below the middle of the outline.
    val paper = if (horizontal == 0.dp) Modifier else Modifier
        .padding(start = 1.dp, end = 1.dp, bottom = 1.dp)
        .clip(RoundedCornerShape(bottomStart = 17.dp, bottomEnd = 17.dp))
    Box {
        Column(
            modifier = Modifier.verticalScroll(scroll).padding(horizontal = horizontal, vertical = vertical),
            content = content,
        )
        AnimatedVisibility(
            visible = hasMore,
            enter = fadeIn(),
            exit = fadeOut(),
            // Screen readers scroll by themselves.
            modifier = Modifier.align(Alignment.BottomCenter).then(paper).fillMaxWidth().clearAndSetSemantics { },
        ) {
            Box(
                modifier = Modifier
                    .height(56.dp)
                    .background(Brush.verticalGradient(listOf(NoteFlowColors.PopoverBg.copy(alpha = 0f), NoteFlowColors.PopoverBg))),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Icon(
                    LinenIcons.ChevronDown,
                    contentDescription = null,
                    tint = NoteFlowColors.TextPrimary,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .clip(CircleShape)
                        .background(NoteFlowColors.PopoverBg)
                        .border(1.5.dp, NoteFlowColors.CardBorder, CircleShape)
                        .clickable { scope.launch { scroll.animateScrollTo(scroll.maxValue) } }
                        .padding(5.dp)
                        .size(18.dp),
                )
            }
        }
    }
}

/** The name of a setting, or of a few that belong together. */
@Composable
internal fun SettingName(name: String) = Text(
    name,
    color = NoteFlowColors.TextPrimary,
    fontFamily = NoteFlowFonts.Body,
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.sp,
    lineHeight = 18.sp,
)

/** The name of a setting, and at the end of the line what it is set to. */
@Composable
internal fun SettingLabel(name: String, reading: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingName(name)
        Text(
            reading,
            color = NoteFlowColors.TextPrimary,
            fontFamily = NoteFlowFonts.Label,
            fontWeight = FontWeight.Bold,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
        )
    }
}

/** A setting with a [PillSlider] below its name. */
@Composable
internal fun SettingSlider(
    name: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    reading: String? = null,
    track: Brush? = null,
    seeThrough: Boolean = false,
) {
    Column {
        if (reading == null) SettingName(name) else SettingLabel(name, reading)
        Spacer(Modifier.height(6.dp))
        PillSlider(value, onValueChange, label = name, track = track, seeThrough = seeThrough)
    }
}

/** The colors of a [PillSlider], from where its thumb starts to where it ends, so that the thumb is always on the color it picks. */
internal fun sliderTrack(colors: List<Color>): Brush = object : ShaderBrush() {
    override fun createShader(size: Size) =
        LinearGradientShader(Offset(size.height / 2f, 0f), Offset(size.width - size.height / 2f, 0f), colors)
}
