package com.noteflow.pad.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.ColorUtils
import com.noteflow.pad.model.NOTEBOOK_COVER_SWATCHES
import com.noteflow.pad.model.NotebookCoverIcon
import com.noteflow.pad.model.NotebookCoverStyle
import com.noteflow.pad.model.NotebookMeta
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import androidx.compose.material3.MaterialTheme
import com.noteflow.pad.ui.theme.LinenBrand
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.brutalistShadow

fun notebookIconVector(icon: NotebookCoverIcon): ImageVector = when (icon) {
    NotebookCoverIcon.BOOK -> Icons.Outlined.AutoStories
    NotebookCoverIcon.PEN -> Icons.Outlined.Edit
    NotebookCoverIcon.SCHOOL -> Icons.Outlined.School
    NotebookCoverIcon.LIGHTBULB -> Icons.Outlined.Lightbulb
    NotebookCoverIcon.WORK -> Icons.Outlined.WorkOutline
    NotebookCoverIcon.STAR -> Icons.Outlined.StarOutline
    NotebookCoverIcon.SCIENCE -> Icons.Outlined.Science
    NotebookCoverIcon.GLOBE -> Icons.Outlined.Public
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

/**
 * Tactile realistic hardcover book rendered for the Home Books shelf & live cover preview.
 * Displays stacked paper edges on the right so books clearly convey pages inside.
 */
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
    val pageEdgeLine = if (paperColor == PaperColor.BLACK) Color(0xFF52525B) else LinenBrand.JetInk.copy(alpha = 0.55f)

    Box(
        modifier = modifier
            .aspectRatio(0.76f)
            .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 3.dp, offsetY = 3.dp, cornerRadius = 14.dp)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier
                        .clip(shape)
                        .combinedClickable(
                            onClick = { onClick?.invoke() },
                            onLongClick = onLongClick,
                        )
                } else Modifier
            ),
    ) {
        // Visible layered page edges peeking out on the right side (signifies pages inside!)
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

        // Front hardcover face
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
                    color = if (selected) LinenBrand.Vermilion else NoteFlowColors.CardBorder,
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
                // Smooth legibility scrim over custom cover photos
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

            // Decorative cover pattern + realistic spine crease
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

                // Realistic left binding spine crease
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
                        fontFamily = NoteFlowFonts.Bricolage,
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
                            fontFamily = NoteFlowFonts.JetBrainsMono,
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

/**
 * Full Book Cover & Default Inside Pages Setup Dialog:
 *  - Name + Live Book Cover Preview (with stacked page edges)
 *  - Cover Color, Cover Style, Cover Icon, OR custom Cover Photo
 *  - Default Inside Pages (White / Cream / Dark × Blank / Dotted / Ruled / Grid)
 */
@Composable
fun NotebookCoverDialog(
    existing: NotebookMeta?,
    existingCoverPhoto: Bitmap? = null,
    onPickCoverPhoto: (((String, Int, Int) -> Unit) -> Unit)? = null,
    onDismiss: () -> Unit,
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
    val previewPhoto = remember(newCoverPhotoBase64, removeCoverPhoto, existingCoverPhoto) {
        when {
            removeCoverPhoto -> null
            newCoverPhotoBase64 != null -> runCatching {
                val bytes = Base64.decode(newCoverPhotoBase64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
            else -> existingCoverPhoto
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 4.dp, offsetY = 4.dp, cornerRadius = 18.dp)
                .border(2.dp, NoteFlowColors.PopoverBorder, RoundedCornerShape(18.dp)),
            color = NoteFlowColors.PopoverBg,
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
            ) {
                Text(
                    text = if (existing == null) "New Notebook" else "Customize Notebook Cover",
                    color = NoteFlowColors.TextPrimary,
                    fontFamily = NoteFlowFonts.Bricolage,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Live Notebook Cover Preview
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
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Notebook name") },
                            placeholder = { Text("e.g. UPSC Polity") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = NoteFlowColors.AccentBlue,
                                unfocusedBorderColor = NoteFlowColors.PopoverBorder,
                                focusedTextColor = NoteFlowColors.TextPrimary,
                                unfocusedTextColor = NoteFlowColors.TextPrimary,
                            ),
                        )

                        Text("Cover color", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NOTEBOOK_COVER_SWATCHES.chunked(4).first().forEach { hex ->
                                CoverColorSwatch(hex = hex, selected = hex.equals(colorHex, ignoreCase = true)) {
                                    colorHex = hex
                                    if (previewPhoto != null) removeCoverPhoto = true
                                    newCoverPhotoBase64 = null
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NOTEBOOK_COVER_SWATCHES.chunked(4).last().forEach { hex ->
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
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(NoteFlowColors.AccentBlueSoft)
                                .border(1.5.dp, NoteFlowColors.CardBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    onPickCoverPhoto { b64, _, _ ->
                                        newCoverPhotoBase64 = b64
                                        removeCoverPhoto = false
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Outlined.Image, null, tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(16.dp))
                            Text(
                                text = if (previewPhoto != null) "Change cover photo" else "Use custom cover photo",
                                color = NoteFlowColors.TextPrimary,
                                fontFamily = NoteFlowFonts.Inter,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (previewPhoto != null) {
                            TextButton(onClick = {
                                newCoverPhotoBase64 = null
                                removeCoverPhoto = true
                            }) {
                                Icon(Icons.Outlined.DeleteOutline, null, tint = NoteFlowColors.TextSecondary, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Remove", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("Cover style", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NotebookCoverStyle.entries.forEach { st ->
                        val selected = st == coverStyle
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) LinenBrand.Marigold else MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.5.dp, if (selected) LinenBrand.JetInk else NoteFlowColors.Divider, RoundedCornerShape(9.dp))
                                .clickable { coverStyle = st }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                st.label,
                                color = if (selected) LinenBrand.JetInk else NoteFlowColors.TextPrimary,
                                fontFamily = NoteFlowFonts.Inter,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Cover icon", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    NotebookCoverIcon.entries.forEach { ic ->
                        val selected = ic == coverIcon
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) LinenBrand.Marigold else MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.5.dp, if (selected) LinenBrand.JetInk else NoteFlowColors.Divider, RoundedCornerShape(10.dp))
                                .clickable { coverIcon = ic },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = notebookIconVector(ic),
                                contentDescription = ic.label,
                                tint = if (selected) LinenBrand.JetInk else NoteFlowColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                HorizontalDivider(color = NoteFlowColors.Divider, modifier = Modifier.padding(vertical = 14.dp))

                Text("Default inside pages (you can also customize every page)", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                // Step 1: Paper color (White / Cream / Dark)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaperColor.entries.forEach { pc ->
                        val selected = pc == paperColor
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) LinenBrand.MarigoldSoft else MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.5.dp, if (selected) NoteFlowColors.CardBorder else NoteFlowColors.Divider, RoundedCornerShape(10.dp))
                                .clickable { paperColor = pc }
                                .padding(vertical = 8.dp, horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(Color(pc.bgArgb))
                                    .border(1.2.dp, LinenBrand.JetInk, CircleShape),
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                pc.label,
                                color = if (selected) LinenBrand.JetInk else NoteFlowColors.TextPrimary,
                                fontFamily = NoteFlowFonts.Inter,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                // Step 2: Paper pattern (Blank / Dotted / Ruled / Grid)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaperTemplate.entries.forEach { tmpl ->
                        val selected = tmpl == paperTemplate
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) LinenBrand.MarigoldSoft else MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.5.dp, if (selected) NoteFlowColors.CardBorder else NoteFlowColors.Divider, RoundedCornerShape(10.dp))
                                .clickable { paperTemplate = tmpl }
                                .padding(vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            MiniPaperPreview(paperColor = paperColor, template = tmpl, modifier = Modifier.size(width = 34.dp, height = 42.dp))
                            Spacer(Modifier.height(4.dp))
                            Text(
                                tmpl.label,
                                color = if (selected) LinenBrand.JetInk else NoteFlowColors.TextSecondary,
                                fontFamily = NoteFlowFonts.JetBrainsMono,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 10.5.sp,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = NoteFlowColors.TextSecondary) }
                    Spacer(Modifier.width(8.dp))
                    Button(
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
                        border = androidx.compose.foundation.BorderStroke(2.dp, LinenBrand.JetInk),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        shape = RoundedCornerShape(11.dp),
                    ) {
                        Text(
                            if (existing == null) "Create Notebook" else "Save Cover",
                            fontFamily = NoteFlowFonts.Inter,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverColorSwatch(
    hex: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = parseCoverColor(hex)
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .border(
                width = if (selected) 2.4.dp else 1.dp,
                color = if (selected) NoteFlowColors.AccentBlue else Color.White.copy(alpha = 0.2f),
                shape = CircleShape,
            )
            .padding(if (selected) 3.dp else 0.dp)
            .clip(CircleShape)
            .background(c)
            .clickable(onClick = onClick),
    )
}

@Composable
fun MiniPaperPreview(
    paperColor: PaperColor,
    template: PaperTemplate,
    modifier: Modifier = Modifier,
) {
    val bg = Color(paperColor.bgArgb)
    val line = Color(paperColor.lineArgb)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(1.dp, Color(0xFF45454A), RoundedCornerShape(5.dp)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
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
}
