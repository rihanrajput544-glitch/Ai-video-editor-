package com.example

import com.example.model.AspectRatioPreset
import com.example.model.AutoEditorProject
import com.example.model.ExportConfig
import com.example.model.ExportFormat
import com.example.model.ExportResolutionPreset
import com.example.model.MediaType
import com.example.model.MusicTrackConfig
import com.example.model.SfxClip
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
}
