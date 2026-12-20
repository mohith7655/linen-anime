package com.noteflow.pad.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noteflow.pad.engine.ModelStatus
import com.noteflow.pad.model.BeautifyFont
import com.noteflow.pad.model.RecognitionLanguage
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.NoteFlowFonts
import com.noteflow.pad.ui.theme.brutalistShadow

/**
 * Settings popover for the star Auto-Beautify Magic Wand feature (Images 6 & 7).
 */
@Composable
fun AutoBeautifyPopover(
    enabled: Boolean,
    font: BeautifyFont,
    language: RecognitionLanguage,
    pauseMs: Int,
    modelStatus: ModelStatus,
    onEnabledChange: (Boolean) -> Unit,
    onFontChange: (BeautifyFont) -> Unit,
    onLanguageChange: (RecognitionLanguage) -> Unit,
    onPauseChange: (Int) -> Unit,
    onBeautifyNow: () -> Unit,
    onDownloadModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .width(332.dp)
            .brutalistShadow(color = NoteFlowColors.ShadowColor, offsetX = 4.dp, offsetY = 4.dp, cornerRadius = 16.dp)
            .border(2.dp, NoteFlowColors.PopoverBorder, RoundedCornerShape(16.dp)),
        color = NoteFlowColors.PopoverBg,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (enabled) NoteFlowColors.AccentBlueSoft else Color(0xFF27272A)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoFixHigh,
                            contentDescription = null,
                            tint = if (enabled) Color(0xFF60A5FA) else NoteFlowColors.TextSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Auto-Beautify", color = NoteFlowColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("Straighten & convert ink to text", color = NoteFlowColors.TextSecondary, fontSize = 11.sp)
                    }
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = NoteFlowColors.AccentBlue,
                        uncheckedThumbColor = Color(0xFFE4E4E7),
                        uncheckedTrackColor = NoteFlowColors.ToggleTrackOff,
                        uncheckedBorderColor = Color.Transparent,
                    ),
                )
            }

            Spacer(Modifier.height(10.dp))

            // On-device ML Kit status badge (100% free & offline after first download)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF222226))
                    .clickable(enabled = modelStatus != ModelStatus.DOWNLOADING) {
                        if (modelStatus != ModelStatus.READY) onDownloadModel()
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (modelStatus) {
                        ModelStatus.READY -> Icon(Icons.Outlined.CheckCircle, null, tint = NoteFlowColors.AccentGreen, modifier = Modifier.size(16.dp))
                        ModelStatus.DOWNLOADING -> CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = NoteFlowColors.AccentBlue)
                        else -> Icon(Icons.Outlined.CloudDownload, null, tint = NoteFlowColors.AccentAmber, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when (modelStatus) {
                            ModelStatus.READY -> "${language.label} model ready offline"
                            ModelStatus.DOWNLOADING -> "Downloading ${language.label} model..."
                            ModelStatus.ERROR -> "Tap to retry ${language.label} download"
                            ModelStatus.UNKNOWN -> "Tap to prepare ${language.label} offline model"
                        },
                        color = NoteFlowColors.TextPrimary,
                        fontSize = 12.sp,
                    )
                }
            }

            HorizontalDivider(color = NoteFlowColors.Divider, modifier = Modifier.padding(vertical = 12.dp))

            Text("Handwriting style", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BeautifyFont.entries.chunked(2).forEach { pair ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { option ->
                            val selected = option == font
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) NoteFlowColors.AccentBlueSoft else Color(0xFF222226))
                                    .border(
                                        1.dp,
                                        if (selected) NoteFlowColors.AccentBlue else Color(0xFF323238),
                                        RoundedCornerShape(10.dp),
                                    )
                                    .clickable { onFontChange(option) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = option.sample,
                                    color = NoteFlowColors.TextPrimary,
                                    fontFamily = NoteFlowFonts.composeFamily(option),
                                    fontSize = 18.sp,
                                    maxLines = 1,
                                )
                                Text(
                                    text = option.label,
                                    color = if (selected) Color(0xFF93C5FD) else NoteFlowColors.TextSecondary,
                                    fontSize = 10.sp,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Text("Language", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RecognitionLanguage.entries.forEach { lang ->
                    val selected = lang == language
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) NoteFlowColors.AccentBlueSoft else Color(0xFF222226))
                            .border(
                                1.dp,
                                if (selected) NoteFlowColors.AccentBlue else Color(0xFF323238),
                                RoundedCornerShape(9.dp),
                            )
                            .clickable { onLanguageChange(lang) }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (lang == RecognitionLanguage.EN_US) "EN" else lang.label.take(6),
                            color = if (selected) Color(0xFF93C5FD) else NoteFlowColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Text("Auto-convert pause", color = NoteFlowColors.TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(700 to "0.7s", 950 to "1.0s", 1500 to "1.5s").forEach { (ms, label) ->
                    val selected = pauseMs == ms
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) NoteFlowColors.AccentBlueSoft else Color(0xFF222226))
                            .border(
                                1.dp,
                                if (selected) NoteFlowColors.AccentBlue else Color(0xFF323238),
                                RoundedCornerShape(9.dp),
                            )
                            .clickable { onPauseChange(ms) }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (selected) Color(0xFF93C5FD) else NoteFlowColors.TextPrimary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Button(
                onClick = onBeautifyNow,
                modifier = Modifier.fillMaxWidth().height(42.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NoteFlowColors.AccentBlue),
            ) {
                Icon(Icons.Outlined.AutoFixHigh, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text("Beautify Page Now", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            }
        }
    }
}
