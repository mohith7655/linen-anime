package com.noteflow.pad.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.data.Profile
import com.noteflow.pad.data.ProfileFace
import com.noteflow.pad.ui.components.DialogLabel
import com.noteflow.pad.ui.components.InkButton
import com.noteflow.pad.ui.components.InkButtonStyle
import com.noteflow.pad.ui.components.InkTextField
import com.noteflow.pad.ui.components.LinenIcons
import com.noteflow.pad.ui.components.PaperDialog
import com.noteflow.pad.ui.components.ProfilePicture
import com.noteflow.pad.ui.components.ScrollingPanel
import com.noteflow.pad.ui.components.choice
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.outlinedPaper

private val PICTURE = 112.dp

/** Everyone who writes in this account picks their profile here, and can add or change one. */
@Composable
fun ProfilesPage(
    profiles: List<Profile>,
    current: Profile,
    onPick: (Profile) -> Unit,
    onSave: (Profile) -> Unit,
    onRemove: (Profile) -> Unit,
    onClose: () -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf<Profile?>(null) }
    var removing by remember { mutableStateOf<Profile?>(null) }
    BackHandler { if (editing) editing = false else onClose() }

    Box(modifier = Modifier.fillMaxSize().background(NoteFlowColors.CanvasBlack)) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 60.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically),
        ) {
            Text(
                if (editing) "Edit profiles" else "Who’s writing?",
                color = NoteFlowColors.TextPrimary,
                fontFamily = NoteFlowFonts.Title,
                fontWeight = FontWeight.Bold,
                fontSize = 34.sp,
                lineHeight = 44.sp,
                textAlign = TextAlign.Center,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                for (profile in profiles) key(profile.id) {
                    val isCurrent = !editing && profile.id == current.id
                    Column(
                        modifier = Modifier
                            .then(if (isCurrent) Modifier.choice(true, cornerRadius = 24.dp) else Modifier.clip(RoundedCornerShape(24.dp)))
                            .selectable(selected = isCurrent, role = Role.Button) { if (editing) changing = profile else onPick(profile) }
                            .padding(12.dp)
                            .width(PICTURE),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box {
                            ProfilePicture(profile.face, PICTURE)
                            if (editing) Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp)
                                    .size(34.dp)
                                    .outlinedPaper(NoteFlowColors.CardBg, NoteFlowColors.CardBorder, 17.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(LinenIcons.Edit, "Edit", tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                        TileName(profile.name, isCurrent)
                    }
                }
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(role = Role.Button) { adding = true }
                        .padding(12.dp)
                        .width(PICTURE),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier.size(PICTURE).outlinedPaper(NoteFlowColors.CardBg, NoteFlowColors.CardBorder, PICTURE * 0.24f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(LinenIcons.Plus, null, tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(36.dp))
                    }
                    TileName("Add profile")
                }
            }
            InkButton(
                if (editing) "Done" else "Edit profiles",
                onClick = { editing = !editing },
                style = if (editing) InkButtonStyle.FILLED else InkButtonStyle.OUTLINED,
                icon = if (editing) LinenIcons.Done else LinenIcons.Edit,
                height = 44.dp,
            )
        }
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).size(48.dp)) {
            Icon(LinenIcons.Close, "Close", tint = NoteFlowColors.TextPrimary, modifier = Modifier.size(24.dp))
        }
    }

    if (adding) {
        // One that nobody has yet, as long as there is one
        val face = ProfileFace.entries.firstOrNull { new -> profiles.none { it.face == new } } ?: ProfileFace.CAT
        ProfileDialog(
            title = "New profile",
            action = "Add",
            startName = "",
            startFace = face,
            onDismiss = { adding = false },
            onDone = { name, picked ->
                adding = false
                onSave(Profile(name, picked))
            },
        )
    }
    changing?.let { profile ->
        ProfileDialog(
            title = "Edit profile",
            action = "Save",
            startName = profile.name,
            startFace = profile.face,
            onDismiss = { changing = null },
            onDone = { name, picked ->
                changing = null
                onSave(profile.copy(name = name, face = picked))
            },
            onRemove = if (profile.isMain) null else {
                {
                    changing = null
                    removing = profile
                }
            },
        )
    }
    removing?.let { profile ->
        PaperDialog(
            title = "Remove ${profile.name}?",
            onDismiss = { removing = null },
            confirm = {
                InkButton(
                    "Remove",
                    onClick = {
                        removing = null
                        onRemove(profile)
                    },
                    style = InkButtonStyle.DANGER,
                )
            },
            dismiss = { InkButton("Cancel", onClick = { removing = null }, style = InkButtonStyle.QUIET) },
        ) {
            Text(
                "Only the profile goes. Its notes and notebooks move to ${profiles.first().name}.",
                color = NoteFlowColors.TextSecondary,
                fontFamily = NoteFlowFonts.Body,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }
    }
}

@Composable
private fun TileName(name: String, bold: Boolean = false) = Text(
    name,
    color = NoteFlowColors.TextPrimary,
    fontFamily = NoteFlowFonts.Body,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
    fontSize = 16.sp,
    lineHeight = 22.sp,
    textAlign = TextAlign.Center,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)

@Composable
private fun ProfileDialog(
    title: String,
    action: String,
    startName: String,
    startFace: ProfileFace,
    onDismiss: () -> Unit,
    onDone: (name: String, face: ProfileFace) -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    var name by remember { mutableStateOf(startName) }
    var face by remember { mutableStateOf(startFace) }
    PaperDialog(
        title = title,
        onDismiss = onDismiss,
        confirm = { InkButton(action, onClick = { onDone(name.trim(), face) }, enabled = name.isNotBlank()) },
        dismiss = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onRemove != null) InkButton("Remove", onClick = onRemove, style = InkButtonStyle.QUIET, icon = LinenIcons.Delete)
                InkButton("Cancel", onClick = onDismiss, style = InkButtonStyle.QUIET)
            }
        },
    ) {
        ScrollingPanel(horizontal = 0.dp, vertical = 0.dp) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ProfilePicture(face, 72.dp)
                InkTextField(name, onValueChange = { name = it.take(24) }, modifier = Modifier.weight(1f), label = "Name", singleLine = true)
            }
            Spacer(Modifier.height(18.dp))
            DialogLabel("Picture")
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = ProfileFace.entries.size / 2,
            ) {
                for (option in ProfileFace.entries) {
                    Box(
                        modifier = Modifier
                            .choice(option == face, cornerRadius = 16.dp)
                            .selectable(selected = option == face, role = Role.RadioButton) { face = option }
                            .semantics { contentDescription = option.label }
                            .padding(6.dp),
                    ) {
                        ProfilePicture(option, 46.dp, line = 1.5.dp)
                    }
                }
            }
        }
    }
}
