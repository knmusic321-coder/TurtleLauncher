package com.endiq.turtlelauncher.ui.dialog

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.endiq.turtlelauncher.R
import androidx.core.content.ContextCompat
import com.endiq.turtlelauncher.feature.theme.CombinedAppearance
import com.endiq.turtlelauncher.feature.theme.ThemeManager
import com.endiq.turtlelauncher.setting.AllSettings

/** Dedicated card's editor: glass tint/edge and tactile control depth are independent knobs. */
class CombinedAppearanceDialog(private val activity: FragmentActivity) : Dialog(activity, R.style.CustomAlertDialogTheme) {
    companion object {
        @JvmStatic fun show(activity: FragmentActivity) {
            val dialog = CombinedAppearanceDialog(activity)
            dialog.show()
            CombinedAppearance.applyToDialog(dialog, styleContents = false)
        }
    }

    private val rows = mutableListOf<Pair<Int, TextView>>()
    private var enabled = AllSettings.neumorphicGlassEnabled.getValue()

    init {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(12))
        }
        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.combined_appearance_title)
            textSize = 20f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.combined_appearance_desc)
            textSize = 13f
            setTextColor(0xFFBFC8D2.toInt())
            setPadding(0, dp(5), 0, dp(14))
        })

        val toggle = Switch(activity).apply {
            text = activity.getString(R.string.combined_appearance_enable)
            isChecked = enabled
            setTextColor(Color.WHITE)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(ThemeManager.accent(), 0xFF69736F.toInt())
            )
            setOnCheckedChangeListener { _, checked -> enabled = checked }
        }
        content.addView(toggle, rowParams())
        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.combined_appearance_scope)
            textSize = 12f
            setTextColor(0xFFBFC8D2.toInt())
            setPadding(0, dp(4), 0, dp(12))
        })

        addSlider(content, R.string.combined_appearance_opacity, 12, 32,
            AllSettings.appearanceGlassOpacity.getValue(), "%")
        addSlider(content, R.string.combined_appearance_border, 0, 100,
            AllSettings.appearanceGlassBorder.getValue(), "%")
        addSlider(content, R.string.combined_appearance_depth, 0, 100,
            AllSettings.appearanceNeumorphicDepth.getValue(), "%")
        addSlider(content, R.string.combined_appearance_corners, 70, 150,
            AllSettings.appearanceCombinedCorners.getValue(), "%")

        val scroll = android.widget.ScrollView(activity).apply { addView(content) }
        // Keep actions pinned below the scrollable controls for compact screens.
        setContentView(androidx.appcompat.widget.LinearLayoutCompat(activity).apply {
            orientation = LinearLayout.VERTICAL
            val scrollHeight = (activity.resources.displayMetrics.heightPixels * 0.74f).toInt().coerceAtLeast(dp(280))
            addView(scroll, ViewGroup.LayoutParams.MATCH_PARENT, scrollHeight)
            addView(LinearLayout(activity).apply {
                gravity = android.view.Gravity.END
                setPadding(dp(8), dp(4), dp(8), dp(8))
                addView(TextView(activity).apply {
                    text = activity.getString(R.string.appearance_reset)
                    setTextColor(0xFFBFC8D2.toInt()); setPadding(dp(12), dp(10), dp(12), dp(10))
                    setOnClickListener {
                        enabled = false
                        AllSettings.neumorphicGlassEnabled.put(false).save()
                        AllSettings.appearanceGlassOpacity.put(24).save()
                        AllSettings.appearanceGlassBorder.put(65).save()
                        AllSettings.appearanceNeumorphicDepth.put(55).save()
                        AllSettings.appearanceCombinedCorners.put(100).save()
                        dismiss(); activity.recreate()
                    }
                })
                addView(TextView(activity).apply {
                    text = activity.getString(R.string.appearance_apply)
                    setTextColor(0xFF9ED9B4.toInt()); setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    setOnClickListener {
                        AllSettings.neumorphicGlassEnabled.put(enabled).save()
                        rows.forEach { (key, value) -> saveValue(key, value.tag as Int) }
                        dismiss(); activity.recreate()
                    }
                })
            }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        setTitle(activity.getString(R.string.combined_appearance_title))
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun addSlider(parent: LinearLayout, title: Int, min: Int, max: Int, initial: Int, suffix: String) {
        val valueAtOpen = initial.coerceIn(min, max)
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(16).toFloat()
                setColor(0x1FFFFFFF)
            }
            elevation = dp(2).toFloat()
        }
        val label = TextView(activity).apply {
            text = "${activity.getString(title)}: $valueAtOpen$suffix"
            textSize = 13f; setTextColor(Color.WHITE); tag = valueAtOpen
        }
        val slider = SeekBar(activity).apply {
            setProgressDrawable(ContextCompat.getDrawable(activity, R.drawable.combined_appearance_seekbar_track))
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            this.max = max - min; progress = valueAtOpen - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + min; label.text = "${activity.getString(title)}: $value$suffix"; label.tag = value
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        row.addView(label)
        row.addView(slider)
        val space = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        space.topMargin = dp(5); space.bottomMargin = dp(5)
        parent.addView(row, space)
        rows += title to label
    }

    private fun saveValue(title: Int, value: Int) {
        when (title) {
            R.string.combined_appearance_opacity -> AllSettings.appearanceGlassOpacity.put(value).save()
            R.string.combined_appearance_border -> AllSettings.appearanceGlassBorder.put(value).save()
            R.string.combined_appearance_depth -> AllSettings.appearanceNeumorphicDepth.put(value).save()
            R.string.combined_appearance_corners -> AllSettings.appearanceCombinedCorners.put(value).save()
        }
    }

    private fun rowParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
