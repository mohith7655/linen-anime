package com.noteflow.pad.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.noteflow.pad.ui.theme.LinenBrand
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.PaperTheme
import com.noteflow.pad.ui.theme.paperSheet

// The controls that panels, menus, dialogs and the library share. They take their colors from the theme around them.

/** A switch with an ink outline. Leave [onCheckedChange] out where the whole row switches. */
@Composable
fun InkSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    val x by animateDpAsState(if (checked) 18.dp else 0.dp, label = "switch")
    Box(
        modifier = modifier
            .size(width = 44.dp, height = 26.dp)
            .clip(CircleShape)
            .background(if (checked) NoteFlowColors.AccentBlue else NoteFlowColors.ToggleTrackOff)
            .border(2.dp, NoteFlowColors.CardBorder, CircleShape)
            .then(if (onCheckedChange == null) Modifier else Modifier.toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = x)
                .size(26.dp)
                .background(LinenBrand.Paper, CircleShape)
                .border(2.dp, NoteFlowColors.CardBorder, CircleShape),
        )
    }
}

/** A name, a few words about it, and a switch. All of the row switches. */
@Composable
fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, detail: String? = null) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp)
            if (detail != null) {
                Text(detail, color = NoteFlowColors.TextSecondary, fontFamily = NoteFlowFonts.Body, fontSize = 11.5.sp, lineHeight = 15.sp)
            }
        }
        Spacer(Modifier.width(10.dp))
        InkSwitch(checked, onCheckedChange = null)
    }
}

/**
 * A thick round track with a thumb as high as itself. [value] goes from 0 to 1. The [track] shows what the slider changes,
 * over a checkerboard where it can be seen through. Without one it is filled up to the thumb.
 */
