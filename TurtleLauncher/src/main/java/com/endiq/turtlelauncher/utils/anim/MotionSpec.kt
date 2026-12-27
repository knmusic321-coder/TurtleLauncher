package com.endiq.turtlelauncher.utils.anim

import android.animation.TimeInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import com.endiq.turtlelauncher.feature.theme.Appearance

/**
 * Every launcher-owned motion value, in one place: the easing curves, the duration of each
 * kind of interaction, and the interpolators themselves - built once and shared, so a tap or
 * a list change allocates nothing.
 *
 * The curves are the strong variants rather than the platform's built-ins. `ease-in` on a UI
 * element delays the exact moment the user is watching, which reads as a slow interface even
 * at the same duration; anything arriving uses a hard-start, soft-landing curve instead.
 *
 * [ms] runs a base duration through [Appearance.duration], so the motion budget, reduced
 * motion and the adaptive downgrade in [MotionGovernor] all still apply. These constants are
 * bases, never the final number.
 */
object MotionSpec {

    /** Entering, leaving, press release: starts immediately, lands softly. */
    @JvmField
    val EASE_OUT: TimeInterpolator = PathInterpolator(0.23f, 1f, 0.32f, 1f)

    /**
     * Leaving: gentle start, fast end. An exit that decelerates reads as slow, because the
     * eye watches the moment of departure - so departures get the opposite curve of arrivals.
     */
    @JvmField
    val EASE_IN: TimeInterpolator = PathInterpolator(0.7f, 0f, 0.84f, 0f)

    /** Movement between two positions already on screen (reorder, reflow). */
    @JvmField
    val EASE_IN_OUT: TimeInterpolator = PathInterpolator(0.77f, 0f, 0.175f, 1f)

    /** Press-down: the finger is still on the glass, so it has to be over before it reads. */
    @JvmField
    val PRESS_IN: TimeInterpolator = PathInterpolator(0.2f, 0f, 0f, 1f)

    /**
     * A lightly damped spring for frosted-glass surfaces: overshoots ~8% past the target then
     * settles, so a released pane reads as a sheet that swells and relaxes instead of a flat
     * snap. Used where a 250-400ms transition wants a liquid feel without a real physics solver.
     */
    @JvmField
    val SPRING: TimeInterpolator = PathInterpolator(0.34f, 1.56f, 0.64f, 1f)

    @JvmField
    val LINEAR: TimeInterpolator = LinearInterpolator()

    /**
     * Durations. A tap is seen hundreds of times a day and a row change dozens, so both stay
     * far under the 300ms ceiling that separates "responsive" from "catching up".
     */
    const val PRESS_MS = 90L
    const val RELEASE_MS = 170L
    const val FADE_MS = 160L

    /** The island morphing open or folding shut. Shorter than a screen, longer than a tap. */
    const val MORPH_MS = 260L

    const val ITEM_ADD_MS = 190L
    const val ITEM_REMOVE_MS = 150L
    const val ITEM_MOVE_MS = 200L
    const val ITEM_CHANGE_MS = 160L

    /** Gap between two rows arriving. Short enough to read as one movement, not a queue. */
    const val LIST_STEP_MS = 35L

    /** Rows past this many do not wait any longer - the tail lands with the rest. */
    const val MAX_STAGGERED_ROWS = 6

    /** A base duration with the current motion budget applied. */
    @JvmStatic
    fun ms(baseMs: Long): Long = Appearance.duration(baseMs)
}
