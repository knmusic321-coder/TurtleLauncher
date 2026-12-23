package com.endiq.turtlelauncher.utils.anim

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings

/** Coordinates the single Compose glass renderer shared by the complete Activity View tree. */
object LiquidGlass {
    /** Global gate used by local control/feedback animations while preserving page transitions. */
    @JvmStatic
    fun effectsSuppressed(): Boolean = AllSettings.liquidGlass.getValue()

    @JvmStatic
    fun refresh(root: View?) {
        val activity = root?.context?.findLiquidGlassActivity() ?: return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val current = content.getTag(R.id.liquid_glass_compose_host) as? LiquidGlassComposeOverlay

        if (!AllSettings.liquidGlass.getValue()) {
            current?.dispose()
            content.setTag(R.id.liquid_glass_compose_host, null)
            return
        }

        val host = current ?: LiquidGlassComposeOverlay(activity, content).also {
            content.addView(
                it,
                0,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            // Keep the effect canvas below the app content and outside the touch/accessibility tree.
            it.translationZ = -1f
            content.setTag(R.id.liquid_glass_compose_host, it)
        }
        host.start()
    }

    /** The in-game menu shares the same window-wide renderer as every launcher card. */
    @JvmStatic
    fun panel(root: View?) = refresh(root)

    @JvmStatic
    fun pause(root: View?) {
        val activity = root?.context?.findLiquidGlassActivity() ?: return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        (content.getTag(R.id.liquid_glass_compose_host) as? LiquidGlassComposeOverlay)?.pauseCapture()
    }

    @JvmStatic
    fun dispose(root: View?) {
        val activity = root?.context?.findLiquidGlassActivity() ?: return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        (content.getTag(R.id.liquid_glass_compose_host) as? LiquidGlassComposeOverlay)?.dispose()
        content.setTag(R.id.liquid_glass_compose_host, null)
    }
}
