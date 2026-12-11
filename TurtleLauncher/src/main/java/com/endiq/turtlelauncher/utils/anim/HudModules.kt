package com.endiq.turtlelauncher.utils.anim

import kotlin.math.max
import kotlin.math.min

/**
 * The arithmetic behind the HUD module column.
 *
 * This file holds only the maths that decides where a module goes, free of Android view types so
 * the rules can be unit-tested on the JVM.
 */
object HudModules {

    /**
     * The arrangement of the module column: one column, in a corner.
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

    /** The layout a module is inflated from. */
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

    /** The stored key for each module, in the order they are stacked. */
    val ORDER = listOf(
        "fps", "memory", "cps", "system_resources", "time", "stopwatch", "playtime",
        "keystrokes", "mousestrokes", "ping", "ram_graph", "screenshot", "session_stats"
    )
}
