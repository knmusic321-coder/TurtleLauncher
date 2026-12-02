package com.endiq.turtlelauncher.utils.anim

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import com.endiq.turtlelauncher.setting.AllSettings
import java.util.WeakHashMap

/**
 * Liquid glass: a soft band of light that slides across a surface and fades at both edges, so
 * the pane reads as wet glass instead of a painted rectangle.
 *
 * It is drawn in the view's overlay - above its own children - so the capsule or panel keeps
 * its background, icons and taps and only the light moves. Both appearance switches gate it
 * while drawing (frosted glass off, or animations off, means no sheen), so flipping either in
 * Settings -> Launcher takes effect on the next frame without re-attaching anything.
 */
object LiquidSheen {
    private val attached = WeakHashMap<View, ValueAnimator>()

    /** Idempotent: attaching twice keeps one animator per view. */
    @JvmStatic
    @JvmOverloads
    fun attach(view: View, radiusDp: Float = 22f) {
        if (attached.containsKey(view)) return
        val sheen = SheenDrawable(radiusDp * view.resources.displayMetrics.density)
        view.overlay.add(sheen)
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 4200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                sheen.progress = it.animatedValue as Float
                sheen.invalidateSelf()
            }
            start()
        }
        attached[view] = animator
    }

    private class SheenDrawable(private val radius: Float) : Drawable() {
        var progress = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val rect = RectF()
        private val colors = intArrayOf(0x00FFFFFF, 0x26FFFFFF, 0x00FFFFFF)
        private val stops = floatArrayOf(0f, 0.5f, 1f)

        override fun draw(canvas: Canvas) {
            if (!AllSettings.glassEffect.getValue() || !AllSettings.animation.getValue()) return
            val bounds = bounds
            if (bounds.width() <= 0 || bounds.height() <= 0) return
            rect.set(bounds)
            path.reset()
            path.addRoundRect(rect, radius, radius, Path.Direction.CW)
            // The band is wider than the surface, so it enters and leaves fully faded instead
            // of popping in at the edge.
            val band = bounds.width() * 0.42f
            val center = -band + (bounds.width() + band * 2f) * progress
            paint.shader = LinearGradient(
                center - band, bounds.top.toFloat(),
                center + band, bounds.bottom.toFloat(),
                colors, stops, Shader.TileMode.CLAMP
            )
            canvas.save()
            canvas.clipPath(path)
            canvas.drawRect(bounds, paint)
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
