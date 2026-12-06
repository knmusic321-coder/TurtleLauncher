package com.endiq.turtlelauncher.ui.dialog

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.setting.Settings
import com.endiq.turtlelauncher.setting.unit.FloatSettingUnit
import com.endiq.turtlelauncher.ui.miuix.MiuixSlider
import com.endiq.turtlelauncher.ui.miuix.MiuixTheme
import com.endiq.turtlelauncher.utils.anim.LiquidGlassWeb
import java.util.Locale

/**
 * Advanced parameters of the liquid glass drawn by the WebGL library.
 *
 * The library exposes ten shader uniforms (edge, rim and base refraction, their falloff
 * distances, the corner boost, the ripple, the blur and the tint). They are persisted as
 * float settings and handed to the page as `window.glassControls`, which is exactly the
 * object the library reads while it renders - so a slider changes the pane on the spot.
 */
object LiquidGlassDialog {

    private class Spec(
        val unit: FloatSettingUnit,
        val labelRes: Int,
        val min: Float,
        val max: Float
    )

    private val SPECS = listOf(
        Spec(AllSettings.liquidGlassEdgeIntensity, R.string.liquid_glass_edge_intensity, 0f, 0.1f),
        Spec(AllSettings.liquidGlassRimIntensity, R.string.liquid_glass_rim_intensity, 0f, 0.2f),
        Spec(AllSettings.liquidGlassBaseIntensity, R.string.liquid_glass_base_intensity, 0f, 0.05f),
        Spec(AllSettings.liquidGlassEdgeDistance, R.string.liquid_glass_edge_distance, 0.05f, 0.5f),
        Spec(AllSettings.liquidGlassRimDistance, R.string.liquid_glass_rim_distance, 0.1f, 2f),
        Spec(AllSettings.liquidGlassBaseDistance, R.string.liquid_glass_base_distance, 0.05f, 0.3f),
        Spec(AllSettings.liquidGlassCornerBoost, R.string.liquid_glass_corner_boost, 0f, 0.1f),
        Spec(AllSettings.liquidGlassRipple, R.string.liquid_glass_ripple, 0f, 0.5f),
        Spec(AllSettings.liquidGlassBlurRadius, R.string.liquid_glass_blur_radius, 1f, 15f),
        Spec(AllSettings.liquidGlassTintOpacity, R.string.liquid_glass_tint_opacity, 0f, 1f)
    )

    /** Draft value of one row: nothing is written back until the sheet is confirmed. */
    private class Knob(val spec: Spec) {
        var draft: Float = runCatching { spec.unit.getValue() }.getOrDefault(spec.min)

        fun text(): String = String.format(Locale.US, "%.2f", draft)

        fun fraction(): Int =
            (((draft - spec.min) / (spec.max - spec.min)) * 100f).toInt().coerceIn(0, 100)
    }

    @JvmStatic
    fun show(activity: FragmentActivity) {
        val knobs = SPECS.map { Knob(it) }
        val colors = MiuixTheme.colors(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 16), dp(activity, 20), dp(activity, 8))
        }

        root.addView(text(activity, activity.getString(R.string.setting_liquid_glass_advanced_title),
            colors.onSurface, MiuixTheme.TypeScale.TITLE.sizeSp, true))
        root.addView(text(activity, activity.getString(R.string.setting_liquid_glass_advanced_desc),
            colors.onSurfaceVariantSummary, MiuixTheme.TypeScale.CAPTION.sizeSp, false))

        knobs.forEach { knob ->
            val row = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val label = text(activity, activity.getString(knob.spec.labelRes),
                colors.onSurface, MiuixTheme.TypeScale.BODY.sizeSp, false)
            val value = text(activity, knob.text(), colors.primary,
                MiuixTheme.TypeScale.CAPTION.sizeSp, true)
            header.addView(label, LinearLayout.LayoutParams(0, WRAP, 1f))
            header.addView(value)

            val slider = MiuixSlider(activity).apply {
                max = 100
                progress = knob.fraction()
            }
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    knob.draft = knob.spec.min +
                        (knob.spec.max - knob.spec.min) * (progress / 100f)
                    value.text = knob.text()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })

            row.addView(header)
            row.addView(slider, LinearLayout.LayoutParams(MATCH, WRAP))
            root.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = dp(activity, 12)
            })
        }

        val sheet = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(root)
        }

        AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
            .setView(sheet)
            .setPositiveButton(android.R.string.ok) { _, _ -> save(knobs) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** One write for the whole decision, then the page reads the new values on the spot. */
    private fun save(knobs: List<Knob>) {
        val first = knobs.first()
        var batch = first.spec.unit.put(first.draft)
        knobs.drop(1).forEach { batch = batch.put(it.spec.unit, it.draft) }
        batch.save()
        LiquidGlassWeb.refreshParams()
    }

    /** Puts every parameter back to the library's own default. */
    @JvmStatic
    fun reset() {
        SPECS.forEach { it.unit.reset() }
        LiquidGlassWeb.refreshParams()
    }

    /** Short value line for the settings row, so the sheet is not a mystery door. */
    @JvmStatic
    fun summary(context: Context): String = runCatching {
        val blur = AllSettings.liquidGlassBlurRadius.getValue()
        val edge = AllSettings.liquidGlassEdgeIntensity.getValue()
        val tint = AllSettings.liquidGlassTintOpacity.getValue()
        context.getString(
            R.string.liquid_glass_summary,
            String.format(Locale.US, "%.2f", edge),
            String.format(Locale.US, "%.1f", blur),
            String.format(Locale.US, "%.2f", tint)
        )
    }.getOrDefault("")

    private fun text(
        context: Context,
        value: String,
        color: Int,
        size: Float,
        bold: Boolean
    ): TextView = TextView(context).apply {
        text = value
        setTextColor(color)
        textSize = size
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
}
