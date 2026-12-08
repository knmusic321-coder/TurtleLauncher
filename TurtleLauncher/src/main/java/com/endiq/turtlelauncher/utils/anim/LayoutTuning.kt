package com.endiq.turtlelauncher.utils.anim

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.ui.miuix.MiuixTheme
import kotlin.math.abs

/**
 * Settings -> Layout tuning (group 16): the launcher's own surfaces are edited on the screen
 * itself instead of through sliders.
 *
 * Long-press the island on the home screen (or the drag handle of the in-game menu) and the
 * editor binds to every piece it can move: drag to place, pinch with two fingers to resize,
 * keep holding to take the piece off the screen. Hiding a dock button is a real GONE, so the
 * row closes the gap and the rest of the layout reflows around it; the other pieces keep their
 * constraint / weight placement and are only offset, so nothing breaks when the screen is
 * rotated or a row is added later. "Add" puts a hidden piece back.
 *
 * Only transforms and visibility are written (never margins or constraints), and the values are
 * stored per view id in dp, so the same numbers survive a density or orientation change.
 */
object LayoutTuning {

    private const val PREFS = "layout_direct"

    /** Home screen: the island, the launch panel and every tile the user can lose sight of. */
    private val HOME = intArrayOf(
        R.id.home_top_bar,
        R.id.play_layout,
        R.id.quick_actions_rail,
        R.id.custom_control_button,
        R.id.install_jar_button,
        R.id.friends_button,
        R.id.modpack_import_button,
        R.id.version,
        R.id.play_button,
        R.id.manager_profile_button
    )

    /**
     * In-game menu: the island and its tab chips. The drag handle is left out on purpose - it
     * already owns a touch listener that moves the whole panel.
     */
    private val GAME = intArrayOf(
        R.id.menu_island,
        R.id.tab_btn_debug,
        R.id.tab_btn_recording,
        R.id.tab_btn_control,
        R.id.tab_btn_hotbar,
        R.id.tab_btn_adb
    )

    private val ALL = HOME + GAME

    private var editingRoot: View? = null
    private var bar: View? = null
    private val bound = ArrayList<View>()
    private val press = Handler(Looper.getMainLooper())

    /** Set by the settings row, consumed by the screen it names once that screen resumes. */
    private var pendingHome = false

    // ── Applying what the user arranged ──────────────────────────────────────

    /** Puts every stored offset, size and hidden flag back on the screen that owns it. */
    @JvmStatic
    fun apply(root: View?) {
        if (root == null) return
        val prefs = prefs(root.context)
        val density = root.resources.displayMetrics.density
        for (id in ALL) {
            val view = root.findViewById<View>(id) ?: continue
            val scale = prefs.getFloat(key(id, "s"), 1f)
            view.scaleX = scale
            view.scaleY = scale
            view.translationX = prefs.getFloat(key(id, "x"), 0f) * density
            view.translationY = prefs.getFloat(key(id, "y"), 0f) * density
            // Only once the user has hidden something: views that start GONE for their own
            // reasons keep doing so.
            if (prefs.contains(key(id, "h"))) {
                view.visibility = if (prefs.getBoolean(key(id, "h"), false)) View.GONE else View.VISIBLE
            }
        }
    }

    // ── The editor itself ────────────────────────────────────────────────────

