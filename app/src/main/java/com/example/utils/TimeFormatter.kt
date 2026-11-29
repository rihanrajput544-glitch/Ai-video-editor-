package com.example.utils

import java.util.Locale

object TimeFormatter {

    fun formatTimestamp(ms: Long, includeTenths: Boolean = false): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val tenths = (clamped % 1000L) / 100L
        return if (includeTenths) {
            String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDurationBadge(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val seconds = clamped / 1000.0
        return if (seconds >= 60.0) {
            formatTimestamp(clamped, includeTenths = true)
        } else {
            String.format(Locale.US, "%.1fs", seconds)
        }
    }

    fun formatFilenameTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val millis = clamped % 1000L
        return if (millis == 0L) {
            String.format(Locale.US, "%d-%02d", minutes, seconds)
        } else {
            String.format(Locale.US, "%d-%02d.%03d", minutes, seconds, millis)
        }
    }

    fun formatSrtTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val minutes = (clamped % 3_600_000L) / 60_000L
        val seconds = (clamped % 60_000L) / 1000L
        val millis = clamped % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }
}
