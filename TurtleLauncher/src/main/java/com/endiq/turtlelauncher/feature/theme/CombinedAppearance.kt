package com.endiq.turtlelauncher.feature.theme

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.CompoundButton
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings

/** Applies the selected combined look to shared XML surface resources across every launcher page. */
object CombinedAppearance {
    private val surfaceIds = intArrayOf(
        R.drawable.background_card, R.drawable.background_grid_card,
        R.drawable.background_item, R.drawable.background_item_2,
        R.drawable.background_item_selected, R.drawable.background_item_unselected,
        R.drawable.background_settings_row, R.drawable.background_settings_hub_card,
        R.drawable.background_card_white
    )

    @JvmStatic fun enabled(): Boolean = runCatching { AllSettings.neumorphicGlassEnabled.getValue() }.getOrDefault(false)

    @JvmStatic fun apply(root: View?) {
        root ?: return
        val active = enabled()
        walk(root, active)
    }

    private fun walk(view: View, active: Boolean) {
        val ctx = view.context
        val original = view.getTag(R.id.tag_combined_appearance_original_background) as? Original
        if (!active) {
            if (original != null) {
                view.background = original.drawable
                view.setTag(R.id.tag_combined_appearance_original_background, null)
                view.elevation = original.elevation
            }
        } else if (original == null) {
            val bg = view.background
            val matched = surfaceIds.firstOrNull { id ->
                runCatching {
                    val target = ctx.getDrawable(id)?.constantState
                    target != null && target === bg?.constantState
                }.getOrDefault(false)
            }
            if (matched != null) {
                view.setTag(R.id.tag_combined_appearance_original_background, Original(bg?.constantState?.newDrawable(ctx.resources)?.mutate(), view.elevation))
                view.background = glassSurface(ctx)
            } else if (isTactileControl(view)) {
                view.setTag(R.id.tag_combined_appearance_original_background, Original(bg?.constantState?.newDrawable(ctx.resources)?.mutate(), view.elevation))
                view.background = tactileSurface(ctx)
                val strength = AllSettings.appearanceNeumorphicDepth.getValue().coerceIn(0, 100) / 100f
                view.elevation = dp(ctx, 1f + strength * 5f).toFloat()
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i), active)
    }

    private fun isTactileControl(view: View): Boolean = when (view) {
        is SeekBar, is CompoundButton -> true
        else -> view.isClickable && view !is android.widget.TextView && view is ViewGroup
    }

    private fun glassSurface(context: Context): GradientDrawable {
        val dark = ThemeManager.isDark(context)
        val opacity = AllSettings.appearanceGlassOpacity.getValue().coerceIn(12, 40)
        val fillAlpha = 255 * opacity / 100
        val fill = if (dark) Color.argb(fillAlpha, 240, 247, 255) else Color.argb(fillAlpha, 70, 90, 105)
        val borderPct = AllSettings.appearanceGlassBorder.getValue().coerceIn(0, 100)
        val edgeAlpha = (70 + borderPct * 1.45f).toInt().coerceIn(70, 215)
        val edge = if (dark) Color.argb(edgeAlpha, 255, 255, 255) else Color.argb(edgeAlpha, 255, 255, 255)
        val radius = dp(context, 18f) * AllSettings.appearanceCombinedCorners.getValue().coerceIn(70, 150) / 100f
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(fill)
            setStroke(dp(context, 1f).coerceAtLeast(1), edge)
        }
    }

    private fun tactileSurface(context: Context): GradientDrawable {
        val dark = ThemeManager.isDark(context)
        val surface = ThemeManager.scheme(context).surface
        val factor = if (dark) 1.10f else 0.97f
        val fill = shade(surface, factor)
        val radius = dp(context, 14f) * AllSettings.appearanceCombinedCorners.getValue().coerceIn(70, 150) / 100f
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(fill)
            setStroke(dp(context, 1f), if (dark) 0x24FFFFFF else 0x30000000)
        }
    }

    private fun shade(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )

    private fun dp(context: Context, value: Float) = (value * context.resources.displayMetrics.density).toInt()
    private data class Original(val drawable: android.graphics.drawable.Drawable?, val elevation: Float)
}
