package com.endiq.turtlelauncher.ui.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.setting.unit.FloatSettingUnit
import com.endiq.turtlelauncher.ui.miuix.MiuixSlider
import com.endiq.turtlelauncher.ui.miuix.MiuixSwitch
import com.endiq.turtlelauncher.ui.miuix.MiuixTheme
import com.endiq.turtlelauncher.utils.anim.GlassPaneDrawable
import com.endiq.turtlelauncher.utils.anim.GlassSpec
import java.util.Locale

/**
 * Advanced parameters of the liquid glass the launcher draws, with a pane drawn live.
 *
 * The preview is the real [GlassPaneDrawable] - the same SDF refraction, dispersion, background
 * reflection and rim the home screen gets - rendered over a small test picture from the draft
 * values. It lives in its own fixed frame above the list, outside the scroll view: pulling the
 * sliders up can never push the pane off the sheet, so there is always something to judge the
 * numbers against while dragging.
 *
 * Fifteen values drive the pane; they are persisted as float settings and the launcher reads
 * them on its next refresh, so the panes come back with the new numbers. The switch is the same
 * setting as Settings -> Liquid glass -> Glass panes.
 */
object LiquidGlassDialog {

    private class Spec(
        val unit: FloatSettingUnit,
        val labelRes: Int,
        val min: Float,
        val max: Float,
        val decimals: Int = 2
    )

    private val SPECS = listOf(
        Spec(AllSettings.liquidGlassEdgeIntensity, R.string.liquid_glass_edge_intensity, 0f, 0.1f),
        Spec(AllSettings.liquidGlassEdgeDistance, R.string.liquid_glass_edge_distance, 0.05f, 0.5f),
        Spec(AllSettings.liquidGlassFalloff, R.string.liquid_glass_falloff, 0f, 6f, 1),
        Spec(AllSettings.liquidGlassRimIntensity, R.string.liquid_glass_rim_intensity, 0f, 0.2f),
        Spec(AllSettings.liquidGlassRimDistance, R.string.liquid_glass_rim_distance, 0.1f, 2f),
        Spec(AllSettings.liquidGlassCornerBoost, R.string.liquid_glass_corner_boost, 0f, 0.1f),
        Spec(AllSettings.liquidGlassBaseIntensity, R.string.liquid_glass_base_intensity, 0f, 0.05f),
        Spec(AllSettings.liquidGlassBaseDistance, R.string.liquid_glass_base_distance, 0.05f, 0.3f),
        Spec(AllSettings.liquidGlassGloss, R.string.liquid_glass_gloss, 0f, 1f),
        Spec(AllSettings.liquidGlassSpecular, R.string.liquid_glass_specular, 0f, 1f),
        Spec(AllSettings.liquidGlassDispersion, R.string.liquid_glass_dispersion, 0f, 0.5f),
        Spec(AllSettings.liquidGlassReflection, R.string.liquid_glass_reflection, 0f, 1f),
        Spec(AllSettings.liquidGlassBlurRadius, R.string.liquid_glass_blur_radius, 1f, 15f, 1),
        Spec(AllSettings.liquidGlassTintOpacity, R.string.liquid_glass_tint_opacity, 0f, 1f)
    ).filter { it.max > it.min }

    /** Draft value of one row: nothing is written back until the sheet is confirmed. */
    private class Knob(val spec: Spec) {
        var draft: Float = runCatching { spec.unit.getValue() }.getOrDefault(spec.min)

        fun text(): String = String.format(Locale.US, "%.${spec.decimals}f", draft)

        fun fraction(): Int =
            (((draft - spec.min) / (spec.max - spec.min)) * 100f).toInt().coerceIn(0, 100)
    }

    @JvmStatic
    fun show(activity: FragmentActivity) {
        val knobs = SPECS.map { Knob(it) }
        var enabled = AllSettings.liquidGlass.getValue()
        val colors = MiuixTheme.colors(activity)

        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            // A frosted-glass sheet: the same panel material the in-game menu uses, so the
            // advanced parameters live inside a pane of glass instead of a flat dialog.
            background = activity.getDrawable(R.drawable.background_liquid_panel)
            setPadding(dp(activity, 24), dp(activity, 20), dp(activity, 24), dp(activity, 12))
        }
        sheet.addView(
            text(activity, activity.getString(R.string.setting_liquid_glass_advanced_title),
                colors.onSurface, MiuixTheme.TypeScale.TITLE.sizeSp, true)
        )
        sheet.addView(
            text(activity, activity.getString(R.string.setting_liquid_glass_advanced_desc),
                colors.onSurfaceVariantSummary, MiuixTheme.TypeScale.CAPTION.sizeSp, false)
        )

