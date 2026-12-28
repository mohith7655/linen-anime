package com.noteflow.pad.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.noteflow.pad.model.NOTEBOOK_COVER_SWATCHES
import com.noteflow.pad.model.NotebookCoverIcon
import com.noteflow.pad.model.NotebookCoverStyle
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.SuminekoBrand
import com.noteflow.pad.ui.theme.inkShadow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun notebookIconVector(icon: NotebookCoverIcon): ImageVector = when (icon) {
    NotebookCoverIcon.BOOK -> LinenIcons.Notebook
    NotebookCoverIcon.PEN -> LinenIcons.Edit
    NotebookCoverIcon.SCHOOL -> LinenIcons.School
    NotebookCoverIcon.LIGHTBULB -> LinenIcons.Bulb
    NotebookCoverIcon.WORK -> LinenIcons.Briefcase
    NotebookCoverIcon.STAR -> LinenIcons.Star
    NotebookCoverIcon.SCIENCE -> LinenIcons.Flask
    NotebookCoverIcon.GLOBE -> LinenIcons.Globe
}

private fun parseCoverColor(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFF1E3A8A))

private fun isLightColor(color: Color): Boolean {
    val lum = ColorUtils.calculateLuminance(android.graphics.Color.rgb(
        (color.red * 255).toInt(),
        (color.green * 255).toInt(),
        (color.blue * 255).toInt(),
    ))
    return lum > 0.45
}

/** A notebook as a closed book, for the library and for its own dialog. The edges of its pages show on the right. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotebookCoverGraphic(
    title: String,
    colorHex: String,
    coverStyle: NotebookCoverStyle,
    coverIcon: NotebookCoverIcon,
    paperColor: PaperColor,
    paperTemplate: PaperTemplate,
    coverPhoto: Bitmap? = null,
    noteCountLabel: String? = null,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val base = parseCoverColor(colorHex)
    val hasPhoto = coverPhoto != null
    val onCover = if (hasPhoto) Color(0xFFF8FAFC) else if (isLightColor(base)) Color(0xFF1E1D1A) else Color(0xFFF4F4F6)
    val onCoverSub = onCover.copy(alpha = 0.78f)
    val patternColor = onCover.copy(alpha = 0.14f)
    val shape = RoundedCornerShape(14.dp)
    val pageEdgeBg = Color(paperColor.bgArgb).copy(alpha = 0.96f)
    val pageEdgeLine = if (paperColor == PaperColor.BLACK) Color(0xFF52525B) else SuminekoBrand.Ink.copy(alpha = 0.55f)

    Box(
        modifier = modifier
            .aspectRatio(0.76f)
            .inkShadow(NoteFlowColors.ShadowColor, cornerRadius = 14.dp)
            // The pages must not look out beside the corners of the cover.
            .clip(shape)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = { onClick?.invoke() },
                        onLongClick = onLongClick,
                    )
                } else Modifier
            ),
    ) {
        // The edges of the pages, in the color of the paper
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 5.dp, bottom = 5.dp)
                .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp))
                .background(pageEdgeBg)
                .border(
                    1.dp,
                    pageEdgeLine,
                    RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(end = 4.dp, top = 2.dp, bottom = 2.dp)
                .clip(RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp, topEnd = 12.dp, bottomEnd = 12.dp))
                .background(pageEdgeBg.copy(alpha = 0.85f))
                .border(
                    0.8.dp,
                    pageEdgeLine,
                    RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp, topEnd = 12.dp, bottomEnd = 12.dp),
                ),
        )

        // The cover
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(end = 8.dp)
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(base.copy(alpha = 0.94f), base),
                    )
                )
                .border(
                    width = if (selected) 2.6.dp else 2.dp,
                    color = if (selected) NoteFlowColors.AccentBlue else NoteFlowColors.CardBorder,
                    shape = shape,
                ),
        ) {
            if (coverPhoto != null) {
                Image(
                    bitmap = coverPhoto.asImageBitmap(),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // A shade that keeps the title readable on any photo
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Black.copy(alpha = 0.12f),
                                    Color.Black.copy(alpha = 0.72f),
                                )
                            )
                        ),
                )
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                if (!hasPhoto) {
                    when (coverStyle) {
                        NotebookCoverStyle.CLASSIC -> {
                            val m = 12f
                            drawRect(
                                color = onCover.copy(alpha = 0.22f),
                                topLeft = Offset(m + 8f, m),
                                size = androidx.compose.ui.geometry.Size(size.width - m * 2f - 8f, size.height - m * 2f),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f),
                            )
                        }
                        NotebookCoverStyle.GRID -> {
                            val step = 18f
                            var x = step
                            while (x < size.width) {
                                drawLine(patternColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                                x += step
                            }
                            var y = step
                            while (y < size.height) {
                                drawLine(patternColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                                y += step
                            }
                        }
                        NotebookCoverStyle.SPINE -> {
                            drawRect(
                                color = Color.Black.copy(alpha = 0.24f),
                                topLeft = Offset(size.width * 0.80f, 0f),
                                size = androidx.compose.ui.geometry.Size(8f, size.height),
                            )
                        }
                        NotebookCoverStyle.MINIMAL -> Unit
                        NotebookCoverStyle.CORNER -> {
                            val p = Path().apply {
                                moveTo(size.width * 0.56f, 0f)
                                lineTo(size.width, 0f)
                                lineTo(size.width, size.height * 0.36f)
                                close()
                            }
                            drawPath(p, color = onCover.copy(alpha = 0.16f))
                        }
                        NotebookCoverStyle.DIAGONAL -> {
                            val step = 22f
                            var offset = -size.height
                            while (offset < size.width + size.height) {
                                drawLine(patternColor, Offset(offset, 0f), Offset(offset + size.height, size.height), strokeWidth = 4f)
                                offset += step
                            }
                        }
                    }
                }

                // The crease along the spine
                drawRect(
                    color = Color.Black.copy(alpha = 0.34f),
                    topLeft = Offset.Zero,
                    size = androidx.compose.ui.geometry.Size(15f, size.height),
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.20f),
                    start = Offset(16f, 0f),
                    end = Offset(16f, size.height),
                    strokeWidth = 1.5f,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (hasPhoto) Color.Black.copy(alpha = 0.38f) else onCover.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = notebookIconVector(coverIcon),
                        contentDescription = null,
                        tint = onCover,
                        modifier = Modifier.size(17.dp),
                    )
                }

                Column {
                    Text(
                        text = title.ifBlank { "Notebook" },
                        color = onCover,
                        fontFamily = NoteFlowFonts.Body,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 17.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(paperColor.bgArgb))
                                .border(1.dp, onCover.copy(alpha = 0.65f), CircleShape),
                        )
                        Text(
                            text = noteCountLabel ?: "${paperColor.label} · ${paperTemplate.label}",
                            color = onCoverSub,
                            fontFamily = NoteFlowFonts.Label,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Name, cover and usual pages of a notebook, next to the cover as it will look. */
