package com.endiq.turtlelauncher.utils.anim

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.FragmentActivity
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.ui.miuix.MiuixSlider
import com.endiq.turtlelauncher.ui.miuix.MiuixSwitch
import com.endiq.turtlelauncher.ui.miuix.MiuixTheme
import java.util.Locale
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Settings -> Layout tuning (group 16): the launcher's own surfaces are arranged on the screen
 * itself instead of through sliders.
 *
 * Long-press the island on the home screen (or the drag handle of the in-game menu) to enter the
 * editor: drag to place, pinch with two fingers to resize, and keep holding a piece to open its
 * own advanced panel (offsets, size and hide). The same hold works without entering the editor,
 * so a single piece can be adjusted straight away. Hiding writes a real GONE, so a row closes
 * the gap and the rest of the layout reflows around it; "Add" puts a hidden piece back.
 *
 * Only transforms and visibility are written (never margins or constraints), and the values are
 * stored per view id in dp, so the same numbers survive a density or orientation change.
 *
 * The editor binds to the screen only once that screen is on screen and laid out: starting early
 * bound it to the previous (detached) page, which looked like nothing happened until the screen
 * was reopened. While a piece is being dragged the parent is asked not to intercept the gesture,
 * because the in-game menu lives in a DrawerLayout and a horizontal drag used to close it and
 * drop the user back into the game.
 */
object LayoutTuning {

    private const val PREFS = "layout_direct"
    private const val HOLD_MS = 600L
    private const val READY_TRIES = 16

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
    private val watched = WeakHashMap<View, Boolean>()
    private val press = Handler(Looper.getMainLooper())

    /** Invalidates a deferred start when the editor was stopped or started again. */
    private var generation = 0

    private var lockedDrawer: DrawerLayout? = null
    private var lockedDrawerView: View? = null
    private var lockedDrawerMode = DrawerLayout.LOCK_MODE_UNLOCKED

    /** Set by the settings row, consumed by the screen it names once that screen resumes. */
    private var pendingHome = false

    // ── Applying what the user arranged ──────────────────────────────────────

    /** Puts every stored offset, size and hidden flag back on the screen that owns it. */
    @JvmStatic
    fun apply(root: View?) {
        if (root == null) return
        val prefs = prefs(root.context)
        for (id in ALL) {
            val view = root.findViewById<View>(id) ?: continue
            restore(view, prefs)
            // Only once the user has hidden something: views that start GONE for their own
            // reasons keep doing so.
            if (prefs.contains(key(id, "h"))) {
                view.visibility = if (prefs.getBoolean(key(id, "h"), false)) View.GONE else View.VISIBLE
            }
        }
        watch(root)
        // A saved offset from an older build could sit past the parent: pull every piece back
        // inside once the screen knows its bounds, instead of leaving a blank wallpaper.
        root.post {
            for (id in ALL) {
                val view = root.findViewById<View>(id) ?: continue
                view.translationX = clampX(view, view.translationX)
                view.translationY = clampY(view, view.translationY)
            }
        }
    }

    /**
     * Lets a piece be picked up by holding it still, without entering the editor first. The
     * listener passes normal taps through, so every button keeps working as before.
     */
    private fun watch(root: View?) {
        root ?: return
        if (editingRoot === root) return
        if (!enabled(root.context)) return
        val activity = activityOf(root.context) ?: return
        for (id in ALL) {
            val target = root.findViewById<View>(id) ?: continue
            if (target.visibility != View.VISIBLE) continue
            watchTarget(activity, root, target)
        }
    }

    // ── The editor itself ────────────────────────────────────────────────────

    /**
     * Binds drag / pinch / hold-to-open-panel to every visible target under [root] and shows the
     * hint bar. The start is deferred until the screen is attached, visible and laid out.
     */
    @JvmStatic
    fun edit(activity: Activity, root: View) {
        if (!enabled(activity)) return
        stop()
        val token = ++generation
        awaitReady(root, READY_TRIES) {
            if (token == generation) begin(activity, root)
        }
    }

