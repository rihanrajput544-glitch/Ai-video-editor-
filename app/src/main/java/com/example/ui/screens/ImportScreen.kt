package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import com.example.engine.MediaMetadataHelper
import com.example.model.AssetParseStatus
import com.example.model.MediaType
import com.example.model.OpeningGapMode
import com.example.model.StoryboardAsset
import com.example.ui.components.SectionPillBadge
import com.example.ui.components.WaveformCanvas
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AccentBlueContainer
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCard
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VideoCyan
import com.example.ui.theme.VoiceoverGreen
import com.example.utils.TimeFormatter
import com.example.viewmodel.EditorUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ImportScreen(
    uiState: EditorUiState,
    onImportVoiceover: (Uri) -> Unit,
    onRemoveVoiceover: () -> Unit,
    onImportStoryboardFiles: (List<Uri>) -> Unit,
    onImportStoryboardFolder: (Uri) -> Unit,
    onReplaceStoryboardAsset: (String, Uri) -> Unit,
    onRemoveStoryboardAsset: (String) -> Unit,
    onAssignTimestamp: (String, Long) -> Unit,
    onShiftDuplicate: (String) -> Unit,
    onSetOpeningGapMode: (OpeningGapMode) -> Unit,
    onSetAllowExceedVoiceover: (Boolean) -> Unit,
    onBuildTimeline: () -> Unit
) {
    val context = LocalContext.current
    var pendingReplaceAssetId by remember { mutableStateOf<String?>(null) }
    var editingTimestampAsset by remember { mutableStateOf<StoryboardAsset?>(null) }

    val voiceoverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportVoiceover(uri)
    }

    val storyboardFilesPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onImportStoryboardFiles(uris)
    }

    val storyboardFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) onImportStoryboardFolder(treeUri)
    }

    val photoGalleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) onImportStoryboardFiles(uris)
    }

    val replacePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val id = pendingReplaceAssetId
        pendingReplaceAssetId = null
        if (uri != null && id != null) {
            onReplaceStoryboardAsset(id, uri)
        }
    }

    // Mini audition player for voiceover card
    val auditionPlayer = remember { ExoPlayer.Builder(context).build() }
    var isAuditionPlaying by remember { mutableStateOf(false) }

    DisposableEffect(uiState.project.voiceover?.uriString) {
        val voUri = uiState.project.voiceover?.uriString
        if (voUri != null) {
            auditionPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(voUri)))
            auditionPlayer.prepare()
        } else {
            auditionPlayer.stop()
            auditionPlayer.clearMediaItems()
            isAuditionPlaying = false
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isAuditionPlaying = playing
            }
        }
        auditionPlayer.addListener(listener)
        onDispose {
            auditionPlayer.removeListener(listener)
        }
    }
    DisposableEffect(Unit) {
        onDispose { auditionPlayer.release() }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioBg)
    ) {
        val isWide = maxWidth >= 820.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 1120.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Hero Copy (matches prompt spec verbatim)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "AutoEditor V2",
                        style = MaterialTheme.typography.displayLarge,
                        color = TextPrimary
                    )
                    Text(
                        text = "Sync your images to a voiceover, automatically.",
                        style = MaterialTheme.typography.titleLarge,
                        color = AccentBlue
                    )
                    Text(
                        text = "Name each image or video clip with the second it appears, then import them with your voiceover. Video clips can be trimmed, zoomed, and their sound mixed under the narration. Review everything below, then build the timeline. Everything runs on your device. Nothing is uploaded.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }

                if (uiState.isImportingMedia) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(AccentBlueContainer)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = AccentBlue
                        )
                        Text(
                            text = "Inspecting local media metadata & waveforms...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                    }
                }

                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        VoiceoverImportCard(
                            uiState = uiState,
                            isAuditionPlaying = isAuditionPlaying,
                            onToggleAudition = {
                                if (auditionPlayer.isPlaying) auditionPlayer.pause() else auditionPlayer.play()
                            },
                            onPickVoiceover = {
                                voiceoverPicker.launch(arrayOf("audio/*"))
                            },
                            onRemoveVoiceover = onRemoveVoiceover,
                            modifier = Modifier.weight(0.42f)
                        )
                        StoryboardImportCard(
                            uiState = uiState,
                            onPickFiles = {
                                storyboardFilesPicker.launch(arrayOf("image/*", "video/*"))
                            },
                            onPickFolder = {
                                storyboardFolderPicker.launch(null)
                            },
                            onPickGallery = {
                                photoGalleryPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                )
                            },
                            onReplaceAsset = { id ->
                                pendingReplaceAssetId = id
                                replacePicker.launch(arrayOf("image/*", "video/*"))
                            },
                            onRemoveAsset = onRemoveStoryboardAsset,
                            onEditTimestamp = { asset -> editingTimestampAsset = asset },
                            onShiftDuplicate = onShiftDuplicate,
                            modifier = Modifier.weight(0.58f)
                        )
                    }
                } else {
                    VoiceoverImportCard(
                        uiState = uiState,
                        isAuditionPlaying = isAuditionPlaying,
                        onToggleAudition = {
                            if (auditionPlayer.isPlaying) auditionPlayer.pause() else auditionPlayer.play()
                        },
                        onPickVoiceover = {
                            voiceoverPicker.launch(arrayOf("audio/*"))
                        },
                        onRemoveVoiceover = onRemoveVoiceover,
                        modifier = Modifier.fillMaxWidth()
                    )

                    StoryboardImportCard(
                        uiState = uiState,
                        onPickFiles = {
                            storyboardFilesPicker.launch(arrayOf("image/*", "video/*"))
                        },
                        onPickFolder = {
                            storyboardFolderPicker.launch(null)
                        },
                        onPickGallery = {
                            photoGalleryPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        onReplaceAsset = { id ->
                            pendingReplaceAssetId = id
                            replacePicker.launch(arrayOf("image/*", "video/*"))
                        },
                        onRemoveAsset = onRemoveStoryboardAsset,
                        onEditTimestamp = { asset -> editingTimestampAsset = asset },
                        onShiftDuplicate = onShiftDuplicate,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Opening Gap Warning + Project Duration Options
                if (uiState.parseAnalysis.hasOpeningGap) {
                    OpeningGapWarningCard(
                        gapMs = uiState.parseAnalysis.openingGapMs,
                        selectedMode = uiState.project.projectSettings.openingGapMode,
                        onSelectMode = onSetOpeningGapMode
                    )
                }

                // Timeline clamp option
                Surface(
                    color = StudioCard,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, StudioBorder, RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Lock timeline to voiceover duration",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                text = "Keep final video strictly within voiceover length unless overridden.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = !uiState.project.projectSettings.allowExceedVoiceover,
                            onCheckedChange = { locked -> onSetAllowExceedVoiceover(!locked) }
                        )
                    }
                }

                // Prominent Build Timeline CTA
                Button(
                    onClick = {
                        auditionPlayer.pause()
                        onBuildTimeline()
                    },
                    enabled = uiState.canBuildTimeline && !uiState.isImportingMedia,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentBlue,
                        contentColor = TextPrimary,
                        disabledContainerColor = StudioCardElevated,
                        disabledContentColor = TextMuted
                    ),
                    contentPadding = PaddingValues(vertical = 16.dp, horizontal = 24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("build_timeline_button")
                ) {
                    Text(
                        text = "Build Timeline",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null
                    )
                }

                if (!uiState.canBuildTimeline) {
                    val hint = when {
                        uiState.project.voiceover == null -> "Import a voiceover MP3 or WAV file to continue."
                        uiState.parseAnalysis.duplicateGroups.isNotEmpty() -> "Resolve duplicate timestamp conflicts above before building."
                        else -> "Import at least one valid timestamped image or video clip."
                    }
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    editingTimestampAsset?.let { asset ->
        EditTimestampDialog(
            asset = asset,
            onDismiss = { editingTimestampAsset = null },
            onConfirm = { newMs ->
                onAssignTimestamp(asset.id, newMs)
                editingTimestampAsset = null
            }
        )
    }
}

@Composable
private fun VoiceoverImportCard(
    uiState: EditorUiState,
    isAuditionPlaying: Boolean,
    onToggleAudition: () -> Unit,
    onPickVoiceover: () -> Unit,
    onRemoveVoiceover: () -> Unit,
    modifier: Modifier = Modifier
) {
    val vo = uiState.project.voiceover
    Surface(
        color = StudioCard,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.border(1.dp, StudioBorder, RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(VoiceoverGreen.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = VoiceoverGreen
                        )
                    }
                    Column {
                        Text(
                            text = "1. Voiceover Audio",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "MP3 or WAV • Sets project duration",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
                if (vo != null) {
                    SectionPillBadge(text = TimeFormatter.formatTimestamp(vo.durationMs, true), color = VoiceoverGreen)
                }
            }

            if (vo == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StudioCardElevated)
                        .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                        .clickable(onClick = onPickVoiceover)
                        .padding(vertical = 28.dp, horizontal = 16.dp)
                        .testTag("import_voiceover_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AudioFile,
                            contentDescription = "Select Voiceover Audio",
                            tint = AccentBlue,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "Tap to select Voiceover (MP3 / WAV)",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Duration determines your total timeline length",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StudioCardElevated)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IconButton(
                            onClick = onToggleAudition,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(VoiceoverGreen.copy(alpha = 0.2f))
                                .testTag("audition_voiceover_button")
                        ) {
                            Icon(
                                imageVector = if (isAuditionPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isAuditionPlaying) "Pause Voiceover" else "Play Voiceover",
                                tint = VoiceoverGreen
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = vo.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${TimeFormatter.formatTimestamp(vo.durationMs, true)} • ${vo.sampleRate / 1000}kHz • ${TimeFormatter.formatFileSize(vo.fileSizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }

                    WaveformCanvas(
                        peaks = vo.waveformPeaks,
                        barColor = VoiceoverGreen.copy(alpha = 0.78f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onPickVoiceover,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Replace")
                        }
                        OutlinedButton(
                            onClick = onRemoveVoiceover,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusError),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Remove")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryboardImportCard(
    uiState: EditorUiState,
    onPickFiles: () -> Unit,
    onPickFolder: () -> Unit,
    onPickGallery: () -> Unit,
    onReplaceAsset: (String) -> Unit,
    onRemoveAsset: (String) -> Unit,
    onEditTimestamp: (StoryboardAsset) -> Unit,
    onShiftDuplicate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val analysis = uiState.parseAnalysis
    val assets = analysis.sortedAssets

    Surface(
        color = StudioCard,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.border(1.dp, StudioBorder, RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AccentBlueContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Collections,
                            contentDescription = null,
                            tint = AccentBlue
                        )
                    }
                    Column {
                        Text(
                            text = "2. Storyboard Images & Video",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "PNG, JPG, WEBP, MP4, WEBM • e.g. 0-03.png, 1-15.mp4",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Action row: Files (preserves 0-03.png names), Folder, Photo Gallery
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPickFiles,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("import_storyboard_files_button")
                ) {
                    Icon(Icons.Filled.Collections, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Files", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onPickFolder,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("import_storyboard_folder_button")
                ) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Folder", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onPickGallery,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("import_storyboard_gallery_button")
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Gallery", maxLines = 1)
                }
            }

            if (assets.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SectionPillBadge(
                        text = "${analysis.validAssets.size} Valid",
                        color = StatusSuccess
                    )
                    if (analysis.duplicateGroups.isNotEmpty()) {
                        SectionPillBadge(
                            text = "${analysis.duplicateGroups.size} Duplicate(s)",
                            color = StatusWarning
                        )
                    }
                    val otherErrors = analysis.invalidAssets.count {
                        it.parseStatus != AssetParseStatus.DUPLICATE_TIMESTAMP
                    }
                    if (otherErrors > 0) {
                        SectionPillBadge(
                            text = "$otherErrors Need Fix",
                            color = StatusError
                        )
                    }
                }

                // Duplicate Conflict Banner
                if (analysis.duplicateGroups.isNotEmpty()) {
                    DuplicateConflictsCard(
                        duplicateGroups = analysis.duplicateGroups,
                        onShiftDuplicate = onShiftDuplicate,
                        onEditTimestamp = onEditTimestamp,
                        onRemoveAsset = onRemoveAsset
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    assets.forEach { asset ->
                        StoryboardAssetRow(
                            asset = asset,
                            onReplace = { onReplaceAsset(asset.id) },
                            onEditTimestamp = { onEditTimestamp(asset) },
                            onRemove = { onRemoveAsset(asset.id) }
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(StudioCardElevated)
                        .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "No storyboard media imported yet",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Use Files or Folder to preserve timestamp filenames like 0-00.png, 0-03.png, 1-15.mp4.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryboardAssetRow(
    asset: StoryboardAsset,
    onReplace: () -> Unit,
    onEditTimestamp: () -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val borderColor = when (asset.parseStatus) {
        AssetParseStatus.VALID -> StudioBorder
        AssetParseStatus.DUPLICATE_TIMESTAMP -> StatusWarning.copy(alpha = 0.7f)
        else -> StatusError.copy(alpha = 0.7f)
    }

    var videoThumb by remember(asset.uriString, asset.mediaType) {
        mutableStateOf<android.graphics.Bitmap?>(null)
    }
    if (asset.mediaType == MediaType.VIDEO) {
        androidx.compose.runtime.LaunchedEffect(asset.uriString) {
            videoThumb = withContext(Dispatchers.IO) {
                MediaMetadataHelper.extractVideoThumbnail(context, Uri.parse(asset.uriString))
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StudioCardElevated)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioBg),
                contentAlignment = Alignment.Center
            ) {
                if (asset.mediaType == MediaType.IMAGE && asset.parseStatus != AssetParseStatus.CORRUPT_MEDIA) {
                    AsyncImage(
                        model = Uri.parse(asset.uriString),
                        contentDescription = asset.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (asset.mediaType == MediaType.VIDEO && videoThumb != null) {
                    AsyncImage(
                        model = videoThumb,
                        contentDescription = asset.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (asset.mediaType == MediaType.VIDEO) Icons.Filled.Videocam else Icons.Filled.Image,
                        contentDescription = null,
                        tint = if (asset.mediaType == MediaType.VIDEO) VideoCyan else TextMuted
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = asset.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (asset.detectedTimestampMs != null) {
                        SectionPillBadge(
                            text = "@ ${TimeFormatter.formatTimestamp(asset.detectedTimestampMs, true)}",
                            color = if (asset.parseStatus == AssetParseStatus.VALID) AccentBlue else StatusWarning
                        )
                    } else {
                        SectionPillBadge(text = "No timestamp", color = StatusError)
                    }
                    SectionPillBadge(
                        text = if (asset.mediaType == MediaType.VIDEO) "VID ${TimeFormatter.formatDurationBadge(asset.durationMs)}" else "IMG",
                        color = if (asset.mediaType == MediaType.VIDEO) VideoCyan else TextSecondary
                    )
                }
            }

            Row {
                if (asset.parseStatus != AssetParseStatus.CORRUPT_MEDIA &&
                    asset.parseStatus != AssetParseStatus.UNSUPPORTED_FORMAT
                ) {
                    IconButton(onClick = onEditTimestamp) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Edit Timestamp",
                            tint = AccentBlue
                        )
                    }
                }
                IconButton(onClick = onReplace) {
                    Icon(
                        imageVector = Icons.Filled.SwapHoriz,
                        contentDescription = "Replace Asset",
                        tint = TextSecondary
                    )
                }
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Remove Asset",
                        tint = StatusError
                    )
                }
            }
        }

        if (asset.parseMessage != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (asset.parseStatus == AssetParseStatus.DUPLICATE_TIMESTAMP) Icons.Filled.Warning else Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = if (asset.parseStatus == AssetParseStatus.DUPLICATE_TIMESTAMP) StatusWarning else StatusError,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = asset.parseMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (asset.parseStatus == AssetParseStatus.DUPLICATE_TIMESTAMP) StatusWarning else StatusError,
                    modifier = Modifier.weight(1f)
                )
                if (asset.parseStatus == AssetParseStatus.INVALID_FILENAME) {
                    TextButton(onClick = onEditTimestamp, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("Set Time")
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicateConflictsCard(
    duplicateGroups: Map<Long, List<StoryboardAsset>>,
    onShiftDuplicate: (String) -> Unit,
    onEditTimestamp: (StoryboardAsset) -> Unit,
    onRemoveAsset: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF2B200B))
            .border(1.dp, StatusWarning.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(18.dp))
            Text(
                text = "Duplicate Timestamp Conflicts",
                style = MaterialTheme.typography.titleSmall,
                color = StatusWarning
            )
        }
        duplicateGroups.forEach { (ts, items) ->
            Text(
                text = "Multiple files at ${TimeFormatter.formatTimestamp(ts)}:",
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary
            )
            items.drop(1).forEach { dup ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = dup.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onShiftDuplicate(dup.id) }) {
                        Text("Shift +1s")
                    }
                    TextButton(onClick = { onEditTimestamp(dup) }) {
                        Text("Set Time")
                    }
                    TextButton(onClick = { onRemoveAsset(dup.id) }) {
                        Text("Remove", color = StatusError)
                    }
                }
            }
        }
    }
}

@Composable
private fun OpeningGapWarningCard(
    gapMs: Long,
    selectedMode: OpeningGapMode,
    onSelectMode: (OpeningGapMode) -> Unit
) {
    Surface(
        color = Color(0xFF251D0C),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, StatusWarning.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(18.dp))
                Text(
                    text = "First asset starts at ${TimeFormatter.formatTimestamp(gapMs, true)} (after 00:00)",
                    style = MaterialTheme.typography.titleSmall,
                    color = StatusWarning
                )
            }
            OpeningGapMode.entries.forEach { mode ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectMode(mode) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedMode == mode,
                        onClick = { onSelectMode(mode) }
                    )
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun EditTimestampDialog(
    asset: StoryboardAsset,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val initialSeconds = ((asset.detectedTimestampMs ?: 0L) / 1000.0)
    var minutesText by remember { mutableStateOf(((asset.detectedTimestampMs ?: 0L) / 60_000L).toString()) }
    var secondsText by remember {
        val sec = ((asset.detectedTimestampMs ?: 0L) % 60_000L) / 1000L
        mutableStateOf(sec.toString().padStart(2, '0'))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioCard,
        title = {
            Text("Set Timestamp", color = TextPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = asset.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = { minutesText = it.filter(Char::isDigit).take(3) },
                        label = { Text("Minutes") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = secondsText,
                        onValueChange = { secondsText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Seconds (0-59)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val m = minutesText.toLongOrNull() ?: 0L
                    val s = (secondsText.toLongOrNull() ?: 0L).coerceIn(0L, 59L)
                    onConfirm(m * 60_000L + s * 1000L)
                }
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
