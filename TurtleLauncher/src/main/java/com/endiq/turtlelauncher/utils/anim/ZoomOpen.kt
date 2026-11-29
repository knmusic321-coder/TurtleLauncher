package com.endiq.turtlelauncher.utils.anim

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import com.endiq.turtlelauncher.utils.ZHTools

/**
 * iOS app-open motion: the tile you tapped lifts, then the page it opens grows out of the middle
 * of the screen instead of sliding in. Used by the settings hub, where every row is an icon tile.
 *
 * The commit happens at the top of the lift, so the two motions read as one movement. With motion
 * turned off (or the system animator scale at zero) it falls back to the plain push, which is a
 * cut of the same source.
 */
object ZoomOpen {
    fun open(fragment: Fragment, source: View, target: Class<out Fragment>, tag: String?, bundle: Bundle?) {
        if (!TurtleTransitions.isEnabled()) {
            ZHTools.swapFragmentWithAnim(fragment, target, tag, bundle)
            return
        }
        source.animate().cancel()
        source.animate()
            .scaleX(1.12f)
            .scaleY(1.12f)
            .setDuration(MotionSpec.ms(MotionSpec.PRESS_MS))
            .setInterpolator(MotionSpec.EASE_OUT)
            .withEndAction {
                source.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(MotionSpec.ms(MotionSpec.RELEASE_MS))
                    .setInterpolator(MotionSpec.EASE_OUT)
                    .start()
                ZHTools.swapFragmentWithZoom(fragment, target, tag, bundle)
            }
            .start()
    }
}
