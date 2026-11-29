package com.example.utils

import android.app.ActivityManager
import android.content.Context
import com.example.model.MediaType

object FileValidation {

    val SUPPORTED_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
    val SUPPORTED_VIDEO_EXTENSIONS = setOf("mp4", "webm")
    val SUPPORTED_AUDIO_EXTENSIONS = setOf("mp3", "wav", "m4a", "aac", "ogg")

    fun extractExtension(fileName: String): String {
        val dotIndex = fileName.lastIndexOf('.')
        if (dotIndex < 0 || dotIndex == fileName.length - 1) return ""
        return fileName.substring(dotIndex + 1).lowercase()
    }

    fun stripExtension(fileName: String): String {
        val dotIndex = fileName.lastIndexOf('.')
        return if (dotIndex > 0) fileName.substring(0, dotIndex) else fileName
    }

    fun detectStoryboardMediaType(fileName: String, mimeType: String? = null): MediaType? {
        val ext = extractExtension(fileName)
        return when {
            ext in SUPPORTED_IMAGE_EXTENSIONS -> MediaType.IMAGE
            ext in SUPPORTED_VIDEO_EXTENSIONS -> MediaType.VIDEO
            mimeType?.startsWith("image/") == true &&
                (mimeType.contains("png") || mimeType.contains("jpeg") || mimeType.contains("jpg") || mimeType.contains("webp")) -> MediaType.IMAGE
            mimeType?.startsWith("video/") == true &&
                (mimeType.contains("mp4") || mimeType.contains("webm")) -> MediaType.VIDEO
            else -> null
        }
    }

    fun isSupportedVoiceoverAudio(fileName: String, mimeType: String? = null): Boolean {
        val ext = extractExtension(fileName)
        if (ext in SUPPORTED_AUDIO_EXTENSIONS) return true
        return mimeType?.startsWith("audio/") == true
    }

    data class MemoryStatus(
        val availableMb: Long,
        val totalMb: Long,
        val isLowMemory: Boolean
    )

    fun checkMemoryStatus(context: Context): MemoryStatus {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return MemoryStatus(availableMb = 512L, totalMb = 2048L, isLowMemory = false)
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val availMb = info.availMem / (1024L * 1024L)
        val totalMb = info.totalMem / (1024L * 1024L)
        return MemoryStatus(
            availableMb = availMb,
            totalMb = totalMb,
            isLowMemory = info.lowMemory || availMb < 180L
        )
    }
}
