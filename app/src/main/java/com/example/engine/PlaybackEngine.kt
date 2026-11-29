package com.example.engine

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.model.AutoEditorProject
import com.example.model.MediaType
import com.example.model.TimelineClip

/**
 * Synchronized multi-track playback controller for live preview:
 * - Voiceover ExoPlayer
 * - Background Music ExoPlayer (with loop)
 * - Active Video Clip ExoPlayer (for visual TextureView + mixable original video audio)
 * - Sound Effect (SFX) ExoPlayer triggered at exact timestamps
 *
 * Applies real-time fade-in/fade-out envelopes and anti-clipping master gain scaling.
 */
class PlaybackEngine(context: Context) {

    private val appContext = context.applicationContext

    val voiceoverPlayer: ExoPlayer = ExoPlayer.Builder(appContext).build()
    val musicPlayer: ExoPlayer = ExoPlayer.Builder(appContext).build()
    val videoClipPlayer: ExoPlayer = ExoPlayer.Builder(appContext).build()
    private val sfxPlayer: ExoPlayer = ExoPlayer.Builder(appContext).build()

    private var loadedVoiceoverUri: String? = null
    private var loadedMusicUri: String? = null
    private var loadedVideoClipId: String? = null
    private var loadedVideoClipUri: String? = null
    private var lastTriggeredSfxKey: String? = null

