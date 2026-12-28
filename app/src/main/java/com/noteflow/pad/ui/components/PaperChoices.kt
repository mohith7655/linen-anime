package com.noteflow.pad.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.SuminekoBrand

// What a page looks like: its color, its pattern and its size. The same choices for a new note, a notebook and a single page.

@Composable
fun PaperColorChoices(selected: PaperColor, onSelect: (PaperColor) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PaperColor.entries.forEach { color ->
            val chosen = color == selected
            Row(
                modifier = Modifier
                    .weight(1f)
                    .choice(chosen)
                    .selectable(selected = chosen, role = Role.RadioButton) { onSelect(color) }
                    .padding(vertical = 9.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(17.dp)
                        .background(Color(color.bgArgb), CircleShape)
                        .border(1.5.dp, SuminekoBrand.Ink, CircleShape),
                )
                Spacer(Modifier.width(7.dp))
                ChoiceLabel(color.label, chosen)
            }
        }
    }
}

/** The patterns on the paper that they will be on. The sheets lie on their side for a [landscape] page. */
@Composable
fun PaperTemplateChoices(
    selected: PaperTemplate,
    paperColor: PaperColor,
    onSelect: (PaperTemplate) -> Unit,
    modifier: Modifier = Modifier,
    landscape: Boolean = false,
) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PaperTemplate.entries.forEach { template ->
            val chosen = template == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    .choice(chosen)
                    .selectable(selected = chosen, role = Role.RadioButton) { onSelect(template) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MiniPaperPreview(
                    paperColor = paperColor,
                    template = template,
                    modifier = Modifier.size(width = if (landscape) 44.dp else 34.dp, height = if (landscape) 32.dp else 42.dp),
                )
                Spacer(Modifier.height(5.dp))
                ChoiceLabel(template.label, chosen)
            }
        }
    }
}

@Composable
fun PaperSizeChoices(selected: AspectRatioOption, onSelect: (AspectRatioOption) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NoteFlowColors.CanvasBlack)
            .border(1.5.dp, NoteFlowColors.Divider, RoundedCornerShape(12.dp))
            .padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AspectRatioOption.selectableOptions.chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { size ->
                    val chosen = size == selected
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .choice(chosen, cornerRadius = 8.dp)
                            .selectable(selected = chosen, role = Role.RadioButton) { onSelect(size) }
                            .padding(horizontal = 9.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        // A small sheet, standing or lying
                        val wide = if (size.pageWidth > size.pageHeight) 14.dp else if (size.pageWidth == size.pageHeight) 11.dp else 9.dp
                        val high = if (size.pageHeight > size.pageWidth) 13.dp else if (size.pageWidth == size.pageHeight) 11.dp else 9.dp
                        // All labels begin at the same place.
                        Box(Modifier.width(14.dp), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier
                                    .size(width = wide, height = high)
                                    .border(1.5.dp, if (chosen) NoteFlowColors.TextPrimary else NoteFlowColors.TextMuted, RoundedCornerShape(2.dp)),
                            )
                        }
                        ChoiceLabel(size.label.replace(" Portrait", " V").replace(" Landscape", " H"), chosen)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ChoiceLabel(text: String, chosen: Boolean) = Text(
    text,
    color = if (chosen) NoteFlowColors.TextPrimary else NoteFlowColors.TextSecondary,
    fontFamily = NoteFlowFonts.Body,
    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
    fontSize = 12.sp,
    lineHeight = 15.sp,
    maxLines = 1,
)

/** A small sheet of the real paper. */
@Composable
fun MiniPaperPreview(
    paperColor: PaperColor,
    template: PaperTemplate,
    modifier: Modifier = Modifier,
) {
    val line = Color(paperColor.lineArgb)
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(Color(paperColor.bgArgb))
            .border(1.5.dp, SuminekoBrand.Ink.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
            .padding(3.dp)
            .fillMaxSize(),
    ) {
        when (template) {
            PaperTemplate.BLANK -> Unit
            PaperTemplate.DOTTED -> {
                for (r in 1..4) for (c in 1..3) {
                    drawCircle(line, radius = 1.4f, center = Offset(c * size.width / 4f, r * size.height / 5f))
                }
            }
            PaperTemplate.LINED -> {
                for (r in 1..5) {
                    val y = r * size.height / 6f
                    drawLine(line, Offset(1f, y), Offset(size.width - 1f, y), strokeWidth = 1.2f)
                }
            }
            PaperTemplate.GRID -> {
                for (c in 1..3) {
                    val x = c * size.width / 4f
                    drawLine(line, Offset(x, 1f), Offset(x, size.height - 1f), strokeWidth = 1f)
                }
                for (r in 1..4) {
                    val y = r * size.height / 5f
                    drawLine(line, Offset(1f, y), Offset(size.width - 1f, y), strokeWidth = 1f)
                }
            }
        }
    }
}
