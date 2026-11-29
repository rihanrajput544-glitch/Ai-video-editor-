package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.SubtitleAlignment
import com.example.model.SubtitleCue
import com.example.model.SubtitleStyle
import com.example.model.SubtitleVerticalPosition
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AccentBlueContainer
import com.example.ui.theme.StatusError
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.SubtitlePink
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.utils.TimeFormatter
import com.example.viewmodel.EditorUiState
import kotlin.math.roundToInt

@Composable
fun SubtitleEditorPanel(
    uiState: EditorUiState,
    onImportSrt: (Uri) -> Unit,
    onAddCueAtPlayhead: () -> Unit,
    onUpdateCue: (SubtitleCue) -> Unit,
    onDeleteCue: (String) -> Unit,
    onUpdateStyle: ((SubtitleStyle) -> SubtitleStyle) -> Unit,
    onSeekTo: (Long) -> Unit
) {
    val srtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportSrt(uri)
    }

    val style = uiState.project.subtitleStyle
    val cues = uiState.project.subtitleCues
    val fontOptions = listOf("Plus Jakarta Sans", "Space Grotesk", "JetBrains Mono", "Sans Serif", "Serif")
    val colorOptions = listOf(
        0xFFFFFFFF.toInt() to "White",
        0xFFFACC15.toInt() to "Yellow",
        0xFF38BDF8.toInt() to "Cyan",
        0xFF4ADE80.toInt() to "Green",
        0xFFF472B6.toInt() to "Pink"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { srtPicker.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import SRT")
            }
            Button(
                onClick = onAddCueAtPlayhead,
                colors = ButtonDefaults.buttonColors(containerColor = SubtitlePink),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add at ${TimeFormatter.formatTimestamp(uiState.playheadMs)}")
            }
        }

        // Caption Style Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(StudioCardElevated)
                .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Caption Style", style = MaterialTheme.typography.titleSmall, color = TextPrimary)

            // Font family chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                fontOptions.forEach { font ->
                    val selected = style.fontName == font
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) AccentBlueContainer else Color(0xFF141823))
                            .border(1.dp, if (selected) AccentBlue else StudioBorder, RoundedCornerShape(8.dp))
                            .clickable { onUpdateStyle { it.copy(fontName = font) } }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = font,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) AccentBlue else TextSecondary
                        )
                    }
                }
            }

            LabeledSliderRow(
                label = "Font Size",
                valueLabel = "${style.fontSizeSp.roundToInt()}sp",
                value = style.fontSizeSp,
                range = 16f..56f,
                onValueChange = { sz -> onUpdateStyle { it.copy(fontSizeSp = sz) } }
            )

            // Text Color swatches
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Color", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                colorOptions.forEach { (argb, label) ->
                    val selected = style.textColorArgb == argb
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(if (selected) 3.dp else 1.dp, if (selected) AccentBlue else StudioBorder, CircleShape)
                            .clickable { onUpdateStyle { it.copy(textColorArgb = argb) } }
                    )
                }
            }

            // Alignment & Vertical position
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SubtitleAlignment.entries.forEach { align ->
                    val selected = style.alignment == align
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) AccentBlueContainer else Color(0xFF141823))
                            .border(1.dp, if (selected) AccentBlue else StudioBorder, RoundedCornerShape(8.dp))
                            .clickable { onUpdateStyle { it.copy(alignment = align) } }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(align.label, style = MaterialTheme.typography.labelMedium, color = if (selected) AccentBlue else TextSecondary)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SubtitleVerticalPosition.entries.forEach { vPos ->
                    val selected = style.verticalPosition == vPos
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) AccentBlueContainer else Color(0xFF141823))
                            .border(1.dp, if (selected) AccentBlue else StudioBorder, RoundedCornerShape(8.dp))
                            .clickable { onUpdateStyle { it.copy(verticalPosition = vPos) } }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(vPos.label, style = MaterialTheme.typography.labelMedium, color = if (selected) AccentBlue else TextSecondary)
                    }
                }
            }

            LabeledSliderRow(
                label = "Vertical Margin",
                valueLabel = "${style.verticalMarginPercent.roundToInt()}%",
                value = style.verticalMarginPercent,
                range = 4f..40f,
                onValueChange = { m -> onUpdateStyle { it.copy(verticalMarginPercent = m) } }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Text Outline", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Switch(
                    checked = style.outlineEnabled,
                    onCheckedChange = { enabled -> onUpdateStyle { it.copy(outlineEnabled = enabled) } }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Background Box", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Switch(
                    checked = style.backgroundEnabled,
                    onCheckedChange = { enabled -> onUpdateStyle { it.copy(backgroundEnabled = enabled) } }
                )
            }

            if (style.backgroundEnabled) {
                LabeledSliderRow(
                    label = "Background Opacity",
                    valueLabel = "${(style.backgroundAlpha * 100).roundToInt()}%",
                    value = style.backgroundAlpha,
                    range = 0.1f..1.0f,
                    onValueChange = { a -> onUpdateStyle { it.copy(backgroundAlpha = a) } }
                )
            }
        }

        // Subtitle Cues List
        if (cues.isEmpty()) {
            Text(
                text = "No captions yet. Import an .srt subtitle file or tap Add to place captions manually.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            Text(
                text = "Subtitle Cues (${cues.size})",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary
            )
            cues.forEach { cue ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(StudioCardElevated)
                        .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${TimeFormatter.formatTimestamp(cue.startMs, true)} → ${TimeFormatter.formatTimestamp(cue.endMs, true)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = SubtitlePink,
                            modifier = Modifier.clickable { onSeekTo(cue.startMs) }
                        )
                        IconButton(onClick = { onDeleteCue(cue.id) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete Caption", tint = StatusError, modifier = Modifier.size(16.dp))
                        }
                    }

                    OutlinedTextField(
                        value = cue.text,
                        onValueChange = { txt -> onUpdateCue(cue.copy(text = txt)) },
                        label = { Text("Caption Text") },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TimingAdjustRow(
                            label = "Start",
                            valueMs = cue.startMs,
                            onMinus = { onUpdateCue(cue.copy(startMs = (cue.startMs - 500L).coerceAtLeast(0L))) },
                            onPlus = { onUpdateCue(cue.copy(startMs = (cue.startMs + 500L).coerceAtMost(cue.endMs - 200L))) },
                            modifier = Modifier.weight(1f)
                        )
                        TimingAdjustRow(
                            label = "End",
                            valueMs = cue.endMs,
                            onMinus = { onUpdateCue(cue.copy(endMs = (cue.endMs - 500L).coerceAtLeast(cue.startMs + 200L))) },
                            onPlus = { onUpdateCue(cue.copy(endMs = cue.endMs + 500L)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