@Composable
fun PillSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    track: Brush? = null,
    seeThrough: Boolean = false,
) {
    val changed by rememberUpdatedState(onValueChange)
    val at = value.coerceIn(0f, 1f)
    val outline = NoteFlowColors.CardBorder
    val empty = NoteFlowColors.ToggleTrackOff
    val filled = NoteFlowColors.AccentBlue
    val accent = if (NoteFlowColors.isDark) LinenBrand.SlateNight else LinenBrand.Slate
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .clip(CircleShape)
            .semantics {
                contentDescription = "$label slider"
                progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
                setProgress { changed(it.coerceIn(0f, 1f)); true }
            }
            .pointerInput(Unit) {
                detectTapGestures { changed(((it.x - size.height * 0.5f) / (size.width - size.height).coerceAtLeast(1)).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    changed(((change.position.x - size.height * 0.5f) / (size.width - size.height).coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            },
    ) {
        val r = size.height * 0.5f
        val thumb = Offset(r + at * (size.width - 2f * r), r)
        val line = 1.5.dp.toPx()
        if (seeThrough) {
            val tile = size.height * 0.25f
            for (row in 0 until 4) {
                for (col in 0..(size.width / tile).toInt()) {
                    drawRect(
                        if ((row + col) % 2 == 0) LinenBrand.Paper else LinenBrand.GridLine,
                        Offset(col * tile, row * tile),
                        Size(tile + 0.5f, tile + 0.5f),
                    )
                }
            }
        } else {
            drawRect(empty)
        }
        if (track != null) drawRect(track)
        else drawRoundRect(filled.copy(alpha = 0.28f), size = Size(thumb.x + r, size.height), cornerRadius = CornerRadius(r, r))
        drawRoundRect(outline, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(r, r), Stroke(line))
        val ring = 2.dp.toPx()
        drawCircle(LinenBrand.Pebble, radius = r - ring / 2, center = thumb)
        drawCircle(accent, radius = r * 0.28f, center = thumb)
        drawCircle(LinenBrand.Sumi, radius = r - ring / 2, center = thumb, style = Stroke(ring))
    }
}

/** How much a button matters: the thing to do, another way out, something said quietly, and something that destroys. */
enum class InkButtonStyle { FILLED, OUTLINED, QUIET, DANGER }

@Composable
fun InkButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: InkButtonStyle = InkButtonStyle.FILLED,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 42.dp,
) {
    val container = when (style) {
        InkButtonStyle.FILLED -> NoteFlowColors.AccentBlue
        InkButtonStyle.DANGER -> NoteFlowColors.DangerRed
        InkButtonStyle.OUTLINED -> NoteFlowColors.CardBg
        InkButtonStyle.QUIET -> Color.Transparent
    }
    val content = when (style) {
        InkButtonStyle.FILLED, InkButtonStyle.DANGER -> NoteFlowColors.OnAccent
        InkButtonStyle.OUTLINED -> NoteFlowColors.TextPrimary
        InkButtonStyle.QUIET -> NoteFlowColors.TextSecondary
    }
    // It gets taller only for a second line. By itself Material would keep 48 dp free for every button.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = height),
            shape = RoundedCornerShape(12.dp),
            border = if (style == InkButtonStyle.QUIET) null else BorderStroke(2.dp, NoteFlowColors.CardBorder.copy(alpha = if (enabled) 1f else 0.25f)),
            colors = ButtonDefaults.buttonColors(
                containerColor = container,
                contentColor = content,
                disabledContainerColor = if (style == InkButtonStyle.QUIET) Color.Transparent else NoteFlowColors.ToggleTrackOff.copy(alpha = 0.5f),
                disabledContentColor = NoteFlowColors.TextMuted.copy(alpha = 0.7f),
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        ) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                label, fontFamily = NoteFlowFonts.Body, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Something that can be chosen: soft slate with a slate ring once it is. */
@Composable
fun Modifier.choice(selected: Boolean, cornerRadius: Dp = 10.dp): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .background(if (selected) NoteFlowColors.AccentBlueSoft else NoteFlowColors.CardBg)
        .border(if (selected) 2.dp else 1.5.dp, if (selected) NoteFlowColors.AccentBlue else NoteFlowColors.Divider, shape)
}

/** One line in a control that cannot grow. Where it would be cut off, in a narrow window or with large text, it is only as large as there is room for. */
@Composable
fun FittedText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily = NoteFlowFonts.Body,
    fontWeight: FontWeight? = null,
    lineHeight: TextUnit = 1.2.em,
    overflow: TextOverflow = TextOverflow.Clip,
) = Text(
    text,
    color = color,
    autoSize = TextAutoSize.StepBased(fontSize * 0.5f, fontSize, 0.25.sp),
    fontSize = fontSize,
    fontFamily = fontFamily,
    fontWeight = fontWeight,
    lineHeight = lineHeight,
    maxLines = 1,
    overflow = overflow,
    modifier = modifier,
)

/** A few choices next to each other in one frame. */
@Composable
fun Segments(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(NoteFlowColors.CanvasBlack)
            .border(1.5.dp, NoteFlowColors.Divider, RoundedCornerShape(12.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        content = content,
    )
}

@Composable
fun RowScope.Segment(label: String, selected: Boolean, number: Boolean = false, height: Dp = 32.dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .weight(1f)
            .height(height)
            .clip(shape)
            .background(if (selected) NoteFlowColors.AccentBlueSoft else Color.Transparent)
            .border(2.dp, if (selected) NoteFlowColors.AccentBlue else Color.Transparent, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        FittedText(
            label,
            color = if (selected) NoteFlowColors.TextPrimary else NoteFlowColors.TextSecondary,
            fontSize = 12.5.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
            fontFamily = if (number) NoteFlowFonts.Label else NoteFlowFonts.Body,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

/** A dialog on a sheet of paper, in the dark theme too. */
@Composable
fun PaperDialog(
    title: String,
    onDismiss: () -> Unit,
    confirm: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismiss: @Composable (() -> Unit)? = null,
    content: @Composable (ColumnScope.() -> Unit)? = null,
) = PaperTheme {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier.paperSheet(20.dp),
        shape = RoundedCornerShape(20.dp),
        containerColor = Color.Transparent,
        title = {
            Text(title, color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Title, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 25.sp)
        },
        text = content?.let { { Column(content = it) } },
        confirmButton = confirm,
        dismissButton = dismiss,
    )
}

/** A menu on a slip of paper, in the dark theme too. */
@Composable
fun PaperMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit,
) = PaperTheme {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        // The menu cuts off what lies outside of it, so the shadow has its room inside. It always falls to the right.
        modifier = modifier.absolutePadding(right = 2.dp, bottom = 3.dp).paperSheet(14.dp),
        offset = offset,
        shape = RectangleShape,
        containerColor = Color.Transparent,
        shadowElevation = 0.dp,
        content = content,
    )
}

@Composable
fun PaperMenuItem(label: String, icon: ImageVector, onClick: () -> Unit, danger: Boolean = false) {
    val color = if (danger) NoteFlowColors.DangerRed else NoteFlowColors.TextPrimary
    DropdownMenuItem(
        text = { Text(label, color = color, fontFamily = NoteFlowFonts.Body, fontWeight = FontWeight.Medium, fontSize = 14.sp) },
        leadingIcon = { Icon(icon, null, tint = if (danger) color else NoteFlowColors.TextSecondary, modifier = Modifier.size(18.dp)) },
        onClick = onClick,
    )
}

/** An icon in one of the floating bars. */
@Composable
fun BarButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    width: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    open: Boolean = false,
    iconSize: Dp = 20.dp,
    inset: Dp = 5.dp,
) {
    Box(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .padding(horizontal = 1.dp, vertical = inset)
            .clip(RoundedCornerShape(12.dp))
            .background(if (open) NoteFlowColors.AccentBlueSoft else Color.Transparent)
            .border(2.dp, if (open) NoteFlowColors.AccentBlue else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (enabled) NoteFlowColors.TextPrimary else NoteFlowColors.TextMuted.copy(alpha = 0.38f),
            modifier = Modifier.size(iconSize),
        )
    }
}

/** The same in one of the small bars. */
@Composable
fun SmallBarButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, open: Boolean = false) =
    BarButton(icon, label, onClick, width = 30.dp, modifier = modifier, enabled = enabled, open = open, iconSize = 17.dp, inset = 3.dp)