    private fun awaitReady(root: View, tries: Int, run: () -> Unit) {
        val ready = root.isAttachedToWindow && root.isShown &&
            root.width > 0 && root.height > 0
        if (ready || tries <= 0) {
            run()
            return
        }
        root.postDelayed({ awaitReady(root, tries - 1, run) }, 80L)
    }

    private fun begin(activity: Activity, root: View) {
        if (!root.isAttachedToWindow) return
        apply(root)
        editingRoot = root
        // Leaving this screen (back to the game, a rotation, the app going away) ends the
        // editor with it: the mode must never be waiting when the user comes back.
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit
            override fun onViewDetachedFromWindow(view: View) {
                view.removeOnAttachStateChangeListener(this)
                if (editingRoot === view) stop()
            }
        })
        lockDrawerOpen(root)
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

    // ── The editor itself ────────────────────────────────────────────────────

    /** Writes the last positions out and takes the hint bar off the window. */
    @JvmStatic
    fun stop() {
        generation++
        press.removeCallbacksAndMessages(null)
        // Deliberately no save here. Every gesture and every panel change is saved as it ends;
        // saving on pause used to capture a screen that was still animating in (scale 0, a
        // screen-height translation) and that poisoned value then hid the next screen.
        bound.clear()
        val bar = bar
        (bar?.parent as? ViewGroup)?.removeView(bar)
        this.bar = null
        val root = editingRoot
        editingRoot = null
        unlockDrawer()
        if (root != null) watch(root)
    }

    @JvmStatic
    fun editing(): Boolean = editingRoot != null

    private fun bind(activity: Activity, root: View, target: View) {
        watched.remove(target)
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
        var downX = 0f
        var downY = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false
        var panelShown = false
        val hold = Runnable {
            if (root === editingRoot) {
                panelShown = true
                target.isPressed = false
                openPanel(activity, idsOf(target.id), target.id)
            }
        }

        target.setOnTouchListener { view, event ->
            detector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // The home panel sits in a scroll view and the in-game menu in a
                    // DrawerLayout: without this the parent steals the drag and the drawer
                    // closes, which read as being thrown back into the game.
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    downX = event.rawX
                    downY = event.rawY
                    startX = view.translationX
                    startY = view.translationY
                    dragging = false
                    panelShown = false
                    press.postDelayed(hold, HOLD_MS)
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
                    if (panelShown) return@setOnTouchListener true
                    if (dragging) {
                        // Clamped to the parent, so a piece can be nudged but never dragged
                        // off the screen where it could not be picked up again.
                        view.translationX = clampX(view, startX + event.rawX - downX)
                        view.translationY = clampY(view, startY + event.rawY - downY)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    press.removeCallbacks(hold)
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    if (!panelShown) save(view)
                    panelShown = false
                }
            }
            true
        }
        bound.add(target)
    }

    /**
     * Holds a piece still to open the panel for that one piece, even outside the editor. Taps
     * and drags still belong to the view: the listener only consumes the release once the panel
     * was opened, so a hold cannot also fire the button underneath it.
     */
    private fun watchTarget(activity: Activity, root: View, target: View) {
        if (watched[target] == true) return
        watched[target] = true
        val slop = ViewConfiguration.get(target.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var armed = false
        var fired = false
        val hold = Runnable {
            if (armed && editingRoot !== root) {
                fired = true
                target.isPressed = false
                target.cancelLongPress()
                target.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                openPanel(activity, idsOf(target.id), target.id)
            }
        }
        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    armed = true
                    fired = false
                    press.postDelayed(hold, HOLD_MS)
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    armed = false
                    press.removeCallbacks(hold)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (armed &&
                        (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop)
                    ) {
                        armed = false
                        press.removeCallbacks(hold)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    armed = false
                    press.removeCallbacks(hold)
                    if (fired) {
                        fired = false
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }
    }

    // ── The tuning panel ──────────────────────────────────────────────────

    /**
     * One panel for the pieces of a screen: a switch per piece and, for the selected piece,
     * size, opacity and position. It reads and writes the stored values, so Settings can tune
     * the in-game menu without starting a game; when that screen is on show behind the panel,
     * a slider also lands on the live view.
     */
    private fun openPanel(activity: Activity, ids: IntArray, selected: Int?) {
        if (activity.isFinishing || activity.isDestroyed) return
        val colors = MiuixTheme.colors(activity)
        val density = activity.resources.displayMetrics.density
        val names = labels(activity)
        var current = selected ?: ids.first()

        fun stored(id: Int) = floatArrayOf(
            prefs(activity).getFloat(key(id, "s"), 1f).coerceIn(0.55f, 1.8f),
            prefs(activity).getFloat(key(id, "a"), 1f).coerceIn(0.25f, 1f),
            prefs(activity).getFloat(key(id, "x"), 0f),
            prefs(activity).getFloat(key(id, "y"), 0f)
        )

        fun write(id: Int, values: FloatArray) {
            hold(activity)
                .putFloat(key(id, "s"), values[0])
                .putFloat(key(id, "a"), values[1])
                .putFloat(key(id, "x"), values[2])
                .putFloat(key(id, "y"), values[3])
                .apply()
            val view = activity.findViewById<View>(id) ?: return
            view.scaleX = values[0]
            view.scaleY = values[0]
            view.alpha = values[1]
            view.translationX = clampX(view, values[2] * density)
            view.translationY = clampY(view, values[3] * density)
        }

        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 16), dp(activity, 20), dp(activity, 8))
        }
        fun slider(labelRes: Int, min: Float, max: Float, current: Float, format: (Float) -> String,
                   changed: (Float) -> Unit) {
            val row = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val header = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val label = text(activity, activity.getString(labelRes), colors.onSurface,
                MiuixTheme.TypeScale.BODY.sizeSp, false)
            val value = text(activity, format(current), colors.primary,
                MiuixTheme.TypeScale.CAPTION.sizeSp, true)
            header.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            header.addView(value)
            val range = max - min
            val seek = MiuixSlider(activity).apply {
                this.max = 100
                progress = (((current - min) / range) * 100f).roundToInt().coerceIn(0, 100)
            }
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val next = min + range * (progress / 100f)
                    value.text = format(next)
                    changed(next)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
            row.addView(header)
            row.addView(seek, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            sheet.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(activity, 12) })
        }

        val dialog = Dialog(activity, R.style.CustomAlertDialogTheme)

        fun render() {
            sheet.removeAllViews()
            sheet.addView(
                text(activity, activity.getString(R.string.layout_editor_panel_title),
                    colors.onSurface, MiuixTheme.TypeScale.TITLE.sizeSp, true)
            )
            sheet.addView(
                text(activity, activity.getString(R.string.layout_editor_panel_desc),
                    colors.onSurfaceVariantSummary, MiuixTheme.TypeScale.CAPTION.sizeSp, false)
            )
            sheet.addView(
                text(activity, activity.getString(R.string.layout_editor_item_title,
                        names[current] ?: activity.getString(R.string.layout_editor_item)),
                    colors.primary, MiuixTheme.TypeScale.BODY.sizeSp, true).apply {
                    setPadding(0, dp(activity, 12), 0, 0)
                }
            )
            val values = stored(current)
            val offsetFormat = { value: Float -> String.format(Locale.US, "%d dp", value.roundToInt()) }
            val percentFormat = { value: Float -> String.format(Locale.US, "%d%%", (value * 100f).roundToInt()) }
            slider(R.string.layout_editor_offset_x, -160f, 160f, values[2], offsetFormat) {
                values[2] = it
                write(current, values)
            }
            slider(R.string.layout_editor_offset_y, -160f, 160f, values[3], offsetFormat) {
                values[3] = it
                write(current, values)
            }
            slider(R.string.layout_editor_scale_title, 0.55f, 1.8f, values[0], percentFormat) {
                values[0] = it
                write(current, values)
            }
            slider(R.string.layout_editor_opacity_title, 0.25f, 1f, values[1], percentFormat) {
                values[1] = it
                write(current, values)
            }
            sheet.addView(
                text(activity, activity.getString(R.string.layout_editor_piece_list),
                    colors.onSurfaceVariantSummary, MiuixTheme.TypeScale.CAPTION.sizeSp, true).apply {
                    setPadding(0, dp(activity, 16), 0, 0)
                }
            )
            for (id in ids) {
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(activity, 4), 0, dp(activity, 4))
                }
                row.addView(
                    text(activity, names[id] ?: "",
                        if (id == current) colors.primary else colors.onSurface,
                        MiuixTheme.TypeScale.BODY.sizeSp, id == current),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
                row.addView(
                    MiuixSwitch(activity).apply {
                        isChecked = !prefs(activity).getBoolean(key(id, "h"), false)
                        setOnCheckedChangeListener { _, on ->
                            setHidden(activity, id, !on)
                            if (id == current) render()
                        }
                    }
                )
                row.setOnClickListener {
                    current = id
                    render()
                }
                sheet.addView(row)
            }
            val actions = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(activity, 8), 0, 0)
            }
            actions.addView(
                action(activity, activity.getString(R.string.layout_tuning_reset_title), colors.primary) {
                    val touched = ALL.filter {
                        prefs(activity).contains(key(it, "h")) || prefs(activity).contains(key(it, "x")) ||
                            prefs(activity).contains(key(it, "s")) || prefs(activity).contains(key(it, "a"))
                    }
                    reset(activity)
                    for (id in touched) activity.findViewById<View>(id)?.let { resetItem(it) }
                    render()
                }
            )
            actions.addView(
                action(activity, activity.getString(R.string.layout_editor_done), colors.primary) {
                    dialog.dismiss()
                }
            )
            sheet.addView(actions)
        }
        render()

        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(sheet)
        }
        dialog.setContentView(scroll)
        dialog.show()
        val metrics = activity.resources.displayMetrics
        dialog.window?.setLayout(
            (metrics.widthPixels * 0.92f).roundToInt(),
            (metrics.heightPixels * 0.72f).roundToInt()
        )
    }

    /** Hides or shows one piece by id, for the panel's own switches. */
    private fun setHidden(context: Context, id: Int, hidden: Boolean) {
        val view = activityOf(context)?.findViewById<View>(id)
        if (hidden && view != null) {
            hide(view)
            return
        }
        hold(context).putBoolean(key(id, "h"), hidden).apply()
        view?.visibility = if (hidden) View.GONE else View.VISIBLE
    }

    private fun idsOf(id: Int) = if (id in GAME) GAME else HOME

    private fun hide(view: View) {
        hold(view.context).putBoolean(key(view.id, "h"), true).apply()
        view.visibility = View.GONE
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Toast.makeText(view.context, R.string.layout_editor_hidden, Toast.LENGTH_SHORT).show()
    }

    /** Puts one piece back to as-shipped, keeping the rest of the screen as it is. */
    private fun resetItem(view: View) {
        hold(view.context)
            .remove(key(view.id, "x"))
            .remove(key(view.id, "y"))
            .remove(key(view.id, "s"))
            .remove(key(view.id, "a"))
            .remove(key(view.id, "h"))
            .apply()
        view.scaleX = 1f
        view.scaleY = 1f
        view.alpha = 1f
        view.translationX = 0f
        view.translationY = 0f
        view.visibility = View.VISIBLE
    }

    private fun save(view: View) {
        if (!view.isAttachedToWindow) return
        if (!view.translationX.isFinite() || !view.translationY.isFinite()) return
        val density = view.resources.displayMetrics.density
        hold(view.context)
            .putFloat(key(view.id, "x"), view.translationX / density)
            .putFloat(key(view.id, "y"), view.translationY / density)
            .putFloat(key(view.id, "s"), view.scaleX.coerceIn(0.55f, 1.8f))
            .putFloat(key(view.id, "a"), view.alpha.coerceIn(0.25f, 1f))
            .apply()
    }

    /** Reads one piece's stored values; a degenerate saved scale can never blank the screen. */
    private fun restore(view: View, prefs: android.content.SharedPreferences) {
        val density = view.resources.displayMetrics.density
        val scale = prefs.getFloat(key(view.id, "s"), 1f).coerceIn(0.55f, 1.8f)
        view.scaleX = scale
        view.scaleY = scale
        view.alpha = prefs.getFloat(key(view.id, "a"), 1f).coerceIn(0.25f, 1f)
        view.translationX = clampX(view, prefs.getFloat(key(view.id, "x"), 0f) * density)
        view.translationY = clampY(view, prefs.getFloat(key(view.id, "y"), 0f) * density)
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

    // ── Drawer, hint bar, hidden pieces and entry points ─────────────────────

    /**
     * The in-game menu is a DrawerLayout child. Locking it open keeps a horizontal drag from
     * being read as "close the drawer"; the previous mode is put back when editing ends.
     */
    private fun lockDrawerOpen(root: View) {
        var child: View = root
        var parent = root.parent
        while (parent is View) {
            if (parent is DrawerLayout) {
                lockedDrawer = parent
                lockedDrawerView = child
                lockedDrawerMode = parent.getDrawerLockMode(child)
                parent.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_OPEN, child)
                return
            }
            child = parent
            parent = parent.parent
        }
    }

    private fun unlockDrawer() {
        val drawer = lockedDrawer ?: return
        val view = lockedDrawerView
        if (view != null) drawer.setDrawerLockMode(lockedDrawerMode, view)
        lockedDrawer = null
        lockedDrawerView = null
    }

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
                val root = editingRoot ?: return@setItems
                val view = root.findViewById<View>(id) ?: return@setItems
                view.visibility = View.VISIBLE
                restore(view, prefs)
                bind(activity, root, view)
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

    /**
     * Settings row for the home screen: walk back to it and start the editor there. Only the
     * pages above the home screen are popped - popping the home screen itself (the inclusive
     * pop this used to do) left the launcher on an empty page with nothing but the wallpaper.
     */
    @JvmStatic
    fun requestHome(activity: FragmentActivity) {
        pendingHome = true
        activity.supportFragmentManager.popBackStack(null, 0)
    }

    /** True once, when the home screen comes back from the settings row that asked for it. */
    @JvmStatic
    fun takeHome(): Boolean {
        val asked = pendingHome
        pendingHome = false
        return asked
    }

    /**
     * Settings row and in-game entry point for the menu layout.
     *
     * This used to open a sheet of offset sliders ("horizontal offset -32 dp"), which asked the
     * user to describe the arrangement in numbers. It now hands over to [MenuTuningPanel], which
     * draws the menu and lets the pieces be dragged and pinched where they will appear. The
     * sliders are gone on purpose - two ways to set the same value is how a layout ends up
     * disagreeing with itself.
     *
     * Still works with no game running: that panel reads the stored values, and a running game
     * only makes the numbers apply sooner.
     */
    @JvmStatic
    fun openGameMenu(activity: Activity) {
        MenuTuningPanel.show(activity)
    }

    /**
     * The in-game entry point: hand over to the editor that drags the real windows.
     *
     * Two panels for one feature is deliberate. Settings can be opened with no game running, where
     * there is nothing to drag - the preview is the only thing that can show a layout there. From
     * inside a game the exact editor is better in every way, and it is the only one that can make
     * the settings and the screen agree, because it moves the windows the game actually draws.
     */
    @JvmStatic
    fun openGameMenuInGame(activity: Activity) {
        val host = GameMenuHost.current
        if (host == null) {
            // No wrapper alive (the menu was opened outside a game): the preview still works.
            MenuTuningPanel.show(activity)
            return
        }
        MenuTuningPanel.show(activity) { host.openHudEditor() }
    }

    /** Master switch: off means no hold-to-tune listener and no editor anywhere. */
    private fun enabled(context: Context) = AllSettings.directLayoutEditing.getValue()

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

    private tailrec fun activityOf(context: Context?): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> activityOf(context.baseContext)
        else -> null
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
