package com.example.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.example.model.AutoEditorProject
import com.example.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Low-memory, chunked disk-backed local PCM audio mixer.
 * Decodes voiceover, looping background music, timestamped SFX clips, and trimmed/speed-adjusted
 * video clip audio incrementally to 48kHz stereo 16-bit PCM temp files on disk, mixes in 2-second
 * chunks (~768 KB mix buffer) with fade envelopes and tanh anti-clipping limiting, and writes
 * a standard RIFF WAV file for Media3 Transformer.
 */
object LocalAudioMixer {

    const val TARGET_SAMPLE_RATE = 48_000
    const val TARGET_CHANNELS = 2
    private const val BYTES_PER_FRAME = TARGET_CHANNELS * 2 // 16-bit stereo = 4 bytes/frame
    private const val MIX_CHUNK_FRAMES = 96_000 // 2 seconds per chunk (~768 KB float buffer)
    private const val IO_BUFFER_BYTES = 32_768

    private data class PcmTrackSource(
        val file: File,
        val frameCount: Long,
        val timelineStartFrame: Long,
        val gain: Float,
        val fadeInFrames: Long,
        val fadeOutFrames: Long,
        val loop: Boolean
    )

    data class StreamingResamplerState(
        var step: Double,
        var phase: Double = 0.0,
        var hasPrev: Boolean = false,
        var prevL: Float = 0f,
        var prevR: Float = 0f
    )

