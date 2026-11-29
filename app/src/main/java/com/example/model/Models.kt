package com.example.model

import com.squareup.moshi.JsonClass
import java.util.UUID

enum class MediaType {
    IMAGE,
    VIDEO
}

enum class AssetParseStatus {
    VALID,
    DUPLICATE_TIMESTAMP,
    INVALID_FILENAME,
    UNSUPPORTED_FORMAT,
    CORRUPT_MEDIA
}

enum class KenBurnsPreset(val label: String) {
    NONE("No movement"),
    ZOOM_IN("Slow zoom in"),
    ZOOM_OUT("Slow zoom out"),
    PAN_LEFT("Pan left"),
    PAN_RIGHT("Pan right"),
    PAN_UP("Pan up"),
    PAN_DOWN("Pan down")
}

enum class FitMode(val label: String) {
    FIT("Fit"),
    FILL("Fill")
}

enum class AspectRatioPreset(
    val label: String,
    val ratio: Float,
    val defaultWidth: Int,
    val defaultHeight: Int
) {
    RATIO_16_9("16:9", 16f / 9f, 1920, 1080),
    RATIO_9_16("9:16", 9f / 16f, 1080, 1920),
    RATIO_1_1("1:1", 1f, 1080, 1080)
}

enum class OpeningGapMode(val label: String) {
    BLACK_FRAME("Fill opening gap with black background"),
    EXTEND_FIRST("Extend first asset to 00:00")
}

enum class SubtitleAlignment(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right")
}

enum class SubtitleVerticalPosition(val label: String) {
    TOP("Top"),
    MIDDLE("Middle"),
    BOTTOM("Bottom")
}

enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    MP4_H264("MP4 (H.264 / AAC)", "mp4", "video/mp4"),
    WEBM("WebM (VP8/VP9)", "webm", "video/webm")
}

enum class ExportResolutionPreset(val label: String, val width: Int, val height: Int) {
    FHD_1080P("1920 × 1080 (Full HD)", 1920, 1080),
    VERTICAL_1080X1920("1080 × 1920 (Vertical)", 1080, 1920),
    HD_720P("1280 × 720 (HD)", 1280, 720),
    SQUARE_1080("1080 × 1080 (Square)", 1080, 1080),
    CUSTOM("Custom resolution", 1920, 1080)
}

@JsonClass(generateAdapter = true)
data class VoiceoverAsset(
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val sampleRate: Int = 44100,
    val channelCount: Int = 1,
    val fileSizeBytes: Long = 0L,
    val waveformPeaks: List<Float> = emptyList()
)

@JsonClass(generateAdapter = true)
data class StoryboardAsset(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val displayName: String,
    val mediaType: MediaType,
    val detectedTimestampMs: Long? = null,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val fileSizeBytes: Long = 0L,
    val parseStatus: AssetParseStatus = AssetParseStatus.VALID,
    val parseMessage: String? = null
)

@JsonClass(generateAdapter = true)
data class TimelineClip(
    val id: String = UUID.randomUUID().toString(),
    val sourceAssetId: String,
    val uriString: String,
    val displayName: String,
    val mediaType: MediaType,
    val isBlackGap: Boolean = false,
    val startMs: Long,
    val endMs: Long,
    val sourceDurationMs: Long = 0L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val speed: Float = 1.0f,
    val volume: Float = 0.65f,
    val muted: Boolean = false,
    val scale: Float = 1.0f,
    val zoom: Float = 1.0f,
    val positionX: Float = 0f,
    val positionY: Float = 0f,
    val rotationDegrees: Float = 0f,
    val fitMode: FitMode = FitMode.FILL,
    val kenBurnsPreset: KenBurnsPreset = KenBurnsPreset.NONE
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

@JsonClass(generateAdapter = true)
data class VoiceoverTrackConfig(
    val volume: Float = 1.0f,
    val muted: Boolean = false,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L
)

@JsonClass(generateAdapter = true)
data class MusicTrackConfig(
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val volume: Float = 0.25f,
    val muted: Boolean = false,
    val loop: Boolean = true,
    val fadeInMs: Long = 1000L,
    val fadeOutMs: Long = 1500L,
    val waveformPeaks: List<Float> = emptyList()
)

@JsonClass(generateAdapter = true)
data class SfxClip(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val displayName: String,
    val sourceDurationMs: Long,
    val timelineStartMs: Long,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = sourceDurationMs,
    val volume: Float = 0.8f,
    val muted: Boolean = false,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L
) {
    val effectiveDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(100L)
}

@JsonClass(generateAdapter = true)
data class SubtitleCue(
    val id: String = UUID.randomUUID().toString(),
    val startMs: Long,
    val endMs: Long,
    val text: String
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

@JsonClass(generateAdapter = true)
data class SubtitleStyle(
    val fontName: String = "Plus Jakarta Sans",
    val fontSizeSp: Float = 28f,
    val textColorArgb: Int = 0xFFFFFFFF.toInt(),
    val outlineEnabled: Boolean = true,
    val outlineColorArgb: Int = 0xFF000000.toInt(),
    val outlineWidth: Float = 4f,
    val backgroundEnabled: Boolean = true,
    val backgroundColorArgb: Int = 0xFF090B10.toInt(),
    val backgroundAlpha: Float = 0.72f,
    val alignment: SubtitleAlignment = SubtitleAlignment.CENTER,
    val verticalPosition: SubtitleVerticalPosition = SubtitleVerticalPosition.BOTTOM,
    val verticalMarginPercent: Float = 10f
)

@JsonClass(generateAdapter = true)
data class ProjectSettings(
    val allowExceedVoiceover: Boolean = false,
    val openingGapMode: OpeningGapMode = OpeningGapMode.BLACK_FRAME
)

@JsonClass(generateAdapter = true)
data class ExportConfig(
    val format: ExportFormat = ExportFormat.MP4_H264,
    val resolutionPreset: ExportResolutionPreset = ExportResolutionPreset.FHD_1080P,
    val customWidth: Int = 1920,
    val customHeight: Int = 1080,
    val fps: Int = 30
) {
    fun resolvedWidth(): Int {
        val raw = if (resolutionPreset == ExportResolutionPreset.CUSTOM) customWidth else resolutionPreset.width
        return (raw.coerceIn(240, 3840) / 2) * 2
    }

    fun resolvedHeight(): Int {
        val raw = if (resolutionPreset == ExportResolutionPreset.CUSTOM) customHeight else resolutionPreset.height
        return (raw.coerceIn(240, 3840) / 2) * 2
    }
}

@JsonClass(generateAdapter = true)
data class AutoEditorProject(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Untitled Sync Project",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val voiceover: VoiceoverAsset? = null,
    val storyboardAssets: List<StoryboardAsset> = emptyList(),
    val timelineClips: List<TimelineClip> = emptyList(),
    val voiceoverConfig: VoiceoverTrackConfig = VoiceoverTrackConfig(),
    val musicConfig: MusicTrackConfig? = null,
    val sfxClips: List<SfxClip> = emptyList(),
    val subtitleCues: List<SubtitleCue> = emptyList(),
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_16_9,
    val projectSettings: ProjectSettings = ProjectSettings(),
    val exportConfig: ExportConfig = ExportConfig()
) {
    val totalTimelineDurationMs: Long
        get() {
            val voDur = voiceover?.durationMs ?: 0L
            val clipsEnd = timelineClips.maxOfOrNull { it.endMs } ?: 0L
            return if (projectSettings.allowExceedVoiceover) maxOf(voDur, clipsEnd) else voDur.coerceAtLeast(clipsEnd.takeIf { voDur == 0L } ?: voDur)
        }
}
