package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Muxer
import androidx.media3.muxer.SeekableMuxerOutput
import androidx.media3.muxer.WebmMuxer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.model.AutoEditorProject
import com.example.model.ExportFormat
import com.example.model.MediaType
import com.example.model.SubtitleCue
import com.example.model.SubtitleStyle
import com.example.model.TimelineClip
import com.example.utils.TimeFormatter
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@UnstableApi
object ExportEngine {

    private const val MIN_REQUIRED_FREE_BYTES = 32L * 1024L * 1024L // 32 MB safety floor
    private const val STREAM_BUFFER_BYTES = 64 * 1024

    enum class ExportStage(val label: String) {
        IDLE("Ready to render"),
        PREPARING_MEDIA("Preparing video..."),
        PROCESSING_AUDIO("Rendering video..."),
        RENDERING_VIDEO("Rendering video..."),
        ENCODING("Rendering video..."),
        FINALIZING("Rendering video..."),
        COMPLETED("Video rendered successfully."),
        FAILED("Export failed"),
        CANCELLED("Export cancelled")
    }

    data class CodecSupportReport(
        val mp4H264Supported: Boolean,
        val aacSupported: Boolean,
        val webmVideoSupported: Boolean,
        val webmAudioSupported: Boolean,
        val preferredWebmVideoMime: String? = null,
        val preferredWebmAudioMime: String? = null,
        val webmExportSupported: Boolean,
        val webmLimitationReason: String?
    ) {
        val mp4ExportSupported: Boolean
            get() = mp4H264Supported && aacSupported
    }

    data class VisualSegmentSpec(
        val clip: TimelineClip?, // null indicates an inserted black-frame synchronization gap
        val startMs: Long,
        val endMs: Long,
        val durationMs: Long
    )

    sealed class SaveActionOutcome {
        data class Saved(
            val uri: Uri,
            val locationLabel: String,
            val bytesWritten: Long
        ) : SaveActionOutcome()

        data class NeedsDocumentPicker(
            val suggestedFileName: String,
            val mimeType: String,
            val reason: String
        ) : SaveActionOutcome()

        data class Failed(val message: String) : SaveActionOutcome()
    }

    data class VerifiedVideoInfo(
        val durationMs: Long,
        val hasVideo: Boolean,
        val hasAudio: Boolean,
        val width: Int,
        val height: Int
    )

    data class ExportProgressState(
        val isExporting: Boolean = false,
        val stage: ExportStage = ExportStage.IDLE,
        val progressPercent: Int = 0,
        val statusMessage: String = "",
        val estimatedRemainingSec: Int? = null,
        val outputFileName: String? = null,
        val outputFormat: ExportFormat? = null,
        val outputDurationMs: Long = 0L,
        val outputUriString: String? = null,
        val outputFilePath: String? = null,
        val outputFileSizeBytes: Long = 0L,
        val hasVerifiedAudioTrack: Boolean = false,
        val verifiedResolution: String? = null,
        val savedDownloadsUriString: String? = null,
        val savedDownloadsLocation: String? = null,
        val savedGalleryUriString: String? = null,
        val savedGalleryLocation: String? = null,
        val isSavingOrDownloading: Boolean = false,
        val downloadStatusMessage: String? = null,
        val downloadErrorMessage: String? = null,
        val errorMessage: String? = null
    ) {
        val hasRenderedVideo: Boolean
            get() = !isExporting &&
                stage == ExportStage.COMPLETED &&
                outputFilePath != null &&
                outputFileSizeBytes > 0L
    }

    private val _state = MutableStateFlow(ExportProgressState())
    val state: StateFlow<ExportProgressState> = _state.asStateFlow()

    @Volatile
    private var activeTransformer: Transformer? = null

    @Volatile
    private var isCancelledFlag = false

    fun probeCodecSupport(): CodecSupportReport {
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        val encoders = codecs.filter { it.isEncoder }

        val hasH264 = encoders.any { info ->
            info.supportedTypes.any { it.equals(MimeTypes.VIDEO_H264, ignoreCase = true) }
        }
        val hasAac = encoders.any { info ->
            info.supportedTypes.any { it.equals(MimeTypes.AUDIO_AAC, ignoreCase = true) }
        }
        val hasVp9 = encoders.any { info ->
            info.supportedTypes.any { it.equals(MimeTypes.VIDEO_VP9, ignoreCase = true) }
        }
        val hasVp8 = encoders.any { info ->
            info.supportedTypes.any { it.equals(MimeTypes.VIDEO_VP8, ignoreCase = true) }
        }
        val hasOpus = encoders.any { info ->
            info.supportedTypes.any { it.equals(MimeTypes.AUDIO_OPUS, ignoreCase = true) }
        }
        val hasVorbis = encoders.any { info ->
            info.supportedTypes.any { it.equals(MimeTypes.AUDIO_VORBIS, ignoreCase = true) }
        }

        val webmVideoMime = when {
            hasVp9 -> MimeTypes.VIDEO_VP9
            hasVp8 -> MimeTypes.VIDEO_VP8
            else -> null
        }
        val webmAudioMime = when {
            hasOpus -> MimeTypes.AUDIO_OPUS
            hasVorbis -> MimeTypes.AUDIO_VORBIS
            else -> null
        }
        val webmSupported = webmVideoMime != null && webmAudioMime != null

        val webmReason = when {
            webmVideoMime == null ->
                "This device has no local VP8/VP9 video encoder for WebM. MP4 (H.264 / AAC) will be used."
            webmAudioMime == null ->
                "This device lacks a local Opus/Vorbis audio encoder for WebM audio muxing. Use MP4 (H.264 / AAC)."
            else -> null
        }

        return CodecSupportReport(
            mp4H264Supported = hasH264,
            aacSupported = hasAac,
            webmVideoSupported = webmVideoMime != null,
            webmAudioSupported = webmAudioMime != null,
            preferredWebmVideoMime = webmVideoMime,
            preferredWebmAudioMime = webmAudioMime,
            webmExportSupported = webmSupported,
            webmLimitationReason = webmReason
        )
    }

