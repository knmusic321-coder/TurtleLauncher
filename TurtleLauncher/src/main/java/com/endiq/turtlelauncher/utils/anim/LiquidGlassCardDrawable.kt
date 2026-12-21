package com.endiq.turtlelauncher.utils.anim

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.view.View
import com.endiq.turtlelauncher.R
import kotlin.math.abs
import kotlin.math.max

/**
 * Per-card version of the shader supplied in LiquidGlassView.java.
 *
 * The supplied view is a full-screen animated demo with a draggable pane. Reusing that View as a
 * card would cover its children and steal taps, so this Drawable uses the exact same AGSL shader
 * and maps its rounded pane to the card bounds. On the launcher, the shader samples the wallpaper
 * bitmap; on screens without a sample it keeps the source's animated colour field. Each Drawable
 * is only a background, so the existing view hierarchy, click targets and transitions stay intact.
 */
internal class LiquidGlassCardDrawable(
    context: Context,
    private val backdrop: Bitmap?,
    source: RectF?,
    private val cornerRadius: Float,
    private val animated: Boolean,
    private val accent: Boolean = false
) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val sourceRect = source?.let(::RectF)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val face = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val matrix = Matrix()
    private val localRect = RectF()
    private val bitmapShader = backdrop?.takeUnless { it.isRecycled }?.let {
        BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    private val shader: RuntimeShader? = if (Build.VERSION.SDK_INT >= 33) {
        runCatching { RuntimeShader(LiquidGlassView.AGSL) }.getOrNull()
    } else null

    private var alpha = 255
    private var colorFilter: ColorFilter? = null
    private var press = 0f
    private var pressVelocity = 0f
    private var pressTarget = 0f
    private var scheduled = false
    private var sizedWidth = -1
    private var sizedHeight = -1
    private var fallbackShader: LinearGradient? = null
    private val startNs = System.nanoTime()

    private val frame = Runnable {
        scheduled = false
        stepPress()
        invalidateSelf()
        if (isVisible && (animated || abs(pressTarget - press) > 0.005f || abs(pressVelocity) > 0.005f)) {
            scheduleFrame()
        }
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val width = bounds.width()
        val height = bounds.height()
        if (width <= 0 || height <= 0) return
        if (width != sizedWidth || height != sizedHeight) updateSize(width, height)

        val save = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        if (shader != null) {
            drawShader(canvas, width, height)
        } else {
            drawFallback(canvas, width, height)
        }
        canvas.restoreToCount(save)

        if (animated || abs(pressTarget - press) > 0.005f || abs(pressVelocity) > 0.005f) {
            scheduleFrame()
        }
    }

    private fun drawShader(canvas: Canvas, width: Int, height: Int) {
        val runtime = shader ?: return
        val input = bitmapShader ?: fallbackShader ?: return
        runtime.setInputShader("uBackdrop", input)
        runtime.setFloatUniform("uHasBackdrop", if (bitmapShader != null) 1f else 0f)
        runtime.setFloatUniform("uCardMode", 0f)
        runtime.setFloatUniform("uAccent", if (accent) 1f else 0f)
        runtime.setFloatUniform("uRes", width.toFloat(), height.toFloat())
        runtime.setFloatUniform("uTime", if (animated) (System.nanoTime() - startNs) / 1e9f else 0f)
        runtime.setFloatUniform(
            "uRect", width / 2f, height / 2f, width / 2f, height / 2f
        )
        runtime.setFloatUniform("uRadius", cornerRadius.coerceIn(0f, minOf(width, height) / 2f))
        runtime.setFloatUniform("uDpr", density)
        runtime.setFloatUniform("uVel", 0f, 0f)
        runtime.setFloatUniform("uPress", press)
        paint.alpha = alpha
        paint.colorFilter = colorFilter
        paint.shader = runtime
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
    }

    private fun drawFallback(canvas: Canvas, width: Int, height: Int) {
        val radius = cornerRadius.coerceIn(0f, minOf(width, height) / 2f)
        localRect.set(0f, 0f, width.toFloat(), height.toFloat())
        val save = canvas.save()
        canvas.clipPath(android.graphics.Path().apply {
            addRoundRect(localRect, radius, radius, android.graphics.Path.Direction.CW)
        })
        face.alpha = alpha
        face.colorFilter = colorFilter
        face.shader = bitmapShader ?: fallbackShader
        canvas.drawRect(localRect, face)
        face.shader = null

        val tint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            alpha = (if (accent) 68 else 54) * alpha / 255
            color = if (accent) 0xFF8CE2A4.toInt() else 0xFFFFFFFF.toInt()
            colorFilter = this@LiquidGlassCardDrawable.colorFilter
        }
        canvas.drawRect(localRect, tint)
        rim.strokeWidth = max(density, 1f)
        rim.alpha = alpha
        rim.colorFilter = colorFilter
        rim.color = 0x80FFFFFF.toInt()
        val half = rim.strokeWidth / 2f
        val inset = RectF(localRect).apply { inset(half, half) }
        canvas.drawRoundRect(inset, (radius - half).coerceAtLeast(0f), (radius - half).coerceAtLeast(0f), rim)
        canvas.restoreToCount(save)
    }

    private fun updateSize(width: Int, height: Int) {
        sizedWidth = width
        sizedHeight = height
        fallbackShader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(0xFF7C3AED.toInt(), 0xFFFF7A1A.toInt(), 0xFFFF3D7F.toInt()),
            floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
        if (bitmapShader != null && backdrop != null && !backdrop.isRecycled) {
            val full = RectF(0f, 0f, backdrop.width.toFloat(), backdrop.height.toFloat())
            val src = RectF(sourceRect ?: full)
            // Scrolled/off-screen cards and center-crop rounding can put a crop just outside the
            // sampled bitmap. Clamp it instead of letting CLAMP smear one edge across the pane.
            if (!src.intersect(full) || src.width() < 1f || src.height() < 1f) src.set(full)
            // BitmapShader's local matrix maps bitmap/source coordinates into the drawable's
            // local canvas. The old code supplied these rectangles backwards, so the hardware
            // shader sampled only a thin strip of the wallpaper and stretched it across each
            // card (the vertical green/blue bands visible in the supplied screenshots).
            val dst = RectF(0f, 0f, width.toFloat(), height.toFloat())
            matrix.setRectToRect(src, dst, Matrix.ScaleToFit.FILL)
            bitmapShader.setLocalMatrix(matrix)
        }
    }

    private fun stepPress() {
        pressVelocity = (pressVelocity + (pressTarget - press) * 0.2f) * 0.72f
        press = (press + pressVelocity).coerceIn(0f, 1f)
    }

    private fun scheduleFrame() {
        if (scheduled || !isVisible || callback == null) return
        scheduled = true
        scheduleSelf(frame, SystemClock.uptimeMillis() + 16L)
    }

    override fun isStateful(): Boolean = true

    override fun onStateChange(state: IntArray): Boolean {
        val down = state.contains(android.R.attr.state_pressed)
        if (down == (pressTarget > 0.5f)) return false
        pressTarget = if (down) 1f else 0f
        scheduleFrame()
        invalidateSelf()
        return true
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (!visible) {
            unscheduleSelf(frame)
            scheduled = false
        } else if (animated) {
            scheduleFrame()
        }
        return changed
    }

    override fun onBoundsChange(bounds: Rect) {
        sizedWidth = -1
        sizedHeight = -1
    }

    override fun setAlpha(alpha: Int) {
        this.alpha = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        this.colorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
