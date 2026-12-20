package com.noteflow.pad.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.BeautifyFont
import com.noteflow.pad.model.PaperColor
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.ui.components.MiniPaperPreview
import com.noteflow.pad.ui.theme.LinenBrand
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.brutalistShadow

@Composable
fun AuthAndDriveDialog(
    userEmail: String?,
    userDisplayName: String?,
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

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 4.dp, offsetY = 4.dp, cornerRadius = 18.dp)
                .border(2.dp, NoteFlowColors.PopoverBorder, RoundedCornerShape(18.dp)),
            color = NoteFlowColors.PopoverBg,
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(modifier = Modifier.padding(22.dp)) {
                Text(
                    text = "Cloud Sync & Drive PDF Backup",
                    color = NoteFlowColors.TextPrimary,
                    fontFamily = NoteFlowFonts.Bricolage,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Firebase Spark Free Tier + automatic PDF copy in Google Drive",
                    color = NoteFlowColors.TextSecondary,
                    fontSize = 12.sp,
                )

                Spacer(Modifier.height(16.dp))

                if (userEmail != null || isAnonymous) {
                    // Signed-in status card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(NoteFlowColors.CanvasBlack)
                            .border(1.5.dp, NoteFlowColors.CardBorder, RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(LinenBrand.Marigold)
                                .border(1.5.dp, LinenBrand.JetInk, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.PersonOutline, null, tint = LinenBrand.JetInk)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isAnonymous) "Guest session (offline-ready)" else (userDisplayName ?: userEmail.orEmpty()),
                                color = NoteFlowColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = if (isAnonymous) "Sign in with Google for Drive PDF backup" else userEmail.orEmpty(),
                                color = NoteFlowColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Google Drive PDF Backup Card
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(NoteFlowColors.CanvasBlack)
                            .border(1.5.dp, NoteFlowColors.CardBorder, RoundedCornerShape(14.dp))
                            .padding(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (driveConnected) Icons.Outlined.CloudDone else Icons.Outlined.Description,
                                    contentDescription = null,
                                    tint = if (driveConnected) NoteFlowColors.AccentGreen else Color(0xFF93C5FD),
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("Google Drive PDF Backup", color = NoteFlowColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        if (driveConnected) "Folder: NoteFlow Pad PDFs" else "Not connected yet",
                                        color = if (driveConnected) NoteFlowColors.AccentGreen else NoteFlowColors.TextSecondary,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            if (!driveConnected) {
                                Button(
                                    onClick = onConnectDrive,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.AccentBlue),
                                ) {
                                    Text("Connect", fontSize = 12.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Auto-save PDF copy of new notes", color = NoteFlowColors.TextPrimary, fontSize = 12.sp)
                            Switch(
                                checked = autoDrivePdf,
                                onCheckedChange = onAutoDrivePdfChange,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = NoteFlowColors.AccentBlue,
                                    uncheckedThumbColor = Color(0xFFE4E4E7),
                                    uncheckedTrackColor = NoteFlowColors.ToggleTrackOff,
                                    uncheckedBorderColor = Color.Transparent,
                                ),
                            )
                        }
                        if (pendingDriveCount > 0) {
                            Text(
                                "$pendingDriveCount note(s) queued for PDF backup",
                                color = NoteFlowColors.AccentAmber,
                                fontSize = 11.sp,
                            )
                        }
                    }

                    if (statusMessage.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(statusMessage, color = Color(0xFF93C5FD), fontSize = 12.sp)
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onSyncNow,
                            enabled = !syncing,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.AccentBlue),
                        ) {
                            if (syncing) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Icon(Icons.Outlined.CloudSync, null, modifier = Modifier.size(17.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(if (syncing) "Syncing..." else "Sync & Backup Now")
                        }
                        OutlinedButton(
                            onClick = onSignOut,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Outlined.Logout, null, modifier = Modifier.size(16.dp), tint = NoteFlowColors.TextSecondary)
                        }
                    }
                    if (isAnonymous) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onGoogleSignIn,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Sign in with Google", color = NoteFlowColors.TextPrimary)
                        }
                    }
                } else {
                    Button(
                        onClick = onGoogleSignIn,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.AccentBlue),
                    ) {
                        Text("Continue with Google (Sync + Drive PDF)", fontWeight = FontWeight.Medium)
                    }

                    HorizontalDivider(color = NoteFlowColors.Divider, modifier = Modifier.padding(vertical = 14.dp))

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NoteFlowColors.AccentBlue,
                        unfocusedBorderColor = NoteFlowColors.PopoverBorder,
                        focusedTextColor = NoteFlowColors.TextPrimary,
                        unfocusedTextColor = NoteFlowColors.TextPrimary,
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (statusMessage.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(statusMessage, color = Color(0xFFFCA5A5), fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onEmailSignIn(email, password, createMode) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(if (createMode) "Create Account" else "Sign In")
                        }
                        TextButton(onClick = { createMode = !createMode }) {
                            Text(if (createMode) "Sign in?" else "Register", color = Color(0xFF93C5FD))
                        }
                    }
                    TextButton(onClick = onGuestContinue, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Use offline / guest mode for now", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text("Close", color = NoteFlowColors.TextSecondary)
                }
            }
        }
    }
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

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, NoteFlowColors.PopoverBorder, RoundedCornerShape(22.dp)),
            color = NoteFlowColors.PopoverBg,
            shape = RoundedCornerShape(22.dp),
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = if (isNew) "Insert Text" else "Edit Beautified Text",
                    color = NoteFlowColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("Type text...") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NoteFlowColors.AccentBlue,
                        unfocusedBorderColor = NoteFlowColors.PopoverBorder,
                        focusedTextColor = NoteFlowColors.TextPrimary,
                        unfocusedTextColor = NoteFlowColors.TextPrimary,
                    ),
                )
                Spacer(Modifier.height(12.dp))
                Text("Font style", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BeautifyFont.entries.forEach { f ->
                        val selected = f.id == fontId
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) NoteFlowColors.AccentBlueSoft else Color(0xFF232327))
                                .border(1.dp, if (selected) NoteFlowColors.AccentBlue else Color(0xFF333339), RoundedCornerShape(9.dp))
                                .clickable { fontId = f.id }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Aa",
                                fontFamily = NoteFlowFonts.composeFamily(f),
                                fontSize = 18.sp,
                                color = NoteFlowColors.TextPrimary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Size: ${fontSize.toInt()} pt", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (bold) NoteFlowColors.AccentBlueSoft else Color(0xFF232327))
                            .clickable { bold = !bold }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text("Bold", fontWeight = FontWeight.Bold, color = if (bold) Color(0xFF93C5FD) else NoteFlowColors.TextSecondary, fontSize = 12.sp)
                    }
                }
                Slider(
                    value = fontSize,
                    onValueChange = { fontSize = it },
                    valueRange = 20f..120f,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = NoteFlowColors.AccentBlue),
                )

                if (onRevertToInk != null && item.sourceStrokes.isNotEmpty()) {
                    TextButton(onClick = onRevertToInk) {
                        Icon(Icons.Outlined.Undo, null, modifier = Modifier.size(16.dp), tint = Color(0xFF93C5FD))
                        Spacer(Modifier.width(6.dp))
                        Text("Revert back to original handwriting", color = Color(0xFF93C5FD), fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (!isNew) {
                        TextButton(onClick = onDelete) {
                            Text("Delete", color = NoteFlowColors.DangerRed)
                        }
                    } else Spacer(Modifier.width(1.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) { Text("Cancel", color = NoteFlowColors.TextSecondary) }
                        Button(
                            onClick = { onSave(text.trim(), fontId, fontSize, bold) },
                            colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.AccentBlue),
                            shape = RoundedCornerShape(10.dp),
                        ) { Text("Save") }
                    }
                }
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
    onDismiss: () -> Unit,
    onCreate: (title: String, template: PaperTemplate, paperColor: PaperColor, autoBeautify: Boolean) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var template by remember { mutableStateOf(defaultPaperTemplate) }
    var paperColor by remember { mutableStateOf(defaultPaperColor) }
    var autoBeautify by remember { mutableStateOf(!isDrawingCanvas) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NoteFlowColors.PopoverBg,
        title = {
            Text(
                text = when {
                    isDrawingCanvas -> "New Drawing Canvas"
                    notebookTitle != null -> "New Note in $notebookTitle"
                    else -> "New Note"
                },
                color = NoteFlowColors.TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    placeholder = {
                        Text(
                            if (isDrawingCanvas) "Canvas title (e.g. System Diagram)"
                            else "Note title (e.g. UPSC Polity Notes)"
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NoteFlowColors.AccentBlue,
                        unfocusedBorderColor = NoteFlowColors.PopoverBorder,
                        focusedTextColor = NoteFlowColors.TextPrimary,
                        unfocusedTextColor = NoteFlowColors.TextPrimary,
                    ),
                )
                Text(
                    if (isDrawingCanvas) "Single-page canvas background"
                    else "Page 1 color (you can change any page later)",
                    color = NoteFlowColors.TextSecondary,
                    fontSize = 12.sp,
                )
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
                                .background(if (selected) LinenBrand.MarigoldSoft else NoteFlowColors.CanvasBlack)
                                .border(1.5.dp, if (selected) NoteFlowColors.CardBorder else NoteFlowColors.Divider, RoundedCornerShape(10.dp))
                                .clickable { paperColor = pc }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(Color(pc.bgArgb))
                                    .border(1.2.dp, LinenBrand.JetInk, CircleShape),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                pc.label,
                                color = if (selected) LinenBrand.JetInk else NoteFlowColors.TextPrimary,
                                fontFamily = NoteFlowFonts.Inter,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                }
                Text(if (isDrawingCanvas) "Canvas pattern" else "Page 1 pattern", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaperTemplate.entries.forEach { tmpl ->
                        val selected = tmpl == template
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) LinenBrand.MarigoldSoft else NoteFlowColors.CanvasBlack)
                                .border(1.5.dp, if (selected) NoteFlowColors.CardBorder else NoteFlowColors.Divider, RoundedCornerShape(10.dp))
                                .clickable { template = tmpl }
                                .padding(vertical = 6.dp),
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
                if (!isDrawingCanvas) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Auto-Beautify", color = NoteFlowColors.TextPrimary, fontSize = 13.sp)
                            Text("Turn stylus handwriting into neat text", color = NoteFlowColors.TextSecondary, fontSize = 11.sp)
                        }
                        Switch(
                            checked = autoBeautify,
                            onCheckedChange = { autoBeautify = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = NoteFlowColors.AccentBlue,
                                uncheckedThumbColor = Color(0xFFE4E4E7),
                                uncheckedTrackColor = NoteFlowColors.ToggleTrackOff,
                                uncheckedBorderColor = Color.Transparent,
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val fallback = if (isDrawingCanvas) "Drawing Canvas" else "Quick Note"
                    onCreate(title.trim().ifEmpty { fallback }, template, paperColor, if (isDrawingCanvas) false else autoBeautify)
                },
                colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.AccentBlue),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = { onDismiss() }) { Text("Cancel", color = NoteFlowColors.TextSecondary) }
        },
    )
}