    /**
     * Binds drag / pinch / hold-to-hide to every visible target under [root] and shows the hint
     * bar. Any tap on a target is swallowed, so editing cannot open a screen by accident.
     */
    @JvmStatic
    fun edit(activity: Activity, root: View) {
        stop()
        apply(root)
        editingRoot = root
        for (id in ALL) {
            val target = root.findViewById<View>(id) ?: continue
            if (target.visibility != View.VISIBLE) continue
            bind(activity, root, target)
        }
        val hint = hintBar(activity)
        bar = hint
        (activity.window?.decorView as? ViewGroup)?.addView(
            hint,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = dp(activity, 24) }
        )
        Toast.makeText(activity, R.string.layout_editor_started, Toast.LENGTH_SHORT).show()
    }

    /** Writes the last positions out and takes the hint bar off the window. */
    @JvmStatic
    fun stop() {
        press.removeCallbacksAndMessages(null)
        bound.forEach {
            save(it)
            it.setOnTouchListener(null)
        }
        bound.clear()
        val bar = bar
        (bar?.parent as? ViewGroup)?.removeView(bar)
        this.bar = null
        editingRoot = null
    }

    @JvmStatic
    fun editing(): Boolean = editingRoot != null

    private fun bind(activity: Activity, root: View, target: View) {
        val detector = ScaleGestureDetector(
            activity,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val next = (target.scaleX * detector.scaleFactor).coerceIn(0.55f, 1.8f)
                    target.scaleX = next
                    target.scaleY = next
                    target.translationX = clampX(target, target.translationX)
                    target.translationY = clampY(target, target.translationY)
                    return true
                }
            }
        )
        val slop = ViewConfiguration.get(target.context).scaledTouchSlop
        val hold = Runnable {
            if (root === editingRoot) hide(target)
        }
        var downX = 0f
        var downY = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false

        target.setOnTouchListener { view, event ->
            detector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = view.translationX
                    startY = view.translationY
                    dragging = false
                    press.postDelayed(hold, 550L)
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    press.removeCallbacks(hold)
                    dragging = true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > 1) return@setOnTouchListener true
                    if (!dragging &&
                        (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop)
                    ) {
                        dragging = true
                        press.removeCallbacks(hold)
                    }
                    if (dragging) {
                        // Clamped to the parent, so a piece can be nudged but never dragged
                        // off the screen where it could not be picked up again.
                        view.translationX = clampX(view, startX + event.rawX - downX)
                        view.translationY = clampY(view, startY + event.rawY - downY)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    press.removeCallbacks(hold)
                    save(view)
                }
            }
            true
        }
        bound.add(target)
    }

    private fun hide(view: View) {
        hold(view.context).putBoolean(key(view.id, "h"), true).apply()
        view.visibility = View.GONE
        view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        Toast.makeText(view.context, R.string.layout_editor_hidden, Toast.LENGTH_SHORT).show()
    }

    private fun save(view: View) {
        val density = view.resources.displayMetrics.density
        hold(view.context)
            .putFloat(key(view.id, "x"), view.translationX / density)
            .putFloat(key(view.id, "y"), view.translationY / density)
            .putFloat(key(view.id, "s"), view.scaleX)
            .apply()
    }

    /** Keeps the piece's visual centre inside its parent; returns the allowed offset. */
    private fun clampX(view: View, wanted: Float): Float {
        val parent = view.parent as? View ?: return wanted
        if (parent.width <= 0 || view.width <= 0) return wanted
        val half = view.width * view.scaleX / 2f
        val center = view.left + view.width / 2f
        val low = half - center
        val high = parent.width - half - center
        if (low > high) return 0f
        return wanted.coerceIn(low, high)
    }

    private fun clampY(view: View, wanted: Float): Float {
        val parent = view.parent as? View ?: return wanted
        if (parent.height <= 0 || view.height <= 0) return wanted
        val half = view.height * view.scaleY / 2f
        val center = view.top + view.height / 2f
        val low = half - center
        val high = parent.height - half - center
        if (low > high) return 0f
        return wanted.coerceIn(low, high)
    }

    // ── Hint bar, hidden pieces and entry points ─────────────────────────────

    private fun hintBar(activity: Activity): View {
        val colors = MiuixTheme.colors(activity)
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = activity.getDrawable(R.drawable.background_island_panel)
            setPadding(dp(activity, 16), dp(activity, 10), dp(activity, 8), dp(activity, 8))
            elevation = dp(activity, 12).toFloat()
        }
        column.addView(
            text(
                activity,
                activity.getString(R.string.layout_editor_hint),
                colors.onSurfaceVariantSummary,
                MiuixTheme.TypeScale.CAPTION.sizeSp,
                false
            )
        )
        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        actions.addView(
            action(activity, activity.getString(R.string.layout_editor_add), colors.primary) {
                addSheet(activity)
            }
        )
        actions.addView(
            action(activity, activity.getString(R.string.layout_editor_done), colors.primary) {
                stop()
            }
        )
        column.addView(actions)
        return column
    }

    private fun addSheet(activity: Activity) {
        val prefs = prefs(activity)
        val hidden = ALL.filter { prefs.getBoolean(key(it, "h"), false) }
        if (hidden.isEmpty()) {
            Toast.makeText(activity, R.string.layout_editor_nothing_hidden, Toast.LENGTH_SHORT).show()
            return
        }
        val names = labels(activity)
        AlertDialog.Builder(activity, R.style.CustomAlertDialogTheme)
            .setTitle(R.string.layout_editor_add_title)
            .setItems(hidden.map { names[it] ?: "" }.toTypedArray()) { _, which ->
                val id = hidden[which]
                prefs.edit().putBoolean(key(id, "h"), false).apply()
                val view = editingRoot?.findViewById<View>(id) ?: return@setItems
                view.visibility = View.VISIBLE
                apply(editingRoot)
                bind(activity, editingRoot!!, view)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun labels(context: Context): Map<Int, String> = mapOf(
        R.id.home_top_bar to context.getString(R.string.layout_editor_island),
        R.id.menu_island to context.getString(R.string.layout_editor_island),
        R.id.play_layout to context.getString(R.string.layout_editor_panel),
        R.id.quick_actions_rail to context.getString(R.string.layout_editor_dock),
        R.id.version to context.getString(R.string.layout_editor_version),
        R.id.play_button to context.getString(R.string.main_launch),
        R.id.manager_profile_button to context.getString(R.string.layout_editor_profile),
        R.id.custom_control_button to context.getString(R.string.custom_control_title),
        R.id.install_jar_button to context.getString(R.string.main_install_jar_file),
        R.id.friends_button to context.getString(R.string.social_title),
        R.id.modpack_import_button to context.getString(R.string.main_modpack_import),
        R.id.tab_btn_debug to context.getString(R.string.option_category_debug),
        R.id.tab_btn_recording to context.getString(R.string.option_category_recording),
        R.id.tab_btn_control to context.getString(R.string.option_category_control),
        R.id.tab_btn_hotbar to context.getString(R.string.option_category_hotbar),
        R.id.tab_btn_adb to context.getString(R.string.option_category_adb)
    )

    /** Settings row for the home screen: walk back to it and start the editor there. */
    @JvmStatic
    fun requestHome(activity: FragmentActivity) {
        pendingHome = true
        activity.supportFragmentManager.popBackStack(
            null, FragmentManager.POP_BACK_STACK_INCLUSIVE
        )
    }

    /** True once, when the home screen comes back from the settings row that asked for it. */
    @JvmStatic
    fun takeHome(): Boolean {
        val asked = pendingHome
        pendingHome = false
        return asked
    }

    /** Settings row for the in-game menu: only a running game has one to edit. */
    @JvmStatic
    fun requestGame(activity: Activity) {
        val host = activity as? net.endiq.launcher.MainActivity
        if (host == null || !host.editGameMenuLayout()) {
            Toast.makeText(activity, R.string.layout_editor_open_game, Toast.LENGTH_SHORT).show()
        }
    }

    /** Every stored value goes; the next refresh puts the screens back as shipped. */
    @JvmStatic
    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }

    @JvmStatic
    fun summary(context: Context): String {
        val prefs = prefs(context)
        val changed = ALL.count {
            prefs.contains(key(it, "x")) || prefs.getBoolean(key(it, "h"), false)
        }
        return if (changed == 0) context.getString(R.string.layout_tuning_summary)
        else context.getString(R.string.layout_tuning_summary_changed, changed)
    }

    // ── Plumbing ─────────────────────────────────────────────────────────────

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun hold(context: Context) = prefs(context).edit()

    private fun key(id: Int, field: String) = "v$id.$field"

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

    private fun action(
        context: Context,
        label: String,
        color: Int,
        run: () -> Unit
    ): TextView = text(context, label, color, MiuixTheme.TypeScale.BODY.sizeSp, true).apply {
        setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8))
        setOnClickListener { run() }
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
