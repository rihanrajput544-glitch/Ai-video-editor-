package com.example.engine

import com.example.model.SubtitleCue
import com.example.utils.TimeFormatter
import java.util.UUID

object SrtParser {

    private val TIME_LINE_REGEX = Regex(
        """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})"""
    )

    fun parse(rawContent: String): List<SubtitleCue> {
        val normalized = rawContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()

        if (normalized.isEmpty()) return emptyList()

        val blocks = normalized.split(Regex("""\n{2,}"""))
        val cues = mutableListOf<SubtitleCue>()

        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue

            val timeLineIndex = lines.indexOfFirst { TIME_LINE_REGEX.containsMatchIn(it) }
            if (timeLineIndex < 0) continue

            val match = TIME_LINE_REGEX.find(lines[timeLineIndex]) ?: continue
            val startMs = groupsToMs(
                match.groupValues[1],
                match.groupValues[2],
                match.groupValues[3],
                match.groupValues[4]
            )
            val endMs = groupsToMs(
                match.groupValues[5],
                match.groupValues[6],
                match.groupValues[7],
                match.groupValues[8]
            )

            val text = lines.drop(timeLineIndex + 1).joinToString("\n").trim()
            if (text.isNotEmpty() && endMs > startMs) {
                cues += SubtitleCue(
                    id = UUID.randomUUID().toString(),
                    startMs = startMs,
                    endMs = endMs,
                    text = text
                )
            }
        }

        return cues.sortedBy { it.startMs }
    }

    fun serialize(cues: List<SubtitleCue>): String {
        return cues.sortedBy { it.startMs }
            .mapIndexed { index, cue ->
                buildString {
                    append(index + 1).append('\n')
                    append(TimeFormatter.formatSrtTimestamp(cue.startMs))
                    append(" --> ")
                    append(TimeFormatter.formatSrtTimestamp(cue.endMs))
                    append('\n')
                    append(cue.text.trim())
                }
            }
            .joinToString("\n\n")
    }

    private fun groupsToMs(h: String, m: String, s: String, ms: String): Long {
        val hours = h.toLongOrNull() ?: 0L
        val minutes = m.toLongOrNull() ?: 0L
        val seconds = s.toLongOrNull() ?: 0L
        val millis = ms.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        return hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + millis
    }
}
