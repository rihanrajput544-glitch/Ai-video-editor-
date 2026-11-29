package com.example.ui.components

import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.engine.ClipTransformMath
import com.example.engine.PlaybackEngine
import com.example.engine.SubtitleBitmapRenderer
import com.example.model.AspectRatioPreset
import com.example.model.FitMode
import com.example.model.MediaType
import com.example.model.SubtitleCue
import com.example.model.SubtitleStyle
import com.example.model.TimelineClip
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AccentBlueContainer
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCard
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.utils.TimeFormatter
import com.example.viewmodel.EditorUiState

@Composable
fun PreviewPlayerSection(
    uiState: EditorUiState,
    playbackEngine: PlaybackEngine,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSelectAspectRatio: (AspectRatioPreset) -> Unit,
    onSetFullscreen: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = StudioCard,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top bar: Aspect Ratio pills + Fullscreen button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AspectRatioPreset.entries.forEach { preset ->
                        val selected = uiState.project.aspectRatio == preset
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) AccentBlueContainer else StudioCardElevated)
                                .border(
                                    1.dp,
                                    if (selected) AccentBlue else StudioBorder,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { onSelectAspectRatio(preset) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) AccentBlue else TextSecondary
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { onSetFullscreen(true) },
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("fullscreen_preview_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Fullscreen,
                        contentDescription = "Fullscreen Preview",
                        tint = TextPrimary
                    )
                }
            }

            // Viewport
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                PreviewStage(
                    uiState = uiState,
                    playbackEngine = playbackEngine,
                    modifier = Modifier
                        .aspectRatio(uiState.project.aspectRatio.ratio, matchHeightConstraintsFirst = uiState.project.aspectRatio != AspectRatioPreset.RATIO_16_9)
                )
            }

            // Transport bar
            PreviewTransportBar(
                playheadMs = uiState.playheadMs,
                totalDurationMs = uiState.project.totalTimelineDurationMs,
                isPlaying = uiState.isPlaying,
                onTogglePlayPause = onTogglePlayPause,
                onSeekBy = onSeekBy
            )
        }
    }

    if (uiState.isFullscreenPreview) {
        Dialog(
            onDismissRequest = { onSetFullscreen(false) },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${uiState.project.name} • ${uiState.project.aspectRatio.label}",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        IconButton(onClick = { onSetFullscreen(false) }) {
                            Icon(
                                imageVector = Icons.Filled.FullscreenExit,
                                contentDescription = "Exit Fullscreen",
                                tint = TextPrimary
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        PreviewStage(
                            uiState = uiState,
                            playbackEngine = playbackEngine,
                            modifier = Modifier.aspectRatio(
                                uiState.project.aspectRatio.ratio,
                                matchHeightConstraintsFirst = uiState.project.aspectRatio != AspectRatioPreset.RATIO_16_9
                            )
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    PreviewTransportBar(
                        playheadMs = uiState.playheadMs,
                        totalDurationMs = uiState.project.totalTimelineDurationMs,
                        isPlaying = uiState.isPlaying,
                        onTogglePlayPause = onTogglePlayPause,
                        onSeekBy = onSeekBy
                    )
                }
            }
        }
    }
}

@Composable
fun PreviewStage(
    uiState: EditorUiState,
    playbackEngine: PlaybackEngine,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val posMs = uiState.playheadMs
    val activeClip: TimelineClip? = remember(posMs, uiState.project.timelineClips) {
        uiState.project.timelineClips.firstOrNull { posMs >= it.startMs && posMs < it.endMs }
            ?: uiState.project.timelineClips.lastOrNull()?.takeIf { posMs >= it.startMs }
    }
    val activeCue: SubtitleCue? = remember(posMs, uiState.project.subtitleCues) {
        uiState.project.subtitleCues.firstOrNull { posMs in it.startMs..it.endMs }
    }

    BoxWithConstraints(
        modifier = modifier
            .clipToBounds()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        val stageWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val stageHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        if (activeClip != null && !activeClip.isBlackGap) {
            val dur = activeClip.durationMs.coerceAtLeast(1L)
            val progress = ((posMs - activeClip.startMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            val transform = ClipTransformMath.evaluateAtProgress(activeClip, progress)
            val contentScale = if (activeClip.fitMode == FitMode.FIT) ContentScale.Fit else ContentScale.Crop

            val transformModifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = transform.scaleX
                    scaleY = transform.scaleY
                    translationX = transform.translationXFraction * stageWidthPx
                    translationY = transform.translationYFraction * stageHeightPx
                    rotationZ = transform.rotationDegrees
                }

            if (activeClip.mediaType == MediaType.IMAGE) {
                AsyncImage(
                    model = Uri.parse(activeClip.uriString),
                    contentDescription = activeClip.displayName,
                    contentScale = contentScale,
                    modifier = transformModifier
                )
            } else {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            playbackEngine.videoClipPlayer.setVideoTextureView(tv)
                        }
                    },
                    update = { tv ->
                        playbackEngine.videoClipPlayer.setVideoTextureView(tv)
                    },
                    modifier = transformModifier
                )
            }
        } else {
            // Black gap or empty frame
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (activeClip == null) {
                    Text(
                        text = "No clip at ${TimeFormatter.formatTimestamp(posMs, true)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // Subtitle Overlay rendered with exact SubtitleBitmapRenderer engine
        if (activeCue != null) {
            SubtitleCanvasOverlay(
                cue = activeCue,
                style = uiState.project.subtitleStyle,
                context = context,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun SubtitleCanvasOverlay(
    cue: SubtitleCue,
    style: SubtitleStyle,
    context: android.content.Context,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        drawContext.canvas.nativeCanvas.let { native ->
            SubtitleBitmapRenderer.drawCueOnCanvas(
                context = context,
                canvas = native,
                text = cue.text,
                style = style,
                width = size.width,
                height = size.height
            )
        }
    }
}

@Composable
private fun PreviewTransportBar(
    playheadMs: Long,
    totalDurationMs: Long,
    isPlaying: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(StudioBg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "${TimeFormatter.formatTimestamp(playheadMs, true)} / ${TimeFormatter.formatTimestamp(totalDurationMs, true)}",
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = { onSeekBy(-5000L) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("seek_back_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Replay5,
                    contentDescription = "Seek back 5 seconds",
                    tint = TextSecondary
                )
            }

            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(AccentBlue)
                    .testTag("play_pause_button")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = TextPrimary
                )
            }

            IconButton(
                onClick = { onSeekBy(5000L) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("seek_forward_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Forward5,
                    contentDescription = "Seek forward 5 seconds",
                    tint = TextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))
    }
}
