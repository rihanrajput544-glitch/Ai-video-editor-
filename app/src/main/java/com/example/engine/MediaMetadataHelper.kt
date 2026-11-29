package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.AssetParseStatus
import com.example.model.MediaType
import com.example.model.StoryboardAsset
import com.example.model.VoiceoverAsset
import com.example.utils.FileValidation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

object MediaMetadataHelper {

    data class UriFileInfo(
        val displayName: String,
        val sizeBytes: Long,
        val mimeType: String?
    )

    fun queryUriInfo(context: Context, uri: Uri): UriFileInfo {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "media_file"
        var sizeBytes = 0L
        val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull()

        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        return UriFileInfo(displayName = displayName, sizeBytes = sizeBytes, mimeType = mimeType)
    }

    suspend fun inspectVoiceover(context: Context, uri: Uri): Result<VoiceoverAsset> =
        withContext(Dispatchers.IO) {
            runCatching {
                val info = queryUriInfo(context, uri)
                if (!FileValidation.isSupportedVoiceoverAudio(info.displayName, info.mimeType)) {
                    throw IllegalArgumentException(
                        "Unsupported audio format for \"${info.displayName}\". Please import an MP3 or WAV file."
                    )
                }

                val retriever = MediaMetadataRetriever()
                var durationMs = 0L
                try {
                    retriever.setDataSource(context, uri)
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                } finally {
                    runCatching { retriever.release() }
                }

                var sampleRate = 44100
                var channels = 1
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, uri, null)
                    for (i in 0 until extractor.trackCount) {
                        val format = extractor.getTrackFormat(i)
                        val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                        if (mime.startsWith("audio/")) {
                            sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            } else 44100
                            channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            } else 1
                            if (durationMs <= 0L && format.containsKey(MediaFormat.KEY_DURATION)) {
                                durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                            }
                            break
                        }
                    }
                } finally {
                    runCatching { extractor.release() }
                }

                if (durationMs <= 0L) {
                    throw IllegalStateException("Could not read audio duration from \"${info.displayName}\". The file may be corrupt.")
                }

                val peaks = extractWaveformPeaks(context, uri, targetBuckets = 96)

                VoiceoverAsset(
                    uriString = uri.toString(),
                    displayName = info.displayName,
                    durationMs = durationMs,
                    sampleRate = sampleRate,
                    channelCount = channels,
                    fileSizeBytes = info.sizeBytes,
                    waveformPeaks = peaks
                )
            }
        }

    suspend fun inspectStoryboardItem(
        context: Context,
        uri: Uri,
        explicitName: String? = null,
        explicitSize: Long? = null
    ): StoryboardAsset = withContext(Dispatchers.IO) {
        val queried = queryUriInfo(context, uri)
        val displayName = explicitName ?: queried.displayName
        val sizeBytes = explicitSize ?: queried.sizeBytes
        val mimeType = queried.mimeType

        val mediaType = FileValidation.detectStoryboardMediaType(displayName, mimeType)
            ?: return@withContext StoryboardAsset(
                uriString = uri.toString(),
                displayName = displayName,
                mediaType = MediaType.IMAGE,
                detectedTimestampMs = null,
                fileSizeBytes = sizeBytes,
                parseStatus = AssetParseStatus.UNSUPPORTED_FORMAT,
                parseMessage = "Unsupported format in \"$displayName\". Supported: PNG, JPG, JPEG, WEBP, MP4, WEBM."
            )

        // Probe media integrity and dimensions
        var width = 0
        var height = 0
        var durationMs = 0L
        var corruptReason: String? = null

        if (mediaType == MediaType.IMAGE) {
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(stream, null, opts)
                    width = opts.outWidth
                    height = opts.outHeight
                }
                if (width <= 0 || height <= 0) {
                    corruptReason = "Unreadable or corrupt image file \"$displayName\"."
                }
            } catch (e: Exception) {
                corruptReason = "Failed to inspect image \"$displayName\": ${e.message ?: "unknown error"}"
            }
        } else {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                if (durationMs <= 0L) {
                    corruptReason = "Corrupt or zero-duration video \"$displayName\"."
                }
            } catch (e: Exception) {
                corruptReason = "Failed to read video \"$displayName\": ${e.message ?: "corrupt video"}"
            } finally {
                runCatching { retriever.release() }
            }
        }

        if (corruptReason != null) {
            return@withContext StoryboardAsset(
                uriString = uri.toString(),
                displayName = displayName,
                mediaType = mediaType,
                detectedTimestampMs = null,
                durationMs = durationMs,
                width = width,
                height = height,
                fileSizeBytes = sizeBytes,
                parseStatus = AssetParseStatus.CORRUPT_MEDIA,
                parseMessage = corruptReason
            )
        }

        when (val parse = TimestampParser.parseFilename(displayName, mimeType)) {
            is TimestampParser.ParseOutcome.Success -> StoryboardAsset(
                uriString = uri.toString(),
                displayName = displayName,
                mediaType = mediaType,
                detectedTimestampMs = parse.timestampMs,
                durationMs = durationMs,
                width = width,
                height = height,
                fileSizeBytes = sizeBytes,
                parseStatus = AssetParseStatus.VALID,
                parseMessage = null
            )
            is TimestampParser.ParseOutcome.Invalid -> StoryboardAsset(
                uriString = uri.toString(),
                displayName = displayName,
                mediaType = mediaType,
                detectedTimestampMs = null,
                durationMs = durationMs,
                width = width,
                height = height,
                fileSizeBytes = sizeBytes,
                parseStatus = parse.status,
                parseMessage = parse.reason
            )
        }
    }

    suspend fun inspectAudioClipDurationAndPeaks(
        context: Context,
        uri: Uri,
        buckets: Int = 64
    ): Result<Triple<UriFileInfo, Long, List<Float>>> = withContext(Dispatchers.IO) {
        runCatching {
            val info = queryUriInfo(context, uri)
            if (!FileValidation.isSupportedVoiceoverAudio(info.displayName, info.mimeType)) {
                throw IllegalArgumentException("Unsupported audio format \"${info.displayName}\". Use MP3 or WAV.")
            }
            val retriever = MediaMetadataRetriever()
            val durationMs = try {
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                runCatching { retriever.release() }
            }
            if (durationMs <= 0L) {
                throw IllegalStateException("Could not decode duration for \"${info.displayName}\".")
            }
            val peaks = extractWaveformPeaks(context, uri, targetBuckets = buckets)
            Triple(info, durationMs, peaks)
        }
    }

    fun loadScaledBitmap(context: Context, uri: Uri, maxDim: Int = 1280): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun extractVideoThumbnail(context: Context, uri: Uri, timeUs: Long = 0L): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.getScaledFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                480,
                480
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Extracts downsampled amplitude peaks safely using MediaExtractor + MediaCodec.
     * Bounds decoding time & memory so large audio files finish quickly.
     */
    fun extractWaveformPeaks(
        context: Context,
        uri: Uri,
        targetBuckets: Int = 96
    ): List<Float> {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(context, uri, null)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return List(targetBuckets) { 0.25f }

            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return List(targetBuckets) { 0.25f }
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1_000_000L)
            } else {
                30_000_000L
            }

            val buckets = FloatArray(targetBuckets)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var framesDecoded = 0
            val maxFramesToSample = 2500

            while (!outputDone && framesDecoded < maxFramesToSample) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime
                                codec.queueInputBuffer(inIdx, 0, size, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 5000)
                if (outIdx >= 0) {
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        var localMax = 0f
                        val step = max(1, shortBuf.remaining() / 16)
                        var idx = 0
                        while (idx < shortBuf.remaining()) {
                            val norm = abs(shortBuf.get(idx).toInt()) / 32768f
                            if (norm > localMax) localMax = norm
                            idx += step
                        }
                        val bucketIdx = ((bufferInfo.presentationTimeUs.toDouble() / durationUs.toDouble()) * targetBuckets)
                            .toInt()
                            .coerceIn(0, targetBuckets - 1)
                        if (localMax > buckets[bucketIdx]) {
                            buckets[bucketIdx] = localMax
                        }
                        framesDecoded++
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                }
            }

            val peakMax = buckets.maxOrNull()?.coerceAtLeast(0.05f) ?: 1f
            buckets.map { (it / peakMax).coerceIn(0.08f, 1f) }
        } catch (_: Exception) {
            List(targetBuckets) { idx ->
                val phase = (idx % 12) / 12f
                0.2f + 0.55f * abs(kotlin.math.sin(phase * Math.PI)).toFloat()
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
