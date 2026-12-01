package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.example.engine.ExportEngine
import com.example.model.ExportConfig
import com.example.model.ExportFormat
import com.example.model.ExportResolutionPreset
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AccentBlueContainer
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusErrorContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioCardElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.utils.TimeFormatter
import com.example.viewmodel.EditorUiState

@UnstableApi
@Composable
fun ExportPanel(
    uiState: EditorUiState,
    exportState: ExportEngine.ExportProgressState,
    onUpdateExportConfig: ((ExportConfig) -> ExportConfig) -> Unit,
    onStartExport: () -> Unit,
    onCancelExport: () -> Unit,
    onDownloadVideo: (onNeedsPicker: (String, String) -> Unit) -> Unit,
    onSaveVideo: (onNeedsPicker: (String, String) -> Unit) -> Unit,
    onSaveVideoToUri: (Uri) -> Unit,
    onReportExportError: (String) -> Unit,
    onClearExportResult: () -> Unit
) {
    val context = LocalContext.current
    val cfg = uiState.project.exportConfig
    val codecs = uiState.codecReport
    val fpsOptions = listOf(24, 30, 60)

    val mp4CreateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4")
    ) { destUri ->
        if (destUri != null) {
            onSaveVideoToUri(destUri)
        }
    }

    val webmCreateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/webm")
    ) { destUri ->
        if (destUri != null) {
            onSaveVideoToUri(destUri)
        }
    }

    val launchDocumentSaver: (String, String) -> Unit = { suggestedName, mimeType ->
        if (mimeType.contains("webm", ignoreCase = true)) {
            webmCreateLauncher.launch(suggestedName)
        } else {
            mp4CreateLauncher.launch(suggestedName)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Container & Codec selector
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(StudioCardElevated)
                .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Format & Local Codecs", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportFormat.entries.forEach { fmt ->
                    val selected = cfg.format == fmt
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) AccentBlueContainer else Color(0xFF141823))
                            .border(1.dp, if (selected) AccentBlue else StudioBorder, RoundedCornerShape(8.dp))
                            .clickable(enabled = !exportState.isExporting) {
                                onUpdateExportConfig { it.copy(format = fmt) }
                            }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = fmt.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) AccentBlue else TextSecondary
                        )
                    }
                }
            }

            if (cfg.format == ExportFormat.WEBM && !codecs.webmExportSupported) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF2B200B))
                        .border(1.dp, StatusWarning.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(18.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = codecs.webmLimitationReason
                                ?: "WebM encoders unavailable on this device. Rendering will automatically use MP4 (H.264 / AAC).",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                        if (codecs.mp4ExportSupported) {
                            OutlinedButton(
                                onClick = { onUpdateExportConfig { it.copy(format = ExportFormat.MP4_H264) } }
                            ) {
                                Text("Switch to MP4 (H.264 / AAC)")
                            }
                        }
                    }
                }
            } else if (cfg.format == ExportFormat.MP4_H264 && !codecs.mp4ExportSupported && codecs.webmExportSupported) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF2B200B))
                        .border(1.dp, StatusWarning.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(18.dp))
                    Text(
                        text = "H.264/AAC encoders are unavailable on this device; export will automatically fall back to WebM.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }
            }
        }

        // Resolution & FPS selector
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(StudioCardElevated)
                .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Resolution", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            ExportResolutionPreset.entries.forEach { preset ->
                val selected = cfg.resolutionPreset == preset
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) AccentBlueContainer else Color(0xFF141823))
                        .border(1.dp, if (selected) AccentBlue else StudioBorder, RoundedCornerShape(8.dp))
                        .clickable(enabled = !exportState.isExporting) {
                            onUpdateExportConfig { it.copy(resolutionPreset = preset) }
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) AccentBlue else TextPrimary
                    )
                    if (selected) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp))
                    }
                }
            }

            if (cfg.resolutionPreset == ExportResolutionPreset.CUSTOM) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cfg.customWidth.toString(),
                        onValueChange = { v ->
                            val w = v.filter(Char::isDigit).toIntOrNull() ?: cfg.customWidth
                            onUpdateExportConfig { it.copy(customWidth = w) }
                        },
                        label = { Text("Width (px)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cfg.customHeight.toString(),
                        onValueChange = { v ->
                            val h = v.filter(Char::isDigit).toIntOrNull() ?: cfg.customHeight
                            onUpdateExportConfig { it.copy(customHeight = h) }
                        },
                        label = { Text("Height (px)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text("Frame Rate", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fpsOptions.forEach { fps ->
                    val selected = cfg.fps == fps
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) AccentBlueContainer else Color(0xFF141823))
                            .border(1.dp, if (selected) AccentBlue else StudioBorder, RoundedCornerShape(8.dp))
                            .clickable(enabled = !exportState.isExporting) {
                                onUpdateExportConfig { it.copy(fps = fps) }
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$fps FPS",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) AccentBlue else TextSecondary
                        )
                    }
                }
            }
        }

        // Output summary banner
        val estimatedSizeBytes = ExportEngine.estimateRequiredStorageBytes(
            uiState.project.totalTimelineDurationMs,
            cfg.resolvedWidth(),
            cfg.resolvedHeight()
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(StudioCardElevated)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Filled.Info, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp))
            Text(
                text = "Output: ${cfg.resolvedWidth()}×${cfg.resolvedHeight()} @ ${cfg.fps}fps • ${uiState.project.timelineClips.size} clip(s) • ${TimeFormatter.formatTimestamp(uiState.project.totalTimelineDurationMs, true)} • ~${TimeFormatter.formatFileSize(estimatedSizeBytes)} est.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }

        // Export Controls & Real-Time Progress
        if (exportState.isExporting) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AccentBlueContainer)
                    .border(1.dp, AccentBlue.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = exportState.stage.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = AccentBlue
                        )
                        Text(
                            text = exportState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = "${exportState.progressPercent}%",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = AccentBlue
                    )
                }
                LinearProgressIndicator(
                    progress = { (exportState.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = AccentBlue
                )
                exportState.estimatedRemainingSec?.let { eta ->
                    Text(
                        text = "Estimated time remaining: ~${eta}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                OutlinedButton(
                    onClick = onCancelExport,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusError),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("cancel_export_button")
                ) {
                    Icon(Icons.Filled.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Cancel Export")
                }
            }
        } else {
            Button(
                onClick = onStartExport,
                enabled = uiState.project.timelineClips.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("start_export_button")
            ) {
                Icon(Icons.Filled.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (exportState.hasRenderedVideo) "Render Video Again" else "Render Video")
            }
        }

        // Pre-render disabled Download & Save affordances (replaced by prominent active CTA card once rendered)
        if (!exportState.hasRenderedVideo) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onDownloadVideo(launchDocumentSaver) },
                    enabled = false,
                    colors = ButtonDefaults.buttonColors(containerColor = StatusSuccess),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("download_video_button")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("DOWNLOAD FINAL VIDEO")
                }

                OutlinedButton(
                    onClick = { onSaveVideo(launchDocumentSaver) },
                    enabled = false,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("save_video_button")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Video")
                }
            }
        }

        if (exportState.errorMessage != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(StatusErrorContainer)
                    .border(1.dp, StatusError, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = exportState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onStartExport,
                        enabled = uiState.project.timelineClips.isNotEmpty() && !exportState.isExporting,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Retry Render")
                    }
                    OutlinedButton(
                        onClick = onClearExportResult,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Dismiss")
                    }
                }
            }
        }

        if (exportState.hasRenderedVideo && exportState.outputUriString != null) {
            val outUri = Uri.parse(exportState.outputUriString)
            val mimeType = exportState.outputFormat?.mimeType ?: "video/mp4"
            val displayName = exportState.outputFileName ?: "AutoEditor_Final_Video.mp4"

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF102A1C))
                    .border(1.dp, StatusSuccess, RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StatusSuccess)
                    Text(
                        text = "Video rendered successfully.",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "Destination: Internal Storage/Download/$displayName",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    val streamSummary = buildString {
                        append("Size: ${TimeFormatter.formatFileSize(exportState.outputFileSizeBytes)}")
                        append(" • Duration: ${TimeFormatter.formatTimestamp(exportState.outputDurationMs, includeTenths = true)}")
                        if (exportState.hasVerifiedAudioTrack) {
                            append(" • Synced A/V")
                        }
                        exportState.verifiedResolution?.let { res ->
                            if (res != "0×0") append(" • $res")
                        }
                    }
                    Text(
                        text = streamSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    exportState.downloadStatusMessage?.let { dlMsg ->
                        Text(
                            text = dlMsg,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (exportState.downloadErrorMessage != null) StatusError else StatusSuccess
                        )
                    }
                    exportState.savedGalleryLocation?.let { galPath ->
                        Text(
                            text = "Saved to Gallery: $galPath",
                            style = MaterialTheme.typography.labelSmall,
                            color = StatusSuccess
                        )
                    }
                }

                if (exportState.downloadErrorMessage != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(StatusErrorContainer)
                            .border(1.dp, StatusError, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = exportState.downloadErrorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onDownloadVideo(launchDocumentSaver) },
                                enabled = !exportState.isSavingOrDownloading,
                                colors = ButtonDefaults.buttonColors(containerColor = StatusSuccess),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Retry Download")
                            }
                            OutlinedButton(
                                onClick = { launchDocumentSaver(displayName, mimeType) },
                                enabled = !exportState.isSavingOrDownloading,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Save As...")
                            }
                        }
                    }
                }

                // Prominent activated DOWNLOAD FINAL VIDEO button
                Button(
                    onClick = { onDownloadVideo(launchDocumentSaver) },
                    enabled = !exportState.isSavingOrDownloading,
                    colors = ButtonDefaults.buttonColors(containerColor = StatusSuccess),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("download_video_button")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (exportState.isSavingOrDownloading) "Preparing download..." else "DOWNLOAD FINAL VIDEO",
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onSaveVideo(launchDocumentSaver) },
                        enabled = !exportState.isSavingOrDownloading,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("save_video_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save Video")
                    }
                    Button(
                        onClick = {
                            val playIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(outUri, mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(playIntent) }
                                .onFailure {
                                    onReportExportError("No video player app found on this device to open $displayName.")
                                }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("play_exported_video_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play")
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = mimeType
                                putExtra(Intent.EXTRA_STREAM, outUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(shareIntent, "Share $displayName"))
                            }.onFailure {
                                onReportExportError("Could not open system Share sheet for $displayName.")
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("share_exported_video_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share")
                    }
                    OutlinedButton(
                        onClick = { launchDocumentSaver(displayName, mimeType) },
                        enabled = !exportState.isSavingOrDownloading,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("save_as_folder_button")
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save As...")
                    }
                }
            }
        }
    }
}
