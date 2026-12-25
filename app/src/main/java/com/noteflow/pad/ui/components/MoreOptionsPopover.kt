package com.noteflow.pad.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.model.AppThemeMode
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.BeautifyFont
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts

/** The overflow panel: paper, page size, inserting, clearing and app settings. Beautify has a panel of its own. */
@Composable
fun MoreOptionsPopover(
    paperColor: PaperColor,
    paperTemplate: PaperTemplate,
    aspectRatio: AspectRatioOption,
    drawWithFingers: Boolean,
    twoFingerUndo: Boolean,
    fullScreenPage: Boolean,
    /** Font for converted handwriting, or null where nothing is converted. */
    beautifyFont: BeautifyFont?,
    onOpenBeautify: () -> Unit,
    onPaperColorChange: (PaperColor) -> Unit,
    onPaperTemplateChange: (PaperTemplate) -> Unit,
    onAspectRatioChange: (AspectRatioOption) -> Unit,
    onInsertImage: () -> Unit,
    onInsertText: () -> Unit,
    onInsertShape: (ShapeKind) -> Unit,
    onClearContent: () -> Unit,
    onDrawWithFingersChange: (Boolean) -> Unit,
    onTwoFingerUndoChange: (Boolean) -> Unit,
    onFullScreenPageChange: (Boolean) -> Unit,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showShapes by remember { mutableStateOf(false) }
    var showPaperSizes by remember { mutableStateOf(false) }

    PanelSheet(316.dp, modifier) {
        ScrollingPanel(horizontal = 18.dp, vertical = 13.dp) {
            NameAndValue {
                SettingName("Select background")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PaperColor.entries.forEach { color ->
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { onPaperColorChange(color) }
                                .border(2.dp, if (color == paperColor) NoteFlowColors.AccentBlue else Color.Transparent, CircleShape)
                                .padding(5.dp)
                                .background(Color(color.bgArgb), CircleShape)
                                .border(1.5.dp, NoteFlowColors.CardBorder, CircleShape),
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                PaperTemplate.entries.forEach { template ->
                    TemplateThumbnail(
                        template = template,
                        paperColor = paperColor,
                        selected = template == paperTemplate,
                        onClick = { onPaperTemplateChange(template) },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            NameAndValue(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showPaperSizes = !showPaperSizes },
            ) {
                Column(Modifier.padding(end = 8.dp)) {
                    RowText("Page size", weight = FontWeight.SemiBold)
                    Text("This page only", color = NoteFlowColors.TextSecondary, fontFamily = NoteFlowFonts.Body, fontSize = 11.5.sp, lineHeight = 15.sp)
                }
                CurrentValue(
                    aspectRatio.label,
                    icon = if (showPaperSizes) LinenIcons.ChevronUp else LinenIcons.Unfold,
                    description = "Choose paper size",
                )
            }
            AnimatedVisibility(visible = showPaperSizes) {
                PaperSizeChoices(
                    selected = aspectRatio,
                    onSelect = {
                        onAspectRatioChange(it)
                        showPaperSizes = false
                    },
                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
                )
            }

            Separator()
            ActionRow("Insert image", LinenIcons.Image, onClick = onInsertImage)
            ActionRow("Insert text", LinenIcons.Text, onClick = onInsertText)
            ActionRow("Insert shape", LinenIcons.RoundedBox, onClick = { showShapes = !showShapes })
            AnimatedVisibility(visible = showShapes) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(NoteFlowColors.CanvasBlack)
                        .border(1.5.dp, NoteFlowColors.Divider, RoundedCornerShape(12.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val items = listOf(
                        ShapeKind.RECTANGLE to LinenIcons.Rectangle,
                        ShapeKind.ROUNDED_RECT to LinenIcons.RoundedBox,
                        ShapeKind.CIRCLE to LinenIcons.Circle,
                        ShapeKind.LINE to LinenIcons.Line,
                        ShapeKind.ARROW to LinenIcons.Arrow,
                        ShapeKind.TRIANGLE to LinenIcons.Triangle,
                    )
                    items.forEach { (kind, icon) ->
                        IconButton(
                            onClick = {
                                showShapes = false
                                onInsertShape(kind)
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(icon, contentDescription = kind.label, tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
            ActionRow("Clear page content", LinenIcons.Delete, danger = true, onClick = onClearContent)

            Separator()
            if (beautifyFont != null) {
                NameAndValue(
                    Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenBeautify),
                ) {
                    RowText("Beautify options")
                    CurrentValue(beautifyFont.label, icon = LinenIcons.ChevronRight, description = null)
                }
                Separator()
            }

            SwitchRow("Draw with fingers", checked = drawWithFingers, onCheckedChange = onDrawWithFingersChange)
            SwitchRow("Tap with two fingers to undo", checked = twoFingerUndo, onCheckedChange = onTwoFingerUndoChange)
            SwitchRow("Full-screen page", checked = fullScreenPage, onCheckedChange = onFullScreenPageChange)

            Separator()
            SettingName("App theme")
            Spacer(Modifier.height(6.dp))
            Segments(Modifier.fillMaxWidth()) {
                AppThemeMode.entries.forEach { mode ->
                    Segment(mode.label, selected = mode == themeMode) { onThemeModeChange(mode) }
                }
            }
        }
    }
}

/** A sheet of the paper in use with one of the patterns on it. */
@Composable
private fun TemplateThumbnail(
    template: PaperTemplate,
    paperColor: PaperColor,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val line = Color(paperColor.lineArgb)
    val shape = RoundedCornerShape(10.dp)
    val sheet = if (selected) RoundedCornerShape(6.dp) else shape
    Box(
        modifier = Modifier
            .size(width = 58.dp, height = 74.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            // The ring stands off the paper, so that it is clear on black paper too.
            .then(if (selected) Modifier.border(2.dp, NoteFlowColors.AccentBlue, shape).padding(4.dp) else Modifier)
            .clip(sheet)
            .background(Color(paperColor.bgArgb))
            .border(1.2.dp, NoteFlowColors.CardBorder.copy(alpha = 0.45f), sheet),
    ) {
        Canvas(modifier = Modifier.matchParentSize().padding(6.dp)) {
            when (template) {
                PaperTemplate.BLANK -> Unit
                PaperTemplate.DOTTED -> {
                    for (r in 1..6) for (c in 1..4) {
                        drawCircle(line, radius = 1.6f, center = Offset(c * size.width / 5f, r * size.height / 7f))
                    }
                }
                PaperTemplate.LINED -> {
                    for (r in 1..7) {
                        val y = r * size.height / 8f
                        drawLine(line, Offset(2f, y), Offset(size.width - 2f, y), strokeWidth = 1.5f)
                    }
                }
                PaperTemplate.GRID -> {
                    for (c in 1..5) {
                        val x = c * size.width / 6f
                        drawLine(line, Offset(x, 2f), Offset(x, size.height - 2f), strokeWidth = 1f)
                    }
                    for (r in 1..7) {
                        val y = r * size.height / 8f
                        drawLine(line, Offset(2f, y), Offset(size.width - 2f, y), strokeWidth = 1f)
                    }
                }
            }
        }
    }
}

@Composable
private fun Separator() = HorizontalDivider(color = NoteFlowColors.Divider, modifier = Modifier.padding(vertical = 5.dp))

@Composable
private fun RowText(label: String, color: Color = NoteFlowColors.TextPrimary, weight: FontWeight = FontWeight.Medium) =
    Text(label, color = color, fontFamily = NoteFlowFonts.Body, fontWeight = weight, fontSize = 14.sp, lineHeight = 18.sp)

/** A name on the left and what it is set to on the right, or below it where large text leaves no room for both. */
@Composable
private fun NameAndValue(modifier: Modifier = Modifier, content: @Composable () -> Unit) = FlowRow(
    modifier = Modifier.fillMaxWidth().then(modifier),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalArrangement = Arrangement.Center,
    itemVerticalAlignment = Alignment.CenterVertically,
) { content() }

/** What a row is set to, and an icon that says how it opens. */
@Composable
private fun CurrentValue(value: String, icon: ImageVector, description: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            value,
            color = NoteFlowColors.TextSecondary,
            fontFamily = NoteFlowFonts.Label,
            fontWeight = FontWeight.Medium,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
        )
        Spacer(Modifier.width(4.dp))
        Icon(icon, contentDescription = description, tint = NoteFlowColors.TextSecondary, modifier = Modifier.size(16.dp))
    }
}

/** Something to do with the page. */
@Composable
private fun ActionRow(label: String, icon: ImageVector, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) NoteFlowColors.DangerRed else NoteFlowColors.TextPrimary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (danger) color else NoteFlowColors.TextSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        RowText(label, color = color)
    }
}
