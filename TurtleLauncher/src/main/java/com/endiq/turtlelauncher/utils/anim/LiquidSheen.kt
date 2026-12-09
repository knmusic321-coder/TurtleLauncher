package com.endiq.turtlelauncher.utils.anim

import android.animation.Keyframe
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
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
 * Liquid glass: a pane with thickness that catches the light.
 *
 * Four layers are drawn into the view's overlay - above its own children - so the glass
 * surface, its icons, its taps and the drag handle keep working while only light moves:
 *
 *  * a shade along the bottom edge plus a hairline rim, which is what reads as the pane's
 *    thickness and as the shadow it casts on whatever is behind it;
 *  * a bright edge along the top, the light reflected off the pane's front face;
 *  * one soft band of light that travels across the surface and fades at both ends.
 *
 * The shaders are built once per size and the travelling band is only slid with a matrix,
 * so a frame changes no gradients and allocates nothing.
 *
 * Both appearance switches gate it while drawing (glass off removes the layer; animations
 * off keeps the still glass but stops the band), so flipping either in
 * Settings -> Launcher takes effect on the next frame without re-attaching anything.
 */
object LiquidSheen {
    private class Glass(val drawable: GlassDrawable, val animator: ValueAnimator)

    private val attached = WeakHashMap<View, Glass>()

    /** Attaches the glass or removes it, following the "Glass effect" switch. */
    @JvmStatic
    @JvmOverloads
    fun setEnabled(view: View, radiusDp: Float = 22f, enabled: Boolean) {
        if (enabled) attach(view, radiusDp) else detach(view)
    }

    /** Idempotent: attaching twice keeps one drawable and one animator per view. */
    @JvmStatic
    @JvmOverloads
    fun attach(view: View, radiusDp: Float = 22f) {
        if (attached.containsKey(view)) return
        val sheen = GlassDrawable(radiusDp * view.resources.displayMetrics.density)
        view.overlay.add(sheen)
        // The band crosses the pane in the first third of the loop and then waits past the
        // edge, so the glass glints at intervals instead of sweeping non-stop.
        val animator = ValueAnimator.ofPropertyValuesHolder(
            PropertyValuesHolder.ofKeyframe(
                "progress",
                Keyframe.ofFloat(0f, 0f),
                Keyframe.ofFloat(0.32f, 1f),
                Keyframe.ofFloat(1f, 1f)
            )
        ).apply {
            duration = 5200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                sheen.progress = it.animatedValue as Float
                sheen.invalidateSelf()
            }
            start()
        }
        attached[view] = Glass(sheen, animator)
    }

    /** Removes the glass from a surface that should show its original opaque background. */
    @JvmStatic
    fun detach(view: View) {
        val glass = attached.remove(view) ?: return
        glass.animator.cancel()
        glass.animator.removeAllUpdateListeners()
        view.overlay.remove(glass.drawable)
        view.invalidate()
    }

    private class GlassDrawable(private val radius: Float) : Drawable() {
        var progress = 0f
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        private val reflected = Paint(Paint.ANTI_ALIAS_FLAG)
        private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (radius * 0.05f).coerceAtLeast(2f)
        }
        private val clip = Path()
        private val rect = RectF()
        private val band = Matrix()
        private var sizedWidth = 0
        private var sizedHeight = 0

        private val bandColors = intArrayOf(0x00FFFFFF, 0x4DFFFFFF, 0x00FFFFFF)
        private val bandStops = floatArrayOf(0f, 0.5f, 1f)

        override fun draw(canvas: Canvas) {
            val bounds = bounds
            val width = bounds.width()
            val height = bounds.height()
            if (width <= 0 || height <= 0) return
            if (width != sizedWidth || height != sizedHeight) cache(width, height)

            canvas.save()
            canvas.clipPath(clip)
            canvas.drawRect(rect, shade)
            canvas.drawRect(rect, reflected)
            if (AllSettings.animation.getValue()) {
                // The glint now travels diagonally from the top-left corner toward the
                // bottom-right, the way a key light sweeps across a sheet of visionOS glass.
                // The gradient itself runs along the same diagonal, so the bright band reads
                // as a single moving streak instead of a vertical bar.
                val travel = width * 0.45f
                val centerX = -travel + (width + travel * 2f) * progress
                val centerY = -travel + (height + travel * 2f) * progress
                band.reset()
                band.setScale(travel, height.toFloat())
                band.postTranslate(centerX, centerY)
                sheen.shader?.setLocalMatrix(band)
                canvas.drawRect(bounds, sheen)
            }
            canvas.drawRoundRect(rect, radius, radius, rim)
            canvas.restore()
        }

        private fun cache(width: Int, height: Int) {
            sizedWidth = width
            sizedHeight = height
            val bounds = bounds
            rect.set(bounds)
            clip.reset()
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW)

            // Light comes from above, so the face darkens toward the bottom edge, where the
            // pane also casts a thin shade on what is behind it.
            shade.shader = LinearGradient(
                0f, bounds.top + height * 0.45f, 0f, bounds.bottom.toFloat(),
                intArrayOf(0x00000000, 0x4D000000), null, Shader.TileMode.CLAMP
            )
            // Reflection: a bright edge at the top that falls off down the face.
            reflected.shader = LinearGradient(
                0f, bounds.top.toFloat(), 0f, bounds.top + height * 0.42f,
                intArrayOf(0x66FFFFFF, 0x1AFFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP
            )
            // A hairline around the edges: the rim is what makes a sheet of glass visible
            // against a picture of the same brightness.
            rim.shader = LinearGradient(
                bounds.left.toFloat(), bounds.top.toFloat(),
                bounds.right.toFloat(), bounds.bottom.toFloat(),
                intArrayOf(0x8CFFFFFF.toInt(), 0x26FFFFFF, 0x8CFFFFFF.toInt()),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
            // A diagonal streak (top-left to bottom-right) rather than a horizontal bar, so the
            // glint follows the same direction as the pane's key light.
            sheen.shader = LinearGradient(-1f, -1f, 1f, 1f, bandColors, bandStops,
                Shader.TileMode.CLAMP)
        }

        override fun setAlpha(alpha: Int) {
            shade.alpha = alpha
            reflected.alpha = alpha
            sheen.alpha = alpha
            rim.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            shade.colorFilter = colorFilter
            reflected.colorFilter = colorFilter
            sheen.colorFilter = colorFilter
            rim.colorFilter = colorFilter
        }

        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
