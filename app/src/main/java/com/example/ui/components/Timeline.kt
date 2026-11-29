package com.example.ui.components

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.KenBurnsPreset
import com.example.model.MediaType
import com.example.model.TimelineClip
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AccentBlueContainer
import com.example.ui.theme.MusicViolet
import com.example.ui.theme.MusicVioletMuted
import com.example.ui.theme.SfxAmber
import com.example.ui.theme.SfxAmberMuted
import com.example.ui.theme.StatusError
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCard
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.SubtitlePink
import com.example.ui.theme.SubtitlePinkMuted
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VideoCyan
import com.example.ui.theme.VoiceoverGreen
import com.example.ui.theme.VoiceoverGreenMuted
import com.example.utils.TimeFormatter
import com.example.viewmodel.EditorUiState
import kotlin.math.roundToInt

@Composable
fun MultiTrackTimeline(
    uiState: EditorUiState,
    onSeekTo: (Long) -> Unit,
    onSelectClip: (String) -> Unit,
    onSplitAtPlayhead: () -> Unit,
    onDeleteSelectedClip: () -> Unit,
    onMoveClipOrder: (String, Int) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val project = uiState.project
    val totalDurationMs = project.totalTimelineDurationMs.coerceAtLeast(1000L)
    val pxPerSec = uiState.timelineZoomPxPerSec
    val density = LocalDensity.current
    val timelineWidthDp: Dp = with(density) {
        ((totalDurationMs / 1000f) * pxPerSec).coerceAtLeast(320f).toDp()
    }
    val timelineWidthPx = (totalDurationMs / 1000f) * pxPerSec
    val playheadXpx = (uiState.playheadMs / 1000f) * pxPerSec
    val scrollState = rememberScrollState()

    Surface(
        color = StudioCard,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Timeline toolbar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(
                        onClick = onSplitAtPlayhead,
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("split_clip_button")
                    ) {
                        Icon(Icons.Filled.ContentCut, contentDescription = "Split Clip at Playhead", tint = TextPrimary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = onDeleteSelectedClip,
                        enabled = uiState.selectedClipId != null,
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("delete_clip_button")
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Delete Selected Clip",
                            tint = if (uiState.selectedClipId != null) StatusError else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = { uiState.selectedClipId?.let { onMoveClipOrder(it, -1) } },
                        enabled = uiState.selectedClipId != null,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Move Clip Earlier",
                            tint = if (uiState.selectedClipId != null) TextSecondary else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = { uiState.selectedClipId?.let { onMoveClipOrder(it, +1) } },
                        enabled = uiState.selectedClipId != null,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Move Clip Later",
                            tint = if (uiState.selectedClipId != null) TextSecondary else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onZoomOut, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.ZoomOut, contentDescription = "Zoom Out Timeline", tint = TextSecondary, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        text = "${pxPerSec.roundToInt()}px/s",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    IconButton(onClick = onZoomIn, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.ZoomIn, contentDescription = "Zoom In Timeline", tint = TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }

            // Scrollable Tracks + Playhead
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioBg)
                    .horizontalScroll(scrollState)
                    .padding(vertical = 6.dp, horizontal = 8.dp)
            ) {
                Box(modifier = Modifier.width(timelineWidthDp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // Interactive Scrubbable Time Ruler
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(24.dp)
                                .pointerInput(totalDurationMs, timelineWidthPx) {
                                    detectTapGestures { offset ->
                                        val frac = (offset.x / timelineWidthPx).coerceIn(0f, 1f)
                                        onSeekTo((frac * totalDurationMs).toLong())
                                    }
                                }
                                .pointerInput(totalDurationMs, timelineWidthPx) {
                                    detectDragGestures { change, _ ->
                                        change.consume()
                                        val frac = (change.position.x / timelineWidthPx).coerceIn(0f, 1f)
                                        onSeekTo((frac * totalDurationMs).toLong())
                                    }
                                }
                        ) {
                            val totalSec = (totalDurationMs / 1000L).toInt().coerceAtLeast(1)
                            val stepSec = when {
                                pxPerSec >= 100f -> 2
                                pxPerSec >= 50f -> 5
                                else -> 10
                            }
                            for (sec in 0..totalSec step stepSec) {
                                val xDp = with(density) { (sec * pxPerSec).toDp() }
                                Row(
                                    modifier = Modifier.offset(x = xDp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .height(10.dp)
                                            .background(TextMuted)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = TimeFormatter.formatTimestamp(sec * 1000L),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }

                        // TRACK 1: Visual / Video Clips
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(StudioSurfaceTrackBg)
                        ) {
                            project.timelineClips.forEach { clip ->
                                val startX = with(density) { ((clip.startMs / 1000f) * pxPerSec).toDp() }
                                val widthDp = with(density) {
                                    (((clip.durationMs / 1000f) * pxPerSec) - 2f).coerceAtLeast(24f).toDp()
                                }
                                TimelineClipBlock(
                                    clip = clip,
                                    isSelected = clip.id == uiState.selectedClipId,
                                    onClick = { onSelectClip(clip.id) },
                                    modifier = Modifier
                                        .offset(x = startX)
                                        .width(widthDp)
                                        .fillMaxHeight()
                                )
                            }
                        }

                        // TRACK 2: Voiceover Waveform
                        val vo = project.voiceover
                        if (vo != null) {
                            val voWidthDp = with(density) { ((vo.durationMs / 1000f) * pxPerSec).coerceAtLeast(40f).toDp() }
                            Box(
                                modifier = Modifier
                                    .width(voWidthDp)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(VoiceoverGreenMuted)
                                    .border(1.dp, VoiceoverGreen.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                WaveformCanvas(
                                    peaks = vo.waveformPeaks,
                                    barColor = VoiceoverGreen.copy(alpha = 0.75f),
                                    modifier = Modifier.fillMaxSize()
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (project.voiceoverConfig.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.Filled.GraphicEq,
                                        contentDescription = null,
                                        tint = VoiceoverGreen,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "VO • ${vo.displayName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // TRACK 3: Background Music (if loaded)
                        val music = project.musicConfig
                        if (music != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MusicVioletMuted)
                                    .border(1.dp, MusicViolet.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MusicViolet, modifier = Modifier.size(13.dp))
                                    Text(
                                        text = "${music.displayName}${if (music.loop) " (Loop)" else ""}${if (music.muted) " [Muted]" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // TRACK 4: Sound Effects (if any)
                        if (project.sfxClips.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(24.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(StudioSurfaceTrackBg)
                            ) {
                                project.sfxClips.forEach { sfx ->
                                    val xDp = with(density) { ((sfx.timelineStartMs / 1000f) * pxPerSec).toDp() }
                                    val wDp = with(density) { ((sfx.effectiveDurationMs / 1000f) * pxPerSec).coerceAtLeast(44f).toDp() }
                                    Box(
                                        modifier = Modifier
                                            .offset(x = xDp)
                                            .width(wDp)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(SfxAmberMuted)
                                            .border(1.dp, SfxAmber.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                                            .padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = sfx.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SfxAmber,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        // TRACK 5: Subtitles (if any)
                        if (project.subtitleCues.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(24.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(StudioSurfaceTrackBg)
                            ) {
                                project.subtitleCues.forEach { cue ->
                                    val xDp = with(density) { ((cue.startMs / 1000f) * pxPerSec).toDp() }
                                    val wDp = with(density) { ((cue.durationMs / 1000f) * pxPerSec).coerceAtLeast(30f).toDp() }
                                    Box(
                                        modifier = Modifier
                                            .offset(x = xDp)
                                            .width(wDp)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(SubtitlePinkMuted)
                                            .border(1.dp, SubtitlePink.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                                            .padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Icon(Icons.Filled.Subtitles, contentDescription = null, tint = SubtitlePink, modifier = Modifier.size(11.dp))
                                            Text(
                                                text = cue.text,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Playhead vertical needle across all tracks
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(playheadXpx.roundToInt(), 0) }
                            .width(2.dp)
                            .matchParentSize()
                            .background(StatusError)
                    )
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((playheadXpx - 6f).roundToInt(), 0) }
                            .size(14.dp, 12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(StatusError)
                    )
                }
            }
        }
    }
}

private val StudioSurfaceTrackBg = Color(0xFF121622)

@Composable
private fun TimelineClipBlock(
    clip: TimelineClip,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = when {
        clip.isBlackGap -> Color(0xFF181B24)
        clip.mediaType == MediaType.VIDEO -> Color(0xFF132D38)
        else -> AccentBlueContainer
    }
    val borderColor = when {
        isSelected -> AccentBlue
        clip.mediaType == MediaType.VIDEO -> VideoCyan.copy(alpha = 0.55f)
        else -> StudioBorder
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bgColor)
            .border(if (isSelected) 2.dp else 1.dp, borderColor, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (!clip.isBlackGap && clip.mediaType == MediaType.IMAGE) {
            AsyncImage(
                model = Uri.parse(clip.uriString),
                contentDescription = clip.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(34.dp, 46.dp)
                    .clip(RoundedCornerShape(5.dp))
            )
        } else if (clip.mediaType == MediaType.VIDEO) {
            Box(
                modifier = Modifier
                    .size(28.dp, 44.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(VideoCyan.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Videocam, contentDescription = null, tint = VideoCyan, modifier = Modifier.size(16.dp))
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                text = clip.displayName,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = TimeFormatter.formatDurationBadge(clip.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1
                )
                if (clip.kenBurnsPreset != KenBurnsPreset.NONE) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = "Ken Burns Effect",
                        tint = AccentBlue,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        }
    }
}
