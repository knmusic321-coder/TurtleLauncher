package com.endiq.turtlelauncher.utils.anim

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import com.endiq.turtlelauncher.utils.ZHTools

/**
 * iOS app-open motion. Two paths, one owner:
 *
 *  * matched transition on - the page itself grows out of the tapped card (MatchedTransition), so
 *    it must not zoom, slide, fade or lift as well. Those were several motions on one tap.
 *  * matched transition off - the old tile lift plus the page growing out of the middle.
 */
object ZoomOpen {
    @JvmStatic
    fun open(fragment: Fragment, source: View, target: Class<out Fragment>, tag: String?, bundle: Bundle?) {
        if (!TurtleTransitions.isPageTransitionEnabled()) {
            ZHTools.swapFragmentWithAnim(fragment, target, tag, bundle)
            return
        }
        if (MatchedTransition.begin(fragment, source)) {
            ZHTools.swapFragmentWithMorph(fragment, target, tag, bundle)
            return
        }
        // Liquid Glass suppresses the tapped-tile lift, but still permits the page transition.
        if (com.endiq.turtlelauncher.setting.AllSettings.liquidGlass.getValue()) {
            ZHTools.swapFragmentWithZoom(fragment, target, tag, bundle)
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
            }
            .start()
        // Open now, on the same frame the finger went down - not at the end of the lift.
        ZHTools.swapFragmentWithZoom(fragment, target, tag, bundle)
    }
}
