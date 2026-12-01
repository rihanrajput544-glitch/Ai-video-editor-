package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.example.data.SavedProjectSummary
import com.example.engine.ExportEngine
import com.example.engine.PlaybackEngine
import com.example.model.MediaType
import com.example.ui.components.AudioMixerPanel
import com.example.ui.components.ExportPanel
import com.example.ui.components.ImageControlsPanel
import com.example.ui.components.MultiTrackTimeline
import com.example.ui.components.PreviewPlayerSection
import com.example.ui.components.ProjectManagerPanel
import com.example.ui.components.SubtitleEditorPanel
import com.example.ui.components.VideoControlsPanel
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AccentBlueContainer
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCard
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.EditorUiState
import com.example.viewmodel.EditorViewModel
import com.example.viewmodel.WorkspaceTab

@UnstableApi
@Composable
fun WorkspaceScreen(
    uiState: EditorUiState,
    exportState: ExportEngine.ExportProgressState,
    savedProjects: List<SavedProjectSummary>,
    playbackEngine: PlaybackEngine,
    viewModel: EditorViewModel,
    onBackToImport: () -> Unit
) {
    BackHandler {
        if (uiState.isFullscreenPreview) {
            viewModel.setFullscreenPreview(false)
        } else {
            onBackToImport()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioBg)
    ) {
        val isWide = maxWidth >= 840.dp

        if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
                    .navigationBarsPadding(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.57f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TimelineWarningsBanner(warnings = uiState.timelineWarnings)
                    PreviewPlayerSection(
                        uiState = uiState,
                        playbackEngine = playbackEngine,
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onSeekBy = viewModel::seekBy,
                        onSelectAspectRatio = viewModel::setAspectRatio,
                        onSetFullscreen = viewModel::setFullscreenPreview
                    )
                    MultiTrackTimeline(
                        uiState = uiState,
                        onSeekTo = viewModel::seekTo,
                        onSelectClip = viewModel::selectClip,
                        onSplitAtPlayhead = viewModel::splitClipAtPlayhead,
                        onDeleteSelectedClip = {
                            uiState.selectedClipId?.let { viewModel.deleteClip(it, ripple = true) }
                        },
                        onMoveClipOrder = viewModel::moveClipInOrder,
                        onZoomIn = viewModel::zoomTimelineIn,
                        onZoomOut = viewModel::zoomTimelineOut
                    )
                }

                Surface(
                    color = StudioCard,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(0.43f)
                        .fillMaxHeight()
                        .border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        WorkspaceTabBar(
                            activeTab = uiState.activeTab,
                            onSelectTab = viewModel::selectWorkspaceTab
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                        ) {
                            WorkspaceInspectorBody(
                                uiState = uiState,
                                exportState = exportState,
                                savedProjects = savedProjects,
                                viewModel = viewModel
                            )
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TimelineWarningsBanner(warnings = uiState.timelineWarnings)

                PreviewPlayerSection(
                    uiState = uiState,
                    playbackEngine = playbackEngine,
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onSeekBy = viewModel::seekBy,
                    onSelectAspectRatio = viewModel::setAspectRatio,
                    onSetFullscreen = viewModel::setFullscreenPreview
                )

                MultiTrackTimeline(
                    uiState = uiState,
                    onSeekTo = viewModel::seekTo,
                    onSelectClip = viewModel::selectClip,
                    onSplitAtPlayhead = viewModel::splitClipAtPlayhead,
                    onDeleteSelectedClip = {
                        uiState.selectedClipId?.let { viewModel.deleteClip(it, ripple = true) }
                    },
                    onMoveClipOrder = viewModel::moveClipInOrder,
                    onZoomIn = viewModel::zoomTimelineIn,
                    onZoomOut = viewModel::zoomTimelineOut
                )

                Surface(
                    color = StudioCard,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        WorkspaceTabBar(
                            activeTab = uiState.activeTab,
                            onSelectTab = viewModel::selectWorkspaceTab
                        )
                        WorkspaceInspectorBody(
                            uiState = uiState,
                            exportState = exportState,
                            savedProjects = savedProjects,
                            viewModel = viewModel
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun TimelineWarningsBanner(warnings: List<String>) {
    if (warnings.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF251D0C))
            .border(1.dp, StatusWarning.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        warnings.forEach { warn ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(14.dp))
                Text(text = warn, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            }
        }
    }
}

@Composable
private fun WorkspaceTabBar(
    activeTab: WorkspaceTab,
    onSelectTab: (WorkspaceTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioCardElevated)
            .horizontalScroll(rememberScrollState())
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        WorkspaceTab.entries.forEach { tab ->
            val selected = activeTab == tab
            val icon = when (tab) {
                WorkspaceTab.CLIP_EDIT -> Icons.Filled.Tune
                WorkspaceTab.AUDIO_MIXER -> Icons.Filled.GraphicEq
                WorkspaceTab.SUBTITLES -> Icons.Filled.Subtitles
                WorkspaceTab.EXPORT -> Icons.Filled.Download
                WorkspaceTab.PROJECTS -> Icons.Filled.Folder
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) AccentBlueContainer else Color.Transparent)
                    .border(
                        1.dp,
                        if (selected) AccentBlue else StudioBorder,
                        RoundedCornerShape(9.dp)
                    )
                    .clickable { onSelectTab(tab) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) AccentBlue else TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) AccentBlue else TextSecondary
                )
            }
        }
    }
}

