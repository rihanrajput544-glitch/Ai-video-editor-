package com.example.engine

import com.example.model.AssetParseStatus
import com.example.model.StoryboardAsset
import com.example.utils.FileValidation

object TimestampParser {

    // Matches M-SS, MM-SS, M_SS, optional .mmm fractional millis, and optional _label / -label suffix
    // Examples: 0-00, 0-03, 1-15, 2-30, 01-05, 0-03.500, 0-03_intro
    private val TIMESTAMP_REGEX = Regex(
        """^(\d{1,3})[-_](\d{2})(?:\.(\d{1,3}))?(?:[-_][A-Za-z0-9].*)?$"""
    )

    sealed class ParseOutcome {
        data class Success(val timestampMs: Long) : ParseOutcome()
        data class Invalid(val status: AssetParseStatus, val reason: String) : ParseOutcome()
    }

    fun parseFilename(fileName: String, mimeType: String? = null): ParseOutcome {
        val trimmed = fileName.trim()
        if (trimmed.isEmpty()) {
            return ParseOutcome.Invalid(AssetParseStatus.INVALID_FILENAME, "Filename is empty.")
        }

        val mediaType = FileValidation.detectStoryboardMediaType(trimmed, mimeType)
        if (mediaType == null) {
            val ext = FileValidation.extractExtension(trimmed)
            val extLabel = if (ext.isEmpty()) "unknown" else ".$ext"
            return ParseOutcome.Invalid(
                AssetParseStatus.UNSUPPORTED_FORMAT,
                "Unsupported file format ($extLabel). Supported: PNG, JPG, JPEG, WEBP, MP4, WEBM."
            )
        }

        val baseName = FileValidation.stripExtension(trimmed).trim()
        val match = TIMESTAMP_REGEX.matchEntire(baseName)
            ?: return ParseOutcome.Invalid(
                AssetParseStatus.INVALID_FILENAME,
                "Invalid timestamp in \"$trimmed\". Expected format like 0-00.png or 1-15.mp4."
            )

        val minutes = match.groupValues[1].toLongOrNull()
        val seconds = match.groupValues[2].toLongOrNull()
        val fracStr = match.groupValues[3]

        if (minutes == null || seconds == null || seconds !in 0L..59L) {
            return ParseOutcome.Invalid(
                AssetParseStatus.INVALID_FILENAME,
                "Invalid seconds value in \"$trimmed\". Seconds must be between 00 and 59."
            )
        }

        val millis = if (fracStr.isEmpty()) {
            0L
        } else {
            fracStr.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        }

        val totalMs = (minutes * 60_000L) + (seconds * 1_000L) + millis
        return ParseOutcome.Success(totalMs)
    }

    data class AnalysisResult(
        val sortedAssets: List<StoryboardAsset>,
        val validAssets: List<StoryboardAsset>,
        val duplicateGroups: Map<Long, List<StoryboardAsset>>,
        val invalidAssets: List<StoryboardAsset>,
        val hasOpeningGap: Boolean,
        val openingGapMs: Long
    )

    /**
     * Re-evaluates parse status, detects duplicate timestamps across valid assets,
     * and returns chronologically sorted assets (valid sorted first by timestamp, then invalid).
     */
    fun analyzeAssets(assets: List<StoryboardAsset>): AnalysisResult {
        // Count timestamps among assets that have a non-null timestamp and aren't corrupt/unsupported
        val timestampCounts = mutableMapOf<Long, Int>()
        assets.forEach { asset ->
            if (asset.parseStatus != AssetParseStatus.CORRUPT_MEDIA &&
                asset.parseStatus != AssetParseStatus.UNSUPPORTED_FORMAT &&
                asset.detectedTimestampMs != null
            ) {
                timestampCounts[asset.detectedTimestampMs] =
                    (timestampCounts[asset.detectedTimestampMs] ?: 0) + 1
            }
        }

        val updated = assets.map { asset ->
            when {
                asset.parseStatus == AssetParseStatus.CORRUPT_MEDIA ||
                    asset.parseStatus == AssetParseStatus.UNSUPPORTED_FORMAT -> asset
                asset.detectedTimestampMs == null -> asset.copy(
                    parseStatus = AssetParseStatus.INVALID_FILENAME,
                    parseMessage = asset.parseMessage ?: "Missing or invalid timestamp."
                )
                (timestampCounts[asset.detectedTimestampMs] ?: 0) > 1 -> asset.copy(
                    parseStatus = AssetParseStatus.DUPLICATE_TIMESTAMP,
                    parseMessage = "Duplicate timestamp conflict at ${com.example.utils.TimeFormatter.formatTimestamp(asset.detectedTimestampMs)}."
                )
                else -> asset.copy(
                    parseStatus = AssetParseStatus.VALID,
                    parseMessage = null
                )
            }
        }

        val withTimestamp = updated
            .filter {
                it.detectedTimestampMs != null &&
                    it.parseStatus != AssetParseStatus.CORRUPT_MEDIA &&
                    it.parseStatus != AssetParseStatus.UNSUPPORTED_FORMAT
            }
            .sortedWith(compareBy<StoryboardAsset> { it.detectedTimestampMs }.thenBy { it.displayName })

        val withoutTimestamp = updated
            .filter {
                it.detectedTimestampMs == null ||
                    it.parseStatus == AssetParseStatus.CORRUPT_MEDIA ||
                    it.parseStatus == AssetParseStatus.UNSUPPORTED_FORMAT
            }

        val validOnly = withTimestamp.filter { it.parseStatus == AssetParseStatus.VALID }
        val duplicateGroups = withTimestamp
            .filter { it.parseStatus == AssetParseStatus.DUPLICATE_TIMESTAMP }
            .groupBy { it.detectedTimestampMs!! }

        val invalidAssets = updated.filter { it.parseStatus != AssetParseStatus.VALID }

        val firstValidTs = withTimestamp.firstOrNull()?.detectedTimestampMs ?: 0L
        val hasGap = withTimestamp.isNotEmpty() && firstValidTs > 0L

        return AnalysisResult(
            sortedAssets = withTimestamp + withoutTimestamp,
            validAssets = validOnly,
            duplicateGroups = duplicateGroups,
            invalidAssets = invalidAssets,
            hasOpeningGap = hasGap,
            openingGapMs = if (hasGap) firstValidTs else 0L
        )
    }
}
