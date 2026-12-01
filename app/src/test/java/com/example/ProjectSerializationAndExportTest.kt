package com.example

import com.example.engine.ExportEngine
import com.example.engine.LocalAudioMixer
import com.example.engine.TimelineGenerator
import com.example.engine.TimestampParser
import com.example.model.AspectRatioPreset
import com.example.model.AutoEditorProject
import com.example.model.ExportConfig
import com.example.model.ExportFormat
import com.example.model.ExportResolutionPreset
import com.example.model.MediaType
import com.example.model.MusicTrackConfig
import com.example.model.ProjectSettings
import com.example.model.SfxClip
import com.example.model.StoryboardAsset
import com.example.model.SubtitleCue
import com.example.model.TimelineClip
import com.example.model.VoiceoverAsset
import com.example.utils.FileValidation
import com.example.utils.TimeFormatter
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectSerializationAndExportTest {

    @Test
    fun `moshi serializes and restores complete AutoEditorProject`() {
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val adapter = moshi.adapter(AutoEditorProject::class.java)

        val original = AutoEditorProject(
            name = "Launch Demo",
            voiceover = VoiceoverAsset("content://vo.wav", "vo.wav", 45_000L, 48000, 2, 102400L),
            timelineClips = listOf(
                TimelineClip(
                    sourceAssetId = "a1",
                    uriString = "content://0-00.png",
                    displayName = "0-00.png",
                    mediaType = MediaType.IMAGE,
                    startMs = 0L,
                    endMs = 15_000L
                ),
                TimelineClip(
                    sourceAssetId = "a2",
                    uriString = "content://0-15.mp4",
                    displayName = "0-15.mp4",
                    mediaType = MediaType.VIDEO,
                    startMs = 15_000L,
                    endMs = 45_000L,
                    sourceDurationMs = 40_000L,
                    trimStartMs = 2_000L,
                    trimEndMs = 32_000L,
                    speed = 1.0f,
                    volume = 0.4f
                )
            ),
            musicConfig = MusicTrackConfig("content://bgm.mp3", "bgm.mp3", 120_000L, volume = 0.2f),
            sfxClips = listOf(SfxClip(uriString = "content://whoosh.wav", displayName = "whoosh.wav", sourceDurationMs = 900L, timelineStartMs = 14_500L)),
            subtitleCues = listOf(SubtitleCue(startMs = 1_000L, endMs = 4_000L, text = "AutoEditor V2")),
            aspectRatio = AspectRatioPreset.RATIO_9_16,
            exportConfig = ExportConfig(ExportFormat.MP4_H264, ExportResolutionPreset.VERTICAL_1080X1920, fps = 60)
        )

        val json = adapter.toJson(original)
        val restored = adapter.fromJson(json)

        assertNotNull(restored)
        assertEquals(original.id, restored?.id)
        assertEquals("Launch Demo", restored?.name)
        assertEquals(45_000L, restored?.totalTimelineDurationMs)
        assertEquals(2, restored?.timelineClips?.size)
        assertEquals(1, restored?.sfxClips?.size)
        assertEquals("AutoEditor V2", restored?.subtitleCues?.first()?.text)
        assertEquals(60, restored?.exportConfig?.fps)
    }

    @Test
    fun `export config enforces even pixel dimensions for H264 encoders`() {
        val customOdd = ExportConfig(
            resolutionPreset = ExportResolutionPreset.CUSTOM,
            customWidth = 1081,
            customHeight = 1919
        )
        assertEquals(1080, customOdd.resolvedWidth())
        assertEquals(1918, customOdd.resolvedHeight())
    }

    @Test
    fun `file validation identifies supported images videos and audio`() {
        assertEquals(MediaType.IMAGE, FileValidation.detectStoryboardMediaType("0-00.png"))
        assertEquals(MediaType.IMAGE, FileValidation.detectStoryboardMediaType("0-03.JPEG"))
        assertEquals(MediaType.IMAGE, FileValidation.detectStoryboardMediaType("0-10.webp"))
        assertEquals(MediaType.VIDEO, FileValidation.detectStoryboardMediaType("1-15.mp4"))
        assertEquals(MediaType.VIDEO, FileValidation.detectStoryboardMediaType("2-30.webm"))
        assertNull(FileValidation.detectStoryboardMediaType("0-00.gif"))

        assertTrue(FileValidation.isSupportedVoiceoverAudio("narration.mp3"))
        assertTrue(FileValidation.isSupportedVoiceoverAudio("narration.WAV"))
        assertFalse(FileValidation.isSupportedVoiceoverAudio("notes.txt"))
    }

    @Test
    fun `time formatter formats mm ss tenths and srt timestamps`() {
        assertEquals("01:15", TimeFormatter.formatTimestamp(75_000L, includeTenths = false))
        assertEquals("01:15.4", TimeFormatter.formatTimestamp(75_400L, includeTenths = true))
        assertEquals("00:02:30,500", TimeFormatter.formatSrtTimestamp(150_500L))
    }

    @Test
    fun `buildOutputFileName creates clean MP4 and WebM filenames`() {
        assertEquals(
            "AutoEditor_Final_Video.mp4",
            ExportEngine.buildOutputFileName("Untitled Sync Project", ExportFormat.MP4_H264)
        )
        assertEquals(
            "AutoEditor_Product_Demo_1.mp4",
            ExportEngine.buildOutputFileName("Product Demo #1!", ExportFormat.MP4_H264)
        )
        assertEquals(
            "AutoEditor_Final_Video.webm",
            ExportEngine.buildOutputFileName("   ", ExportFormat.WEBM)
        )
    }

    @Test
    fun `resolveEffectiveFormat uses MP4 when supported and falls back to WebM if unavailable`() {
        val bothSupported = ExportEngine.CodecSupportReport(
            mp4H264Supported = true,
            aacSupported = true,
            webmVideoSupported = true,
            webmAudioSupported = true,
            webmExportSupported = true,
            webmLimitationReason = null
        )
        assertEquals(ExportFormat.MP4_H264, ExportEngine.resolveEffectiveFormat(ExportFormat.MP4_H264, bothSupported))
        assertEquals(ExportFormat.WEBM, ExportEngine.resolveEffectiveFormat(ExportFormat.WEBM, bothSupported))

        val onlyWebmSupported = bothSupported.copy(mp4H264Supported = false)
        assertEquals(ExportFormat.WEBM, ExportEngine.resolveEffectiveFormat(ExportFormat.MP4_H264, onlyWebmSupported))

        val onlyMp4Supported = bothSupported.copy(webmVideoSupported = false, webmExportSupported = false)
        assertEquals(ExportFormat.MP4_H264, ExportEngine.resolveEffectiveFormat(ExportFormat.WEBM, onlyMp4Supported))

        val noneSupported = onlyMp4Supported.copy(mp4H264Supported = false)
        assertNull(ExportEngine.resolveEffectiveFormat(ExportFormat.MP4_H264, noneSupported))
    }

    @Test
    fun `computeVisualSegments synchronizes three storyboard images and fills timeline gaps`() {
        val assets = listOf(
            StoryboardAsset(
                id = "1",
                uriString = "content://0-00.png",
                displayName = "0-00.png",
                mediaType = MediaType.IMAGE,
                detectedTimestampMs = (TimestampParser.parseFilename("0-00.png") as TimestampParser.ParseOutcome.Success).timestampMs
            ),
            StoryboardAsset(
                id = "2",
                uriString = "content://0-04.jpg",
                displayName = "0-04.jpg",
                mediaType = MediaType.IMAGE,
                detectedTimestampMs = (TimestampParser.parseFilename("0-04.jpg") as TimestampParser.ParseOutcome.Success).timestampMs
            ),
            StoryboardAsset(
                id = "3",
                uriString = "content://0-09.webp",
                displayName = "0-09.webp",
                mediaType = MediaType.IMAGE,
                detectedTimestampMs = (TimestampParser.parseFilename("0-09.webp") as TimestampParser.ParseOutcome.Success).timestampMs
            )
        )
        val generated = TimelineGenerator.generate(assets, voiceoverDurationMs = 15_000L, settings = ProjectSettings())
        assertEquals(3, generated.clips.size)

        // Simulate an intermediate non-ripple gap by dropping the middle clip and extending total duration
        val gappedClips = listOf(generated.clips[0], generated.clips[2])
        val segments = ExportEngine.computeVisualSegments(gappedClips, totalDurationMs = 16_000L)

        // Should contain: clip1 (0..4000), black gap (4000..9000), clip3 (9000..15000), trailing black gap (15000..16000)
        assertEquals(4, segments.size)
        assertEquals(4_000L, segments[0].durationMs)
        assertNull(segments[1].clip)
        assertEquals(5_000L, segments[1].durationMs)
        assertEquals(6_000L, segments[2].durationMs)
        assertNull(segments[3].clip)
        assertEquals(1_000L, segments[3].durationMs)
        assertEquals(16_000L, segments.sumOf { it.durationMs })
    }

    @Test
    fun `ExportProgressState enables download and save only after verified completed render`() {
        val initial = ExportEngine.ExportProgressState()
        assertFalse(initial.hasRenderedVideo)

        val exporting = initial.copy(
            isExporting = true,
            stage = ExportEngine.ExportStage.ENCODING,
            progressPercent = 65
        )
        assertFalse(exporting.hasRenderedVideo)

        val failed = initial.copy(
            isExporting = false,
            stage = ExportEngine.ExportStage.FAILED,
            errorMessage = "Insufficient space"
        )
        assertFalse(failed.hasRenderedVideo)

        val zeroBytesCompleted = ExportEngine.ExportProgressState(
            isExporting = false,
            stage = ExportEngine.ExportStage.COMPLETED,
            progressPercent = 100,
            outputFileName = "AutoEditor_Final_Video.mp4",
            outputFilePath = "/data/user/0/com.example/files/exports/out.mp4",
            outputFileSizeBytes = 0L
        )
        assertFalse(zeroBytesCompleted.hasRenderedVideo)

        val completed = ExportEngine.ExportProgressState(
            isExporting = false,
            stage = ExportEngine.ExportStage.COMPLETED,
            progressPercent = 100,
            outputFileName = "AutoEditor_Final_Video.mp4",
            outputFilePath = "/data/user/0/com.example/files/exports/out.mp4",
            outputFileSizeBytes = 2_450_000L,
            outputDurationMs = 15_000L,
            outputUriString = "content://media/external/video/123",
            hasVerifiedAudioTrack = true
        )
        assertTrue(completed.hasRenderedVideo)
        assertEquals("Preparing video...", ExportEngine.ExportStage.PREPARING_MEDIA.label)
        assertEquals("Rendering video...", ExportEngine.ExportStage.ENCODING.label)
        assertEquals("Video rendered successfully.", ExportEngine.ExportStage.COMPLETED.label)
    }

    @Test
    fun `computeVisualSegments preserves all 193 assets and exact 8m50s duration`() {
        val totalDurationMs = 530_000L // 8m50s
        val assetCount = 193
        val assets = (0 until assetCount).map { idx ->
            val startSec = (idx * 530) / assetCount
            val min = startSec / 60
            val sec = startSec % 60
            val ext = if (idx % 12 == 0) "mp4" else "jpg"
            val name = "%d-%02d_clip_%03d.%s".format(min, sec, idx + 1, ext)
            StoryboardAsset(
                id = "asset_$idx",
                uriString = "content://media/$name",
                displayName = name,
                mediaType = if (ext == "mp4") MediaType.VIDEO else MediaType.IMAGE,
                detectedTimestampMs = idx.toLong() * (totalDurationMs / assetCount)
            )
        }

        val generated = TimelineGenerator.generate(
            assets = assets,
            voiceoverDurationMs = totalDurationMs,
            settings = ProjectSettings()
        )
        assertEquals(assetCount, generated.clips.size)

        val segments = ExportEngine.computeVisualSegments(generated.clips, totalDurationMs)
        val nonGapClips = segments.mapNotNull { it.clip }
        assertEquals(assetCount, nonGapClips.size)
        assertEquals(assets.map { it.id }, nonGapClips.map { it.sourceAssetId })
        assertEquals(totalDurationMs, segments.sumOf { it.durationMs })

        val est1080pBytes = ExportEngine.estimateRequiredStorageBytes(totalDurationMs, 1920, 1080)
        assertTrue("Expected >300MB estimate for 8m50s 1080p render", est1080pBytes > 300L * 1024L * 1024L)
    }

    @Test
    fun `streaming audio resampler maintains chunk continuity fade envelope and soft clipping`() {
        val step441To48k = 44_100.0 / LocalAudioMixer.TARGET_SAMPLE_RATE.toDouble()
        val state = LocalAudioMixer.StreamingResamplerState(step = step441To48k)

        // Feed mono 44.1kHz frames split across two MediaCodec-style chunks
        val chunk1 = FloatArray(441) { i -> kotlin.math.sin(2.0 * Math.PI * i / 441.0).toFloat() * 0.5f }
        val chunk2 = FloatArray(441) { i -> kotlin.math.sin(2.0 * Math.PI * (i + 441) / 441.0).toFloat() * 0.5f }

        val outLeft = mutableListOf<Float>()
        val outRight = mutableListOf<Float>()
        LocalAudioMixer.resampleBufferToStereoPairs(chunk1, srcChannels = 1, state = state, inSampleCount = chunk1.size) { l, r ->
            outLeft += l
            outRight += r
        }
        LocalAudioMixer.resampleBufferToStereoPairs(chunk2, srcChannels = 1, state = state, inSampleCount = chunk2.size) { l, r ->
            outLeft += l
            outRight += r
        }

        // ~20ms of 44.1kHz resampled to 48kHz yields ~960 frames
        assertTrue(outLeft.size in 955..962)
        assertEquals(outLeft, outRight)

        // Fade envelope check
        assertEquals(0f, LocalAudioMixer.computeFadeGainEnvelope(0L, 1000L, 1.0f, 100L, 100L), 0.001f)
        assertEquals(1.0f, LocalAudioMixer.computeFadeGainEnvelope(500L, 1000L, 1.0f, 100L, 100L), 0.001f)
        assertEquals(0.5f, LocalAudioMixer.computeFadeGainEnvelope(950L, 1000L, 1.0f, 100L, 100L), 0.01f)

        // Soft limiter prevents integer wraparound on hot multi-track sums
        val loudPositive = LocalAudioMixer.softLimitToPcm16(2.5f)
        val loudNegative = LocalAudioMixer.softLimitToPcm16(-2.5f)
        assertTrue(loudPositive in 30_000..32_767)
        assertTrue(loudNegative in -32_768..-30_000)
    }
}
