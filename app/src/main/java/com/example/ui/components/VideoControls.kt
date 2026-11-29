package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.FitMode
import com.example.model.TimelineClip
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AccentBlueContainer
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VideoCyan
import com.example.utils.TimeFormatter
import kotlin.math.roundToInt

@Composable
fun VideoControlsPanel(
    clip: TimelineClip,
    onUpdateClip: ((TimelineClip) -> TimelineClip) -> Unit,
    onUpdateTrimAndSpeed: (Long, Long, Float) -> Unit,
    onResetTransforms: () -> Unit
) {
    val srcDur = clip.sourceDurationMs.coerceAtLeast(500L)
    val trimStart = clip.trimStartMs.coerceIn(0L, srcDur - 200L)
    val trimEnd = clip.trimEndMs.coerceIn(trimStart + 200L, srcDur)
    val speedOptions = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionPillBadge(text = "VIDEO", color = VideoCyan)
                    Text(
                        text = clip.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                }
                Text(
                    text = "Timeline: ${TimeFormatter.formatTimestamp(clip.startMs, true)}–${TimeFormatter.formatTimestamp(clip.endMs, true)} • Dur ${TimeFormatter.formatDurationBadge(clip.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            TextButton(onClick = onResetTransforms) {
                Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset")
            }
        }

        // Trim Start & Trim End RangeSlider (preserves natural playback without unintended stretch)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(StudioCardElevated)
                .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Trim Source Range", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    text = "${TimeFormatter.formatTimestamp(trimStart, true)} – ${TimeFormatter.formatTimestamp(trimEnd, true)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = VideoCyan
                )
            }
            RangeSlider(
                value = trimStart.toFloat()..trimEnd.toFloat(),
                onValueChange = { range ->
                    val s = range.start.toLong().coerceIn(0L, srcDur - 200L)
                    val e = range.endInclusive.toLong().coerceIn(s + 200L, srcDur)
                    onUpdateTrimAndSpeed(s, e, clip.speed)
                },
                valueRange = 0f..srcDur.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = VideoCyan,
                    activeTrackColor = VideoCyan
                )
            )
            Text(
                text = "Source length: ${TimeFormatter.formatTimestamp(srcDur, true)} • Effective clip: ${TimeFormatter.formatDurationBadge(clip.durationMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }

        // Playback Speed
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Playback Speed", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                speedOptions.forEach { spd ->
                    val selected = kotlin.math.abs(clip.speed - spd) < 0.02f
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) AccentBlueContainer else StudioCardElevated)
                            .border(1.dp, if (selected) AccentBlue else StudioBorder, RoundedCornerShape(8.dp))
                            .clickable { onUpdateTrimAndSpeed(trimStart, trimEnd, spd) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${spd}x",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) AccentBlue else TextSecondary
                        )
                    }
                }
            }
        }

        // Video Original Audio Mixing under Narration
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(StudioCardElevated)
                .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = if (clip.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = if (clip.muted) TextSecondary else VideoCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("Original Video Audio", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                }
                Switch(
                    checked = !clip.muted,
                    onCheckedChange = { enabled -> onUpdateClip { it.copy(muted = !enabled) } }
                )
            }
            if (!clip.muted) {
                LabeledSliderRow(
                    label = "Clip Volume (under narration)",
                    valueLabel = "${(clip.volume * 100).roundToInt()}%",
                    value = clip.volume,
                    range = 0f..1.5f,
                    onValueChange = { v -> onUpdateClip { it.copy(volume = v) } }
                )
            }
        }

        // Fit / Fill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FitMode.entries.forEach { mode ->
                val selected = clip.fitMode == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) AccentBlueContainer else StudioCardElevated)
                        .border(1.dp, if (selected) AccentBlue else StudioBorder, RoundedCornerShape(8.dp))
                        .clickable { onUpdateClip { it.copy(fitMode = mode) } }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (mode == FitMode.FIT) "Fit to Frame" else "Fill Frame",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) AccentBlue else TextSecondary
                    )
                }
            }
        }

        TransformSlidersBlock(clip = clip, onUpdateClip = onUpdateClip)
    }
}