@UnstableApi
@Composable
private fun WorkspaceInspectorBody(
    uiState: EditorUiState,
    exportState: ExportEngine.ExportProgressState,
    savedProjects: List<SavedProjectSummary>,
    viewModel: EditorViewModel
) {
    when (uiState.activeTab) {
        WorkspaceTab.CLIP_EDIT -> {
            val clip = uiState.selectedClip
            if (clip == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Tap any clip on the timeline to edit framing, Ken Burns motion, trim, speed, or audio.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            } else if (clip.isBlackGap) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Black Intro Gap Clip", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        text = "Fills the opening duration before your first timestamped asset. You can trim or delete it on the timeline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            } else if (clip.mediaType == MediaType.IMAGE) {
                ImageControlsPanel(
                    clip = clip,
                    maxTimelineMs = uiState.project.totalTimelineDurationMs,
                    onUpdateClip = { updater -> viewModel.updateClip(clip.id, updater) },
                    onUpdateTiming = { s, e -> viewModel.updateClipTiming(clip.id, s, e) },
                    onResetTransforms = { viewModel.resetClipTransforms(clip.id) }
                )
            } else {
                VideoControlsPanel(
                    clip = clip,
                    onUpdateClip = { updater -> viewModel.updateClip(clip.id, updater) },
                    onUpdateTrimAndSpeed = { ts, te, spd -> viewModel.updateVideoTrimAndSpeed(clip.id, ts, te, spd) },
                    onResetTransforms = { viewModel.resetClipTransforms(clip.id) }
                )
            }
        }

        WorkspaceTab.AUDIO_MIXER -> {
            AudioMixerPanel(
                uiState = uiState,
                onUpdateVoiceoverConfig = viewModel::updateVoiceoverConfig,
                onImportMusic = viewModel::importBackgroundMusic,
                onUpdateMusicConfig = viewModel::updateMusicConfig,
                onRemoveMusic = viewModel::removeBackgroundMusic,
                onImportSfx = viewModel::importSfxClip,
                onUpdateSfx = viewModel::updateSfxClip,
                onRemoveSfx = viewModel::removeSfxClip
            )
        }

        WorkspaceTab.SUBTITLES -> {
            SubtitleEditorPanel(
                uiState = uiState,
                onImportSrt = viewModel::importSrtFile,
                onAddCueAtPlayhead = { viewModel.addSubtitleCue() },
                onUpdateCue = viewModel::updateSubtitleCue,
                onDeleteCue = viewModel::deleteSubtitleCue,
                onUpdateStyle = viewModel::updateSubtitleStyle,
                onSeekTo = viewModel::seekTo
            )
        }

        WorkspaceTab.EXPORT -> {
            ExportPanel(
                uiState = uiState,
                exportState = exportState,
                onUpdateExportConfig = viewModel::updateExportConfig,
                onStartExport = viewModel::startExport,
                onCancelExport = viewModel::cancelExport,
                onDownloadVideo = viewModel::downloadRenderedVideo,
                onSaveVideo = viewModel::saveRenderedVideoToGallery,
                onSaveVideoToUri = viewModel::saveRenderedVideoToUri,
                onReportExportError = viewModel::reportExportError,
                onClearExportResult = viewModel::clearExportResult
            )
        }

        WorkspaceTab.PROJECTS -> {
            ProjectManagerPanel(
                uiState = uiState,
                savedProjects = savedProjects,
                onRenameProject = viewModel::setProjectName,
                onSaveProject = viewModel::saveProjectNow,
                onNewProject = viewModel::createNewProject,
                onLoadProject = viewModel::loadProject,
                onDeleteProject = viewModel::deleteSavedProject
            )
        }
    }
}
