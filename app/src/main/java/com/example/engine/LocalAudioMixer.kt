package com.example.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.example.model.AutoEditorProject
import com.example.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.tanh

/**
 * Sample-accurate local PCM audio mixer.
 * Decodes voiceover, looping background music, timestamped SFX clips, and trimmed/speed-adjusted
 * video clip audio to 48kHz stereo PCM, applies volume & fade envelopes, protects against clipping
 * via soft tanh limiting, and writes a standard RIFF WAV file for Media3 Transformer.
 */
object LocalAudioMixer {

    const val TARGET_SAMPLE_RATE = 48_000
    const val TARGET_CHANNELS = 2

    private data class DecodedPcm(
        val samples: FloatArray, // interleaved stereo floats [-1..1]
        val sampleRate: Int,
        val channels: Int
    ) {
        val frameCount: Int get() = samples.size / channels.coerceAtLeast(1)
    }

    suspend fun mixProjectToWav(
        context: Context,
        project: AutoEditorProject,
        totalDurationMs: Long,
        outputWavFile: File,
        onStatus: (String) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val durationMs = totalDurationMs.coerceAtLeast(500L)
            val totalFrames = ((durationMs * TARGET_SAMPLE_RATE) / 1000L).toInt().coerceAtLeast(1)
            val mixBuffer = FloatArray(totalFrames * TARGET_CHANNELS)

            // 1. Voiceover track
            val vo = project.voiceover
            if (vo != null && !project.voiceoverConfig.muted && project.voiceoverConfig.volume > 0f) {
                onStatus("Decoding & mixing voiceover...")
                val pcm = decodeTo48kStereo(context, Uri.parse(vo.uriString), maxDurationMs = durationMs)
                if (pcm != null) {
                    mixTrack(
                        dest = mixBuffer,
                        totalFrames = totalFrames,
                        src = pcm.samples,
                        destStartFrame = 0,
                        gain = project.voiceoverConfig.volume,
                        fadeInFrames = msToFrames(project.voiceoverConfig.fadeInMs),
                        fadeOutFrames = msToFrames(project.voiceoverConfig.fadeOutMs),
                        loop = false
                    )
                }
            }

            // 2. Background Music track
            val music = project.musicConfig
            if (music != null && !music.muted && music.volume > 0f) {
                if (!coroutineContext.isActive) error("Export cancelled")
                onStatus("Mixing background music...")
                val pcm = decodeTo48kStereo(
                    context,
                    Uri.parse(music.uriString),
                    maxDurationMs = if (music.loop) min(music.durationMs.coerceAtLeast(1000L), durationMs) else durationMs
                )
                if (pcm != null) {
                    mixTrack(
                        dest = mixBuffer,
                        totalFrames = totalFrames,
                        src = pcm.samples,
                        destStartFrame = 0,
                        gain = music.volume,
                        fadeInFrames = msToFrames(music.fadeInMs),
                        fadeOutFrames = msToFrames(music.fadeOutMs),
                        loop = music.loop
                    )
                }
            }

            // 3. Sound Effects (SFX) at specific timestamps
            if (project.sfxClips.isNotEmpty()) {
                onStatus("Mixing ${project.sfxClips.size} sound effect(s)...")
                for (sfx in project.sfxClips) {
                    if (!coroutineContext.isActive) error("Export cancelled")
                    if (sfx.muted || sfx.volume <= 0f) continue
                    val pcm = decodeTo48kStereo(
                        context,
                        Uri.parse(sfx.uriString),
                        startMs = sfx.trimStartMs,
                        maxDurationMs = sfx.effectiveDurationMs
                    ) ?: continue
                    val startFrame = msToFrames(sfx.timelineStartMs)
                    mixTrack(
                        dest = mixBuffer,
                        totalFrames = totalFrames,
                        src = pcm.samples,
                        destStartFrame = startFrame,
                        gain = sfx.volume,
                        fadeInFrames = msToFrames(sfx.fadeInMs),
                        fadeOutFrames = msToFrames(sfx.fadeOutMs),
                        loop = false
                    )
                }
            }

            // 4. Video clip original audio mixed underneath narration
            val activeAudioVideos = project.timelineClips.filter {
                !it.isBlackGap && it.mediaType == MediaType.VIDEO && !it.muted && it.volume > 0f
            }
            if (activeAudioVideos.isNotEmpty()) {
                onStatus("Mixing video clip audio...")
                for (clip in activeAudioVideos) {
                    if (!coroutineContext.isActive) error("Export cancelled")
                    val sourceWindowMs = ((clip.trimEndMs - clip.trimStartMs).coerceAtLeast(0L))
                    if (sourceWindowMs <= 0L) continue
                    val rawPcm = decodeTo48kStereo(
                        context,
                        Uri.parse(clip.uriString),
                        startMs = clip.trimStartMs,
                        maxDurationMs = sourceWindowMs
                    ) ?: continue

                    val speedAdjusted = if (kotlin.math.abs(clip.speed - 1.0f) > 0.01f) {
                        resampleSpeed(rawPcm.samples, clip.speed)
                    } else {
                        rawPcm.samples
                    }

                    val maxClipFrames = msToFrames(clip.durationMs)
                    val usableSamplesCount = min(speedAdjusted.size, maxClipFrames * TARGET_CHANNELS)
                    val sliced = if (usableSamplesCount < speedAdjusted.size) {
                        speedAdjusted.copyOf(usableSamplesCount)
                    } else {
                        speedAdjusted
                    }

                    mixTrack(
                        dest = mixBuffer,
                        totalFrames = totalFrames,
                        src = sliced,
                        destStartFrame = msToFrames(clip.startMs),
                        gain = clip.volume,
                        fadeInFrames = msToFrames(40L),
                        fadeOutFrames = msToFrames(40L),
                        loop = false
                    )
                }
            }

            // 5. Soft-clipping limiter & write 16-bit WAV
            onStatus("Applying anti-clipping limiter...")
            writeWavFile(outputWavFile, mixBuffer)
            outputWavFile
        }
    }

    private fun msToFrames(ms: Long): Int =
        ((ms.coerceAtLeast(0L) * TARGET_SAMPLE_RATE) / 1000L).toInt()

    private fun mixTrack(
        dest: FloatArray,
        totalFrames: Int,
        src: FloatArray,
        destStartFrame: Int,
        gain: Float,
        fadeInFrames: Int,
        fadeOutFrames: Int,
        loop: Boolean
    ) {
        val srcFrames = src.size / TARGET_CHANNELS
        if (srcFrames <= 0 || destStartFrame >= totalFrames) return

        val playFrames = if (loop) {
            totalFrames - destStartFrame
        } else {
            min(srcFrames, totalFrames - destStartFrame)
        }
        if (playFrames <= 0) return

        for (i in 0 until playFrames) {
            val outFrame = destStartFrame + i
            if (outFrame < 0 || outFrame >= totalFrames) continue

            val srcFrame = if (loop) i % srcFrames else i
            var env = gain
            if (fadeInFrames > 0 && i < fadeInFrames) {
                env *= i.toFloat() / fadeInFrames.toFloat()
            }
            if (fadeOutFrames > 0 && i >= playFrames - fadeOutFrames) {
                val rem = (playFrames - i).coerceAtLeast(0)
                env *= rem.toFloat() / fadeOutFrames.toFloat()
            }

            val srcIdx = srcFrame * TARGET_CHANNELS
            val dstIdx = outFrame * TARGET_CHANNELS
            dest[dstIdx] += src[srcIdx] * env
            dest[dstIdx + 1] += src[srcIdx + 1] * env
        }
    }

    private fun resampleSpeed(stereoSamples: FloatArray, speed: Float): FloatArray {
        val safeSpeed = speed.coerceIn(0.25f, 4.0f)
        val inFrames = stereoSamples.size / TARGET_CHANNELS
        if (inFrames <= 1) return stereoSamples
        val outFrames = (inFrames / safeSpeed).toInt().coerceAtLeast(1)
        val out = FloatArray(outFrames * TARGET_CHANNELS)
        for (i in 0 until outFrames) {
            val pos = i * safeSpeed
            val idx0 = pos.toInt().coerceIn(0, inFrames - 1)
            val idx1 = (idx0 + 1).coerceIn(0, inFrames - 1)
            val frac = pos - idx0
            val l = stereoSamples[idx0 * 2] * (1f - frac) + stereoSamples[idx1 * 2] * frac
            val r = stereoSamples[idx0 * 2 + 1] * (1f - frac) + stereoSamples[idx1 * 2 + 1] * frac
            out[i * 2] = l
            out[i * 2 + 1] = r
        }
        return out
    }

    private fun decodeTo48kStereo(
        context: Context,
        uri: Uri,
        startMs: Long = 0L,
        maxDurationMs: Long = Long.MAX_VALUE
    ): DecodedPcm? {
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
            if (trackIndex < 0 || format == null) return null

            extractor.selectTrack(trackIndex)
            if (startMs > 0L) {
                extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var srcSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else TARGET_SAMPLE_RATE
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val collected = ArrayList<Float>(TARGET_SAMPLE_RATE * 4)
            val bufferInfo = MediaCodec.BufferInfo()
            val startUs = startMs * 1000L
            val endUs = if (maxDurationMs == Long.MAX_VALUE) Long.MAX_VALUE else startUs + maxDurationMs * 1000L
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val samplePts = extractor.sampleTime
                            if (sampleSize < 0 || samplePts > endUs + 200_000L) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, samplePts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 5000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                } else if (outIdx >= 0) {
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0 && bufferInfo.presentationTimeUs >= startUs - 50_000L) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        while (shortBuf.hasRemaining()) {
                            collected.add(shortBuf.get() / 32768f)
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (bufferInfo.presentationTimeUs > endUs) {
                        outputDone = true
                    }
                }
            }

            if (collected.isEmpty()) return null
            val rawFloat = collected.toFloatArray()
            val stereo = to48kStereo(rawFloat, srcSampleRate, srcChannels)
            DecodedPcm(stereo, TARGET_SAMPLE_RATE, TARGET_CHANNELS)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun to48kStereo(input: FloatArray, srcRate: Int, srcChannels: Int): FloatArray {
        val ch = srcChannels.coerceAtLeast(1)
        val inFrames = input.size / ch
        if (inFrames <= 0) return FloatArray(0)

        if (srcRate == TARGET_SAMPLE_RATE && ch == TARGET_CHANNELS) {
            return input
        }

        val ratio = srcRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
        val outFrames = (inFrames / ratio).toInt().coerceAtLeast(1)
        val out = FloatArray(outFrames * TARGET_CHANNELS)

        for (i in 0 until outFrames) {
            val pos = i * ratio
            val idx0 = pos.toInt().coerceIn(0, inFrames - 1)
            val idx1 = (idx0 + 1).coerceIn(0, inFrames - 1)
            val frac = (pos - idx0).toFloat()

            val base0 = idx0 * ch
            val base1 = idx1 * ch
            val l0 = input[base0]
            val l1 = input[base1]
            val l = l0 * (1f - frac) + l1 * frac

            val r = if (ch >= 2) {
                val r0 = input[base0 + 1]
                val r1 = input[base1 + 1]
                r0 * (1f - frac) + r1 * frac
            } else {
                l
            }

            out[i * 2] = l
            out[i * 2 + 1] = r
        }
        return out
    }

    private fun writeWavFile(file: File, mixBuffer: FloatArray) {
        val dataBytes = mixBuffer.size * 2
        BufferedOutputStream(FileOutputStream(file), 32_768).use { bos ->
            // Write placeholder 44-byte WAV header
            bos.write(ByteArray(44))
            val chunkBytes = ByteArray(16_384)
            val byteBuf = ByteBuffer.wrap(chunkBytes).order(ByteOrder.LITTLE_ENDIAN)
            var idx = 0
            while (idx < mixBuffer.size) {
                byteBuf.clear()
                val batch = min(chunkBytes.size / 2, mixBuffer.size - idx)
                for (j in 0 until batch) {
                    val sample = mixBuffer[idx + j]
                    // Soft-clipping limiter to prevent harsh digital distortion
                    val limited = if (kotlin.math.abs(sample) > 0.85f) {
                        tanh(sample.toDouble()).toFloat()
                    } else {
                        sample
                    }
                    val pcm16 = (limited.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    byteBuf.putShort(pcm16)
                }
                bos.write(chunkBytes, 0, batch * 2)
                idx += batch
            }
        }

        // Patch RIFF header sizes
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            val byteRate = TARGET_SAMPLE_RATE * TARGET_CHANNELS * 2
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataBytes)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16) // PCM chunk size
            header.putShort(1) // PCM format
            header.putShort(TARGET_CHANNELS.toShort())
            header.putInt(TARGET_SAMPLE_RATE)
            header.putInt(byteRate)
            header.putShort((TARGET_CHANNELS * 2).toShort())
            header.putShort(16) // bits per sample
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataBytes)
            raf.write(header.array())
        }
    }
}
