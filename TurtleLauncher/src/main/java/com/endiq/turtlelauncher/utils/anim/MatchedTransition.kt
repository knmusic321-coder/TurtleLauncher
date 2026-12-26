package com.endiq.turtlelauncher.utils.anim

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Outline
import android.graphics.RectF
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.endiq.turtlelauncher.setting.AllSettings

/**
 * View version of the matched transition: the page itself starts at the tapped card's bounds and
 * grows to full size, corners flattening from the card radius to square.
 *
 * The page is the moving thing - there is no overlay, so the page cannot appear before (or
 * behind) its own motion. Nothing else on the screen moves.
 *
 * Open only. Back uses the normal pop; the reverse morph is not implemented.
 */
object MatchedTransition {

    /** Same value as the reference spec: one tween for the whole growth. */
    const val MATCHED_MS = 600L

    /** `background_settings_row` corners, so the page starts from the card's real shape. */
    private const val CARD_RADIUS_DP = 12f

    /** A page narrower than this would be unreadable at the start, so stop shrinking. */
    private const val MIN_SCALE = 0.12f

    /** The page is fully opaque after this fraction of the tween, while still growing. */
    private const val FADE_END = 0.3f

    fun enabled(): Boolean =
        AllSettings.matchedTransition.getValue() && TurtleTransitions.isPageTransitionEnabled()

    /**
     * Arms the morph for the screen this tap is about to open: the next fragment view created by
     * [fragment]'s fragment manager grows out of [source]. The caller must then swap without its
     * own page animation, because the growth is the whole transition.
     *
     * Returns false when the effect is off or the bounds are not measurable - the caller then
     * keeps its own motion.
     */
    fun begin(fragment: Fragment, source: View): Boolean {
        if (!enabled()) return false
        val page = fragment.view ?: return false
        if (page.width <= 0 || page.height <= 0) return false
        val decor = fragment.activity?.window?.decorView as? ViewGroup ?: return false
        if (decor.width <= 0 || decor.height <= 0) return false

        val from = RectF()
        if (!boundsOf(source, decor, from)) return false

        val manager = fragment.parentFragmentManager
        manager.registerFragmentLifecycleCallbacks(
            object : FragmentManager.FragmentLifecycleCallbacks() {
                private var fired = false

                override fun onFragmentViewCreated(
                    fm: FragmentManager,
                    f: Fragment,
                    view: View,
                    savedInstanceState: Bundle?,
                ) {
                    if (fired || f === fragment) return
                    fired = true
                    fm.unregisterFragmentLifecycleCallbacks(this)
                    // Width and height exist only after the first layout.
                    val observer = view.viewTreeObserver
                    observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                        override fun onPreDraw(): Boolean {
                            if (view.width <= 0 || view.height <= 0) return true
                            observer.removeOnPreDrawListener(this)
                            grow(view, from)
                            return true
                        }
                    })
                }
            },
            false
        )
        return true
    }

    /** Moves [view] to [from] and back to full size, one tween, page only. */
    private fun grow(view: View, from: RectF) {
        val width = view.width
        val height = view.height
        if (width <= 0 || height <= 0) return

        val here = IntArray(2)
        view.getLocationInWindow(here)
        val startScale = (from.width() / width).coerceIn(MIN_SCALE, 1f)
        val dx = from.centerX() - (here[0] + width / 2f)
        val dy = from.centerY() - (here[1] + height / 2f)
        val density = view.resources.displayMetrics.density
        // The outline is scaled with the view, so start bigger to keep the card's real corner.
        val startRadius = (CARD_RADIUS_DP * density / startScale)
            .coerceAtMost(minOf(width, height) * startScale / 2f)

        var radius = startRadius
        val outline = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radius)
            }
        }
        val wasClipped = view.clipToOutline
        view.outlineProvider = outline
        view.clipToOutline = true
        view.pivotX = width / 2f
        view.pivotY = height / 2f
        view.scaleX = startScale
        view.scaleY = startScale
        view.translationX = dx
        view.translationY = dy
        view.alpha = 0f
        view.setLayerType(View.LAYER_TYPE_HARDWARE, null)

        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = MotionSpec.ms(MATCHED_MS)
            interpolator = MotionSpec.EASE_OUT
            addUpdateListener {
                val t = it.animatedValue as Float
                val scale = startScale + (1f - startScale) * t
                view.scaleX = scale
                view.scaleY = scale
                view.translationX = dx * (1f - t)
                view.translationY = dy * (1f - t)
                view.alpha = (t / FADE_END).coerceAtMost(1f)
                radius = startRadius * (1f - t)
                view.invalidateOutline()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    view.alpha = 1f
                    view.scaleX = 1f
                    view.scaleY = 1f
                    view.translationX = 0f
                    view.translationY = 0f
                    view.clipToOutline = wasClipped
                    view.outlineProvider = ViewOutlineProvider.BACKGROUND
                    view.setLayerType(View.LAYER_TYPE_NONE, null)
                }
            })
            start()
        }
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
}
