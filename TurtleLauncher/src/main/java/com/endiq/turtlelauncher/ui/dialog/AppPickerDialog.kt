package com.endiq.turtlelauncher.ui.dialog

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.feature.shizuku.BackgroundAppKiller
import com.endiq.turtlelauncher.ui.miuix.MiuixTheme
import kotlin.math.roundToInt

/**
 * Multi-select list of launchable apps, used by the Shizuku "apps to close" and "never close"
 * rows. Same surface/timing as [ChoicePickerDialog], just with a confirm button because several
 * rows can be picked.
 */
class AppPickerDialog(
    context: Context,
    private val title: CharSequence,
    private val apps: List<BackgroundAppKiller.App>,
    selected: Set<String>,
    private val onConfirmed: (Set<String>) -> Unit
) : Dialog(context, R.style.CustomAlertDialogTheme) {

    private val checked = selected.toMutableSet()
    private val density = context.resources.displayMetrics.density

    private fun dp(value: Float): Int = (value * density + 0.5f).roundToInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(
            buildContent(),
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        setCancelable(true)
        setCanceledOnTouchOutside(true)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(if (MiuixTheme.isDarkMode(context)) 0.60f else 0.30f)
        }
    }

    override fun onStart() {
        super.onStart()
        val activityDecor = (context as? Activity)?.window?.decorView
        val availableWidth = activityDecor?.width?.takeIf { it > 0 }
            ?: context.resources.displayMetrics.widthPixels
        val maxWidth = minOf(dp(560f), (availableWidth - dp(32f)).coerceAtLeast(dp(1f)))
        window?.setLayout(maxWidth, WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun buildContent(): View {
        val colors = MiuixTheme.colors(context)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(14f))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(colors.background)
                cornerRadius = dp(24f).toFloat()
                setStroke(dp(1f), colors.outline)
            }
            clipChildren = false
            clipToPadding = false
        }

        root.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(2f), dp(4f), dp(12f))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (apps.isEmpty()) {
            rows.addView(TextView(context).apply {
                text = context.getString(R.string.shizuku_apps_pick_empty)
                setTextColor(Color.LTGRAY)
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f), 0, dp(14f), 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52f)))
        } else {
            apps.forEach { app -> rows.addView(appRow(app), rowParams()) }
        }

        val activityDecor = (context as? Activity)?.window?.decorView
        val availableHeight = activityDecor?.height?.takeIf { it > 0 }
            ?: context.resources.displayMetrics.heightPixels
        val maxRowsHeight = (availableHeight - dp(200f)).coerceAtLeast(dp(72f))
        val rowsHeight = minOf(maxRowsHeight, apps.size.coerceAtLeast(1) * dp(56f))
        root.addView(ScrollView(context).apply {
            isFillViewport = false
            addView(rows, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowsHeight))

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        actions.addView(actionButton(context.getString(android.R.string.cancel)) { dismiss() })
        actions.addView(actionButton(context.getString(android.R.string.ok)) {
            onConfirmed(checked.toSet())
            dismiss()
        })
        root.addView(actions, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) })
        return root
    }

    private fun rowParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, dp(52f)
    ).apply { bottomMargin = dp(4f) }

    private fun appRow(app: BackgroundAppKiller.App): LinearLayout {
        val mark = TextView(context).apply {
            text = if (app.packageName in checked) "✓" else ""
            setTextColor(MiuixTheme.colors(context).primary)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(dp(14f), dp(4f), dp(14f), dp(4f))
            setBackgroundResource(
                if (app.packageName in checked) R.drawable.background_item_selected
                else R.drawable.background_item_unselected
            )
            setOnClickListener {
                if (!checked.remove(app.packageName)) checked.add(app.packageName)
                val picked = app.packageName in checked
                mark.text = if (picked) "✓" else ""
                setBackgroundResource(
                    if (picked) R.drawable.background_item_selected
                    else R.drawable.background_item_unselected
                )
            }
        }
        row.addView(TextView(context).apply {
            text = app.label
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        row.addView(mark, LinearLayout.LayoutParams(dp(28f), ViewGroup.LayoutParams.MATCH_PARENT))
        return row
    }

    private fun actionButton(label: String, action: () -> Unit) = TextView(context).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 16f
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        setPadding(dp(20f), 0, dp(20f), 0)
        setBackgroundResource(R.drawable.background_item_unselected)
        setOnClickListener { action() }
    }
}
