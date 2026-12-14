package com.endiq.turtlelauncher.utils.anim

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings

/**
 * View version of the 600ms matched transition: the card the user tapped becomes the page.
 *
 * The tapped card is redrawn as a rounded rectangle that grows from the card's own bounds to the
 * page bounds, its corners flattening to zero and its surface colour turning into the page
 * surface, then it dissolves while the page shows through. Only that one card moves; every other
 * card on the screen stays where it is.
 *
 * Open only. Back uses the normal pop; the reverse morph is not implemented.
 */
object MatchedTransition {

    /** Same value as the reference spec: bounds and screen fade share one tween. */
    const val MATCHED_MS = 600L

    /** `background_settings_row` corners, so the morph starts from the card's real shape. */
    private const val CARD_RADIUS_DP = 12f

    /** Card keeps its colour for the first half, then dissolves into the page. */
    private const val FADE_START = 0.5f

    fun enabled(): Boolean =
        AllSettings.matchedTransition.getValue() && TurtleTransitions.isEnabled()

    /**
     * Plays the morph from [source] towards the current page area.
     * Returns false when it is off or the views have no bounds - the caller then keeps its own
     * motion, so nothing is ever animated twice.
     */
    fun play(fragment: Fragment, source: View): Boolean {
        if (!enabled()) return false
        val page = fragment.view ?: return false
        val decor = fragment.requireActivity().window.decorView as? ViewGroup ?: return false
        if (decor.width <= 0 || decor.height <= 0) return false

        val from = RectF()
        if (!boundsOf(source, decor, from)) return false
        val to = RectF()
        if (!boundsOf(page, decor, to)) return false

        // A pending press-scale on the card would fight the overlay.
        source.animate().cancel()

        val overlay = MorphOverlay(source.context).apply {
            card(
                from,
                ContextCompat.getColor(context, R.color.glass_surface),
                CARD_RADIUS_DP * resources.displayMetrics.density
            )
            page(to, ContextCompat.getColor(context, R.color.glass_page_bottom))
        }
        decor.addView(overlay, ViewGroup.LayoutParams(decor.width, decor.height))

        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = MotionSpec.ms(MATCHED_MS)
            interpolator = MotionSpec.EASE_IN_OUT
            addUpdateListener { overlay.progress = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    decor.removeView(overlay)
                }
            })
            start()
        }
        return true
    }

    private fun boundsOf(view: View, decor: ViewGroup, out: RectF): Boolean {
        if (view.width <= 0 || view.height <= 0) return false
        val base = IntArray(2)
        decor.getLocationInWindow(base)
        val point = IntArray(2)
        view.getLocationInWindow(point)
        val x = (point[0] - base[0]).toFloat()
        val y = (point[1] - base[1]).toFloat()
        out.set(x, y, x + view.width, y + view.height)
        return true
    }

    /** One rounded rectangle, lerped between the card and the page. */
    private class MorphOverlay(context: Context) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val from = RectF()
        private val to = RectF()
        private var fromColor = 0
        private var toColor = 0
        private var fromRadius = 0f

        var progress = 0f
            set(value) {
                field = value
                invalidate()
            }

        fun card(rect: RectF, color: Int, radius: Float) {
            from.set(rect)
            fromColor = color
            fromRadius = radius
        }

        fun page(rect: RectF, color: Int) {
            to.set(rect)
            toColor = color
        }

        override fun onDraw(canvas: Canvas) {
            val t = progress
            val fade = if (t <= FADE_START) 1f else 1f - (t - FADE_START) / (1f - FADE_START)
            paint.color = ColorUtils.blendARGB(fromColor, toColor, t)
            paint.alpha = (255 * fade).toInt()
            val radius = fromRadius * (1f - t)
            canvas.drawRoundRect(
                lerp(from.left, to.left, t),
                lerp(from.top, to.top, t),
                lerp(from.right, to.right, t),
                lerp(from.bottom, to.bottom, t),
                radius,
                radius,
                paint
            )
        }

        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    }
}
