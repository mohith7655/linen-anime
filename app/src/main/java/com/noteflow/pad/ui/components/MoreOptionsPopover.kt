package com.noteflow.pad.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.ChangeHistory
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HorizontalRule
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.RoundedCorner
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.engine.ModelStatus
import com.noteflow.pad.model.AspectRatioOption
import com.noteflow.pad.model.BeautifyFont
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.RecognitionLanguage
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.ui.theme.LinenBrand
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.brutalistShadow

/**
 * Exact replica of the Overflow `⋮` popover from Image 2, now housing the
 * Auto-Beautify (text beautify) controls cleanly inside so the top toolbar
 * stays 100% minimal & identical to Image 1!
 */
@Composable
fun MoreOptionsPopover(
    paperColor: PaperColor,
    paperTemplate: PaperTemplate,
    aspectRatio: AspectRatioOption,
    drawWithFingers: Boolean,
    twoFingerUndo: Boolean,
    // Auto-Beautify state & callbacks moved here from top bar!
    autoBeautify: Boolean,
    showAutoBeautify: Boolean = true,
    beautifyFont: BeautifyFont,
    recLanguage: RecognitionLanguage,
    pauseMs: Int,
    modelStatus: ModelStatus,
    onAutoBeautifyChange: (Boolean) -> Unit,
    onBeautifyFontChange: (BeautifyFont) -> Unit,
    onRecLanguageChange: (RecognitionLanguage) -> Unit,
    onPauseMsChange: (Int) -> Unit,
    onDownloadModel: () -> Unit,
    onPaperColorChange: (PaperColor) -> Unit,
    onPaperTemplateChange: (PaperTemplate) -> Unit,
    onAspectRatioChange: (AspectRatioOption) -> Unit,
    onInsertImage: () -> Unit,
    onInsertText: () -> Unit,
    onInsertShape: (ShapeKind) -> Unit,
    onBeautifyAll: () -> Unit,
    onClearContent: () -> Unit,
    onDrawWithFingersChange: (Boolean) -> Unit,
    onTwoFingerUndoChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showShapes by remember { mutableStateOf(false) }
    var showPaperSizes by remember { mutableStateOf(false) }
    var showBeautifyDetails by remember { mutableStateOf(false) }

    // Linen Neo-Brutalist More Options Card
    Surface(
        modifier = modifier
            .width(316.dp)
            .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 4.dp, offsetY = 4.dp, cornerRadius = 16.dp)
            .border(2.dp, NoteFlowColors.PopoverBorder, RoundedCornerShape(16.dp)),
        color = NoteFlowColors.PopoverBg,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 13.dp),
        ) {
            // Select background row (White / Cream / Black swatches matching Image 2!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Select background", color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PaperColor.entries.forEach { pc ->
                        val selected = pc == paperColor
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .border(
                                    width = if (selected) 2.5.dp else 1.2.dp,
                                    color = if (selected) LinenBrand.Vermilion else NoteFlowColors.CardBorder.copy(alpha = 0.5f),
                                    shape = CircleShape,
                                )
                                .padding(if (selected) 2.5.dp else 0.dp)
                                .clip(CircleShape)
                                .background(Color(pc.bgArgb))
                                .clickable { onPaperColorChange(pc) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 4 Template Thumbnails: Blank, Dotted, Ruled, Grid (Image 2!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                PaperTemplate.entries.forEach { tmpl ->
                    TemplateThumbnail(
                        template = tmpl,
                        paperColor = paperColor,
                        selected = tmpl == paperTemplate,
                        onClick = { onPaperTemplateChange(tmpl) },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Expandable Paper Size / Aspect Ratio picker (Portrait + Landscape: A4, A5, Letter, 16:10, 4:3, Square!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showPaperSizes = !showPaperSizes }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Page size", color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                    Text("This page only", color = NoteFlowColors.TextMuted, fontFamily = NoteFlowFonts.JetBrainsMono, fontSize = 10.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        aspectRatio.label,
                        color = NoteFlowColors.TextSecondary,
                        fontFamily = NoteFlowFonts.JetBrainsMono,
                        fontSize = 11.5.sp,
                    )
                    Spacer(Modifier.width(3.dp))
                    Icon(
                        imageVector = if (showPaperSizes) Icons.Outlined.ExpandLess else Icons.Outlined.UnfoldMore,
                        contentDescription = "Choose paper size",
                        tint = NoteFlowColors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            AnimatedVisibility(visible = showPaperSizes) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(NoteFlowColors.CanvasBlack)
                        .border(1.5.dp, NoteFlowColors.CardBorder, RoundedCornerShape(12.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AspectRatioOption.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            pair.forEach { opt ->
                                val selected = opt == aspectRatio
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (selected) LinenBrand.Marigold else NoteFlowColors.CardBg)
                                        .border(
                                            1.5.dp,
                                            if (selected) LinenBrand.JetInk else NoteFlowColors.Divider,
                                            RoundedCornerShape(9.dp),
                                        )
                                        .clickable {
                                            onAspectRatioChange(opt)
                                            showPaperSizes = false
                                        }
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    // Tiny proportional orientation glyph (Portrait / Landscape / Square)
                                    val wDp = if (opt.pageWidth > opt.pageHeight) 14.dp else if (opt.pageWidth == opt.pageHeight) 11.dp else 9.dp
                                    val hDp = if (opt.pageHeight > opt.pageWidth) 13.dp else if (opt.pageWidth == opt.pageHeight) 11.dp else 9.dp
                                    Box(
                                        modifier = Modifier
                                            .size(width = wDp, height = hDp)
                                            .border(1.2.dp, if (selected) LinenBrand.JetInk else NoteFlowColors.TextSecondary, RoundedCornerShape(2.dp)),
                                    )
                                    Text(
                                        text = opt.label
                                            .replace("Default (Vertical)", "Default")
                                            .replace(" Portrait", " V")
                                            .replace(" Landscape", " H"),
                                        color = if (selected) LinenBrand.JetInk else NoteFlowColors.TextPrimary,
                                        fontFamily = NoteFlowFonts.JetBrainsMono,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 10.5.sp,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = NoteFlowColors.Divider, modifier = Modifier.padding(vertical = 5.dp))

            MenuActionRow("Insert image", onClick = onInsertImage)
            MenuActionRow("Insert text", onClick = onInsertText)
            MenuActionRow("Insert shape", onClick = { showShapes = !showShapes })

            AnimatedVisibility(visible = showShapes) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(NoteFlowColors.CanvasBlack)
                        .border(1.5.dp, NoteFlowColors.CardBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val items = listOf(
                        ShapeKind.RECTANGLE to Icons.Outlined.CropSquare,
                        ShapeKind.ROUNDED_RECT to Icons.Outlined.RoundedCorner,
                        ShapeKind.CIRCLE to Icons.Outlined.Circle,
                        ShapeKind.LINE to Icons.Outlined.HorizontalRule,
                        ShapeKind.ARROW to Icons.Outlined.NorthEast,
                        ShapeKind.TRIANGLE to Icons.Outlined.ChangeHistory,
                    )
                    items.forEach { (kind, icon) ->
                        IconButton(
                            onClick = {
                                showShapes = false
                                onInsertShape(kind)
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(icon, contentDescription = kind.label, tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }

            MenuActionRow("Clear page content", onClick = onClearContent)

            HorizontalDivider(color = NoteFlowColors.Divider, modifier = Modifier.padding(vertical = 6.dp))

            if (showAutoBeautify) {
                // === AUTO-BEAUTIFY (NOTEBOOKS ONLY — hidden on Drawing Canvas) ===
                ToggleMenuRow(
                    label = "Auto-beautify text",
                    checked = autoBeautify,
                    onCheckedChange = onAutoBeautifyChange,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showBeautifyDetails = !showBeautifyDetails }
                        .padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val linkColor = if (NoteFlowColors.isDark) LinenBrand.Marigold else LinenBrand.Cobalt
                    Text(
                        "Beautify options (${BeautifyFont.fromId(beautifyFont.id).label})",
                        color = linkColor,
                        fontFamily = NoteFlowFonts.Inter,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    )
                    Icon(
                        imageVector = if (showBeautifyDetails) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = "Beautify settings",
                        tint = linkColor,
                        modifier = Modifier.size(18.dp),
                    )
                }

                AnimatedVisibility(visible = showBeautifyDetails) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 6.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF2B2B28))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                    // Offline ML Kit model readiness
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF383834))
                            .clickable(enabled = modelStatus != ModelStatus.DOWNLOADING && modelStatus != ModelStatus.READY) {
                                onDownloadModel()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when (modelStatus) {
                            ModelStatus.READY -> Icon(Icons.Outlined.CheckCircle, null, tint = NoteFlowColors.AccentGreen, modifier = Modifier.size(14.dp))
                            ModelStatus.DOWNLOADING -> CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = NoteFlowColors.AccentBlue)
                            else -> Icon(Icons.Outlined.CloudDownload, null, tint = NoteFlowColors.AccentAmber, modifier = Modifier.size(14.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when (modelStatus) {
                                ModelStatus.READY -> "${recLanguage.label} ready offline"
                                ModelStatus.DOWNLOADING -> "Downloading ${recLanguage.label}..."
                                else -> "Tap to download ${recLanguage.label} model"
                            },
                            color = Color(0xFFF3F3F0),
                            fontSize = 11.sp,
                        )
                    }

                    // Font picker
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        BeautifyFont.entries.forEach { f ->
                            val selected = f == beautifyFont
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) NoteFlowColors.AccentBlueSoft else Color(0xFF383834))
                                    .border(1.dp, if (selected) NoteFlowColors.AccentBlue else Color.Transparent, RoundedCornerShape(8.dp))
                                    .clickable { onBeautifyFontChange(f) }
                                    .padding(vertical = 5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("Aa", fontFamily = NoteFlowFonts.composeFamily(f), color = Color.White, fontSize = 15.sp)
                            }
                        }
                    }

                    // Language chips
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        RecognitionLanguage.entries.forEach { lang ->
                            val selected = lang == recLanguage
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) NoteFlowColors.AccentBlueSoft else Color(0xFF383834))
                                    .clickable { onRecLanguageChange(lang) }
                                    .padding(vertical = 5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (lang == RecognitionLanguage.EN_US) "EN" else lang.label.take(6),
                                    color = if (selected) Color(0xFF93C5FD) else Color(0xFFE4E4E0),
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }

                    // Pause delay selector (longer options help messy writers finish crossing t / dotting i!)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(1000 to "1.0s", 1500 to "1.5s", 2000 to "2.0s", 2500 to "2.5s").forEach { (ms, label) ->
                            val selected = pauseMs == ms
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) NoteFlowColors.AccentBlueSoft else Color(0xFF383834))
                                    .clickable { onPauseMsChange(ms) }
                                    .padding(vertical = 5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(label, color = if (selected) Color(0xFF93C5FD) else Color(0xFFE4E4E0), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

                // One-tap Beautify whole page
                Button(
                    onClick = onBeautifyAll,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).height(38.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.5.dp, LinenBrand.JetInk),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LinenBrand.Vermilion,
                        contentColor = LinenBrand.PureWhite,
                    ),
                ) {
                    Icon(Icons.Outlined.AutoFixHigh, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Beautify handwriting now", fontFamily = NoteFlowFonts.Inter, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }

                HorizontalDivider(color = NoteFlowColors.Divider, modifier = Modifier.padding(vertical = 4.dp))
            }

            ToggleMenuRow(
                label = "Draw with fingers",
                checked = drawWithFingers,
                onCheckedChange = onDrawWithFingersChange,
            )
            ToggleMenuRow(
                label = "Tap with two fingers\nto undo",
                checked = twoFingerUndo,
                onCheckedChange = onTwoFingerUndoChange,
            )
        }
    }
}

@Composable
private fun TemplateThumbnail(
    template: PaperTemplate,
    paperColor: PaperColor,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = Color(paperColor.bgArgb)
    val line = Color(paperColor.lineArgb)
    Box(
        modifier = Modifier
            .size(width = 58.dp, height = 74.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(
                width = if (selected) 2.5.dp else 1.2.dp,
                color = if (selected) LinenBrand.Vermilion else NoteFlowColors.CardBorder.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick),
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
private fun MenuActionRow(
    label: String,
    color: Color = NoteFlowColors.TextPrimary,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
    ) {
        Text(text = label, color = color, fontFamily = NoteFlowFonts.Inter, fontWeight = FontWeight.Medium, fontSize = 14.5.sp)
    }
}

@Composable
private fun ToggleMenuRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = NoteFlowColors.TextPrimary, fontFamily = NoteFlowFonts.Inter, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = LinenBrand.Vermilion,
                uncheckedThumbColor = NoteFlowColors.TextSecondary,
                uncheckedTrackColor = NoteFlowColors.ToggleTrackOff,
                uncheckedBorderColor = NoteFlowColors.CardBorder.copy(alpha = 0.4f),
            ),
        )
    }
}
