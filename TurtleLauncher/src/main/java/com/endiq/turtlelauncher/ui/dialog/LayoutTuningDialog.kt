package com.endiq.turtlelauncher.ui.dialog

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.setting.unit.FloatSettingUnit
import com.endiq.turtlelauncher.ui.miuix.MiuixSlider
import com.endiq.turtlelauncher.ui.miuix.MiuixTheme
import java.util.Locale

/**
 * Settings -> Layout tuning (group 16): the size and place of the launcher's own surfaces.
 *
 * Two sheets, one per screen - the home screen and the in-game menu - because they are read by
 * different views. Like the glass parameters, values only take effect when confirmed, and the
 * next refresh of either screen applies them.
 */
object LayoutTuningDialog {

    private class Spec(
        val unit: FloatSettingUnit,
        val labelRes: Int,
        val min: Float,
        val max: Float,
        val decimals: Int = 2
    )

    private val HOME = listOf(
        Spec(AllSettings.layoutHomePanelScale, R.string.layout_home_panel_scale, 0.6f, 1.3f),
        Spec(AllSettings.layoutIslandScale, R.string.layout_island_scale, 0.6f, 1.3f),
        Spec(AllSettings.layoutRailShift, R.string.layout_rail_shift, -80f, 80f, 0)
    )

    private val GAME = listOf(
        Spec(AllSettings.layoutGameMenuScale, R.string.layout_game_menu_scale, 0.6f, 1.3f),
        Spec(AllSettings.layoutGameMenuShiftY, R.string.layout_game_menu_shift, -200f, 200f, 0),
        Spec(AllSettings.layoutGameMenuAlpha, R.string.layout_game_menu_alpha, 0.2f, 1f)
    )

    private class Knob(val spec: Spec) {
        var draft: Float = runCatching { spec.unit.getValue() }.getOrDefault(spec.min)

        fun text(): String = String.format(Locale.US, "%.${spec.decimals}f", draft)

        fun fraction(): Int =
            (((draft - spec.min) / (spec.max - spec.min)) * 100f).toInt().coerceIn(0, 100)
    }

    @JvmStatic
    fun showHome(activity: FragmentActivity) = show(activity, HOME,
        R.string.layout_tuning_home_title, R.string.layout_tuning_home_desc)

    @JvmStatic
    fun showGame(activity: FragmentActivity) = show(activity, GAME,
        R.string.layout_tuning_game_title, R.string.layout_tuning_game_desc)

    private fun show(activity: FragmentActivity, specs: List<Spec>, titleRes: Int, descRes: Int) {
        val knobs = specs.map { Knob(it) }
        val colors = MiuixTheme.colors(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 16), dp(activity, 20), dp(activity, 8))
        }
        root.addView(text(activity, activity.getString(titleRes),
            colors.onSurface, MiuixTheme.TypeScale.TITLE.sizeSp, true))
        root.addView(text(activity, activity.getString(descRes),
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
                    knob.draft = knob.spec.min + (knob.spec.max - knob.spec.min) * (progress / 100f)
                    value.text = knob.text()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })

            row.addView(header)
            row.addView(slider, LinearLayout.LayoutParams(MATCH, WRAP))
            root.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = dp(activity, 14)
            })
        }

        AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
            .setView(ScrollView(activity).apply { isVerticalScrollBarEnabled = false; addView(root) })
            .setPositiveButton(android.R.string.ok) { _, _ -> save(knobs) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun save(knobs: List<Knob>) {
        val first = knobs.first()
        var batch = first.spec.unit.put(first.draft)
        knobs.drop(1).forEach { batch = batch.put(it.spec.unit, it.draft) }
        batch.save()
    }

    @JvmStatic
    fun reset() {
        (HOME + GAME).forEach { it.unit.reset() }
    }

    @JvmStatic
    fun summary(context: Context): String = runCatching {
        context.getString(
            R.string.layout_tuning_summary,
            String.format(Locale.US, "%.2f", AllSettings.layoutHomePanelScale.getValue()),
            String.format(Locale.US, "%d", AllSettings.layoutRailShift.getValue().toInt()),
            String.format(Locale.US, "%.2f", AllSettings.layoutGameMenuScale.getValue())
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
