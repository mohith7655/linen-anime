package com.noteflow.pad.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.noteflow.pad.engine.TextSizing
import com.noteflow.pad.engine.certainty
import com.noteflow.pad.engine.otherReadings
import com.noteflow.pad.model.AppThemeMode
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.BeautifyFont
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.ui.components.DialogLabel
import com.noteflow.pad.ui.components.FittedText
import com.noteflow.pad.ui.components.InkButton
import com.noteflow.pad.ui.components.InkButtonStyle
import com.noteflow.pad.ui.components.InkTextField
import com.noteflow.pad.ui.components.LinenIcons
import com.noteflow.pad.ui.components.PaperColorChoices
import com.noteflow.pad.ui.components.PaperDialog
import com.noteflow.pad.ui.components.PaperTemplateChoices
import com.noteflow.pad.ui.components.PillSlider
import com.noteflow.pad.ui.components.ScrollingPanel
import com.noteflow.pad.ui.components.SwitchRow
import com.noteflow.pad.ui.components.choice
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.PaperTheme
import com.noteflow.pad.ui.theme.paperSheet

@Composable
fun AuthAndDriveDialog(
    userEmail: String?,
    userDisplayName: String?,
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    isAnonymous: Boolean,
    driveConnected: Boolean,
    autoDrivePdf: Boolean,
    pendingDriveCount: Int,
    syncing: Boolean,
    statusMessage: String,
    onDismiss: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onEmailSignIn: (String, String, Boolean) -> Unit,
    onGuestContinue: () -> Unit,
    onConnectDrive: () -> Unit,
    onAutoDrivePdfChange: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var createMode by remember { mutableStateOf(false) }
    // Inside the sheet the theme is always light.
    val darkNow = NoteFlowColors.isDark

    PaperTheme {
        Dialog(onDismissRequest = onDismiss) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .paperSheet(20.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Cloud Sync & Drive PDF Backup",
                        color = NoteFlowColors.TextPrimary,
                        fontFamily = NoteFlowFonts.Title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        lineHeight = 25.sp,
                        modifier = Modifier.weight(1f),
                    )
                    IconTile(
                        icon = if (darkNow) LinenIcons.Sun else LinenIcons.Moon,
                        description = "Toggle theme",
                        onClick = { onThemeModeChange(if (darkNow) AppThemeMode.LIGHT else AppThemeMode.DARK) },
                    )
                }
                SmallPrint("Firebase Spark Free Tier + automatic PDF copy in Google Drive", Modifier.padding(top = 4.dp, bottom = 16.dp))

                if (userEmail != null || isAnonymous) {
                    Row(modifier = Modifier.well(), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(NoteFlowColors.CardBg, CircleShape)
                                .border(2.dp, NoteFlowColors.CardBorder, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(LinenIcons.Person, null, tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        NameAndDetail(
                            name = if (isAnonymous) "Guest session (offline-ready)" else (userDisplayName ?: userEmail.orEmpty()),
                            detail = if (isAnonymous) "Sign in with Google for Drive PDF backup" else userEmail.orEmpty(),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Column(modifier = Modifier.well()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (driveConnected) LinenIcons.CloudDone else LinenIcons.File,
                                contentDescription = null,
                                tint = if (driveConnected) NoteFlowColors.AccentGreen else NoteFlowColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            NameAndDetail(
                                name = "Google Drive PDF Backup",
                                detail = if (driveConnected) "Folder: NoteFlow Pad PDFs" else "Not connected yet",
                                modifier = Modifier.weight(1f),
                                detailColor = if (driveConnected) NoteFlowColors.AccentGreen else NoteFlowColors.TextSecondary,
                            )
                            if (!driveConnected) {
                                Spacer(Modifier.width(8.dp))
                                InkButton("Connect", onConnectDrive)
                            }
                        }
                        SwitchRow(
                            title = "Auto-save PDF copy of new notes",
                            checked = autoDrivePdf,
                            onCheckedChange = onAutoDrivePdfChange,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        if (pendingDriveCount > 0) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(LinenIcons.Clock, null, tint = NoteFlowColors.AccentAmber, modifier = Modifier.size(16.dp))
                                SmallPrint("$pendingDriveCount note(s) queued for PDF backup")
                            }
                        }
                    }

                    if (statusMessage.isNotBlank()) {
                        val isError = statusMessage.contains("error", ignoreCase = true) ||
                            statusMessage.contains("failed", ignoreCase = true) ||
                            statusMessage.contains("PERMISSION_DENIED", ignoreCase = true)
                        SmallPrint(
                            statusMessage,
                            Modifier.padding(top = 10.dp),
                            color = if (isError) NoteFlowColors.DangerRed else NoteFlowColors.AccentBlue,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            InkButton(
                                if (syncing) "Syncing..." else "Sync & Backup Now",
                                onSyncNow,
                                modifier = Modifier.fillMaxWidth(),
                                icon = if (syncing) null else LinenIcons.CloudSync,
                                enabled = !syncing,
                                height = 44.dp,
                            )
                            if (syncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.padding(start = 16.dp).size(16.dp),
                                    color = NoteFlowColors.AccentBlue,
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                        IconTile(LinenIcons.SignOut, description = "Sign out", onClick = onSignOut)
                    }
                    if (isAnonymous) {
                        Spacer(Modifier.height(8.dp))
                        InkButton("Sign in with Google", onGoogleSignIn, modifier = Modifier.fillMaxWidth(), style = InkButtonStyle.OUTLINED)
                    }
                } else {
                    InkButton("Continue with Google (Sync + Drive PDF)", onGoogleSignIn, modifier = Modifier.fillMaxWidth(), height = 46.dp)

                    HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp), thickness = 1.5.dp, color = NoteFlowColors.Divider)

                    InkTextField(
                        value = email,
                        onValueChange = { email = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = "Email",
                        singleLine = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    InkTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = "Password",
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    if (statusMessage.isNotBlank()) {
                        SmallPrint(statusMessage, Modifier.padding(top = 8.dp), color = NoteFlowColors.DangerRed)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        InkButton(
                            if (createMode) "Create Account" else "Sign In",
                            onClick = { onEmailSignIn(email, password, createMode) },
                            modifier = Modifier.weight(1f),
                            style = InkButtonStyle.OUTLINED,
                        )
                        InkButton(
                            if (createMode) "Sign in?" else "Register",
                            onClick = { createMode = !createMode },
                            style = InkButtonStyle.QUIET,
                        )
                    }
                    InkButton(
                        "Use offline / guest mode for now",
                        onGuestContinue,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        style = InkButtonStyle.QUIET,
                    )
                }

                Spacer(Modifier.height(6.dp))
                InkButton("Close", onDismiss, modifier = Modifier.align(Alignment.End), style = InkButtonStyle.QUIET)
            }
        }
    }
}

/** A quiet frame inside a sheet. */
@Composable
private fun Modifier.well(): Modifier {
    val shape = RoundedCornerShape(12.dp)
    return this
        .fillMaxWidth()
        .clip(shape)
        .background(NoteFlowColors.CanvasBlack)
        .border(1.5.dp, NoteFlowColors.Divider, shape)
        .padding(14.dp)
}

/** A button that is only an icon. */
@Composable
private fun IconTile(icon: ImageVector, description: String?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(shape)
            .background(NoteFlowColors.CardBg)
            .border(2.dp, NoteFlowColors.CardBorder, shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun NameAndDetail(name: String, detail: String, modifier: Modifier = Modifier, detailColor: Color = NoteFlowColors.TextSecondary) {
    Column(modifier) {
        Text(
            name,
            color = NoteFlowColors.TextPrimary,
            fontFamily = NoteFlowFonts.Body,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            lineHeight = 18.sp,
        )
        SmallPrint(detail, color = detailColor)
    }
}

@Composable
private fun SmallPrint(text: String, modifier: Modifier = Modifier, color: Color = NoteFlowColors.TextSecondary) {
    Text(text, color = color, fontFamily = NoteFlowFonts.Body, fontSize = 12.sp, lineHeight = 16.sp, modifier = modifier)
}

@Composable
fun EditTextItemDialog(
    item: BeautifiedTextItem,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (text: String, fontId: String, fontSize: Float, bold: Boolean) -> Unit,
    onDelete: () -> Unit,
    onRevertToInk: (() -> Unit)?,
) {
    var text by remember(item.id) { mutableStateOf(item.text) }
    var fontId by remember(item.id) { mutableStateOf(item.fontId) }
    var fontSize by remember(item.id) { mutableFloatStateOf(item.fontSize) }
    var bold by remember(item.id) { mutableStateOf(item.bold) }

    PaperDialog(
        title = if (isNew) "Insert Text" else "Edit Beautified Text",
        onDismiss = onDismiss,
        confirm = {
            // The whole width, so that Delete stands away from the others
            FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isNew) InkButton("Delete", onDelete, style = InkButtonStyle.DANGER)
                Spacer(Modifier.weight(1f))
                InkButton("Cancel", onDismiss, style = InkButtonStyle.QUIET)
                InkButton("Save", onClick = { onSave(text.trim(), fontId, fontSize, bold) })
            }
        },
    ) {
        ScrollingPanel(horizontal = 0.dp, vertical = 0.dp) {
            InkTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "Type text...",
            )
            if (!isNew && item.otherReadings.isNotEmpty()) {
                SmallPrint(
                    (item.certainty?.let { "Read with $it% certainty. " } ?: "") + "It could also be:",
                    Modifier.padding(top = 10.dp, bottom = 6.dp),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val shape = RoundedCornerShape(8.dp)
                    item.otherReadings.forEach { (alt, percent) ->
                        Text(
                            alt.take(24) + (percent?.let { " · $it%" } ?: ""),
                            color = NoteFlowColors.TextPrimary,
                            fontFamily = NoteFlowFonts.Body,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier
                                .clip(shape)
                                .background(NoteFlowColors.CardBg)
                                .border(1.5.dp, NoteFlowColors.CardBorder, shape)
                                .clickable(role = Role.Button) { text = alt }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            DialogLabel("Font style", Modifier.padding(top = 14.dp, bottom = 7.dp))
            // Text that uses a font which is no longer offered may keep it.
            (BeautifyFont.choices + BeautifyFont.fromId(item.fontId)).distinct().chunked(4).forEachIndexed { i, fonts ->
                if (i > 0) Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    fonts.forEach { f ->
                        val chosen = f.id == fontId
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .choice(chosen)
                                .selectable(selected = chosen, role = Role.RadioButton) { fontId = f.id }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            FittedText(
                                f.label,
                                color = NoteFlowColors.TextPrimary,
                                fontSize = (15f * f.fit).sp,
                                fontFamily = NoteFlowFonts.composeFamily(f),
                            )
                        }
                    }
                    repeat(4 - fonts.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    buildAnnotatedString {
                        append("Size: ")
                        withStyle(SpanStyle(fontFamily = NoteFlowFonts.Label, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)) {
                            append("${fontSize.toInt()} pt")
                        }
                    },
                    color = NoteFlowColors.TextPrimary,
                    fontFamily = NoteFlowFonts.Body,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .choice(bold, cornerRadius = 8.dp)
                        .toggleable(value = bold, role = Role.Switch) { bold = it }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Bold",
                        color = if (bold) NoteFlowColors.TextPrimary else NoteFlowColors.TextSecondary,
                        fontFamily = NoteFlowFonts.Body,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
            PillSlider(
                value = (fontSize - TextSizing.MIN) / (TextSizing.MAX - TextSizing.MIN),
                onValueChange = { fontSize = TextSizing.MIN + it * (TextSizing.MAX - TextSizing.MIN) },
                label = "Size",
            )

            if (onRevertToInk != null && item.sourceStrokes.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                InkButton("Revert back to original handwriting", onRevertToInk, style = InkButtonStyle.QUIET, icon = LinenIcons.Undo)
            }
        }
    }
}

@Composable
fun CreateNoteDialog(
    notebookTitle: String?,
    defaultPaperColor: PaperColor = PaperColor.WHITE,
    defaultPaperTemplate: PaperTemplate = PaperTemplate.GRID,
    isDrawingCanvas: Boolean = false,
    convertsAsIWrite: Boolean = false,
    onDismiss: () -> Unit,
    onCreate: (title: String, template: PaperTemplate, paperColor: PaperColor, autoBeautify: Boolean) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var template by remember { mutableStateOf(defaultPaperTemplate) }
    var paperColor by remember { mutableStateOf(defaultPaperColor) }
    var autoBeautify by remember { mutableStateOf(!isDrawingCanvas && convertsAsIWrite) }

    PaperDialog(
        title = when {
            isDrawingCanvas -> "New Drawing Canvas"
            notebookTitle != null -> "New Note in $notebookTitle"
            else -> "New single-page note"
        },
        onDismiss = onDismiss,
        confirm = {
            InkButton(
                "Create",
                onClick = {
                    val fallback = if (isDrawingCanvas) "Drawing Canvas" else "Quick Note"
                    onCreate(title.trim().ifEmpty { fallback }, template, paperColor, autoBeautify)
                },
            )
        },
        dismiss = { InkButton("Cancel", onDismiss, style = InkButtonStyle.QUIET) },
    ) {
        ScrollingPanel(horizontal = 0.dp, vertical = 0.dp) {
            InkTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = if (isDrawingCanvas) "Canvas title (e.g. System Diagram)" else "Note title (e.g. UPSC Polity Notes)",
                singleLine = true,
            )
            DialogLabel(
                when {
                    isDrawingCanvas -> "Single-page canvas background"
                    notebookTitle == null -> "Paper color"
                    else -> "Page 1 color (you can change any page later)"
                },
                Modifier.padding(top = 16.dp, bottom = 7.dp),
            )
            PaperColorChoices(selected = paperColor, onSelect = { paperColor = it })
            DialogLabel(
                when {
                    isDrawingCanvas -> "Canvas pattern"
                    notebookTitle == null -> "Paper pattern"
                    else -> "Page 1 pattern"
                },
                Modifier.padding(top = 14.dp, bottom = 7.dp),
            )
            PaperTemplateChoices(selected = template, paperColor = paperColor, onSelect = { template = it })
            if (!isDrawingCanvas) {
                SwitchRow(
                    title = "Convert as I write",
                    checked = autoBeautify,
                    onCheckedChange = { autoBeautify = it },
                    modifier = Modifier.padding(top = 10.dp),
                    detail = "Handwriting becomes neat text, in all notes",
                )
            }
        }
    }
}