    fun syncProjectMedia(project: AutoEditorProject) {
        val voUri = project.voiceover?.uriString
        if (voUri != loadedVoiceoverUri) {
            loadedVoiceoverUri = voUri
            if (voUri != null) {
                voiceoverPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(voUri)))
                voiceoverPlayer.prepare()
            } else {
                voiceoverPlayer.stop()
                voiceoverPlayer.clearMediaItems()
            }
        }

        val musicUri = project.musicConfig?.uriString
        if (musicUri != loadedMusicUri) {
            loadedMusicUri = musicUri
            if (musicUri != null) {
                musicPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(musicUri)))
                musicPlayer.prepare()
            } else {
                musicPlayer.stop()
                musicPlayer.clearMediaItems()
            }
        }
        musicPlayer.repeatMode = if (project.musicConfig?.loop == true) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
    }

    fun seekAllTo(positionMs: Long, project: AutoEditorProject) {
        lastTriggeredSfxKey = null
        val voDur = project.voiceover?.durationMs ?: 0L
        if (loadedVoiceoverUri != null && voDur > 0L) {
            if (positionMs < voDur) {
                voiceoverPlayer.seekTo(positionMs.coerceIn(0L, voDur))
            }
        }

        val music = project.musicConfig
        if (music != null && loadedMusicUri != null && music.durationMs > 0L) {
            val musicPos = if (music.loop) positionMs % music.durationMs else positionMs.coerceIn(0L, music.durationMs)
            musicPlayer.seekTo(musicPos)
        }

        syncVideoClipAt(positionMs, project, forceSeek = true, isPlaying = false)
        updateVolumes(positionMs, project)
    }

    fun setPlaying(playing: Boolean, positionMs: Long, project: AutoEditorProject) {
        if (playing) {
            seekAllTo(positionMs, project)
            val voDur = project.voiceover?.durationMs ?: 0L
            if (loadedVoiceoverUri != null && positionMs < voDur) {
                voiceoverPlayer.play()
            }
            val music = project.musicConfig
            if (music != null && loadedMusicUri != null) {
                if (music.loop || positionMs < music.durationMs) {
                    musicPlayer.play()
                }
            }
            syncVideoClipAt(positionMs, project, forceSeek = true, isPlaying = true)
        } else {
            voiceoverPlayer.pause()
            musicPlayer.pause()
            videoClipPlayer.pause()
            sfxPlayer.pause()
        }
        updateVolumes(positionMs, project)
    }

    fun tick(positionMs: Long, isPlaying: Boolean, project: AutoEditorProject) {
        if (!isPlaying) return

        val voDur = project.voiceover?.durationMs ?: 0L
        if (loadedVoiceoverUri != null) {
            if (positionMs >= voDur && voiceoverPlayer.isPlaying) {
                voiceoverPlayer.pause()
            }
        }

        val music = project.musicConfig
        if (music != null && loadedMusicUri != null && !music.loop && positionMs >= music.durationMs) {
            if (musicPlayer.isPlaying) musicPlayer.pause()
        }

        syncVideoClipAt(positionMs, project, forceSeek = false, isPlaying = true)
        triggerSfxIfDue(positionMs, project)
        updateVolumes(positionMs, project)
    }

    fun syncVideoClipAt(
        positionMs: Long,
        project: AutoEditorProject,
        forceSeek: Boolean,
        isPlaying: Boolean
    ) {
        val activeClip: TimelineClip? = project.timelineClips.firstOrNull {
            !it.isBlackGap && it.mediaType == MediaType.VIDEO && positionMs >= it.startMs && positionMs < it.endMs
        }

        if (activeClip == null) {
            loadedVideoClipId = null
            if (videoClipPlayer.isPlaying) videoClipPlayer.pause()
            return
        }

        val switchedClip = activeClip.id != loadedVideoClipId || activeClip.uriString != loadedVideoClipUri
        if (switchedClip) {
            loadedVideoClipId = activeClip.id
            loadedVideoClipUri = activeClip.uriString
            videoClipPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(activeClip.uriString)))
            videoClipPlayer.prepare()
        }

        val speed = activeClip.speed.coerceIn(0.25f, 4.0f)
        videoClipPlayer.playbackParameters = PlaybackParameters(speed)

        val clipElapsedMs = (positionMs - activeClip.startMs).coerceAtLeast(0L)
        val sourceTargetMs = (activeClip.trimStartMs + (clipElapsedMs * speed).toLong())
            .coerceAtMost(activeClip.trimEndMs.coerceAtLeast(activeClip.trimStartMs))

        val beyondTrim = activeClip.trimStartMs + (clipElapsedMs * speed).toLong() >= activeClip.trimEndMs

        if (switchedClip || forceSeek) {
            videoClipPlayer.seekTo(sourceTargetMs)
        } else if (isPlaying && !beyondTrim) {
            val drift = kotlin.math.abs(videoClipPlayer.currentPosition - sourceTargetMs)
            if (drift > 280L) {
                videoClipPlayer.seekTo(sourceTargetMs)
            }
        }

        if (isPlaying && !beyondTrim) {
            if (!videoClipPlayer.isPlaying) videoClipPlayer.play()
        } else {
            if (videoClipPlayer.isPlaying) videoClipPlayer.pause()
        }
    }

    private fun triggerSfxIfDue(positionMs: Long, project: AutoEditorProject) {
        for (sfx in project.sfxClips) {
            if (sfx.muted || sfx.volume <= 0f) continue
            val endMs = sfx.timelineStartMs + sfx.effectiveDurationMs
            if (positionMs in sfx.timelineStartMs until (sfx.timelineStartMs + 120L)) {
                val key = "${sfx.id}_${sfx.timelineStartMs}"
                if (lastTriggeredSfxKey != key) {
                    lastTriggeredSfxKey = key
                    val mediaItem = MediaItem.Builder()
                        .setUri(Uri.parse(sfx.uriString))
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(sfx.trimStartMs)
                                .setEndPositionMs(sfx.trimEndMs.coerceAtLeast(sfx.trimStartMs + 100L))
                                .build()
                        )
                        .build()
                    sfxPlayer.setMediaItem(mediaItem)
                    sfxPlayer.volume = sfx.volume.coerceIn(0f, 1f)
                    sfxPlayer.prepare()
                    sfxPlayer.play()
                }
            } else if (positionMs > endMs && sfxPlayer.isPlaying && lastTriggeredSfxKey?.startsWith(sfx.id) == true) {
                sfxPlayer.pause()
            }
        }
    }

    fun updateVolumes(positionMs: Long, project: AutoEditorProject) {
        val totalDur = project.totalTimelineDurationMs.coerceAtLeast(1L)

        // Voiceover envelope
        val voCfg = project.voiceoverConfig
        val voDur = project.voiceover?.durationMs ?: totalDur
        val voEnv = computeEnvelope(positionMs, 0L, voDur, voCfg.fadeInMs, voCfg.fadeOutMs)
        val rawVo = if (voCfg.muted) 0f else (voCfg.volume * voEnv)

        // Music envelope
        val musicCfg = project.musicConfig
        val rawMusic = if (musicCfg == null || musicCfg.muted) {
            0f
        } else {
            val mEnv = computeEnvelope(positionMs, 0L, totalDur, musicCfg.fadeInMs, musicCfg.fadeOutMs)
            musicCfg.volume * mEnv
        }

        // Video clip volume
        val activeClip = project.timelineClips.firstOrNull {
            !it.isBlackGap && it.mediaType == MediaType.VIDEO && positionMs in it.startMs until it.endMs
        }
        val rawVideo = if (activeClip == null || activeClip.muted) 0f else activeClip.volume

        // Soft anti-clipping master normalization
        val sum = rawVo + rawMusic + rawVideo
        val normScale = if (sum > 1.25f) 1.25f / sum else 1f

        voiceoverPlayer.volume = (rawVo * normScale).coerceIn(0f, 1f)
        musicPlayer.volume = (rawMusic * normScale).coerceIn(0f, 1f)
        videoClipPlayer.volume = (rawVideo * normScale).coerceIn(0f, 1f)
    }

    private fun computeEnvelope(
        posMs: Long,
        startMs: Long,
        endMs: Long,
        fadeInMs: Long,
        fadeOutMs: Long
    ): Float {
        if (posMs < startMs || posMs > endMs) return 0f
        var gain = 1f
        val elapsed = posMs - startMs
        val remaining = endMs - posMs
        if (fadeInMs > 0L && elapsed < fadeInMs) {
            gain *= (elapsed.toFloat() / fadeInMs.toFloat()).coerceIn(0f, 1f)
        }
        if (fadeOutMs > 0L && remaining < fadeOutMs) {
            gain *= (remaining.toFloat() / fadeOutMs.toFloat()).coerceIn(0f, 1f)
        }
        return gain
    }

    fun release() {
        voiceoverPlayer.release()
        musicPlayer.release()
        videoClipPlayer.release()
        sfxPlayer.release()
    }
}
