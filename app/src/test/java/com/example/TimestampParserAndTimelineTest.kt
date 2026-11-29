package com.example

import com.example.engine.ClipTransformMath
import com.example.engine.SrtParser
import com.example.engine.TimelineGenerator
import com.example.engine.TimestampParser
import com.example.model.AssetParseStatus
import com.example.model.KenBurnsPreset
import com.example.model.MediaType
import com.example.model.OpeningGapMode
import com.example.model.ProjectSettings
import com.example.model.StoryboardAsset
import com.example.model.TimelineClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampParserAndTimelineTest {

    @Test
    fun `extracts required prompt filenames accurately`() {
        val cases = listOf(
            "0-00.png" to 0L,
            "0-03.png" to 3_000L,
            "0-06.jpg" to 6_000L,
            "0-10.webp" to 10_000L,
            "1-15.png" to 75_000L,
            "2-30.mp4" to 150_000L
        )
        cases.forEach { (name, expectedMs) ->
            val result = TimestampParser.parseFilename(name)
            assertTrue("Expected Success for $name but got $result", result is TimestampParser.ParseOutcome.Success)
            assertEquals(expectedMs, (result as TimestampParser.ParseOutcome.Success).timestampMs)
        }
    }

    @Test
    fun `rejects invalid filenames and unsupported formats`() {
        val invalid = TimestampParser.parseFilename("vacation_photo.png")
        assertTrue(invalid is TimestampParser.ParseOutcome.Invalid)
        assertEquals(AssetParseStatus.INVALID_FILENAME, (invalid as TimestampParser.ParseOutcome.Invalid).status)

        val badSeconds = TimestampParser.parseFilename("0-75.png")
        assertTrue(badSeconds is TimestampParser.ParseOutcome.Invalid)
        assertEquals(AssetParseStatus.INVALID_FILENAME, (badSeconds as TimestampParser.ParseOutcome.Invalid).status)

        val unsupported = TimestampParser.parseFilename("0-05.gif")
        assertTrue(unsupported is TimestampParser.ParseOutcome.Invalid)
        assertEquals(AssetParseStatus.UNSUPPORTED_FORMAT, (unsupported as TimestampParser.ParseOutcome.Invalid).status)
    }

    @Test
    fun `sorts out-of-order assets and calculates durations synchronized to voiceover`() {
        val rawAssets = listOf(
            StoryboardAsset(uriString = "u6", displayName = "2-30.mp4", mediaType = MediaType.VIDEO, detectedTimestampMs = 150_000L, durationMs = 40_000L),
            StoryboardAsset(uriString = "u3", displayName = "0-06.jpg", mediaType = MediaType.IMAGE, detectedTimestampMs = 6_000L),
            StoryboardAsset(uriString = "u1", displayName = "0-00.png", mediaType = MediaType.IMAGE, detectedTimestampMs = 0L),
            StoryboardAsset(uriString = "u5", displayName = "1-15.png", mediaType = MediaType.IMAGE, detectedTimestampMs = 75_000L),
            StoryboardAsset(uriString = "u2", displayName = "0-03.png", mediaType = MediaType.IMAGE, detectedTimestampMs = 3_000L),
            StoryboardAsset(uriString = "u4", displayName = "0-10.webp", mediaType = MediaType.IMAGE, detectedTimestampMs = 10_000L)
        )

        val analysis = TimestampParser.analyzeAssets(rawAssets)
        assertEquals(6, analysis.validAssets.size)
        assertTrue(analysis.duplicateGroups.isEmpty())
        assertFalse(analysis.hasOpeningGap)

        val voiceoverDurationMs = 180_000L // 3:00
        val timeline = TimelineGenerator.generate(
            assets = analysis.validAssets,
            voiceoverDurationMs = voiceoverDurationMs,
            settings = ProjectSettings()
        )

        assertEquals(6, timeline.clips.size)
        assertEquals(180_000L, timeline.totalDurationMs)

        assertEquals(0L to 3_000L, timeline.clips[0].startMs to timeline.clips[0].endMs)
        assertEquals(3_000L to 6_000L, timeline.clips[1].startMs to timeline.clips[1].endMs)
        assertEquals(6_000L to 10_000L, timeline.clips[2].startMs to timeline.clips[2].endMs)
        assertEquals(10_000L to 75_000L, timeline.clips[3].startMs to timeline.clips[3].endMs)
        assertEquals(75_000L to 150_000L, timeline.clips[4].startMs to timeline.clips[4].endMs)
        // Final clip continues until end of voiceover
        assertEquals(150_000L to 180_000L, timeline.clips[5].startMs to timeline.clips[5].endMs)
        assertEquals(30_000L, timeline.clips[5].durationMs)
    }

    @Test
    fun `detects duplicate timestamps accurately`() {
        val assets = listOf(
            StoryboardAsset(uriString = "a", displayName = "0-00.png", mediaType = MediaType.IMAGE, detectedTimestampMs = 0L),
            StoryboardAsset(uriString = "b", displayName = "0-05.png", mediaType = MediaType.IMAGE, detectedTimestampMs = 5_000L),
            StoryboardAsset(uriString = "c", displayName = "0-05.jpg", mediaType = MediaType.IMAGE, detectedTimestampMs = 5_000L)
        )
        val analysis = TimestampParser.analyzeAssets(assets)
        assertEquals(1, analysis.duplicateGroups.size)
        assertTrue(analysis.duplicateGroups.containsKey(5_000L))
        assertEquals(1, analysis.validAssets.size) // 0-00.png is valid; the two 0-05 items are in conflict
    }

    @Test
    fun `handles opening gap with black frame or extending first asset`() {
        val assets = listOf(
            StoryboardAsset(uriString = "a", displayName = "0-04.png", mediaType = MediaType.IMAGE, detectedTimestampMs = 4_000L)
        )
        val blackGapTimeline = TimelineGenerator.generate(
            assets = assets,
            voiceoverDurationMs = 10_000L,
            settings = ProjectSettings(openingGapMode = OpeningGapMode.BLACK_FRAME)
        )
        assertEquals(2, blackGapTimeline.clips.size)
        assertTrue(blackGapTimeline.clips[0].isBlackGap)
        assertEquals(0L to 4_000L, blackGapTimeline.clips[0].startMs to blackGapTimeline.clips[0].endMs)
        assertEquals(4_000L to 10_000L, blackGapTimeline.clips[1].startMs to blackGapTimeline.clips[1].endMs)

        val extendedTimeline = TimelineGenerator.generate(
            assets = assets,
            voiceoverDurationMs = 10_000L,
            settings = ProjectSettings(openingGapMode = OpeningGapMode.EXTEND_FIRST)
        )
        assertEquals(1, extendedTimeline.clips.size)
        assertFalse(extendedTimeline.clips[0].isBlackGap)
        assertEquals(0L to 10_000L, extendedTimeline.clips[0].startMs to extendedTimeline.clips[0].endMs)
    }

    @Test
    fun `clamps assets beyond voiceover duration when locked`() {
        val assets = listOf(
            StoryboardAsset(uriString = "a", displayName = "0-00.png", mediaType = MediaType.IMAGE, detectedTimestampMs = 0L),
            StoryboardAsset(uriString = "b", displayName = "0-25.png", mediaType = MediaType.IMAGE, detectedTimestampMs = 25_000L)
        )
        val clamped = TimelineGenerator.generate(
            assets = assets,
            voiceoverDurationMs = 20_000L,
            settings = ProjectSettings(allowExceedVoiceover = false)
        )
        assertEquals(1, clamped.clips.size)
        assertEquals(20_000L, clamped.totalDurationMs)
        assertTrue(clamped.warnings.isNotEmpty())
    }

    @Test
    fun `parses and serializes SRT subtitles`() {
        val srt = """
            1
            00:00:01,500 --> 00:00:04,000
            Welcome to AutoEditor V2.

            2
            00:00:05,000 --> 00:00:08,250
            Everything runs locally.
        """.trimIndent()

        val cues = SrtParser.parse(srt)
        assertEquals(2, cues.size)
        assertEquals(1_500L, cues[0].startMs)
        assertEquals(4_000L, cues[0].endMs)
        assertEquals("Welcome to AutoEditor V2.", cues[0].text)

        val roundtrip = SrtParser.parse(SrtParser.serialize(cues))
        assertEquals(2, roundtrip.size)
        assertEquals(cues[1].text, roundtrip[1].text)
    }

    @Test
    fun `ken burns transform math interpolates zoom in smoothly`() {
        val clip = TimelineClip(
            sourceAssetId = "id",
            uriString = "u",
            displayName = "0-00.png",
            mediaType = MediaType.IMAGE,
            startMs = 0L,
            endMs = 5_000L,
            kenBurnsPreset = KenBurnsPreset.ZOOM_IN
        )
        val startT = ClipTransformMath.evaluateAtProgress(clip, 0f)
        val endT = ClipTransformMath.evaluateAtProgress(clip, 1f)
        assertEquals(1.0f, startT.scaleX, 0.001f)
        assertEquals(1.18f, endT.scaleX, 0.001f)
    }
}
