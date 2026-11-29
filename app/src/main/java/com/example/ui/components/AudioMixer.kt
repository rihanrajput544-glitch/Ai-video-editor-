package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.MusicTrackConfig
import com.example.model.SfxClip
import com.example.model.VoiceoverTrackConfig
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.MusicViolet
import com.example.ui.theme.SfxAmber
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VoiceoverGreen
import com.example.utils.TimeFormatter
import com.example.viewmodel.EditorUiState
import kotlin.math.roundToInt

@Composable
fun AudioMixerPanel(
    uiState: EditorUiState,
    onUpdateVoiceoverConfig: ((VoiceoverTrackConfig) -> VoiceoverTrackConfig) -> Unit,
    onImportMusic: (Uri) -> Unit,
    onUpdateMusicConfig: ((MusicTrackConfig) -> MusicTrackConfig) -> Unit,
    onRemoveMusic: () -> Unit,
    onImportSfx: (Uri) -> Unit,
    onUpdateSfx: (String, (SfxClip) -> SfxClip) -> Unit,
    onRemoveSfx: (String) -> Unit
) {
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportMusic(uri)
    }
    val sfxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportSfx(uri)
    }

    val project = uiState.project
    val voCfg = project.voiceoverConfig
    val music = project.musicConfig

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Anti-clipping indicator
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(StatusSuccess.copy(alpha = 0.12f))
                .border(1.dp, StatusSuccess.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Filled.Shield, contentDescription = null, tint = StatusSuccess, modifier = Modifier.size(16.dp))
            Text(
                text = "Soft-clipping limiter active across preview & export mix",
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary
            )
        }

        // 1. VOICEOVER CHANNEL
        ChannelCard(
            title = "Voiceover Narration",
            subtitle = project.voiceover?.displayName ?: "No voiceover loaded",
            accent = VoiceoverGreen,
            icon = { Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = VoiceoverGreen) }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Mute Voiceover", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Switch(
                    checked = voCfg.muted,
                    onCheckedChange = { m -> onUpdateVoiceoverConfig { it.copy(muted = m) } }
                )
            }
            LabeledSliderRow(
                label = "Volume",
                valueLabel = "${(voCfg.volume * 100).roundToInt()}%",
                value = voCfg.volume,
                range = 0f..1.5f,
                onValueChange = { v -> onUpdateVoiceoverConfig { it.copy(volume = v) } }
            )
            LabeledSliderRow(
                label = "Fade In",
                valueLabel = "${String.format(java.util.Locale.US, "%.1f", voCfg.fadeInMs / 1000f)}s",
                value = voCfg.fadeInMs / 1000f,
                range = 0f..5f,
                onValueChange = { sec -> onUpdateVoiceoverConfig { it.copy(fadeInMs = (sec * 1000L).toLong()) } }
            )
            LabeledSliderRow(
                label = "Fade Out",
                valueLabel = "${String.format(java.util.Locale.US, "%.1f", voCfg.fadeOutMs / 1000f)}s",
                value = voCfg.fadeOutMs / 1000f,
                range = 0f..5f,
                onValueChange = { sec -> onUpdateVoiceoverConfig { it.copy(fadeOutMs = (sec * 1000L).toLong()) } }
            )
        }

        // 2. BACKGROUND MUSIC CHANNEL
        ChannelCard(
            title = "Background Music",
            subtitle = music?.displayName ?: "Optional MP3 / WAV track",
            accent = MusicViolet,
            icon = { Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MusicViolet) }
        ) {
            if (music == null) {
                Button(
                    onClick = { musicPicker.launch(arrayOf("audio/*")) },
                    colors = ButtonDefaults.buttonColors(containerColor = MusicViolet),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import Background Music")
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { musicPicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Replace") }
                    OutlinedButton(
                        onClick = onRemoveMusic,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusError),
                        modifier = Modifier.weight(1f)
                    ) { Text("Remove") }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Loop Music", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Switch(
                        checked = music.loop,
                        onCheckedChange = { loop -> onUpdateMusicConfig { it.copy(loop = loop) } }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mute Music", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    Switch(
                        checked = music.muted,
                        onCheckedChange = { m -> onUpdateMusicConfig { it.copy(muted = m) } }
                    )
                }
                LabeledSliderRow(
                    label = "Music Volume",
                    valueLabel = "${(music.volume * 100).roundToInt()}%",
                    value = music.volume,
                    range = 0f..1.0f,
                    onValueChange = { v -> onUpdateMusicConfig { it.copy(volume = v) } }
                )
                LabeledSliderRow(
                    label = "Fade In",
                    valueLabel = "${String.format(java.util.Locale.US, "%.1f", music.fadeInMs / 1000f)}s",
                    value = music.fadeInMs / 1000f,
                    range = 0f..10f,
                    onValueChange = { sec -> onUpdateMusicConfig { it.copy(fadeInMs = (sec * 1000L).toLong()) } }
                )
                LabeledSliderRow(
                    label = "Fade Out",
                    valueLabel = "${String.format(java.util.Locale.US, "%.1f", music.fadeOutMs / 1000f)}s",
                    value = music.fadeOutMs / 1000f,
                    range = 0f..10f,
                    onValueChange = { sec -> onUpdateMusicConfig { it.copy(fadeOutMs = (sec * 1000L).toLong()) } }
                )
            }
        }

        // 3. SOUND EFFECTS (SFX)
        ChannelCard(
            title = "Sound Effects (${project.sfxClips.size})",
            subtitle = "Placed at playhead (${TimeFormatter.formatTimestamp(uiState.playheadMs, true)})",
            accent = SfxAmber,
            icon = { Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = SfxAmber) }
        ) {
            Button(
                onClick = { sfxPicker.launch(arrayOf("audio/*")) },
                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add SFX at ${TimeFormatter.formatTimestamp(uiState.playheadMs, true)}")
            }

            project.sfxClips.forEach { sfx ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF141823))
                        .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sfx.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Starts @ ${TimeFormatter.formatTimestamp(sfx.timelineStartMs, true)} • Dur ${TimeFormatter.formatDurationBadge(sfx.effectiveDurationMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SfxAmber
                            )
                        }
                        Switch(
                            checked = !sfx.muted,
                            onCheckedChange = { enabled -> onUpdateSfx(sfx.id) { it.copy(muted = !enabled) } }
                        )
                        IconButton(onClick = { onRemoveSfx(sfx.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete SFX", tint = StatusError)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onUpdateSfx(sfx.id) { it.copy(timelineStartMs = (it.timelineStartMs - 500L).coerceAtLeast(0L)) }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("-0.5s") }
                        OutlinedButton(
                            onClick = {
                                onUpdateSfx(sfx.id) { it.copy(timelineStartMs = it.timelineStartMs + 500L) }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("+0.5s") }
                        OutlinedButton(
                            onClick = {
                                onUpdateSfx(sfx.id) { it.copy(timelineStartMs = uiState.playheadMs) }
                            },
                            modifier = Modifier.weight(1.3f)
                        ) { Text("Move Here") }
                    }

                    LabeledSliderRow(
                        label = "SFX Volume",
                        valueLabel = "${(sfx.volume * 100).roundToInt()}%",
                        value = sfx.volume,
                        range = 0f..1.5f,
                        onValueChange = { v -> onUpdateSfx(sfx.id) { it.copy(volume = v) } }
                    )
                    LabeledSliderRow(
                        label = "Trim End",
                        valueLabel = TimeFormatter.formatDurationBadge(sfx.effectiveDurationMs),
                        value = sfx.trimEndMs.toFloat(),
                        range = (sfx.trimStartMs + 100f)..sfx.sourceDurationMs.coerceAtLeast(200L).toFloat(),
                        onValueChange = { end -> onUpdateSfx(sfx.id) { it.copy(trimEndMs = end.toLong()) } }
                    )
                    LabeledSliderRow(
                        label = "Fade In / Out",
                        valueLabel = "${String.format(java.util.Locale.US, "%.1f", sfx.fadeInMs / 1000f)}s",
                        value = sfx.fadeInMs / 1000f,
                        range = 0f..3f,
                        onValueChange = { sec ->
                            val ms = (sec * 1000L).toLong()
                            onUpdateSfx(sfx.id) { it.copy(fadeInMs = ms, fadeOutMs = ms) }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelCard(
    title: String,
    subtitle: String,
    accent: Color,
    icon: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StudioCardElevated)
            .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            icon()
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        content()
    }
}