    suspend fun mixProjectToWav(
        context: Context,
        project: AutoEditorProject,
        totalDurationMs: Long,
        outputWavFile: File,
        onStatus: (String) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        val pcmWorkDir = File(outputWavFile.parentFile ?: context.cacheDir, "pcm_mix_${System.currentTimeMillis()}").apply {
            mkdirs()
        }
        try {
            runCatching {
                val durationMs = totalDurationMs.coerceAtLeast(500L)
                val totalFrames = msToFramesLong(durationMs).coerceAtLeast(1L)
                val sources = mutableListOf<PcmTrackSource>()

                // 1. Voiceover track
                val vo = project.voiceover
                if (vo != null && !project.voiceoverConfig.muted && project.voiceoverConfig.volume > 0f) {
                    currentCoroutineContext().ensureActive()
                    onStatus("Processing audio: decoding voiceover...")
                    val voPcm = File(pcmWorkDir, "vo.pcm")
                    val frames = decodeTo48kStereoPcmFile(
                        context = context,
                        uri = Uri.parse(vo.uriString),
                        outputPcmFile = voPcm,
                        maxDurationMs = durationMs
                    )
                    if (frames > 0L) {
                        sources += PcmTrackSource(
                            file = voPcm,
                            frameCount = frames,
                            timelineStartFrame = 0L,
                            gain = project.voiceoverConfig.volume,
                            fadeInFrames = msToFramesLong(project.voiceoverConfig.fadeInMs),
                            fadeOutFrames = msToFramesLong(project.voiceoverConfig.fadeOutMs),
                            loop = false
                        )
                    }
                }

                // 2. Background Music track
                val music = project.musicConfig
                if (music != null && !music.muted && music.volume > 0f) {
                    currentCoroutineContext().ensureActive()
                    onStatus("Processing audio: decoding background music...")
                    val musicPcm = File(pcmWorkDir, "music.pcm")
                    val decodeCapMs = if (music.loop) {
                        min(music.durationMs.coerceAtLeast(1000L), durationMs)
                    } else {
                        durationMs
                    }
                    val frames = decodeTo48kStereoPcmFile(
                        context = context,
                        uri = Uri.parse(music.uriString),
                        outputPcmFile = musicPcm,
                        maxDurationMs = decodeCapMs
                    )
                    if (frames > 0L) {
                        sources += PcmTrackSource(
                            file = musicPcm,
                            frameCount = frames,
                            timelineStartFrame = 0L,
                            gain = music.volume,
                            fadeInFrames = msToFramesLong(music.fadeInMs),
                            fadeOutFrames = msToFramesLong(music.fadeOutMs),
                            loop = music.loop
                        )
                    }
                }

                // 3. Sound Effects (SFX) at specific timestamps
                if (project.sfxClips.isNotEmpty()) {
                    onStatus("Processing audio: decoding ${project.sfxClips.size} sound effect(s)...")
                    project.sfxClips.forEachIndexed { idx, sfx ->
                        currentCoroutineContext().ensureActive()
                        if (sfx.muted || sfx.volume <= 0f) return@forEachIndexed
                        val sfxPcm = File(pcmWorkDir, "sfx_$idx.pcm")
                        val frames = decodeTo48kStereoPcmFile(
                            context = context,
                            uri = Uri.parse(sfx.uriString),
                            outputPcmFile = sfxPcm,
                            startMs = sfx.trimStartMs,
                            maxDurationMs = sfx.effectiveDurationMs
                        )
                        if (frames > 0L) {
                            sources += PcmTrackSource(
                                file = sfxPcm,
                                frameCount = frames,
                                timelineStartFrame = msToFramesLong(sfx.timelineStartMs),
                                gain = sfx.volume,
                                fadeInFrames = msToFramesLong(sfx.fadeInMs),
                                fadeOutFrames = msToFramesLong(sfx.fadeOutMs),
                                loop = false
                            )
                        }
                    }
                }

                // 4. Video clip original audio mixed underneath narration
                val activeAudioVideos = project.timelineClips.filter {
                    !it.isBlackGap && it.mediaType == MediaType.VIDEO && !it.muted && it.volume > 0f
                }
                if (activeAudioVideos.isNotEmpty()) {
                    activeAudioVideos.forEachIndexed { idx, clip ->
                        currentCoroutineContext().ensureActive()
                        onStatus("Processing audio: video clip ${idx + 1}/${activeAudioVideos.size}...")
                        val safeSpeed = clip.speed.coerceIn(0.25f, 4.0f)
                        val sourceWindowMs = (clip.trimEndMs - clip.trimStartMs).coerceAtLeast(0L)
                        if (sourceWindowMs <= 0L) return@forEachIndexed

                        val vPcm = File(pcmWorkDir, "vclip_$idx.pcm")
                        val decodedFrames = decodeTo48kStereoPcmFile(
                            context = context,
                            uri = Uri.parse(clip.uriString),
                            outputPcmFile = vPcm,
                            startMs = clip.trimStartMs,
                            maxDurationMs = sourceWindowMs,
                            speed = safeSpeed
                        )
                        val maxClipFrames = msToFramesLong(clip.durationMs)
                        val usableFrames = min(decodedFrames, maxClipFrames)
                        if (usableFrames > 0L) {
                            sources += PcmTrackSource(
                                file = vPcm,
                                frameCount = usableFrames,
                                timelineStartFrame = msToFramesLong(clip.startMs),
                                gain = clip.volume,
                                fadeInFrames = msToFramesLong(40L),
                                fadeOutFrames = msToFramesLong(40L),
                                loop = false
                            )
                        }
                    }
                }

                // 5. Stream-mix all PCM tracks chunk by chunk directly to WAV
                onStatus("Processing audio: mixing tracks & anti-clipping limiter...")
                mixSourcesToWavStreaming(
                    outputWavFile = outputWavFile,
                    totalFrames = totalFrames,
                    sources = sources
                )
                outputWavFile
            }
        } finally {
            runCatching { pcmWorkDir.deleteRecursively() }
        }
    }

    fun msToFramesLong(ms: Long): Long =
        (ms.coerceAtLeast(0L) * TARGET_SAMPLE_RATE.toLong()) / 1000L

    fun computeFadeGainEnvelope(
        trackFrameIndex: Long,
        playFrames: Long,
        baseGain: Float,
        fadeInFrames: Long,
        fadeOutFrames: Long
    ): Float {
        var env = baseGain
        if (fadeInFrames > 0L && trackFrameIndex < fadeInFrames) {
            env *= trackFrameIndex.toFloat() / fadeInFrames.toFloat()
        }
        if (fadeOutFrames > 0L && trackFrameIndex >= playFrames - fadeOutFrames) {
            val rem = (playFrames - trackFrameIndex).coerceAtLeast(0L)
            env *= rem.toFloat() / fadeOutFrames.toFloat()
        }
        return env
    }