/** The name of a group of choices in a dialog. */
@Composable
internal fun DialogLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = NoteFlowColors.TextPrimary,
        fontFamily = NoteFlowFonts.Body,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        modifier = modifier,
    )
}

/** A text field with an ink outline as thick as all the others. It turns slate while you type in it. */
@Composable
internal fun InkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val interactions = remember { MutableInteractionSource() }
    val colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = NoteFlowColors.TextPrimary,
        unfocusedTextColor = NoteFlowColors.TextPrimary,
        focusedContainerColor = NoteFlowColors.CardBg,
        unfocusedContainerColor = NoteFlowColors.CardBg,
        cursorColor = NoteFlowColors.AccentBlue,
        focusedBorderColor = NoteFlowColors.AccentBlue,
        unfocusedBorderColor = NoteFlowColors.PopoverBorder,
        focusedLabelColor = NoteFlowColors.AccentBlue,
        unfocusedLabelColor = NoteFlowColors.TextSecondary,
        focusedPlaceholderColor = NoteFlowColors.TextMuted,
        unfocusedPlaceholderColor = NoteFlowColors.TextMuted,
    )
    // The label moves up onto the outline, where half of it stands out above.
    val labelRoom = with(LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() / 2 }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .then(if (label == null) Modifier else Modifier.semantics(mergeDescendants = true) {}.padding(top = labelRoom))
            .defaultMinSize(minWidth = OutlinedTextFieldDefaults.MinWidth, minHeight = OutlinedTextFieldDefaults.MinHeight),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = NoteFlowColors.TextPrimary),
        singleLine = singleLine,
        visualTransformation = visualTransformation,
        interactionSource = interactions,
        cursorBrush = SolidColor(NoteFlowColors.AccentBlue),
        decorationBox = { innerTextField ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = innerTextField,
                enabled = true,
                singleLine = singleLine,
                visualTransformation = visualTransformation,
                interactionSource = interactions,
                label = label?.let { { Text(it, fontFamily = NoteFlowFonts.Body) } },
                placeholder = placeholder?.let { { Text(it) } },
                colors = colors,
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = true,
                        isError = false,
                        interactionSource = interactions,
                        colors = colors,
                        shape = RoundedCornerShape(12.dp),
                        focusedBorderThickness = 2.dp,
                        unfocusedBorderThickness = 2.dp,
                    )
                },
            )
        },
    )
}
