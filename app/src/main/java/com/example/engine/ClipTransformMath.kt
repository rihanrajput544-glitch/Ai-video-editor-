package com.example.engine

import com.example.model.KenBurnsPreset
import com.example.model.TimelineClip

/**
 * Shared transform mathematics used identically by both the Compose PreviewPlayer
 * and the Media3 ExportEngine MatrixTransformation so preview matches final video export.
 */
object ClipTransformMath {

    data class AnimatedTransform(
        val scaleX: Float,
        val scaleY: Float,
        val translationXFraction: Float, // relative to viewport width (-1..1)
        val translationYFraction: Float, // relative to viewport height (-1..1)
        val rotationDegrees: Float
    )

    fun evaluateAtProgress(
        clip: TimelineClip,
        progress: Float
    ): AnimatedTransform {
        val t = progress.coerceIn(0f, 1f)
        val baseScale = (clip.scale * clip.zoom).coerceIn(0.25f, 4.0f)

        var kbScale = 1.0f
        var kbOffsetX = 0f
        var kbOffsetY = 0f

        when (clip.kenBurnsPreset) {
            KenBurnsPreset.NONE -> Unit
            KenBurnsPreset.ZOOM_IN -> {
                kbScale = 1.0f + 0.18f * t
            }
            KenBurnsPreset.ZOOM_OUT -> {
                kbScale = 1.18f - 0.18f * t
            }
            KenBurnsPreset.PAN_LEFT -> {
                kbScale = 1.14f
                kbOffsetX = 0.06f - 0.12f * t
            }
            KenBurnsPreset.PAN_RIGHT -> {
                kbScale = 1.14f
                kbOffsetX = -0.06f + 0.12f * t
            }
            KenBurnsPreset.PAN_UP -> {
                kbScale = 1.14f
                kbOffsetY = 0.06f - 0.12f * t
            }
            KenBurnsPreset.PAN_DOWN -> {
                kbScale = 1.14f
                kbOffsetY = -0.06f + 0.12f * t
            }
        }

        val finalScale = baseScale * kbScale
        return AnimatedTransform(
            scaleX = finalScale,
            scaleY = finalScale,
            translationXFraction = clip.positionX + kbOffsetX,
            translationYFraction = clip.positionY + kbOffsetY,
            rotationDegrees = clip.rotationDegrees
        )
    }

    /**
     * Computes OpenGL NDC matrix values for Media3 MatrixTransformation.
     * Note: In OpenGL NDC, X goes [-1, 1] left->right, Y goes [-1, 1] bottom->top.
     * In UI coordinates, +Y is down, so translationY is negated for GL NDC.
     */
    fun computeGlMatrix(
        clip: TimelineClip,
        progress: Float,
        viewportAspect: Float,
        sourceAspect: Float
    ): android.graphics.Matrix {
        val anim = evaluateAtProgress(clip, progress)
        val matrix = android.graphics.Matrix()

        // Base Fit vs Fill ratio adaptation in NDC space
        val fitScaleX: Float
        val fitScaleY: Float
        if (sourceAspect > 0f && viewportAspect > 0f) {
            when (clip.fitMode) {
                com.example.model.FitMode.FIT -> {
                    if (sourceAspect > viewportAspect) {
                        fitScaleX = 1f
                        fitScaleY = viewportAspect / sourceAspect
                    } else {
                        fitScaleX = sourceAspect / viewportAspect
                        fitScaleY = 1f
                    }
                }
                com.example.model.FitMode.FILL -> {
                    if (sourceAspect > viewportAspect) {
                        fitScaleX = sourceAspect / viewportAspect
                        fitScaleY = 1f
                    } else {
                        fitScaleX = 1f
                        fitScaleY = viewportAspect / sourceAspect
                    }
                }
            }
        } else {
            fitScaleX = 1f
            fitScaleY = 1f
        }

        // Media3 MatrixTransformation applies matrix in normalized [-1, 1] GL frame coordinates
        matrix.postScale(fitScaleX * anim.scaleX, fitScaleY * anim.scaleY)
        if (anim.rotationDegrees != 0f) {
            // Adjust rotation for viewport aspect ratio to avoid skewing
            matrix.postScale(viewportAspect, 1f)
            matrix.postRotate(-anim.rotationDegrees)
            matrix.postScale(1f / viewportAspect, 1f)
        }
        // Translation in NDC is 2x fraction because [-1, 1] span is 2.0
        matrix.postTranslate(
            anim.translationXFraction * 2f,
            -anim.translationYFraction * 2f
        )
        return matrix
    }
}
