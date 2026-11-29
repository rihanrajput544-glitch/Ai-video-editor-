package com.example.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.FitMode
import com.example.model.KenBurnsPreset
import com.example.model.TimelineClip
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AccentBlueContainer
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.utils.TimeFormatter
import kotlin.math.roundToInt

@Composable
fun ImageControlsPanel(
    clip: TimelineClip,
    maxTimelineMs: Long,
    onUpdateClip: ((TimelineClip) -> TimelineClip) -> Unit,
    onUpdateTiming: (Long, Long) -> Unit,
    onResetTransforms: () -> Unit
) {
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
                Text(
                    text = clip.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Text(
                    text = "Start ${TimeFormatter.formatTimestamp(clip.startMs, true)} • End ${TimeFormatter.formatTimestamp(clip.endMs, true)} • Dur ${TimeFormatter.formatDurationBadge(clip.durationMs)}",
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

        // Timing nudges
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TimingAdjustRow(
                label = "Start",
                valueMs = clip.startMs,
                onMinus = { onUpdateTiming((clip.startMs - 500L).coerceAtLeast(0L), clip.endMs) },
                onPlus = { onUpdateTiming((clip.startMs + 500L).coerceAtMost(clip.endMs - 200L), clip.endMs) },
                modifier = Modifier.weight(1f)
            )
            TimingAdjustRow(
                label = "End",
                valueMs = clip.endMs,
                onMinus = { onUpdateTiming(clip.startMs, (clip.endMs - 500L).coerceAtLeast(clip.startMs + 200L)) },
                onPlus = { onUpdateTiming(clip.startMs, (clip.endMs + 500L).coerceAtMost(maxTimelineMs.coerceAtLeast(clip.endMs + 500L))) },
                modifier = Modifier.weight(1f)
            )
        }

        // Fit / Fill toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Framing",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                modifier = Modifier.width(72.dp)
            )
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

        // Ken Burns Motion Presets
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp))
                Text(
                    text = "Ken Burns Motion",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                KenBurnsPreset.entries.forEach { preset ->
                    val selected = clip.kenBurnsPreset == preset
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) AccentBlueContainer else StudioCardElevated)
                            .border(1.dp, if (selected) AccentBlue else StudioBorder, RoundedCornerShape(8.dp))
                            .clickable { onUpdateClip { it.copy(kenBurnsPreset = preset) } }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) AccentBlue else TextSecondary
                        )
                    }
                }
            }
        }

        // Spatial Sliders
        TransformSlidersBlock(
            clip = clip,
            onUpdateClip = onUpdateClip
        )
    }
}

@Composable
fun TransformSlidersBlock(
    clip: TimelineClip,
    onUpdateClip: ((TimelineClip) -> TimelineClip) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LabeledSliderRow(
            label = "Scale",
            valueLabel = "${String.format(java.util.Locale.US, "%.2f", clip.scale)}x",
            value = clip.scale,
            range = 0.5f..2.5f,
            onValueChange = { v -> onUpdateClip { it.copy(scale = v) } }
        )
        LabeledSliderRow(
            label = "Zoom",
            valueLabel = "${String.format(java.util.Locale.US, "%.2f", clip.zoom)}x",
            value = clip.zoom,
            range = 0.5f..2.5f,
            onValueChange = { v -> onUpdateClip { it.copy(zoom = v) } }
        )
        LabeledSliderRow(
            label = "Position X",
            valueLabel = "${(clip.positionX * 100).roundToInt()}%",
            value = clip.positionX,
            range = -0.5f..0.5f,
            onValueChange = { v -> onUpdateClip { it.copy(positionX = v) } }
        )
        LabeledSliderRow(
            label = "Position Y",
            valueLabel = "${(clip.positionY * 100).roundToInt()}%",
            value = clip.positionY,
            range = -0.5f..0.5f,
            onValueChange = { v -> onUpdateClip { it.copy(positionY = v) } }
        )
        LabeledSliderRow(
            label = "Rotation",
            valueLabel = "${clip.rotationDegrees.roundToInt()}°",
            value = clip.rotationDegrees,
            range = -180f..180f,
            onValueChange = { v -> onUpdateClip { it.copy(rotationDegrees = v) } }
        )
    }
}

@Composable
fun LabeledSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text(text = valueLabel, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AccentBlue,
                activeTrackColor = AccentBlue,
                inactiveTrackColor = StudioCardElevated
            )
        )
    }
}

@Composable
fun TimingAdjustRow(
    label: String,
    valueMs: Long,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(StudioCardElevated)
            .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "$label: ${TimeFormatter.formatTimestamp(valueMs, true)}",
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = onMinus,
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp)
            ) {
                Text("-0.5s")
            }
            OutlinedButton(
                onClick = onPlus,
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp)
            ) {
                Text("+0.5s")
            }
        }
    }
}
