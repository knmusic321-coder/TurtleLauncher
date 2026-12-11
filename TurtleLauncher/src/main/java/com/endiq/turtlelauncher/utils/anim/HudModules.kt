package com.endiq.turtlelauncher.utils.anim

import kotlin.math.max
import kotlin.math.min

/**
 * The arithmetic behind per-module HUD placement.
 *
 * ### Why this replaced one window
 *
 * The HUD used to be a single vertical `LinearLayout` holding all twelve rows, so it could be
 * moved only as a block: the settings preview could draw twelve separately placed pieces, but the
 * game would still stack them in one column. That is the bug this work closes - and it is also
 * what makes per-module dragging possible at all, because a module can only be dragged on its own
 * if it is its own window.
 *
 * This file holds only the maths that decides where a module goes. It is deliberately free of
 * Android view types so the rules can be unit-tested on the JVM: the placement arithmetic is the
 * one part of this feature that silently ruins a layout when it is wrong, and it is wrong in a
 * way no screenshot would show until the user has already dragged everything.
 */
object HudModules {

    /**
     * Turns an absolute position into the fraction the settings file stores.
     *
     * Taken over the screen minus the module's own size, so a module parked against the right or
     * bottom edge stores 1.0 rather than 0.93. Storing the raw ratio would put it a few pixels
     * short of the edge on every reopen - the exact "settings do not match the game" drift.
     */
    fun fraction(position: Float, moduleSize: Float, screenSize: Float): Float {
        if (screenSize <= 0f) return 0f
        val travel = (screenSize - moduleSize).coerceAtLeast(1f)
        return (position / travel).coerceIn(0f, 1f)
    }

    /**
     * The inverse of [fraction]: where a stored value puts the module on this screen.
     *
     * A screen with no size yet (before the first layout pass) gives 0, the same as [fraction]:
     * with no screen there is no position, and inventing one would place a module against a
     * window that has not been measured.
     */
    fun position(fraction: Float, moduleSize: Float, screenSize: Float): Float {
        if (screenSize <= 0f) return 0f
        val travel = (screenSize - moduleSize).coerceAtLeast(1f)
        return fraction.coerceIn(0f, 1f) * travel
    }

    /**
     * Keeps the whole module inside the screen.
     *
     * The editor used to allow a quarter of a module to hang off an edge, which read as "the
     * module was dragged out of the area it is allowed in". A module that is fully on screen is
     * also always grabbable again, so this replaces the old quarter-visible rule.
     */
    fun fitOnScreen(
        x: Float,
        y: Float,
        moduleWidth: Float,
        moduleHeight: Float,
        screenWidth: Float,
        screenHeight: Float
    ): Pair<Float, Float> {
        val maxX = (screenWidth - moduleWidth).coerceAtLeast(0f)
        val maxY = (screenHeight - moduleHeight).coerceAtLeast(0f)
        return x.coerceIn(0f, maxX) to y.coerceIn(0f, maxY)
    }

    /**
     * The arrangement every module had before per-module placement existed: one column, in a
     * corner.
     *
     * Recomputing that column as twelve positions is what keeps the upgrade quiet. Someone who
     * never opens the editor must see the HUD they already had, not twelve readouts scattered
     * across the screen because their stored positions are absent.
     */
    fun defaultStack(
        index: Int,
        heights: FloatArray,
        gap: Float,
        screenHeight: Float,
        bottomAligned: Boolean
    ): Float {
        if (heights.isEmpty()) return 0f
        if (index <= 0) {
            // The column's own start: the bottom edge for a bottom-aligned HUD. A module at index
            // zero still has to be placed - returning the bottom-most offset for it was a bug
            // waiting to put the first row under the last one.
            val total = heights.sum() + gap * max(heights.size - 1, 0)
            return if (bottomAligned) (screenHeight - total).coerceAtLeast(0f) else 0f
        }
        var offset = 0f
        for (i in 0 until min(index, heights.size)) offset += heights[i] + gap
        val total = heights.sum() + gap * max(heights.size - 1, 0)
        val start = if (bottomAligned) (screenHeight - total).coerceAtLeast(0f) else 0f
        return start + offset
    }

    /**
     * The layout a module is inflated from.
     *
     * Kept here, next to the order, so the renderer and the tuning panel cannot disagree about
     * which layout a key means: the panel measures the same file the game inflates, which is what
     * makes the preview's proportions the game's proportions.
     */
    fun layoutOf(key: String): Int? = when (key) {
        "fps" -> com.endiq.turtlelauncher.R.layout.hud_module_fps
        "memory" -> com.endiq.turtlelauncher.R.layout.hud_module_memory
        "cps" -> com.endiq.turtlelauncher.R.layout.hud_module_cps
        "system_resources" -> com.endiq.turtlelauncher.R.layout.hud_module_system_resources
        "time" -> com.endiq.turtlelauncher.R.layout.hud_module_time
        "stopwatch" -> com.endiq.turtlelauncher.R.layout.hud_module_stopwatch
        "playtime" -> com.endiq.turtlelauncher.R.layout.hud_module_playtime
        "keystrokes" -> com.endiq.turtlelauncher.R.layout.hud_module_keystrokes
        "mousestrokes" -> com.endiq.turtlelauncher.R.layout.hud_module_mousestrokes
        "ping" -> com.endiq.turtlelauncher.R.layout.hud_module_ping
        "ram_graph" -> com.endiq.turtlelauncher.R.layout.hud_module_ram_graph
        "screenshot" -> com.endiq.turtlelauncher.R.layout.hud_module_screenshot
        "session_stats" -> com.endiq.turtlelauncher.R.layout.hud_module_session_stats
        else -> null
    }

    /**
     * The display the game renders into, which is not necessarily the launcher's window.
     *
     * [net.endiq.launcher.Tools.getDisplayMetrics] already knows the rules - real metrics on R+,
     * and the notch subtracted unless the user asked to ignore it. The HUD, the tuning preview and
     * the stored fractions all have to agree on one number, so they all ask here.
     */
    fun screenMetrics(context: android.content.Context): android.util.DisplayMetrics {
        val activity = context as? com.endiq.turtlelauncher.ui.activity.BaseActivity
        return if (activity != null) net.endiq.launcher.Tools.getDisplayMetrics(activity)
        else context.resources.displayMetrics
    }

    /** The stored key for each module, in the order they are stacked before any dragging. */
    val ORDER = listOf(
        "fps", "memory", "cps", "system_resources", "time", "stopwatch", "playtime",
        "keystrokes", "mousestrokes", "ping", "ram_graph", "screenshot", "session_stats"
    )
}