    fun resolveEffectiveFormat(
        requested: ExportFormat,
        report: CodecSupportReport
    ): ExportFormat? {
        return when (requested) {
            ExportFormat.MP4_H264 -> when {
                report.mp4ExportSupported -> ExportFormat.MP4_H264
                report.webmExportSupported -> ExportFormat.WEBM
                else -> null
            }
            ExportFormat.WEBM -> when {
                report.webmExportSupported -> ExportFormat.WEBM
                report.mp4ExportSupported -> ExportFormat.MP4_H264
                else -> null
            }
        }
    }

    fun buildOutputFileName(projectName: String, format: ExportFormat): String {
        val trimmed = projectName.trim()
        val base = if (trimmed.isBlank() || trimmed.equals("Untitled Sync Project", ignoreCase = true)) {
            "AutoEditor_Final_Video"
        } else {
            val cleaned = trimmed.replace(Regex("[^A-Za-z0-9_-]+"), "_")
                .trim('_')
                .take(40)
            if (cleaned.isBlank()) "AutoEditor_Final_Video" else "AutoEditor_${cleaned}"
        }
        return "${base}.${format.extension}"
    }

    /**
     * Estimates temporary + output storage needed for rendering a timeline of [durationMs] at [width]x[height].
     */
    fun estimateRequiredStorageBytes(durationMs: Long, width: Int, height: Int): Long {
        val sec = (durationMs / 1000L).coerceAtLeast(1L)
        val pixels = width.toLong() * height.toLong()
        val videoBytesPerSec = when {
            pixels >= 1920L * 1080L -> 550_000L
            pixels >= 1280L * 720L -> 320_000L
            else -> 200_000L
        }
        val tempAudioBytesPerSec = 192_000L // 48kHz stereo 16-bit WAV
        return maxOf(MIN_REQUIRED_FREE_BYTES, sec * (videoBytesPerSec + tempAudioBytesPerSec) + 16L * 1024L * 1024L)
    }

    /**
     * Converts timeline clips into a gap-free contiguous visual sequence whose total duration
     * matches [totalDurationMs], inserting black-frame segments for any opening, intermediate,
     * or trailing timeline gaps so audio and video remain synchronized end-to-end.
     */
    fun computeVisualSegments(
        clips: List<TimelineClip>,
        totalDurationMs: Long
    ): List<VisualSegmentSpec> {
        val sorted = clips.sortedBy { it.startMs }
        val segments = mutableListOf<VisualSegmentSpec>()
        var cursorMs = 0L

        for (clip in sorted) {
            val start = clip.startMs.coerceAtLeast(cursorMs)
            if (start - cursorMs >= 34L) {
                segments += VisualSegmentSpec(
                    clip = null,
                    startMs = cursorMs,
                    endMs = start,
                    durationMs = start - cursorMs
                )
            }
            val end = clip.endMs.coerceAtLeast(start + 100L)
            val dur = (end - start).coerceAtLeast(100L)
            segments += VisualSegmentSpec(
                clip = clip,
                startMs = start,
                endMs = start + dur,
                durationMs = dur
            )
            cursorMs = start + dur
        }

        if (totalDurationMs > cursorMs + 34L) {
            val gapDur = totalDurationMs - cursorMs
            segments += VisualSegmentSpec(
                clip = null,
                startMs = cursorMs,
                endMs = totalDurationMs,
                durationMs = gapDur
            )
        }
        return segments
    }

    fun resetState() {
        _state.value = ExportProgressState()
    }

