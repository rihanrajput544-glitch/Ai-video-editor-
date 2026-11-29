package com.example.engine

import com.example.model.AssetParseStatus
import com.example.model.MediaType
import com.example.model.OpeningGapMode
import com.example.model.ProjectSettings
import com.example.model.StoryboardAsset
import com.example.model.TimelineClip
import com.example.utils.TimeFormatter

object TimelineGenerator {

    data class GenerationResult(
        val clips: List<TimelineClip>,
        val warnings: List<String>,
        val totalDurationMs: Long
    )

    fun generate(
        assets: List<StoryboardAsset>,
        voiceoverDurationMs: Long,
        settings: ProjectSettings
    ): GenerationResult {
        val warnings = mutableListOf<String>()
        if (voiceoverDurationMs <= 0L) {
            return GenerationResult(
                clips = emptyList(),
                warnings = listOf("Voiceover duration must be greater than 0 seconds."),
                totalDurationMs = 0L
            )
        }

        val usableAssets = assets
            .filter { it.parseStatus == AssetParseStatus.VALID && it.detectedTimestampMs != null }
            .sortedBy { it.detectedTimestampMs!! }

        if (usableAssets.isEmpty()) {
            return GenerationResult(
                clips = emptyList(),
                warnings = listOf("No valid timestamped storyboard assets available."),
                totalDurationMs = voiceoverDurationMs
            )
        }

        val clips = mutableListOf<TimelineClip>()

        // Check for assets starting at or after voiceover duration
        val filteredAssets = if (settings.allowExceedVoiceover) {
            usableAssets
        } else {
            val dropped = usableAssets.filter { it.detectedTimestampMs!! >= voiceoverDurationMs }
            if (dropped.isNotEmpty()) {
                warnings += "${dropped.size} asset(s) start after the voiceover ends (${TimeFormatter.formatTimestamp(voiceoverDurationMs)}) and were excluded. Enable 'Allow exceeding voiceover' in settings to keep them."
            }
            usableAssets.filter { it.detectedTimestampMs!! < voiceoverDurationMs }
        }

        if (filteredAssets.isEmpty()) {
            return GenerationResult(
                clips = emptyList(),
                warnings = warnings + "All storyboard assets start after the voiceover ends.",
                totalDurationMs = voiceoverDurationMs
            )
        }

        // Opening gap handling when first asset starts after 00:00
        val firstStart = filteredAssets.first().detectedTimestampMs!!
        var overrideFirstStartMs: Long? = null
        if (firstStart > 0L) {
            when (settings.openingGapMode) {
                OpeningGapMode.BLACK_FRAME -> {
                    clips += TimelineClip(
                        sourceAssetId = "black-gap-opening",
                        uriString = "",
                        displayName = "Black Intro Gap",
                        mediaType = MediaType.IMAGE,
                        isBlackGap = true,
                        startMs = 0L,
                        endMs = firstStart
                    )
                }
                OpeningGapMode.EXTEND_FIRST -> {
                    overrideFirstStartMs = 0L
                }
            }
        }

        val lastAssetEndDefault = if (settings.allowExceedVoiceover) {
            val last = filteredAssets.last()
            val lastTs = if (filteredAssets.size == 1 && overrideFirstStartMs != null) overrideFirstStartMs else last.detectedTimestampMs!!
            val tailDuration = if (last.mediaType == MediaType.VIDEO && last.durationMs > 0L) {
                last.durationMs
            } else {
                5_000L
            }
            maxOf(voiceoverDurationMs, lastTs + tailDuration)
        } else {
            voiceoverDurationMs
        }

        filteredAssets.forEachIndexed { index, asset ->
            val startMs = if (index == 0 && overrideFirstStartMs != null) {
                overrideFirstStartMs
            } else {
                asset.detectedTimestampMs!!
            }

            val rawEndMs = if (index < filteredAssets.lastIndex) {
                filteredAssets[index + 1].detectedTimestampMs!!
            } else {
                lastAssetEndDefault
            }

            val endMs = if (!settings.allowExceedVoiceover) {
                rawEndMs.coerceAtMost(voiceoverDurationMs)
            } else {
                rawEndMs
            }

            if (endMs <= startMs) {
                warnings += "Skipped \"${asset.displayName}\" because calculated duration was 0ms."
                return@forEachIndexed
            }

            val slotDurationMs = endMs - startMs
            val videoTrimEnd = if (asset.mediaType == MediaType.VIDEO && asset.durationMs > 0L) {
                minOf(slotDurationMs, asset.durationMs)
            } else {
                slotDurationMs
            }

            if (asset.mediaType == MediaType.VIDEO && asset.durationMs in 1 until slotDurationMs) {
                warnings += "\"${asset.displayName}\" (${TimeFormatter.formatDurationBadge(asset.durationMs)}) is shorter than its ${TimeFormatter.formatDurationBadge(slotDurationMs)} slot; its final frame will hold cleanly until the next clip."
            }

            clips += TimelineClip(
                sourceAssetId = asset.id,
                uriString = asset.uriString,
                displayName = asset.displayName,
                mediaType = asset.mediaType,
                isBlackGap = false,
                startMs = startMs,
                endMs = endMs,
                sourceDurationMs = asset.durationMs,
                trimStartMs = 0L,
                trimEndMs = videoTrimEnd,
                speed = 1.0f,
                volume = if (asset.mediaType == MediaType.VIDEO) 0.5f else 1.0f,
                muted = false
            )
        }

        val finalDuration = if (settings.allowExceedVoiceover) {
            maxOf(voiceoverDurationMs, clips.maxOfOrNull { it.endMs } ?: voiceoverDurationMs)
        } else {
            voiceoverDurationMs
        }

        return GenerationResult(
            clips = clips,
            warnings = warnings,
            totalDurationMs = finalDuration
        )
    }
}