        // ── Two panes, side by side and on screen at the same time. ──────────
        //
        // The pane used to sit above one long list, so the preview was always visible but the
        // sliders ran off the bottom; the list could also be scrolled by starting the drag on a
        // slider, which is how the wrong parameter got changed. Splitting the sheet in two fixes
        // both: the preview keeps its own left column (it never scrolls), and the right column
        // scrolls within a box that has empty padding above and below its sliders, so a drag can
        // start on bare glass instead of on a thumb.
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(activity, 12), 0, 0)
        }

        val previewColumn = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = activity.getDrawable(R.drawable.background_liquid_island)
            setPadding(dp(activity, 16), dp(activity, 12), dp(activity, 16), dp(activity, 12))
            addView(
                text(activity, activity.getString(R.string.liquid_glass_preview),
                    colors.onSurfaceVariantSummary, MiuixTheme.TypeScale.CAPTION.sizeSp, false)
            )
        }
        val demo = demo(activity)
        val slice = RectF(0f, 0f, demo.width.toFloat(), demo.height.toFloat())
        val preview = View(activity).apply {
            background = GlassPaneDrawable(
                demo, slice, GlassPaneDrawable.spec(dp(activity, 60).toFloat(), dp(activity, 24).toFloat())
            )
        }
        previewColumn.addView(preview, LinearLayout.LayoutParams(MATCH, 0, 1f).apply {
            topMargin = dp(activity, 8)
        })
        // The same picture the pane refracts, small and unfiltered, so there is something to
        // compare the glass against on a device where the preview ends up tall and thin.
        val reference = android.widget.ImageView(activity).apply {
            setImageBitmap(demo)
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            alpha = 0.9f
        }
        previewColumn.addView(
            text(activity, activity.getString(R.string.liquid_glass_source),
                colors.onSurfaceVariantSummary, MiuixTheme.TypeScale.CAPTION.sizeSp, false),
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(activity, 10) }
        )
        previewColumn.addView(reference, LinearLayout.LayoutParams(MATCH, dp(activity, 54)).apply {
            topMargin = dp(activity, 4)
        })
        body.addView(previewColumn, LinearLayout.LayoutParams(0, MATCH, 1f).apply {
            marginEnd = dp(activity, 12)
        })

        // ── Right column: the switch and the sliders, scrolled on its own. ─────
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        val toggle = MiuixSwitch(activity).apply { isChecked = enabled }
        val toggleRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(activity, 14), 0, dp(activity, 4))
        }
        toggleRow.addView(
            text(activity, activity.getString(R.string.setting_liquid_glass_title),
                colors.onSurface, MiuixTheme.TypeScale.BODY.sizeSp, true),
            LinearLayout.LayoutParams(0, WRAP, 1f)
        )
        toggleRow.addView(toggle)
        toggle.setOnCheckedChangeListener { _, checked -> enabled = checked }
        toggleRow.setOnClickListener { toggle.isChecked = !toggle.isChecked }
        column.addView(toggleRow)

        var reduceTransparency = AllSettings.liquidGlassReduceTransparency.getValue()

        val previewRadius = dp(activity, 24).toFloat()
        val repaint = {
            // The pane is not square any more: it fills a tall column, and the spec is built from
            // the shorter side so the lens curvature stays correct at any shape.
            val side = minOf(
                preview.width.takeIf { it > 0 } ?: dp(activity, 240),
                preview.height.takeIf { it > 0 } ?: dp(activity, 300)
            )
            preview.background = GlassPaneDrawable(
                demo, slice, spec(knobs, side.toFloat(), previewRadius, reduceTransparency)
            )
        }
        repaint()

        // Reduce transparency: the accessibility fallback that swaps the lens for an opaque
        // sheet. Declared after repaint() because its switch repaints the preview at once.
        val reduceToggle = MiuixSwitch(activity).apply { isChecked = reduceTransparency }
        val reduceRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(activity, 8), 0, dp(activity, 4))
        }
        reduceRow.addView(
            text(activity, activity.getString(R.string.setting_liquid_glass_reduce_transparency_title),
                colors.onSurface, MiuixTheme.TypeScale.BODY.sizeSp, false),
            LinearLayout.LayoutParams(0, WRAP, 1f)
        )
        reduceRow.addView(reduceToggle)
        reduceToggle.setOnCheckedChangeListener { _, checked ->
            reduceTransparency = checked
            repaint()
        }
        reduceRow.setOnClickListener { reduceToggle.isChecked = !reduceToggle.isChecked }
        // Exactly once. Adding the same view twice throws IllegalStateException at runtime
        // ("The specified child already has a parent"), which is what crashed the advanced
        // sheet on every open; the duplicate came from an earlier edit that de-duplicated the
        // wrong pair of lines.
        column.addView(reduceRow)

        // Breathing room at the top of the scroll content, so the first slider can be dragged
        // downward without the list grabbing the gesture instead. This is the "leave a little
        // empty space" the sliders need to be findable without changing the wrong one.
        column.addView(View(activity), LinearLayout.LayoutParams(MATCH, dp(activity, 18)))

        knobs.forEach { knob ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = activity.getDrawable(R.drawable.background_liquid_chip)
                setPadding(dp(activity, 16), dp(activity, 12), dp(activity, 16), dp(activity, 12))
            }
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
                    // The pane in the other column is re-rendered from the draft right away.
                    repaint()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
            // A press on the slider must reach the slider, not start a scroll of the column -
            // otherwise a long flick over a thumb scrolls the list and changes nothing, or worse,
            // changes the next slider when the finger lands.
            slider.setOnTouchListener { view, _ ->
                view.parent.requestDisallowInterceptTouchEvent(true)
                false
            }

            row.addView(header)
            row.addView(slider, LinearLayout.LayoutParams(MATCH, WRAP))
            column.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = dp(activity, 10)
            })
        }

        // And the same breathing room at the end, so the last slider is not pinned to the edge.
        column.addView(View(activity), LinearLayout.LayoutParams(MATCH, dp(activity, 18)))

        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            // Fading edges say "there is more below" without a scrollbar over the glass.
            isFillViewport = true
            addView(column)
        }
        sheet.addView(
            body,
            LinearLayout.LayoutParams(MATCH, 0, 1f)
        )
        body.addView(scroll, LinearLayout.LayoutParams(0, MATCH, 1f))

        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(activity, 6), 0, 0)
        }
        val dialog = Dialog(activity, R.style.CustomAlertDialogTheme)
        actions.addView(
            text(activity, activity.getString(android.R.string.cancel), colors.primary,
                MiuixTheme.TypeScale.BODY.sizeSp, true).apply {
                setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10))
                setOnClickListener { dialog.dismiss() }
            }
        )
        actions.addView(
            text(activity, activity.getString(android.R.string.ok), colors.primary,
                MiuixTheme.TypeScale.BODY.sizeSp, true).apply {
                setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10))
                setOnClickListener {
                    save(knobs, enabled, reduceTransparency)
                    dialog.dismiss()
                }
            }
        )
        sheet.addView(actions)

        dialog.setContentView(sheet)
        dialog.show()
        val metrics = activity.resources.displayMetrics
        dialog.window?.setLayout(
            (metrics.widthPixels * 0.94f).toInt(),
            (metrics.heightPixels * 0.88f).toInt()
        )
        // The pane's first pass had no width: draw it again once the sheet is on screen.
        preview.post { repaint() }
    }

    /** One write for the whole decision; the launcher rebuilds its panes on the next refresh. */
    private fun save(knobs: List<Knob>, enabled: Boolean, reduceTransparency: Boolean) {
        val first = knobs.first()
        var batch = first.spec.unit.put(first.draft)
        knobs.drop(1).forEach { batch = batch.put(it.spec.unit, it.draft) }
        batch.put(AllSettings.liquidGlass, enabled)
            .put(AllSettings.liquidGlassReduceTransparency, reduceTransparency)
            .save()
    }

    /** Puts every parameter back to its default. */
    @JvmStatic
    fun reset() {
        SPECS.forEach { it.unit.reset() }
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

    /** The pane's parameters from the sheet's drafts, so the preview matches what will be saved. */
    private fun spec(knobs: List<Knob>, minSide: Float, radius: Float, opaque: Boolean = false): GlassSpec {
        fun v(unit: FloatSettingUnit): Float = knobs.first { it.spec.unit === unit }.draft
        return GlassPaneDrawable.spec(
            minSide,
            radius,
            edge = v(AllSettings.liquidGlassEdgeIntensity),
            span = v(AllSettings.liquidGlassEdgeDistance),
            rim = v(AllSettings.liquidGlassRimIntensity),
            base = v(AllSettings.liquidGlassBaseIntensity),
            thickness = v(AllSettings.liquidGlassRimDistance),
            falloff = v(AllSettings.liquidGlassFalloff),
            dispersion = v(AllSettings.liquidGlassDispersion),
            gloss = v(AllSettings.liquidGlassGloss),
            specular = v(AllSettings.liquidGlassSpecular),
            tint = v(AllSettings.liquidGlassTintOpacity),
            baseSpan = v(AllSettings.liquidGlassBaseDistance),
            corner = v(AllSettings.liquidGlassCornerBoost),
            reflection = v(AllSettings.liquidGlassReflection),
            opaque = opaque
        )
    }

    /**
     * The picture the preview refracts: bright bands and dots, because a flat colour would show
     * nothing of the bend. Its average light is what the pane reflects.
     */
    private fun demo(context: Context): Bitmap {
        val width = 240
        val height = 160
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(
                0xFFF6C453.toInt(), 0xFFE4763E.toInt(),
                0xFF3E7C8C.toInt(), 0xFF1B2430.toInt()
            ), null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        paint.color = 0xE6FFFFFF.toInt()
        for (index in 0 until 5) {
            canvas.drawCircle(24f + index * 48f, 30f + (index % 2) * 96f, 13f, paint)
        }
        paint.color = 0x66101418
        for (index in 0 until 4) {
            canvas.drawRect(0f, 28f + index * 34f, width.toFloat(), 36f + index * 34f, paint)
        }
        return bitmap
    }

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
