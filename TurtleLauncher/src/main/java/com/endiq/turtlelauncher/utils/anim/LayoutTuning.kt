package com.endiq.turtlelauncher.utils.anim

import android.view.View
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings

/**
 * Settings -> Layout tuning: the size and place of the launcher's own surfaces.
 *
 * Only transforms are touched (scale, translation, alpha), so the constraint layout keeps
 * doing the placement and the tweaks cannot fight it: nothing is re-inflated, no margin is
 * rewritten, and turning a value back to its default puts the view exactly where it was.
 */
object LayoutTuning {

    @JvmStatic
    fun launcher(root: View?) {
        if (root == null) return
        val density = root.resources.displayMetrics.density
        val panel = AllSettings.layoutHomePanelScale.getValue().coerceIn(0.6f, 1.3f)
        root.findViewById<View>(R.id.play_layout)?.let {
            it.scaleX = panel
            it.scaleY = panel
        }
        val island = AllSettings.layoutIslandScale.getValue().coerceIn(0.6f, 1.3f)
        root.findViewById<View>(R.id.home_top_bar)?.let {
            it.scaleX = island
            it.scaleY = island
        }
        root.findViewById<View>(R.id.quick_actions_rail)?.translationY =
            AllSettings.layoutRailShift.getValue().coerceIn(-160f, 160f) * density
    }

    @JvmStatic
    fun gameMenu(root: View?) {
        if (root == null) return
        val density = root.resources.displayMetrics.density
        val scale = AllSettings.layoutGameMenuScale.getValue().coerceIn(0.6f, 1.3f)
        root.scaleX = scale
        root.scaleY = scale
        root.translationY = AllSettings.layoutGameMenuShiftY.getValue().coerceIn(-320f, 320f) * density
        root.alpha = AllSettings.layoutGameMenuAlpha.getValue().coerceIn(0.2f, 1f)
    }
}
