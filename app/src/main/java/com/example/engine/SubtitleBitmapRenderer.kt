package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.SubtitleAlignment
import com.example.model.SubtitleCue
import com.example.model.SubtitleStyle
import com.example.model.SubtitleVerticalPosition

/**
 * Renders styled subtitle cues onto transparent bitmaps matching exact export dimensions
 * so Media3 OverlayEffect burns captions into exported videos identically to preview.
 */
object SubtitleBitmapRenderer {

    fun resolveTypeface(context: Context, fontName: String): Typeface {
        return when (fontName) {
            "Space Grotesk" -> ResourcesCompat.getFont(context, R.font.space_grotesk) ?: Typeface.DEFAULT_BOLD
            "JetBrains Mono" -> ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
            "Serif" -> Typeface.SERIF
            "Sans Serif" -> Typeface.SANS_SERIF
            else -> ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT_BOLD
        }
    }

    fun renderCueToBitmap(
        context: Context,
        cue: SubtitleCue,
        style: SubtitleStyle,
        width: Int,
        height: Int
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width.coerceAtLeast(2), height.coerceAtLeast(2), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawCueOnCanvas(context, canvas, cue.text, style, width.toFloat(), height.toFloat())
        return bitmap
    }

    fun drawCueOnCanvas(
        context: Context,
        canvas: Canvas,
        text: String,
        style: SubtitleStyle,
        width: Float,
        height: Float
    ) {
        if (text.isBlank()) return

        // Scale font proportionally to 1080p reference width so preview and export match visually
        val scaleFactor = minOf(width, height) / 720f
        val textSizePx = (style.fontSizeSp * 1.45f * scaleFactor).coerceAtLeast(16f)
        val typeface = resolveTypeface(context, style.fontName)

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = style.textColorArgb
            textSize = textSizePx
            this.typeface = Typeface.create(typeface, Typeface.BOLD)
        }

        val layoutAlign = when (style.alignment) {
            SubtitleAlignment.LEFT -> Layout.Alignment.ALIGN_NORMAL
            SubtitleAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
            SubtitleAlignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }

        val horizontalPadding = width * 0.08f
        val maxTextWidth = (width - horizontalPadding * 2f).toInt().coerceAtLeast(40)

        val fillLayout = StaticLayout.Builder
            .obtain(text, 0, text.length, textPaint, maxTextWidth)
            .setAlignment(layoutAlign)
            .setLineSpacing(4f * scaleFactor, 1.05f)
            .setIncludePad(false)
            .build()

        // Measure tight text bounds
        var maxLineWidth = 0f
        for (i in 0 until fillLayout.lineCount) {
            maxLineWidth = maxOf(maxLineWidth, fillLayout.getLineWidth(i))
        }
        val textHeight = fillLayout.height.toFloat()

        val marginPx = height * (style.verticalMarginPercent.coerceIn(2f, 45f) / 100f)
        val topY = when (style.verticalPosition) {
            SubtitleVerticalPosition.TOP -> marginPx
            SubtitleVerticalPosition.MIDDLE -> (height - textHeight) / 2f
            SubtitleVerticalPosition.BOTTOM -> height - textHeight - marginPx
        }.coerceIn(8f, (height - textHeight - 8f).coerceAtLeast(8f))

        // Background box
        if (style.backgroundEnabled) {
            val padX = 20f * scaleFactor
            val padY = 12f * scaleFactor
            val boxLeft = when (style.alignment) {
                SubtitleAlignment.LEFT -> horizontalPadding - padX
                SubtitleAlignment.CENTER -> (width - maxLineWidth) / 2f - padX
                SubtitleAlignment.RIGHT -> width - horizontalPadding - maxLineWidth - padX
            }
            val boxRight = boxLeft + maxLineWidth + padX * 2f
            val bgColor = Color.argb(
                (style.backgroundAlpha.coerceIn(0f, 1f) * 255).toInt(),
                Color.red(style.backgroundColorArgb),
                Color.green(style.backgroundColorArgb),
                Color.blue(style.backgroundColorArgb)
            )
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = bgColor
                this.style = Paint.Style.FILL
            }
            val rect = RectF(boxLeft, topY - padY, boxRight, topY + textHeight + padY)
            canvas.drawRoundRect(rect, 12f * scaleFactor, 12f * scaleFactor, bgPaint)
        }

        canvas.save()
        canvas.translate(horizontalPadding, topY)

        if (style.outlineEnabled && style.outlineWidth > 0f) {
            val strokePaint = TextPaint(textPaint).apply {
                this.style = Paint.Style.STROKE
                strokeWidth = style.outlineWidth * scaleFactor * 1.4f
                strokeJoin = Paint.Join.ROUND
                color = style.outlineColorArgb
            }
            val strokeLayout = StaticLayout.Builder
                .obtain(text, 0, text.length, strokePaint, maxTextWidth)
                .setAlignment(layoutAlign)
                .setLineSpacing(4f * scaleFactor, 1.05f)
                .setIncludePad(false)
                .build()
            strokeLayout.draw(canvas)
        }

        fillLayout.draw(canvas)
        canvas.restore()
    }
}
