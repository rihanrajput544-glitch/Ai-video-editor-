package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

@UnstableApi
object ExportEngine {

    data class CodecSupportReport(
        val mp4H264Supported: Boolean,
        val aacSupported: Boolean,
        val webmVideoSupported: Boolean,
        val webmAudioSupported: Boolean,
        val webmExportSupported: Boolean,
        val webmLimitationReason: String?
    )

    data class ExportProgressState(
        val isExporting: Boolean = false,
        val progressPercent: Int = 0,
        val statusMessage: String = "",
        val estimatedRemainingSec: Int? = null,
        val outputUriString: String? = null,
        val outputFilePath: String? = null,
        val outputFileSizeBytes: Long = 0L,
        val errorMessage: String? = null
    )

    private val _state = MutableStateFlow(ExportProgressState())
    val state: StateFlow<ExportProgressState> = _state.asStateFlow()

    @Volatile
    private var activeTransformer: Transformer? = null

    @Volatile
    private var isCancelledFlag = false

    fun probeCodecSupport(): CodecSupportReport {
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        val encoders = codecs.filter { it.isEncoder }

        val hasH264 = encoders.any { info -> info.supportedTypes.any { it.equals("video/avc", ignoreCase = true) } }
        val hasAac = encoders.any { info -> info.supportedTypes.any { it.equals("audio/mp4a-latm", ignoreCase = true) } }
        val hasVp8OrVp9 = encoders.any { info ->
            info.supportedTypes.any {
                it.equals("video/x-vnd.on2.vp8", ignoreCase = true) ||
                    it.equals("video/x-vnd.on2.vp9", ignoreCase = true)
            }
        }
        val hasVorbisOrOpus = encoders.any { info ->
            info.supportedTypes.any {
                it.equals("audio/vorbis", ignoreCase = true) ||
                    it.equals("audio/opus", ignoreCase = true)
            }
        }

        // Media3 Transformer natively produces MP4 containers; WebM requires standalone MediaMuxer + VP8/VP9 + Vorbis/Opus encoders
        val webmReason = when {
            !hasVp8OrVp9 -> "This device has no VP8/VP9 video encoder for WebM. Please use MP4 (H.264 / AAC)."
            !hasVorbisOrOpus -> "This device lacks a local Vorbis/Opus audio encoder required for WebM audio muxing. Use MP4 (H.264 / AAC) for guaranteed audio+video sync."
            else -> "Media3 hardware Transformer pipeline exports MP4 (H.264 / AAC) with full Ken Burns & subtitle overlay effects. Select MP4 for full-effect local export."
        }

        return CodecSupportReport(
            mp4H264Supported = hasH264,
            aacSupported = hasAac,
            webmVideoSupported = hasVp8OrVp9,
            webmAudioSupported = hasVorbisOrOpus,
            webmExportSupported = false, // Honesty: Media3 Transformer only outputs MP4 container
            webmLimitationReason = webmReason
        )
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
            statusMessage = "Export cancelled.",
            estimatedRemainingSec = null
        )
    }

    suspend fun startExport(
        context: Context,
        project: AutoEditorProject
    ) {
        val codecReport = probeCodecSupport()
        if (project.exportConfig.format == ExportFormat.WEBM && !codecReport.webmExportSupported) {
            _state.value = ExportProgressState(
                isExporting = false,
                errorMessage = codecReport.webmLimitationReason
                    ?: "WebM container encoding is unsupported in the local Media3 pipeline. Please select MP4 (H.264 / AAC)."
            )
            return
        }
        if (!codecReport.mp4H264Supported || !codecReport.aacSupported) {
            _state.value = ExportProgressState(
                isExporting = false,
                errorMessage = "Device is missing required H.264 or AAC local hardware/software encoders."
            )
            return
        }
        if (project.timelineClips.isEmpty()) {
            _state.value = ExportProgressState(
                isExporting = false,
                errorMessage = "Timeline is empty. Build a timeline before exporting."
            )
            return
        }

        isCancelledFlag = false
        val startWallMs = System.currentTimeMillis()
        _state.value = ExportProgressState(
            isExporting = true,
            progressPercent = 2,
            statusMessage = "Preparing local render workspace..."
        )

        val workDir = File(context.cacheDir, "export_work_${System.currentTimeMillis()}").apply { mkdirs() }
        val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeTitle = project.name.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "AutoEditorV2" }
        val outFile = File(exportsDir, "${safeTitle}_${System.currentTimeMillis()}.mp4")
        val mixedWavFile = File(workDir, "mixed_audio.wav")
        val blackGapPng = File(workDir, "black_gap.png")

        try {
            val totalDurationMs = project.totalTimelineDurationMs.coerceAtLeast(500L)

            // Step 1: Mix all audio tracks locally (Voiceover + Music + SFX + Video Clip audio)
            _state.value = _state.value.copy(
                progressPercent = 8,
                statusMessage = "Mixing voiceover, music, SFX & video audio..."
            )
            val mixResult = LocalAudioMixer.mixProjectToWav(
                context = context,
                project = project,
                totalDurationMs = totalDurationMs,
                outputWavFile = mixedWavFile
            ) { msg ->
                _state.value = _state.value.copy(statusMessage = msg)
            }
            if (mixResult.isFailure) {
                throw mixResult.exceptionOrNull() ?: IllegalStateException("Audio mixing failed")
            }
            if (isCancelledFlag) throw CancellationException("Export cancelled")

            // Step 2: Create 64x64 solid black PNG for any black-gap clips
            withContext(Dispatchers.IO) {
                val blackBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                blackBmp.eraseColor(android.graphics.Color.BLACK)
                FileOutputStream(blackGapPng).use { fos ->
                    blackBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                blackBmp.recycle()
            }

            // Step 3: Build Media3 Composition
            _state.value = _state.value.copy(
                progressPercent = 18,
                statusMessage = "Building visual timeline & effects..."
            )
            val outW = project.exportConfig.resolvedWidth()
            val outH = project.exportConfig.resolvedHeight()
            val outFps = project.exportConfig.fps
            val viewportAspect = outW.toFloat() / outH.toFloat()

            val visualItems = withContext(Dispatchers.IO) {
                buildVisualItems(
                    context = context,
                    clips = project.timelineClips,
                    blackGapFile = blackGapPng,
                    viewportAspect = viewportAspect,
                    outW = outW,
                    outH = outH,
                    outFps = outFps
                )
            }

            val videoSequence = EditedMediaItemSequence.withVideoFrom(visualItems)

            val audioMediaItem = MediaItem.Builder()
                .setUri(Uri.fromFile(mixedWavFile))
                .build()
            val editedAudioItem = EditedMediaItem.Builder(audioMediaItem)
                .setDurationUs(totalDurationMs * 1000L)
                .build()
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

            // Step 4: Execute Transformer on Main thread and poll progress
            _state.value = _state.value.copy(
                progressPercent = 22,
                statusMessage = "Encoding ${outW}×${outH} @ ${outFps}fps MP4..."
            )

            runTransformerExport(
                context = context,
                composition = composition,
                outputPath = outFile.absolutePath,
                startWallMs = startWallMs
            )

            if (isCancelledFlag) throw CancellationException("Export cancelled")

            // Step 5: Save copy into device Movies/AutoEditorV2 gallery via MediaStore (zero permissions on API 29+)
            _state.value = _state.value.copy(
                progressPercent = 98,
                statusMessage = "Saving to Movies/AutoEditorV2..."
            )
            val savedGalleryUri = withContext(Dispatchers.IO) {
                saveToGalleryMovies(context, outFile, "${safeTitle}.mp4")
            }

            val shareUri = savedGalleryUri ?: FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )

            _state.value = ExportProgressState(
                isExporting = false,
                progressPercent = 100,
                statusMessage = "Export complete!",
                estimatedRemainingSec = 0,
                outputUriString = shareUri.toString(),
                outputFilePath = outFile.absolutePath,
                outputFileSizeBytes = outFile.length(),
                errorMessage = null
            )
        } catch (ce: CancellationException) {
            runCatching { outFile.delete() }
            _state.value = _state.value.copy(
                isExporting = false,
                statusMessage = "Export cancelled.",
                estimatedRemainingSec = null
            )
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            _state.value = _state.value.copy(
                isExporting = false,
                estimatedRemainingSec = null,
                errorMessage = e.message ?: "Export failed due to an unexpected media error."
            )
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun buildVisualItems(
        context: Context,
        clips: List<TimelineClip>,
        blackGapFile: File,
        viewportAspect: Float,
        outW: Int,
        outH: Int,
        outFps: Int
    ): List<EditedMediaItem> {
        val result = mutableListOf<EditedMediaItem>()
        val presentationEffect = Presentation.createForWidthAndHeight(
            outW,
            outH,
            Presentation.LAYOUT_SCALE_TO_FIT
        )

        for (clip in clips) {
            val clipDurationMs = clip.durationMs.coerceAtLeast(100L)
            val clipDurationUs = clipDurationMs * 1000L

            if (clip.isBlackGap) {
                val item = MediaItem.Builder()
                    .setUri(Uri.fromFile(blackGapFile))
                    .setImageDurationMs(clipDurationMs)
                    .build()
                result += EditedMediaItem.Builder(item)
                    .setFrameRate(outFps)
                    .setEffects(
                        androidx.media3.transformer.Effects(
                            emptyList(),
                            listOf(presentationEffect)
                        )
                    )
                    .build()
                continue
            }

            val sourceUri = Uri.parse(clip.uriString)
            val sourceAspect = probeSourceAspect(context, sourceUri, clip.mediaType, viewportAspect)
            val transformEffect = createClipMatrixEffect(clip, clipDurationUs, viewportAspect, sourceAspect)

            if (clip.mediaType == MediaType.IMAGE) {
                val item = MediaItem.Builder()
                    .setUri(sourceUri)
                    .setImageDurationMs(clipDurationMs)
                    .build()
                result += EditedMediaItem.Builder(item)
                    .setFrameRate(outFps)
                    .setEffects(
                        androidx.media3.transformer.Effects(
                            emptyList(),
                            listOf(transformEffect, presentationEffect)
                        )
                    )
                    .build()
            } else {
                val trimStart = clip.trimStartMs.coerceAtLeast(0L)
                val maxSource = clip.sourceDurationMs.takeIf { it > 0L } ?: (trimStart + clipDurationMs)
                val trimEnd = clip.trimEndMs.coerceIn(trimStart + 100L, maxSource)
                val item = MediaItem.Builder()
                    .setUri(sourceUri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(trimStart)
                            .setEndPositionMs(trimEnd)
                            .build()
                    )
                    .build()

                val videoEffects = mutableListOf<Effect>(
                    transformEffect,
                    presentationEffect
                )

                val builder = EditedMediaItem.Builder(item)
                    .setRemoveAudio(true) // Mixed cleanly in LocalAudioMixer
                    .setEffects(
                        androidx.media3.transformer.Effects(
                            emptyList(),
                            videoEffects
                        )
                    )
                if (abs(clip.speed - 1.0f) > 0.01f) {
                    val speedValue = clip.speed.coerceIn(0.25f, 4.0f)
                    builder.setSpeed(
                        object : SpeedProvider {
                            override fun getSpeed(presentationTimeUs: Long): Float = speedValue
                            override fun getNextSpeedChangeTimeUs(presentationTimeUs: Long): Long = C.TIME_UNSET
                        }
                    )
                }

                result += builder.build()
            }
        }
        return result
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
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    opts.outWidth.toFloat() / opts.outHeight.toFloat()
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
        startWallMs: Long
    ) {
        val mainHandler = Handler(Looper.getMainLooper())
        var finished = false
        var exportError: Throwable? = null

        val transformer = suspendCancellableCoroutine<Transformer> { cont ->
            mainHandler.post {
                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) {
                        finished = true
                    }

                    override fun onError(
                        composition: Composition,
                        result: ExportResult,
                        exception: ExportException
                    ) {
                        exportError = exception
                        finished = true
                    }
                }
                val t = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(listener)
                    .build()
                activeTransformer = t
                t.start(composition, outputPath)
                if (cont.isActive) cont.resume(t)
            }
        }

        val progressHolder = ProgressHolder()
        while (!finished && !isCancelledFlag) {
            delay(250L)
            mainHandler.post {
                if (!finished && !isCancelledFlag) {
                    val stateInt = transformer.getProgress(progressHolder)
                    if (stateInt == Transformer.PROGRESS_STATE_AVAILABLE) {
                        val rawPct = progressHolder.progress.coerceIn(0, 100)
                        val overallPct = (22 + (rawPct * 0.74f)).roundToInt().coerceIn(22, 96)
                        val elapsedSec = ((System.currentTimeMillis() - startWallMs) / 1000.0)
                        val etaSec = if (rawPct >= 5) {
                            ((elapsedSec * (100 - rawPct)) / rawPct.toDouble()).roundToInt().coerceAtLeast(1)
                        } else null
                        _state.value = _state.value.copy(
                            progressPercent = overallPct,
                            statusMessage = "Rendering & encoding video ($rawPct%)...",
                            estimatedRemainingSec = etaSec
                        )
                    }
                }
            }
        }

        activeTransformer = null
        exportError?.let { throw it }
    }

    private fun saveToGalleryMovies(context: Context, sourceFile: File, displayName: String): Uri? {
        if (!sourceFile.exists()) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AutoEditorV2")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out)
                    }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } catch (_: Exception) {
                null
            }
        } else {
            null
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

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val timeMs = presentationTimeUs / 1000L
            val activeCue = sortedCues.firstOrNull { timeMs in it.startMs..it.endMs }
                ?: return emptyBitmap

            if (activeCue.id == cachedCueId && cachedBitmap != null) {
                return cachedBitmap!!
            }
            cachedBitmap?.let { if (!it.isRecycled) it.recycle() }
            val rendered = SubtitleBitmapRenderer.renderCueToBitmap(
                context = context,
                cue = activeCue,
                style = style,
                width = width,
                height = height
            )
            cachedCueId = activeCue.id
            cachedBitmap = rendered
            return rendered
        }
    }
}
