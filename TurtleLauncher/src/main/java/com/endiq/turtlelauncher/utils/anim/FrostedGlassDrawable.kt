package com.endiq.turtlelauncher.utils.anim

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.max

/** A calm frosted pane: blurred backdrop, neutral translucent face, and a thin soft rim. */
internal class FrostedGlassDrawable(
    context: Context,
    private val backdrop: Bitmap?,
    source: RectF?,
    private val radius: Float
) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val sourceRect = source?.let(::RectF)
    private val boundsRect = RectF()
    private val clipPath = Path()
    private val sourcePixels = Rect()

    private var drawableAlpha = 255
    private var colorFilter: ColorFilter? = null
    private var width = -1
    private var height = -1

    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    // Cloudy wallpapers were washing the cards almost white. A quiet charcoal veil keeps the
    // sampled image visible while preserving contrast for the launcher's light text and icons.
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(58, 17, 23, 28)
    }
    private val frostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(22, 238, 243, 247)
    }
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(166, 25, 33, 39)
    }
    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1f, density)
        color = Color.argb(104, 255, 255, 255)
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val w = bounds.width()
        val h = bounds.height()
        if (w <= 0 || h <= 0) return
        if (w != width || h != height) configure(w, h)

        val save = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.clipPath(clipPath)

        val bitmap = backdrop?.takeUnless { it.isRecycled }
        if (bitmap != null) {
            val src = clippedSource(bitmap)
            if (src != null) {
                canvas.drawBitmap(bitmap, src, boundsRect, imagePaint)
                canvas.drawRoundRect(boundsRect, radius, radius, shadePaint)
                canvas.drawRoundRect(boundsRect, radius, radius, frostPaint)
            } else {
                canvas.drawRoundRect(boundsRect, radius, radius, fallbackPaint)
            }
        } else {
            canvas.drawRoundRect(boundsRect, radius, radius, fallbackPaint)
        }

        // A restrained top reflection and edge line give the blurred surface a glass finish
        // without the bright blue streaks or warped wallpaper strips of the former shader.
        canvas.drawRoundRect(boundsRect, radius, radius, lightPaint)
        val inset = RectF(boundsRect).apply { inset(rimPaint.strokeWidth / 2f, rimPaint.strokeWidth / 2f) }
        val innerRadius = (radius - rimPaint.strokeWidth / 2f).coerceAtLeast(0f)
        canvas.drawRoundRect(inset, innerRadius, innerRadius, rimPaint)
        canvas.restoreToCount(save)
    }

    private fun configure(w: Int, h: Int) {
        width = w
        height = h
        boundsRect.set(0f, 0f, w.toFloat(), h.toFloat())
        clipPath.reset()
        clipPath.addRoundRect(boundsRect, radius.coerceIn(0f, minOf(w, h) / 2f),
            radius.coerceIn(0f, minOf(w, h) / 2f), Path.Direction.CW)
        lightPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0x16FFFFFF, 0x05FFFFFF, 0x0DFFFFFF),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        applyAlphaAndFilter()
    }

    private fun clippedSource(bitmap: Bitmap): Rect? {
        val full = Rect(0, 0, bitmap.width, bitmap.height)
        if (sourceRect == null) return null
        sourceRect.roundOut(sourcePixels)
        if (sourcePixels.left < 0 || sourcePixels.top < 0 ||
            sourcePixels.right > full.right || sourcePixels.bottom > full.bottom) return null
        return sourcePixels.takeIf { it.width() > 0 && it.height() > 0 }
    }

    private fun applyAlphaAndFilter() {
        imagePaint.alpha = drawableAlpha
        // Paint.alpha replaces (rather than multiplies) the color's own alpha. Preserve each
        // layer's designed translucency, then apply Drawable alpha as a second multiplier.
        shadePaint.alpha = Color.alpha(shadePaint.color) * drawableAlpha / 255
        frostPaint.alpha = Color.alpha(frostPaint.color) * drawableAlpha / 255
        fallbackPaint.alpha = Color.alpha(fallbackPaint.color) * drawableAlpha / 255
        lightPaint.alpha = drawableAlpha
        rimPaint.alpha = Color.alpha(rimPaint.color) * drawableAlpha / 255
        imagePaint.colorFilter = colorFilter
        frostPaint.colorFilter = colorFilter
        fallbackPaint.colorFilter = colorFilter
        lightPaint.colorFilter = colorFilter
        rimPaint.colorFilter = colorFilter
    }

    override fun onBoundsChange(bounds: Rect) {
        width = -1
        height = -1
    }

    override fun setAlpha(alpha: Int) {
        drawableAlpha = alpha.coerceIn(0, 255)
        applyAlphaAndFilter()
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        this.colorFilter = colorFilter
        applyAlphaAndFilter()
        invalidateSelf()
    }

    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