    fun cancelExport() {
        isCancelledFlag = true
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            runCatching { activeTransformer?.cancel() }
            activeTransformer = null
        }
        _state.value = _state.value.copy(
            isExporting = false,
            stage = ExportStage.CANCELLED,
            statusMessage = ExportStage.CANCELLED.label,
            estimatedRemainingSec = null
        )
    }

    suspend fun startExport(
        context: Context,
        project: AutoEditorProject
    ) {
        if (project.timelineClips.isEmpty()) {
            _state.value = ExportProgressState(
                isExporting = false,
                stage = ExportStage.FAILED,
                errorMessage = "Timeline is empty. Build a timeline before exporting."
            )
            return
        }

        val codecReport = probeCodecSupport()
        val effectiveFormat = resolveEffectiveFormat(project.exportConfig.format, codecReport)
        if (effectiveFormat == null) {
            _state.value = ExportProgressState(
                isExporting = false,
                stage = ExportStage.FAILED,
                errorMessage = "This device lacks both H.264/AAC (MP4) and VP8/VP9+Opus/Vorbis (WebM) local encoders."
            )
            return
        }

        val outW = project.exportConfig.resolvedWidth()
        val outH = project.exportConfig.resolvedHeight()
        val outFps = project.exportConfig.fps
        val totalDurationMs = project.totalTimelineDurationMs.coerceAtLeast(500L)
        val requiredBytes = estimateRequiredStorageBytes(totalDurationMs, outW, outH)
        val availableFilesBytes = checkAvailableStorageBytes(context.filesDir)
        val availableCacheBytes = checkAvailableStorageBytes(context.cacheDir)
        val minAvail = listOf(availableFilesBytes, availableCacheBytes).filter { it >= 0L }.minOrNull() ?: -1L
        if (minAvail in 0 until MIN_REQUIRED_FREE_BYTES) {
            _state.value = ExportProgressState(
                isExporting = false,
                stage = ExportStage.FAILED,
                errorMessage = "Insufficient device storage (${TimeFormatter.formatFileSize(minAvail)} free). Free at least 32 MB before rendering."
            )
            return
        }
        if (minAvail in 0 until requiredBytes && totalDurationMs >= 60_000L) {
            _state.value = ExportProgressState(
                isExporting = false,
                stage = ExportStage.FAILED,
                errorMessage = "Low storage for ${TimeFormatter.formatTimestamp(totalDurationMs)} export: ${TimeFormatter.formatFileSize(minAvail)} free, ~${TimeFormatter.formatFileSize(requiredBytes)} recommended. Free space or choose 720p."
            )
            return
        }

        isCancelledFlag = false
        val startWallMs = System.currentTimeMillis()
        val fellBackToWebm = project.exportConfig.format == ExportFormat.MP4_H264 &&
            effectiveFormat == ExportFormat.WEBM
        val fellBackToMp4 = project.exportConfig.format == ExportFormat.WEBM &&
            effectiveFormat == ExportFormat.MP4_H264

        val formatNotice = when {
            fellBackToWebm -> "MP4 unavailable on device; using WebM fallback. "
            fellBackToMp4 -> "WebM encoders unavailable on device; using MP4. "
            else -> ""
        }

        _state.value = ExportProgressState(
            isExporting = true,
            stage = ExportStage.PREPARING_MEDIA,
            progressPercent = 3,
            statusMessage = "Preparing video... ${formatNotice}Initializing local workspace..."
        )

        val workDir = File(context.cacheDir, "export_work_${System.currentTimeMillis()}").apply { mkdirs() }
        val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
        // Clean older cached exports inside app private dir so storage stays lean
        exportsDir.listFiles()?.forEach { existing ->
            runCatching { existing.delete() }
        }

        val outputFileName = buildOutputFileName(project.name, effectiveFormat)
        val internalTempName = "${outputFileName.substringBeforeLast('.')}_${System.currentTimeMillis()}.${effectiveFormat.extension}"
        val outFile = File(exportsDir, internalTempName)
        val mixedWavFile = File(workDir, "mixed_audio.wav")
        val blackGapPng = File(workDir, "black_gap.png")

        try {
            // Step 1: Mix all audio tracks locally in low-memory chunks (Voiceover + Music + SFX + Video Clip audio)
            _state.value = _state.value.copy(
                stage = ExportStage.PROCESSING_AUDIO,
                progressPercent = 10,
                statusMessage = "Rendering video... Mixing voiceover, music, SFX & video audio..."
            )
            val mixResult = LocalAudioMixer.mixProjectToWav(
                context = context,
                project = project,
                totalDurationMs = totalDurationMs,
                outputWavFile = mixedWavFile
            ) { msg ->
                _state.value = _state.value.copy(statusMessage = "Rendering video... $msg")
            }
            if (mixResult.isFailure) {
                throw mixResult.exceptionOrNull() ?: IllegalStateException("Audio mixing failed")
            }
            if (!mixedWavFile.exists() || mixedWavFile.length() <= 44L) {
                throw IllegalStateException("Mixed audio track could not be generated.")
            }
            if (isCancelledFlag) throw CancellationException("Export cancelled")

            // Step 2: Build solid black frame for opening/intermediate/trailing timeline gaps
            withContext(Dispatchers.IO) {
                val blackBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                blackBmp.eraseColor(android.graphics.Color.BLACK)
                FileOutputStream(blackGapPng).use { fos ->
                    blackBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                blackBmp.recycle()
            }

            // Step 3: Render visual timeline & Media3 Composition
            val segments = computeVisualSegments(project.timelineClips, totalDurationMs)
            _state.value = _state.value.copy(
                stage = ExportStage.RENDERING_VIDEO,
                progressPercent = 18,
                statusMessage = "${ExportStage.RENDERING_VIDEO.label}: preparing ${segments.size} timeline clip(s)..."
            )
            val viewportAspect = outW.toFloat() / outH.toFloat()

            val visualItems = withContext(Dispatchers.IO) {
                buildVisualItems(
                    context = context,
                    segments = segments,
                    blackGapFile = blackGapPng,
                    workDir = workDir,
                    viewportAspect = viewportAspect,
                    outW = outW,
                    outH = outH,
                    outFps = outFps
                ) { idx, total ->
                    if (idx == total || idx % 8 == 0) {
                        val prepPct = 18 + ((idx.toFloat() / total.coerceAtLeast(1)) * 5f).roundToInt()
                        _state.value = _state.value.copy(
                            progressPercent = prepPct.coerceIn(18, 23),
                            statusMessage = "Preparing timeline asset $idx/$total..."
                        )
                    }
                }
            }
            if (isCancelledFlag) throw CancellationException("Export cancelled")

            val videoSequence = EditedMediaItemSequence.withVideoFrom(visualItems)
            val audioMediaItem = MediaItem.Builder()
                .setUri(Uri.fromFile(mixedWavFile))
                .build()
            val editedAudioItem = EditedMediaItem.Builder(audioMediaItem).build()
            val audioSequence = EditedMediaItemSequence.withAudioFrom(listOf(editedAudioItem))

            val compositionEffects = mutableListOf<Effect>()
            if (project.subtitleCues.isNotEmpty()) {
                val subtitleOverlay = DynamicSubtitleOverlay(
                    context = context,
                    cues = project.subtitleCues,
                    style = project.subtitleStyle,
                    width = outW,
                    height = outH
                )
                compositionEffects += OverlayEffect(listOf(subtitleOverlay))
            }

            val composition = Composition.Builder(listOf(videoSequence, audioSequence))
                .apply {
                    if (compositionEffects.isNotEmpty()) {
                        setEffects(
                            androidx.media3.transformer.Effects(
                                emptyList<AudioProcessor>(),
                                compositionEffects
                            )
                        )
                    }
                }
                .build()

            // Step 4: Execute Transformer on Main thread and poll real progress
            _state.value = _state.value.copy(
                stage = ExportStage.ENCODING,
                progressPercent = 24,
                statusMessage = "${ExportStage.ENCODING.label} ${outW}×${outH} @ ${outFps}fps ${effectiveFormat.extension.uppercase()}..."
            )

            runTransformerExport(
                context = context,
                composition = composition,
                outputPath = outFile.absolutePath,
                effectiveFormat = effectiveFormat,
                codecReport = codecReport,
                startWallMs = startWallMs
            )

            if (isCancelledFlag) throw CancellationException("Export cancelled")

            // Step 5: Reclaim temporary WAV/image workspace immediately, then verify rendered file
            _state.value = _state.value.copy(
                stage = ExportStage.FINALIZING,
                progressPercent = 96,
                statusMessage = "Rendering video... Verifying playable MP4 & synchronized audio..."
            )
            runCatching { workDir.deleteRecursively() }

            val verifiedInfo = withContext(Dispatchers.IO) {
                verifyOutputVideoFile(outFile, totalDurationMs, expectAudioStream = true)
            }

            val providerUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )

            _state.value = ExportProgressState(
                isExporting = false,
                stage = ExportStage.COMPLETED,
                progressPercent = 100,
                statusMessage = "Video rendered successfully.",
                estimatedRemainingSec = 0,
                outputFileName = outputFileName,
                outputFormat = effectiveFormat,
                outputDurationMs = verifiedInfo.durationMs,
                outputUriString = providerUri.toString(),
                outputFilePath = outFile.absolutePath,
                outputFileSizeBytes = outFile.length(),
                hasVerifiedAudioTrack = verifiedInfo.hasAudio,
                verifiedResolution = "${verifiedInfo.width}×${verifiedInfo.height}",
                errorMessage = null
            )
        } catch (ce: CancellationException) {
            runCatching { outFile.delete() }
            _state.value = _state.value.copy(
                isExporting = false,
                stage = ExportStage.CANCELLED,
                statusMessage = ExportStage.CANCELLED.label,
                estimatedRemainingSec = null
            )
        } catch (e: OutOfMemoryError) {
            runCatching { outFile.delete() }
            _state.value = _state.value.copy(
                isExporting = false,
                stage = ExportStage.FAILED,
                estimatedRemainingSec = null,
                errorMessage = "Device memory was exhausted during rendering. Try 720p resolution or trim very large clips."
            )
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            _state.value = _state.value.copy(
                isExporting = false,
                stage = ExportStage.FAILED,
                estimatedRemainingSec = null,
                errorMessage = e.message ?: "Export failed due to an unexpected media error."
            )
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    /**
     * Downloads the already-rendered video into Internal Storage/Download/ (API 29+)
     * with zero storage permissions, or requests a system document picker on API < 29.
     */
    suspend fun downloadToDeviceDownloads(context: Context): SaveActionOutcome {
        val snapshot = _state.value
        val path = snapshot.outputFilePath
        val fileName = snapshot.outputFileName
        val format = snapshot.outputFormat ?: ExportFormat.MP4_H264
        if (path.isNullOrBlank() || fileName.isNullOrBlank()) {
            val msg = "Download failed — Retry. No rendered video is available yet."
            _state.value = _state.value.copy(downloadStatusMessage = "Download failed — Retry.", downloadErrorMessage = msg)
            return SaveActionOutcome.Failed(msg)
        }
        val sourceFile = File(path)
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            val msg = "Download failed — Retry. Rendered video file is missing or 0 bytes."
            _state.value = _state.value.copy(downloadStatusMessage = "Download failed — Retry.", downloadErrorMessage = msg)
            return SaveActionOutcome.Failed(msg)
        }

        _state.value = _state.value.copy(
            isSavingOrDownloading = true,
            downloadStatusMessage = "Preparing download...",
            downloadErrorMessage = null,
            errorMessage = null
        )
        return try {
            // Re-verify rendered file integrity right before downloading
            withContext(Dispatchers.IO) {
                verifyOutputVideoFile(sourceFile, snapshot.outputDurationMs.coerceAtLeast(100L), expectAudioStream = true)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val freeBytes = checkAvailableStorageBytes(downloadsDir)
                if (freeBytes in 0 until sourceFile.length()) {
                    val msg = "Download failed — Retry. Insufficient space in Downloads (${TimeFormatter.formatFileSize(freeBytes)} free, need ${TimeFormatter.formatFileSize(sourceFile.length())})."
                    _state.value = _state.value.copy(
                        isSavingOrDownloading = false,
                        downloadStatusMessage = "Download failed — Retry.",
                        downloadErrorMessage = msg
                    )
                    return SaveActionOutcome.Failed(msg)
                }

                _state.value = _state.value.copy(downloadStatusMessage = "Download started.")
                val result = withContext(Dispatchers.IO) {
                    saveToMediaStoreDownloads(context, sourceFile, fileName, format.mimeType)
                }
                if (result != null) {
                    val writtenOk = withContext(Dispatchers.IO) {
                        verifySavedUriNonEmpty(context, result)
                    }
                    if (!writtenOk) {
                        runCatching { context.contentResolver.delete(result, null, null) }
                        val msg = "Download failed — Retry. Output file could not be verified in Downloads."
                        _state.value = _state.value.copy(
                            isSavingOrDownloading = false,
                            downloadStatusMessage = "Download failed — Retry.",
                            downloadErrorMessage = msg
                        )
                        return SaveActionOutcome.Failed(msg)
                    }

                    val actualName = withContext(Dispatchers.IO) {
                        MediaMetadataHelper.queryUriInfo(context, result).displayName.ifBlank { fileName }
                    }
                    val location = "Internal Storage/Download/$actualName"
                    _state.value = _state.value.copy(
                        isSavingOrDownloading = false,
                        savedDownloadsUriString = result.toString(),
                        savedDownloadsLocation = location,
                        downloadStatusMessage = "Download started. Saved to $location",
                        downloadErrorMessage = null
                    )
                    SaveActionOutcome.Saved(result, location, sourceFile.length())
                } else {
                    _state.value = _state.value.copy(
                        isSavingOrDownloading = false,
                        downloadStatusMessage = "Choose Download folder to save $fileName..."
                    )
                    SaveActionOutcome.NeedsDocumentPicker(
                        suggestedFileName = fileName,
                        mimeType = format.mimeType,
                        reason = "Choose Download folder to save $fileName."
                    )
                }
            } else {
                _state.value = _state.value.copy(
                    isSavingOrDownloading = false,
                    downloadStatusMessage = "Choose Download folder to save $fileName..."
                )
                SaveActionOutcome.NeedsDocumentPicker(
                    suggestedFileName = fileName,
                    mimeType = format.mimeType,
                    reason = "Choose Download folder to save $fileName."
                )
            }
        } catch (e: Exception) {
            val detail = e.message?.takeIf { it.isNotBlank() } ?: "Could not save video to Downloads."
            val msg = "Download failed — Retry. $detail"
            _state.value = _state.value.copy(
                isSavingOrDownloading = false,
                downloadStatusMessage = "Download failed — Retry.",
                downloadErrorMessage = msg
            )
            SaveActionOutcome.Failed(msg)
        }
    }

    /**
     * Saves the rendered video to device Movies/AutoEditorV2 gallery (API 29+) or requests
     * a system document picker on older Android releases.
     */
    suspend fun saveToDeviceGallery(context: Context): SaveActionOutcome {
        val snapshot = _state.value
        val path = snapshot.outputFilePath
        val fileName = snapshot.outputFileName
        val format = snapshot.outputFormat ?: ExportFormat.MP4_H264
        if (path.isNullOrBlank() || fileName.isNullOrBlank()) {
            return SaveActionOutcome.Failed("No rendered video is available yet. Render the video first.")
        }
        val sourceFile = File(path)
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            return SaveActionOutcome.Failed("Rendered video file is missing or empty. Please render again.")
        }

        _state.value = _state.value.copy(isSavingOrDownloading = true, errorMessage = null)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val moviesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                val freeBytes = checkAvailableStorageBytes(moviesDir)
                if (freeBytes in 0 until sourceFile.length()) {
                    _state.value = _state.value.copy(isSavingOrDownloading = false)
                    return SaveActionOutcome.Failed(
                        "Insufficient storage in Movies (${TimeFormatter.formatFileSize(freeBytes)} free, need ${TimeFormatter.formatFileSize(sourceFile.length())}). Free space or use Share / Save As."
                    )
                }
                val result = withContext(Dispatchers.IO) {
                    saveToMediaStoreMovies(context, sourceFile, fileName, format.mimeType)
                }
                if (result != null) {
                    val location = "Movies/AutoEditorV2/$fileName"
                    _state.value = _state.value.copy(
                        isSavingOrDownloading = false,
                        savedGalleryUriString = result.toString(),
                        savedGalleryLocation = location
                    )
                    SaveActionOutcome.Saved(result, location, sourceFile.length())
                } else {
                    _state.value = _state.value.copy(isSavingOrDownloading = false)
                    SaveActionOutcome.NeedsDocumentPicker(
                        suggestedFileName = fileName,
                        mimeType = format.mimeType,
                        reason = "Select a folder to save $fileName."
                    )
                }
            } else {
                _state.value = _state.value.copy(isSavingOrDownloading = false)
                SaveActionOutcome.NeedsDocumentPicker(
                    suggestedFileName = fileName,
                    mimeType = format.mimeType,
                    reason = "Select a folder to save $fileName."
                )
            }
        } catch (e: Exception) {
            _state.value = _state.value.copy(isSavingOrDownloading = false)
            SaveActionOutcome.Failed(e.message ?: "Failed to save video to Gallery.")
        }
    }

    /**
     * Streams the rendered video directly into a user-selected SAF destination URI (zero memory spikes).
     */
    suspend fun saveToCustomUri(context: Context, destinationUri: Uri): SaveActionOutcome {
        val snapshot = _state.value
        val path = snapshot.outputFilePath
        val fileName = snapshot.outputFileName ?: "AutoEditor_Final_Video.mp4"
        if (path.isNullOrBlank()) {
            return SaveActionOutcome.Failed("No rendered video is available to save.")
        }
        val sourceFile = File(path)
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            return SaveActionOutcome.Failed("Rendered video file is missing or empty.")
        }

        _state.value = _state.value.copy(
            isSavingOrDownloading = true,
            downloadStatusMessage = "Download started.",
            downloadErrorMessage = null,
            errorMessage = null
        )
        return try {
            val bytesWritten = withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(destinationUri)?.use { rawOut ->
                    BufferedOutputStream(rawOut, STREAM_BUFFER_BYTES).use { out ->
                        FileInputStream(sourceFile).use { input ->
                            val buf = ByteArray(STREAM_BUFFER_BYTES)
                            var total = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                total += read
                            }
                            out.flush()
                            total
                        }
                    }
                } ?: throw IllegalStateException("Could not open selected destination for writing.")
            }

            if (bytesWritten <= 0L) {
                throw IllegalStateException("Zero bytes were written to the destination file.")
            }

            val resolvedName = MediaMetadataHelper.queryUriInfo(context, destinationUri).displayName
                .ifBlank { fileName }
            _state.value = _state.value.copy(
                isSavingOrDownloading = false,
                savedDownloadsUriString = destinationUri.toString(),
                savedDownloadsLocation = resolvedName,
                downloadStatusMessage = "Download started. Saved as $resolvedName",
                downloadErrorMessage = null
            )
            SaveActionOutcome.Saved(destinationUri, resolvedName, bytesWritten)
        } catch (e: Exception) {
            val msg = "Download failed — Retry. ${e.message ?: "Could not save video to selected location."}"
            _state.value = _state.value.copy(
                isSavingOrDownloading = false,
                downloadStatusMessage = "Download failed — Retry.",
                downloadErrorMessage = msg
            )
            SaveActionOutcome.Failed(msg)
        }
    }

    private fun buildVisualItems(
        context: Context,
        segments: List<VisualSegmentSpec>,
        blackGapFile: File,
        workDir: File,
        viewportAspect: Float,
        outW: Int,
        outH: Int,
        outFps: Int,
        onClipPrepared: (Int, Int) -> Unit = { _, _ -> }
    ): List<EditedMediaItem> {
        val result = mutableListOf<EditedMediaItem>()
        val stretchPresentation = Presentation.createForWidthAndHeight(
            outW,
            outH,
            Presentation.LAYOUT_STRETCH_TO_FIT
        )
        // Bound textures comfortably for 193+ photo timelines while preserving sharpness for 1.18x Ken Burns
        val maxImageDim = (max(outW, outH) * 1.35f).roundToInt().coerceIn(960, 2400)

        var imageCounter = 0
        val totalSegments = segments.size
        segments.forEachIndexed { segIdx, segment ->
            if (isCancelledFlag) throw CancellationException("Export cancelled")
            onClipPrepared(segIdx + 1, totalSegments)

            val clip = segment.clip
            val clipDurationMs = segment.durationMs.coerceAtLeast(100L)
            val clipDurationUs = clipDurationMs * 1000L

            if (clip == null || clip.isBlackGap) {
                val item = MediaItem.Builder()
                    .setUri(Uri.fromFile(blackGapFile))
                    .setImageDurationMs(clipDurationMs)
                    .build()
                result += EditedMediaItem.Builder(item)
                    .setFrameRate(outFps)
                    .setEffects(
                        androidx.media3.transformer.Effects(
                            emptyList(),
                            listOf(stretchPresentation)
                        )
                    )
                    .build()
                return@forEachIndexed
            }

            val rawUri = Uri.parse(clip.uriString)
            if (!isUriReadable(context, rawUri)) {
                throw IllegalStateException(
                    "Cannot read timeline asset \"${clip.displayName}\". Re-import or remove it before rendering."
                )
            }
            val normalizedImageUri = if (clip.mediaType == MediaType.IMAGE) {
                normalizeOversizedImageIfNeeded(context, rawUri, workDir, imageCounter++, maxDim = maxImageDim)
            } else {
                rawUri
            }
            val sourceAspect = probeSourceAspect(context, normalizedImageUri, clip.mediaType, viewportAspect)
            val transformEffect = createClipMatrixEffect(clip, clipDurationUs, viewportAspect, sourceAspect)

            if (clip.mediaType == MediaType.IMAGE) {
                val item = MediaItem.Builder()
                    .setUri(normalizedImageUri)
                    .setImageDurationMs(clipDurationMs)
                    .build()
                result += EditedMediaItem.Builder(item)
                    .setFrameRate(outFps)
                    .setEffects(
                        androidx.media3.transformer.Effects(
                            emptyList(),
                            // Presentation first establishes exact outW x outH viewport; MatrixTransformation applies Fit/Fill + Ken Burns in viewport NDC
                            listOf(stretchPresentation, transformEffect)
                        )
                    )
                    .build()
            } else {
                val safeSpeed = clip.speed.coerceIn(0.25f, 4.0f)
                val trimStart = clip.trimStartMs.coerceAtLeast(0L)
                val maxSource = clip.sourceDurationMs.takeIf { it > 0L }
                    ?: (trimStart + (clipDurationMs * safeSpeed).roundToLong())
                val slotSourceWindowMs = (clipDurationMs * safeSpeed).roundToLong().coerceAtLeast(100L)
                val requestedEnd = min(clip.trimEndMs.coerceAtLeast(trimStart + 100L), trimStart + slotSourceWindowMs)
                val trimEnd = requestedEnd.coerceIn(trimStart + 100L, maxSource.coerceAtLeast(trimStart + 100L))

                val item = MediaItem.Builder()
                    .setUri(rawUri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(trimStart)
                            .setEndPositionMs(trimEnd)
                            .build()
                    )
                    .build()

                val videoEffects = mutableListOf<Effect>(
                    stretchPresentation,
                    transformEffect
                )

                val builder = EditedMediaItem.Builder(item)
                    .setRemoveAudio(true) // Mixed cleanly in LocalAudioMixer
                    .setEffects(
                        androidx.media3.transformer.Effects(
                            emptyList(),
                            videoEffects
                        )
                    )
                if (abs(safeSpeed - 1.0f) > 0.01f) {
                    builder.setSpeed(
                        object : SpeedProvider {
                            override fun getSpeed(presentationTimeUs: Long): Float = safeSpeed
                            override fun getNextSpeedChangeTimeUs(presentationTimeUs: Long): Long = C.TIME_UNSET
                        }
                    )
                }

                result += builder.build()

                // If trimmed source was shorter than timeline slot, pad remainder cleanly so A/V stay synced
                val actualPlayedMs = ((trimEnd - trimStart) / safeSpeed).roundToLong()
                if (clipDurationMs - actualPlayedMs >= 34L) {
                    val padMs = clipDurationMs - actualPlayedMs
                    val padItem = MediaItem.Builder()
                        .setUri(Uri.fromFile(blackGapFile))
                        .setImageDurationMs(padMs)
                        .build()
                    result += EditedMediaItem.Builder(padItem)
                        .setFrameRate(outFps)
                        .setEffects(
                            androidx.media3.transformer.Effects(
                                emptyList(),
                                listOf(stretchPresentation)
                            )
                        )
                        .build()
                }
            }
        }
        return result
    }

    private fun normalizeOversizedImageIfNeeded(
        context: Context,
        uri: Uri,
        workDir: File,
        index: Int,
        maxDim: Int
    ): Uri {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return uri
            val exifRot = readImageExifRotationDegrees(context, uri)
            val needsResize = bounds.outWidth > maxDim || bounds.outHeight > maxDim
            if (!needsResize && exifRot == 0) return uri

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return uri

            val finalBmp = if (exifRot != 0) {
                val matrix = Matrix().apply { postRotate(exifRot.toFloat()) }
                val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                if (rotated !== decoded) decoded.recycle()
                rotated
            } else {
                decoded
            }

            val normalizedFile = File(workDir, "norm_img_$index.jpg")
            FileOutputStream(normalizedFile).use { out ->
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            finalBmp.recycle()
            Uri.fromFile(normalizedFile)
        } catch (_: Exception) {
            uri
        }
    }

    private fun readImageExifRotationDegrees(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
                    else -> 0
                }
            } ?: 0
        } catch (_: Exception) {
            0
        }
    }

    private fun createClipMatrixEffect(
        clip: TimelineClip,
        clipDurationUs: Long,
        viewportAspect: Float,
        sourceAspect: Float
    ): MatrixTransformation {
        var firstPtsUs: Long? = null
        return MatrixTransformation { presentationTimeUs ->
            val anchor = firstPtsUs ?: presentationTimeUs.also { firstPtsUs = it }
            val elapsedUs = (presentationTimeUs - anchor).coerceAtLeast(0L)
            val progress = if (clipDurationUs > 0L) {
                (elapsedUs.toFloat() / clipDurationUs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            ClipTransformMath.computeGlMatrix(
                clip = clip,
                progress = progress,
                viewportAspect = viewportAspect,
                sourceAspect = sourceAspect
            )
        }
    }

    private fun probeSourceAspect(
        context: Context,
        uri: Uri,
        mediaType: MediaType,
        fallback: Float
    ): Float {
        return try {
            if (mediaType == MediaType.IMAGE) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
                val rot = readImageExifRotationDegrees(context, uri)
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    if (rot == 90 || rot == 270) {
                        opts.outHeight.toFloat() / opts.outWidth.toFloat()
                    } else {
                        opts.outWidth.toFloat() / opts.outHeight.toFloat()
                    }
                } else fallback
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (w > 0 && h > 0) {
                        if (rot == 90 || rot == 270) h.toFloat() / w.toFloat() else w.toFloat() / h.toFloat()
                    } else fallback
                } finally {
                    runCatching { retriever.release() }
                }
            }
        } catch (_: Exception) {
            fallback
        }
    }

    private suspend fun runTransformerExport(
        context: Context,
        composition: Composition,
        outputPath: String,
        effectiveFormat: ExportFormat,
        codecReport: CodecSupportReport,
        startWallMs: Long
    ) {
        val mainHandler = Handler(Looper.getMainLooper())
        val finished = AtomicBoolean(false)
        val exportError = AtomicReference<Throwable?>(null)

        val transformer = suspendCancellableCoroutine<Transformer> { cont ->
            mainHandler.post {
                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) {
                        finished.set(true)
                    }

                    override fun onError(
                        composition: Composition,
                        result: ExportResult,
                        exception: ExportException
                    ) {
                        exportError.set(exception)
                        finished.set(true)
                    }
                }
                val builder = Transformer.Builder(context)
                    .setMaxDelayBetweenMuxerSamplesMs(C.TIME_UNSET)
                    .addListener(listener)

                if (effectiveFormat == ExportFormat.WEBM) {
                    val vMime = codecReport.preferredWebmVideoMime ?: MimeTypes.VIDEO_VP8
                    val aMime = codecReport.preferredWebmAudioMime ?: MimeTypes.AUDIO_OPUS
                    builder
                        .setVideoMimeType(vMime)
                        .setAudioMimeType(aMime)
                        .setMuxerFactory(WebmMuxerFactory(vMime, aMime))
                } else {
                    builder
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                }

                val t = builder.build()
                activeTransformer = t
                t.start(composition, outputPath)
                if (cont.isActive) cont.resume(t)
            }
        }

        val progressHolder = ProgressHolder()
        while (!finished.get() && !isCancelledFlag) {
            delay(250L)
            mainHandler.post {
                if (!finished.get() && !isCancelledFlag) {
                    val stateInt = transformer.getProgress(progressHolder)
                    if (stateInt == Transformer.PROGRESS_STATE_AVAILABLE) {
                        val rawPct = progressHolder.progress.coerceIn(0, 100)
                        val overallPct = (24 + (rawPct * 0.71f)).roundToInt().coerceIn(24, 95)
                        val elapsedSec = ((System.currentTimeMillis() - startWallMs) / 1000.0)
                        val etaSec = if (rawPct >= 5) {
                            ((elapsedSec * (100 - rawPct)) / rawPct.toDouble()).roundToInt().coerceAtLeast(1)
                        } else null
                        _state.value = _state.value.copy(
                            stage = ExportStage.ENCODING,
                            progressPercent = overallPct,
                            statusMessage = "${ExportStage.ENCODING.label} ${effectiveFormat.extension.uppercase()} ($rawPct%)...",
                            estimatedRemainingSec = etaSec
                        )
                    }
                }
            }
        }

        activeTransformer = null
        exportError.get()?.let { throw it }
    }

    private fun verifyOutputVideoFile(
        outFile: File,
        expectedDurationMs: Long,
        expectAudioStream: Boolean = true
    ): VerifiedVideoInfo {
        if (!outFile.exists() || outFile.length() <= 0L) {
            throw IllegalStateException("Rendered output file was not produced or is 0 bytes.")
        }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(outFile.absolutePath)
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
                .equals("yes", ignoreCase = true)
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                .equals("yes", ignoreCase = true)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0

            if (!hasVideo || durationMs <= 0L) {
                throw IllegalStateException("Rendered file does not contain a valid playable video stream.")
            }
            if (expectAudioStream && !hasAudio) {
                throw IllegalStateException("Rendered video is missing its audio track.")
            }
            VerifiedVideoInfo(
                durationMs = if (durationMs > 0L) durationMs else expectedDurationMs,
                hasVideo = hasVideo,
                hasAudio = hasAudio,
                width = width,
                height = height
            )
        } catch (e: Exception) {
            if (e is IllegalStateException) throw e
            throw IllegalStateException("Rendered file could not be verified as a playable video: ${e.message}", e)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun verifySavedUriNonEmpty(context: Context, uri: Uri): Boolean {
        return try {
            val fdLength = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            if (fdLength > 0L) return true
            MediaMetadataHelper.queryUriInfo(context, uri).sizeBytes > 0L
        } catch (_: Exception) {
            false
        }
    }

    private fun isUriReadable(context: Context, uri: Uri): Boolean {
        return try {
            if ("file".equals(uri.scheme, ignoreCase = true)) {
                val f = uri.path?.let(::File)
                f != null && f.exists() && f.canRead()
            } else {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true }
                    ?: context.contentResolver.openInputStream(uri)?.use { true }
                    ?: false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun checkAvailableStorageBytes(dir: File): Long {
        return try {
            val stat = StatFs(dir.absolutePath)
            stat.availableBytes
        } catch (_: Exception) {
            -1L
        }
    }

    private fun saveToMediaStoreMovies(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): Uri? {
        if (!sourceFile.exists() || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AutoEditorV2")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                streamFileToUri(context, sourceFile, uri)
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun saveToMediaStoreDownloads(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): Uri? {
        if (!sourceFile.exists() || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                streamFileToUri(context, sourceFile, uri)
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun streamFileToUri(context: Context, sourceFile: File, destUri: Uri) {
        context.contentResolver.openOutputStream(destUri)?.use { rawOut ->
            BufferedOutputStream(rawOut, STREAM_BUFFER_BYTES).use { out ->
                FileInputStream(sourceFile).use { input ->
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                    }
                    out.flush()
                }
            }
        } ?: throw IllegalStateException("Could not open output stream for $destUri")
    }

    private class WebmMuxerFactory(
        private val videoMimeType: String,
        private val audioMimeType: String
    ) : Muxer.Factory {

        override fun create(path: String): Muxer {
            val delegate = WebmMuxer.Builder(SeekableMuxerOutput.of(path)).build()
            return object : Muxer {
                override fun addTrack(format: Format): Int = delegate.addTrack(format)

                override fun writeSampleData(
                    trackIndex: Int,
                    byteBuffer: ByteBuffer,
                    bufferInfo: BufferInfo
                ) {
                    delegate.writeSampleData(trackIndex, byteBuffer, bufferInfo)
                }

                override fun addMetadataEntry(metadataEntry: Metadata.Entry) {
                    // WebmMuxer throws UnsupportedOperationException on metadata; ignore cleanly for Transformer
                }

                override fun close() {
                    delegate.close()
                }
            }
        }

        override fun getSupportedSampleMimeTypes(trackType: Int): ImmutableList<String> {
            return when (trackType) {
                C.TRACK_TYPE_VIDEO -> ImmutableList.of(videoMimeType, MimeTypes.VIDEO_VP9, MimeTypes.VIDEO_VP8)
                C.TRACK_TYPE_AUDIO -> ImmutableList.of(audioMimeType, MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_VORBIS)
                else -> ImmutableList.of()
            }
        }
    }

    private class DynamicSubtitleOverlay(
        private val context: Context,
        cues: List<SubtitleCue>,
        private val style: SubtitleStyle,
        private val width: Int,
        private val height: Int
    ) : BitmapOverlay() {

        private val sortedCues = cues.sortedBy { it.startMs }
        private val emptyBitmap: Bitmap by lazy {
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        }
        private var cachedCueId: String? = null
        private var cachedBitmap: Bitmap? = null
        private var previousBitmap: Bitmap? = null

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val timeMs = presentationTimeUs / 1000L
            val activeCue = sortedCues.firstOrNull { timeMs in it.startMs..it.endMs }
                ?: return emptyBitmap

            val existing = cachedBitmap
            if (activeCue.id == cachedCueId && existing != null && !existing.isRecycled) {
                return existing
            }
            val rendered = SubtitleBitmapRenderer.renderCueToBitmap(
                context = context,
                cue = activeCue,
                style = style,
                width = width,
                height = height
            )
            val stale = previousBitmap
            previousBitmap = cachedBitmap
            cachedCueId = activeCue.id
            cachedBitmap = rendered
            stale?.let { if (it !== rendered && !it.isRecycled) it.recycle() }
            return rendered
        }

        override fun release() {
            super.release()
            previousBitmap?.let { if (!it.isRecycled) it.recycle() }
            previousBitmap = null
            cachedBitmap?.let { if (!it.isRecycled) it.recycle() }
            cachedBitmap = null
            if (!emptyBitmap.isRecycled) {
                emptyBitmap.recycle()
            }
        }
    }
}