@Composable
fun NotebookCoverDialog(
    existing: NotebookMeta?,
    existingCoverPhoto: Bitmap? = null,
    onPickCoverPhoto: (((String, Int, Int) -> Unit) -> Unit)? = null,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (
        title: String,
        colorHex: String,
        coverStyle: NotebookCoverStyle,
        coverIcon: NotebookCoverIcon,
        paperColor: PaperColor,
        paperTemplate: PaperTemplate,
        newCoverPhotoBase64: String?,
        removeCoverPhoto: Boolean,
    ) -> Unit,
) {
    var title by remember(existing?.id) { mutableStateOf(existing?.title ?: "") }
    var colorHex by remember(existing?.id) { mutableStateOf(existing?.colorHex ?: NOTEBOOK_COVER_SWATCHES.first()) }
    var coverStyle by remember(existing?.id) { mutableStateOf(NotebookCoverStyle.fromId(existing?.coverStyle)) }
    var coverIcon by remember(existing?.id) { mutableStateOf(NotebookCoverIcon.fromId(existing?.coverIcon)) }
    var paperColor by remember(existing?.id) { mutableStateOf(PaperColor.fromId(existing?.paperColor ?: PaperColor.WHITE.id)) }
    var paperTemplate by remember(existing?.id) { mutableStateOf(PaperTemplate.fromId(existing?.paperTemplate ?: PaperTemplate.GRID.id)) }
    var newCoverPhotoBase64 by remember(existing?.id) { mutableStateOf<String?>(null) }
    var removeCoverPhoto by remember(existing?.id) { mutableStateOf(false) }
    val previewPhoto by produceState<Bitmap?>(existingCoverPhoto, newCoverPhotoBase64, removeCoverPhoto, existingCoverPhoto) {
        value = when {
            removeCoverPhoto -> null
            newCoverPhotoBase64 != null -> withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = Base64.decode(newCoverPhotoBase64, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull()
            }
            else -> existingCoverPhoto
        }
    }

    PaperDialog(
        title = if (existing == null) "New Notebook" else "Customize Notebook Cover",
        onDismiss = onDismiss,
        confirm = {
            // The whole width, so that Delete stands away from the others
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (existing != null && onDelete != null) {
                    InkButton("Delete", onClick = onDelete, style = InkButtonStyle.DANGER, icon = LinenIcons.Delete)
                }
                Spacer(Modifier.weight(1f))
                InkButton("Cancel", onDismiss, style = InkButtonStyle.QUIET)
                InkButton(
                    if (existing == null) "Create Notebook" else "Save Cover",
                    onClick = {
                        onSave(
                            title.trim().ifEmpty { "My Notebook" },
                            colorHex,
                            coverStyle,
                            coverIcon,
                            paperColor,
                            paperTemplate,
                            newCoverPhotoBase64,
                            removeCoverPhoto,
                        )
                    },
                )
            }
        },
    ) {
        ScrollingPanel(horizontal = 0.dp, vertical = 0.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NotebookCoverGraphic(
                    title = title.ifBlank { "My Notebook" },
                    colorHex = colorHex,
                    coverStyle = coverStyle,
                    coverIcon = coverIcon,
                    paperColor = paperColor,
                    paperTemplate = paperTemplate,
                    coverPhoto = previewPhoto,
                    modifier = Modifier.width(128.dp),
                )

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    InkTextField(
                        value = title,
                        onValueChange = { title = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = "Notebook name",
                        placeholder = "e.g. UPSC Polity",
                        singleLine = true,
                    )
                    DialogLabel("Cover color")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        NOTEBOOK_COVER_SWATCHES.forEach { hex ->
                            CoverColorSwatch(hex = hex, selected = hex.equals(colorHex, ignoreCase = true)) {
                                colorHex = hex
                                if (previewPhoto != null) removeCoverPhoto = true
                                newCoverPhotoBase64 = null
                            }
                        }
                    }
                }
            }

            if (onPickCoverPhoto != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    InkButton(
                        if (previewPhoto != null) "Change cover photo" else "Use custom cover photo",
                        onClick = {
                            onPickCoverPhoto { b64, _, _ ->
                                newCoverPhotoBase64 = b64
                                removeCoverPhoto = false
                            }
                        },
                        style = InkButtonStyle.OUTLINED,
                        icon = LinenIcons.Image,
                    )
                    if (previewPhoto != null) {
                        InkButton(
                            "Remove",
                            onClick = {
                                newCoverPhotoBase64 = null
                                removeCoverPhoto = true
                            },
                            style = InkButtonStyle.QUIET,
                            icon = LinenIcons.Delete,
                        )
                    }
                }
            }

            DialogLabel("Cover style", Modifier.padding(top = 14.dp, bottom = 7.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NotebookCoverStyle.entries.forEach { style ->
                    val chosen = style == coverStyle
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .choice(chosen)
                            .selectable(selected = chosen, role = Role.RadioButton) { coverStyle = style },
                        contentAlignment = Alignment.Center,
                    ) {
                        FittedText(
                            style.label,
                            color = if (chosen) NoteFlowColors.TextPrimary else NoteFlowColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 4.dp),
                            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }

            DialogLabel("Cover icon", Modifier.padding(top = 14.dp, bottom = 7.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NotebookCoverIcon.entries.forEach { icon ->
                    val chosen = icon == coverIcon
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .choice(chosen)
                            .selectable(selected = chosen, role = Role.RadioButton) { coverIcon = icon },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = notebookIconVector(icon),
                            contentDescription = icon.label,
                            tint = if (chosen) NoteFlowColors.TextPrimary else NoteFlowColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), thickness = 1.5.dp, color = NoteFlowColors.Divider)

            DialogLabel("Default inside pages (you can also customize every page)", Modifier.padding(bottom = 8.dp))
            PaperColorChoices(selected = paperColor, onSelect = { paperColor = it })
            Spacer(Modifier.height(8.dp))
            PaperTemplateChoices(selected = paperTemplate, paperColor = paperColor, onSelect = { paperTemplate = it })
        }
    }
}

/** One of the cover colors. A ring with a gap inside marks the one in use. */
@Composable
private fun CoverColorSwatch(
    hex: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .border(
                width = if (selected) 2.5.dp else 1.5.dp,
                color = if (selected) NoteFlowColors.AccentBlue else NoteFlowColors.CardBorder,
                shape = CircleShape,
            )
            .padding(if (selected) 5.dp else 0.dp)
            .background(parseCoverColor(hex), CircleShape),
    )
}
