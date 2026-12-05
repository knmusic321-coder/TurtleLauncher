package com.endiq.turtlelauncher.utils.anim

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.TransitionDrawable
import android.view.View
import android.view.ViewGroup
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import java.util.WeakHashMap

/**
 * Liquid glass: the launcher's cards become panes of glass.
 *
 * Each surface keeps the background it always had and gets a second, translucent layer
 * stacked in a [TransitionDrawable]. Turning the switch in Settings -> Launcher on or off
 * cross-fades between the two layers, so the interface changes in place - no restart, no
 * jump, and the wallpaper keeps reading through the pane.
 *
 * The pane itself is milky dark glass; [LiquidSheen] adds the bright top reflection, the
 * hairline rim, the shade under the bottom edge and the band of light that slides across.
 * With the switch off only the original layer is visible, which is exactly the old
 * opaque interface.
 */
object LiquidGlass {
    private val layered = WeakHashMap<View, TransitionDrawable>()
    private val shown = WeakHashMap<View, Boolean>()

    /** Corner radius in dp for every surface that should turn into glass. */
    private val surfaces: Map<Int, Float> = mapOf(
        R.id.home_top_bar to 32f,
        R.id.play_layout to 24f,
        R.id.play_button to 27f,
        R.id.version to 14f,
        R.id.manager_profile_button to 14f,
        R.id.custom_control_button to 14f,
        R.id.install_jar_button to 14f,
        R.id.friends_button to 14f,
        R.id.modpack_import_button to 14f,
        R.id.quick_actions_rail to 27f,
        R.id.menu_island to 22f
    )

    /**
     * Applies the current setting to [root] and every glass surface below it. Called after
     * a screen is inflated and again on resume, so surfaces created later are picked up and
     * a switch flipped in Settings shows up as soon as the screen is looked at.
     */
    @JvmStatic
    fun refresh(root: View?) {
        if (root == null) return
        walk(root)
    }

    /**
     * The in-game menu: the panel itself - a large rounded slab - plus every surface inside
     * it. The launcher root is not a surface, so it only gets [refresh].
     */
    @JvmStatic
    fun panel(root: View?) {
        if (root == null) return
        apply(root, 26f)
        walk(root)
    }

    private fun walk(view: View) {
        val radius = surfaces[view.id]
        if (radius != null) apply(view, radius)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) walk(view.getChildAt(index))
        }
    }

    private fun apply(view: View, radiusDp: Float) {
        val radius = radiusDp * view.resources.displayMetrics.density
        val accent = view.id == R.id.play_button
        val transition = layered.getOrPut(view) {
            val original = view.background ?: ColorDrawable(Color.TRANSPARENT)
            val glass = pane(radius, accent)
            TransitionDrawable(arrayOf(original, glass)).also {
                it.isCrossFadeEnabled = true
                view.background = it
            }
        }
        // The custom interface owns the glass layer: with it off every surface keeps its flat
        // background, whatever the glass switch says.
        val on = AllSettings.glassEffect.getValue() &&
            com.endiq.turtlelauncher.feature.theme.CustomInterface.enabled()
        LiquidSheen.setEnabled(view, radiusDp, on)
        if (shown[view] == on) return
        shown[view] = on
        if (on) transition.startTransition(260) else transition.reverseTransition(260)
    }

    /**
     * The glass layer: a translucent milky fill that lets the wallpaper through, with a bright
     * hairline rim. The play button keeps its accent tone so its dark label stays legible.
     */
    private fun pane(radius: Float, accent: Boolean): GradientDrawable {
        val top = if (accent) 0xD9EDF7DE.toInt() else 0xA6505850.toInt()
        val bottom = if (accent) 0xC7AED2A3.toInt() else 0x99222921.toInt()
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)
        ).apply {
            cornerRadius = radius
            setStroke(
                (radius * 0.05f).coerceAtLeast(2f).toInt(),
                if (accent) 0x99FFFFFF.toInt() else 0x8CFFFFFF.toInt()
            )
        }
    }
}