    fun softLimitToPcm16(sample: Float): Short {
        val limited = if (abs(sample) > 0.85f) {
            tanh(sample.toDouble()).toFloat()
        } else {
            sample
        }
        return (limited.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
    }

    /**
     * Incrementally resamples an interleaved PCM buffer into 48kHz stereo floats while maintaining
     * exact phase continuity across MediaCodec output buffer boundaries.
     */
    fun resampleBufferToStereoPairs(
        input: FloatArray,
        srcChannels: Int,
        state: StreamingResamplerState,
        inSampleCount: Int = input.size,
        onFrame: (left: Float, right: Float) -> Unit
    ) {
        val ch = srcChannels.coerceAtLeast(1)
        val validSamples = inSampleCount.coerceIn(0, input.size)
        val inFrames = validSamples / ch
        if (inFrames <= 0) return

        val totalFrames = if (state.hasPrev) inFrames + 1 else inFrames

        fun getL(idx: Int): Float = if (state.hasPrev) {
            if (idx == 0) state.prevL else input[(idx - 1) * ch]
        } else {
            input[idx * ch]
        }

        fun getR(idx: Int): Float = if (state.hasPrev) {
            if (idx == 0) state.prevR else {
                val b = (idx - 1) * ch
                if (ch >= 2) input[b + 1] else input[b]
            }
        } else {
            val b = idx * ch
            if (ch >= 2) input[b + 1] else input[b]
        }

        if (totalFrames >= 2) {
            while (state.phase < (totalFrames - 1).toDouble()) {
                val idx0 = state.phase.toInt().coerceIn(0, totalFrames - 2)
                val idx1 = idx0 + 1
                val frac = (state.phase - idx0).toFloat()
                val l = getL(idx0) * (1f - frac) + getL(idx1) * frac
                val r = getR(idx0) * (1f - frac) + getR(idx1) * frac
                onFrame(l, r)
                state.phase += state.step
            }
            state.phase -= (totalFrames - 1).toDouble()
        }

        val lastBase = (inFrames - 1) * ch
        state.prevL = input[lastBase]
        state.prevR = if (ch >= 2) input[lastBase + 1] else input[lastBase]
        state.hasPrev = true
    }

    private suspend fun decodeTo48kStereoPcmFile(
        context: Context,
        uri: Uri,
        outputPcmFile: File,
        startMs: Long = 0L,
        maxDurationMs: Long = Long.MAX_VALUE,
        speed: Float = 1.0f
    ): Long {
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
            if (trackIndex < 0 || format == null) return 0L

            extractor.selectTrack(trackIndex)
            if (startMs > 0L) {
                extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return 0L
            var srcSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else TARGET_SAMPLE_RATE
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val safeSpeed = speed.coerceIn(0.25f, 4.0f)
            val maxOutFrames = if (maxDurationMs == Long.MAX_VALUE) {
                Long.MAX_VALUE
            } else {
                msToFramesLong((maxDurationMs / safeSpeed).toLong() + 100L)
            }

            val resamplerState = StreamingResamplerState(
                step = (srcSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()) * safeSpeed.toDouble()
            )
            var writtenFrames = 0L
            var floatScratch = FloatArray(0)
            val outBytes = ByteArray(IO_BUFFER_BYTES)
            val outByteBuf = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)
            var outByteCount = 0

            val bufferInfo = MediaCodec.BufferInfo()
            val startUs = startMs * 1000L
            val endUs = if (maxDurationMs == Long.MAX_VALUE) Long.MAX_VALUE else startUs + maxDurationMs * 1000L
            var inputDone = false
            var outputDone = false

            BufferedOutputStream(FileOutputStream(outputPcmFile), IO_BUFFER_BYTES).use { bos ->
                fun writeStereoSample(l: Float, r: Float) {
                    if (writtenFrames >= maxOutFrames) return
                    if (outByteCount + BYTES_PER_FRAME > outBytes.size) {
                        bos.write(outBytes, 0, outByteCount)
                        outByteCount = 0
                        outByteBuf.clear()
                    }
                    val lShort = (l.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
                    val rShort = (r.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
                    outByteBuf.putShort(lShort)
                    outByteBuf.putShort(rShort)
                    outByteCount += BYTES_PER_FRAME
                    writtenFrames++
                }

                while (!outputDone && writtenFrames < maxOutFrames) {
                    currentCoroutineContext().ensureActive()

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
                        resamplerState.step = (srcSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()) * safeSpeed.toDouble()
                    } else if (outIdx >= 0) {
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 && bufferInfo.presentationTimeUs >= startUs - 50_000L) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val count = shortBuf.remaining()
                            if (count > 0) {
                                if (floatScratch.size < count) {
                                    floatScratch = FloatArray(count)
                                }
                                for (i in 0 until count) {
                                    floatScratch[i] = shortBuf.get() / 32768f
                                }
                                resampleBufferToStereoPairs(
                                    input = floatScratch,
                                    srcChannels = srcChannels,
                                    state = resamplerState,
                                    inSampleCount = count
                                ) { l, r ->
                                    writeStereoSample(l, r)
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (bufferInfo.presentationTimeUs > endUs) {
                            outputDone = true
                        }
                    }
                }

                if (resamplerState.hasPrev && resamplerState.phase < 1.0 && writtenFrames < maxOutFrames) {
                    writeStereoSample(resamplerState.prevL, resamplerState.prevR)
                }

                if (outByteCount > 0) {
                    bos.write(outBytes, 0, outByteCount)
                }
                bos.flush()
            }
            writtenFrames
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun mixSourcesToWavStreaming(
        outputWavFile: File,
        totalFrames: Long,
        sources: List<PcmTrackSource>
    ) {
        val rafList = sources.mapNotNull { src ->
            runCatching { src to RandomAccessFile(src.file, "r") }.getOrNull()
        }
        val mixChunk = FloatArray(MIX_CHUNK_FRAMES * TARGET_CHANNELS)
        val readChunkBytes = ByteArray(MIX_CHUNK_FRAMES * BYTES_PER_FRAME)
        val outChunkBytes = ByteArray(IO_BUFFER_BYTES)
        val outByteBuf = ByteBuffer.wrap(outChunkBytes).order(ByteOrder.LITTLE_ENDIAN)

        try {
            BufferedOutputStream(FileOutputStream(outputWavFile), IO_BUFFER_BYTES).use { bos ->
                // Placeholder 44-byte WAV header
                bos.write(ByteArray(44))

                var chunkStartFrame = 0L
                while (chunkStartFrame < totalFrames) {
                    currentCoroutineContext().ensureActive()
                    val framesInChunk = min(MIX_CHUNK_FRAMES.toLong(), totalFrames - chunkStartFrame).toInt()
                    val sampleCountInChunk = framesInChunk * TARGET_CHANNELS
                    java.util.Arrays.fill(mixChunk, 0, sampleCountInChunk, 0f)

                    for ((src, raf) in rafList) {
                        if (src.frameCount <= 0L || src.timelineStartFrame >= totalFrames) continue
                        val playFrames = if (src.loop) {
                            totalFrames - src.timelineStartFrame
                        } else {
                            min(src.frameCount, totalFrames - src.timelineStartFrame)
                        }
                        if (playFrames <= 0L) continue

                        val trackTimelineEnd = src.timelineStartFrame + playFrames
                        val overlapStart = maxOf(chunkStartFrame, src.timelineStartFrame)
                        val overlapEnd = minOf(chunkStartFrame + framesInChunk, trackTimelineEnd)
                        if (overlapStart >= overlapEnd) continue

                        if (!src.loop) {
                            val trackFrameIdx = overlapStart - src.timelineStartFrame
                            val count = (overlapEnd - overlapStart).toInt()
                            val bytesNeeded = count * BYTES_PER_FRAME
                            raf.seek(trackFrameIdx * BYTES_PER_FRAME)
                            val bytesRead = readExactOrAvailable(raf, readChunkBytes, bytesNeeded)
                            val readableFrames = bytesRead / BYTES_PER_FRAME
                            val sb = ByteBuffer.wrap(readChunkBytes, 0, readableFrames * BYTES_PER_FRAME)
                                .order(ByteOrder.LITTLE_ENDIAN)
                                .asShortBuffer()
                            for (i in 0 until readableFrames) {
                                val tIdx = trackFrameIdx + i
                                val env = computeFadeGainEnvelope(
                                    tIdx, playFrames, src.gain, src.fadeInFrames, src.fadeOutFrames
                                )
                                val dstFrameInChunk = (overlapStart + i - chunkStartFrame).toInt()
                                val dstIdx = dstFrameInChunk * TARGET_CHANNELS
                                mixChunk[dstIdx] += (sb.get() / 32768f) * env
                                mixChunk[dstIdx + 1] += (sb.get() / 32768f) * env
                            }
                        } else {
                            // Looping track: read in contiguous loop segments to avoid per-frame seek
                            var curTimeline = overlapStart
                            while (curTimeline < overlapEnd) {
                                val tIdx = curTimeline - src.timelineStartFrame
                                val modStart = tIdx % src.frameCount
                                val availToLoopEnd = src.frameCount - modStart
                                val segFrames = min(overlapEnd - curTimeline, availToLoopEnd).toInt()
                                val bytesNeeded = segFrames * BYTES_PER_FRAME
                                raf.seek(modStart * BYTES_PER_FRAME)
                                val bytesRead = readExactOrAvailable(raf, readChunkBytes, bytesNeeded)
                                val readableFrames = bytesRead / BYTES_PER_FRAME
                                if (readableFrames <= 0) break
                                val sb = ByteBuffer.wrap(readChunkBytes, 0, readableFrames * BYTES_PER_FRAME)
                                    .order(ByteOrder.LITTLE_ENDIAN)
                                    .asShortBuffer()
                                for (i in 0 until readableFrames) {
                                    val env = computeFadeGainEnvelope(
                                        tIdx + i, playFrames, src.gain, src.fadeInFrames, src.fadeOutFrames
                                    )
                                    val dstFrameInChunk = (curTimeline + i - chunkStartFrame).toInt()
                                    val dstIdx = dstFrameInChunk * TARGET_CHANNELS
                                    mixChunk[dstIdx] += (sb.get() / 32768f) * env
                                    mixChunk[dstIdx + 1] += (sb.get() / 32768f) * env
                                }
                                curTimeline += readableFrames
                            }
                        }
                    }

                    // Write mixed chunk with soft-clipping limiter
                    var idx = 0
                    while (idx < sampleCountInChunk) {
                        outByteBuf.clear()
                        val batch = min(outChunkBytes.size / 2, sampleCountInChunk - idx)
                        for (j in 0 until batch) {
                            outByteBuf.putShort(softLimitToPcm16(mixChunk[idx + j]))
                        }
                        bos.write(outChunkBytes, 0, batch * 2)
                        idx += batch
                    }

                    chunkStartFrame += framesInChunk
                }
                bos.flush()
            }

            // Patch RIFF WAV header
            val dataBytesLong = totalFrames * BYTES_PER_FRAME.toLong()
            val dataBytes = dataBytesLong.coerceAtMost(Int.MAX_VALUE.toLong() - 36L).toInt()
            RandomAccessFile(outputWavFile, "rw").use { raf ->
                raf.seek(0)
                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                val byteRate = TARGET_SAMPLE_RATE * TARGET_CHANNELS * 2
                header.put("RIFF".toByteArray(Charsets.US_ASCII))
                header.putInt(36 + dataBytes)
                header.put("WAVE".toByteArray(Charsets.US_ASCII))
                header.put("fmt ".toByteArray(Charsets.US_ASCII))
                header.putInt(16)
                header.putShort(1)
                header.putShort(TARGET_CHANNELS.toShort())
                header.putInt(TARGET_SAMPLE_RATE)
                header.putInt(byteRate)
                header.putShort((TARGET_CHANNELS * 2).toShort())
                header.putShort(16)
                header.put("data".toByteArray(Charsets.US_ASCII))
                header.putInt(dataBytes)
                raf.write(header.array())
            }
        } finally {
            rafList.forEach { (_, raf) -> runCatching { raf.close() } }
        }
    }

    private fun readExactOrAvailable(raf: RandomAccessFile, dest: ByteArray, length: Int): Int {
        var total = 0
        while (total < length) {
            val read = raf.read(dest, total, length - total)
            if (read <= 0) break
            total += read
        }
        return total
    }
}
