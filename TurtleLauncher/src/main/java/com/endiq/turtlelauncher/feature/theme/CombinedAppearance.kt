package com.endiq.turtlelauncher.feature.theme

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.miuix.MiuixSquircleDrawable

/**
 * Applies glass surfaces and tactile controls to the actual View tree, not just a short list of
 * resource IDs. That matters because the launcher has both XML selectors and programmatically
 * created Miuix/dynamic backgrounds (dialogs, buttons, file rows, and custom pickers).
 */
object CombinedAppearance {
    @JvmStatic
    fun enabled(): Boolean = runCatching {
        AllSettings.neumorphicGlassEnabled.getValue()
    }.getOrDefault(false)

    @JvmStatic
    fun apply(root: View?) {
        root ?: return
        walk(root, enabled(), skipDecorRoot = root.id == android.R.id.content)
    }

    /** Applies the same treatment to dialog windows, which are separate from an Activity tree. */
    @JvmStatic
    fun applyToDialog(dialog: Dialog, styleContents: Boolean = true) {
        if (!enabled()) return
        val window = dialog.window ?: return
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val content = window.decorView.findViewById<ViewGroup>(android.R.id.content) ?: return
        val radius = dp(content.context, 24f).toFloat()
        content.background = glassSurface(content.context, radius, false)
        if (styleContents) walk(content, active = true, skipDecorRoot = true)
    }

    private fun walk(view: View, active: Boolean, skipDecorRoot: Boolean) {
        if (view is RecyclerView && view.getTag(R.id.tag_combined_appearance_recycler_listener) != true) {
            view.setTag(R.id.tag_combined_appearance_recycler_listener, true)
            view.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(child: View) {
                    walk(child, enabled(), skipDecorRoot = false)
                }
                override fun onChildViewDetachedFromWindow(child: View) = Unit
            })
        }
        val ctx = view.context
        val saved = view.getTag(R.id.tag_combined_appearance_original_background) as? Original
        if (!active) {
            if (saved != null) {
                view.background = saved.drawable
                view.elevation = saved.elevation
                if (saved.textColor != null && view is TextView) view.setTextColor(saved.textColor)
                view.setTag(R.id.tag_combined_appearance_original_background, null)
            }
        } else if (saved == null && !(skipDecorRoot && view.id == android.R.id.content)) {
            val background = view.background
            if (isSurfaceDrawable(background, view)) {
                view.setTag(
                    R.id.tag_combined_appearance_original_background,
                    Original(background, view.elevation, (view as? TextView)?.currentTextColor)
                )
                if (isTactileControl(view)) {
                    view.background = tactileSurface(ctx, surfaceRadius(ctx, background, 14f))
                    (view as? TextView)?.setTextColor(ThemeManager.scheme(ctx).onSurface)
                    val depth = AllSettings.appearanceNeumorphicDepth.getValue().coerceIn(0, 100) / 100f
                    view.elevation = dp(ctx, 1f + depth * 5f).toFloat()
                } else {
                    view.background = glassSurface(ctx, surfaceRadius(ctx, background, 18f), view.isClickable)
                }
            }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) walk(view.getChildAt(index), active, skipDecorRoot = false)
        }
    }

    private fun isSurfaceDrawable(drawable: Drawable?, view: View): Boolean {
        // SeekBars and switches draw their track/thumb independently of View.background.
        // Replacing that wrapper can distort the native widget's touch target and track bounds.
        if (view is SeekBar || view is CompoundButton) return false
        if (drawable == null) return false
        if (drawable is GradientDrawable || drawable is StateListDrawable ||
            drawable is LayerDrawable || drawable is InsetDrawable ||
            drawable is RippleDrawable || drawable is MiuixSquircleDrawable) return true
        // Some legacy surfaces use a flat color resource instead of a shape asset. The
        // activity decor root is skipped separately, so nested color-backed cards are safe.
        return drawable is ColorDrawable
    }

    private fun isTactileControl(view: View): Boolean = when (view) {
        is SeekBar, is CompoundButton, is EditText, is Button -> true
        else -> view.isClickable && view !is ViewGroup
    }

    private fun surfaceRadius(context: Context, drawable: Drawable?, fallbackDp: Float): Float {
        val radius = when (drawable) {
            is GradientDrawable -> runCatching { drawable.cornerRadius }.getOrDefault(-1f)
            is MiuixSquircleDrawable -> drawable.cornerRadius
            else -> -1f
        }
        return if (radius > dp(context, 3f)) radius else dp(context, fallbackDp).toFloat()
    }

    private fun glassSurface(context: Context, radiusPx: Float, stateful: Boolean): Drawable {
        val opacity = AllSettings.appearanceGlassOpacity.getValue().coerceIn(12, 32)
        val edgePct = AllSettings.appearanceGlassBorder.getValue().coerceIn(0, 100)
        val surface = if (ThemeManager.isDark(context)) {
            Color.argb(255 * opacity / 100, 239, 247, 255)
        } else {
            val base = ThemeManager.scheme(context).surface
            Color.argb(255 * opacity / 100, Color.red(base), Color.green(base), Color.blue(base))
        }
        val edge = Color.argb((42 + edgePct * 0.92f).toInt().coerceIn(42, 150), 255, 255, 255)
        if (!stateful) return glassShape(context, radiusPx, surface, edge)

        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), glassShape(
                context, radiusPx, Color.argb((255 * (opacity + 4).coerceAtMost(36)) / 100, 255, 255, 255), edge
            ))
            addState(intArrayOf(android.R.attr.state_selected), glassShape(
                context, radiusPx, Color.argb((255 * (opacity + 2).coerceAtMost(34)) / 100, 255, 255, 255), edge
            ))
            addState(intArrayOf(), glassShape(context, radiusPx, surface, edge))
        }
    }

    private fun glassShape(context: Context, radiusPx: Float, fill: Int, edge: Int) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx * AllSettings.appearanceCombinedCorners.getValue().coerceIn(70, 150) / 100f
            setColor(fill)
            setStroke(dp(context, 1f).coerceAtLeast(1), edge)
        }

    private fun tactileSurface(context: Context, radiusPx: Float): GradientDrawable {
        val dark = ThemeManager.isDark(context)
        val depth = AllSettings.appearanceNeumorphicDepth.getValue().coerceIn(0, 100)
        // Neumorphic controls should catch light and show a soft lift without reverting to the
        // old opaque charcoal pills. Their low-alpha fill lets wallpaper/video remain visible.
        val fillAlpha = (AllSettings.appearanceGlassOpacity.getValue().coerceIn(12, 32) * 0.62f)
            .toInt().coerceIn(8, 20)
        val fill = if (dark) Color.argb(fillAlpha, 242, 248, 255)
            else Color.argb(fillAlpha, 24, 42, 48)
        val edgeAlpha = (36 + depth * 0.42f + AllSettings.appearanceGlassBorder.getValue().coerceIn(0, 100) * 0.18f)
            .toInt().coerceIn(36, 96)
        val edge = if (dark) Color.argb(edgeAlpha, 255, 255, 255)
            else Color.argb(edgeAlpha, 22, 34, 40)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx * AllSettings.appearanceCombinedCorners.getValue().coerceIn(70, 150) / 100f
            setColor(fill)
            setStroke(dp(context, 1f).coerceAtLeast(1), edge)
        }
    }

    private fun dp(context: Context, value: Float) = (value * context.resources.displayMetrics.density).toInt()
    private data class Original(val drawable: Drawable?, val elevation: Float, val textColor: Int?)
}
