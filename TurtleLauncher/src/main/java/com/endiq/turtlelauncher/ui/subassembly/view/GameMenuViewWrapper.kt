package com.endiq.turtlelauncher.ui.subassembly.view

import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.view.View
import android.widget.TextView
import com.getkeepsafe.taptargetview.TapTargetView
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.feature.inputstats.InputStatsTracker
import com.endiq.turtlelauncher.feature.inputstats.SessionStatsTracker
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.utils.NewbieGuideUtils
import com.endiq.turtlelauncher.utils.file.FileTools.Companion.formatFileSize
import com.endiq.turtlelauncher.utils.platform.MemoryUtils
import com.petterp.floatingx.assist.FxGravity
import com.petterp.floatingx.assist.helper.FxScopeHelper
import com.petterp.floatingx.listener.IFxViewLifecycle
import com.petterp.floatingx.listener.control.IFxScopeControl
import com.petterp.floatingx.view.FxViewHolder
import net.endiq.launcher.LwjglGlfwKeycode
import org.lwjgl.glfw.CallbackBridge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.app.ActivityManager
import android.content.Context
import com.endiq.turtlelauncher.feature.turtle.HudRefreshPolicy
import com.endiq.turtlelauncher.utils.anim.HudModuleHandle
import com.endiq.turtlelauncher.utils.anim.HudModules

class GameMenuViewWrapper @JvmOverloads constructor(
    private val activity: Activity,
    private val listener: View.OnClickListener,
    private val showInfo: Boolean,
    private val buttonGravity: FxGravity? = null
) {
    companion object {
        private const val TAG = "GameMenuViewWrapper"
        private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    }

    private val handler = Handler(Looper.getMainLooper())
    private var refreshTask: Runnable? = null
    private var paused = false
    private var disposed = false
    private val memoryText: String = AllSettings.gameMenuMemoryText.getValue()

    private var showMemory: Boolean = false
    private var showNativeMemory: Boolean = false
    private var showFPS: Boolean = false
    private var showCps: Boolean = false
    private var showKeystrokes: Boolean = false
    private var showMousestrokes: Boolean = false
    private var showStopwatch: Boolean = false
    private var showPlaytime: Boolean = false
    private var showSystemResources: Boolean = false
    private var showTime: Boolean = false
    private var showRamGraph: Boolean = false
    private var showPing: Boolean = false
    private var showScreenshotButton: Boolean = false
    private var showSessionStats: Boolean = false
    private var buttonVisible: Boolean = false

    private var buttonScopeFx: IFxScopeControl? = null

    /**
     * One window per HUD module.
     *
     * Each module is inflated from its own small layout and owns one window, so the modules are
     * laid out independently instead of stacked inside one vertical `LinearLayout`.
     *
     * Touch is the whole risk in a HUD over a game. A FloatingX window cannot be made
     * transparent to it - the container is always `isClickable = true` - so the modules are
     * parented into the activity's content view instead, left non-clickable, and positioned
     * absolutely. A non-clickable view does not consume a touch, so the game keeps everything that
     * does not land on the screenshot button or the ping readout. This is what replaced the
     * floating windows after "cannot do anything in game".
     */
    private val moduleViews = LinkedHashMap<String, View>()
    private val moduleWindows = LinkedHashMap<String, HudModuleHandle>()

    init {
        refreshState()
        thinkForButtonVisibility()
        if (showInfo && !paused && !disposed) thinkForHudVisibility()
    }

    private fun getButtonWindow(): IFxScopeControl {
        return FxScopeHelper.Builder().apply {
            setLayout(R.layout.view_game_menu_window)
            setOnClickListener(0L, listener)
            setEnableEdgeAdsorption(false)
            addViewLifecycle(object : IFxViewLifecycle {
                override fun initView(holder: FxViewHolder) {
                    holder.view.alpha = AllSettings.gameMenuAlpha.getValue().toFloat() / 100f
                }

                override fun detached(view: View) {}
            })
            setGravity(getCurrentGravity())
        }.build().toControl(activity)
    }

    /** The layout a module is inflated from; the mapping lives in [HudModules]. */
    private fun moduleLayout(key: String): Int =
        HudModules.layoutOf(key) ?: R.layout.hud_module_screenshot

    private fun buildHudWindows() {
        moduleWindows.values.forEach { it.release() }
        moduleWindows.clear()
        moduleViews.clear()

        // Only these two do something when tapped; the rest must stay transparent to touches.
        val interactive = setOf("screenshot", "ping")
        val content = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
        for (key in HudModules.ORDER) {
            if (!isModuleEnabled(key)) continue
            val view = activity.layoutInflater.inflate(moduleLayout(key), null)
            if (key !in interactive) {
                // A clickable view consumes the touch even when nothing listens; this is what
                // makes the rest of the HUD invisible to the finger.
                view.isClickable = false
                view.isLongClickable = false
                view.isFocusable = false
                view.isFocusableInTouchMode = false
            }
            view.alpha = groupAlpha()
            applyModuleScale(view)
            moduleViews[key] = view

            content.addView(view)
            val params = view.layoutParams as? android.widget.FrameLayout.LayoutParams
            if (params != null) {
                params.gravity = android.view.Gravity.TOP or android.view.Gravity.START
                view.layoutParams = params
            }
            moduleWindows[key] = object : HudModuleHandle {
                override fun moveTo(x: Float, y: Float) {
                    view.x = x
                    view.y = y
                }

                override fun release() {
                    (view.parent as? android.view.ViewGroup)?.removeView(view)
                }
            }
            // Placed after a layout pass: the default column needs each module's measured height,
            // and a view that has never been laid out has none yet.
            view.post { place(key) }
        }
        bindModules()
        // The modules and their toggles just changed, so the loop's interval and its existence
        // have to be decided here - this is the only place that knows what is on screen.
        if (showInfo) startHudTimer()
    }

    private fun isModuleEnabled(key: String): Boolean = when (key) {
        "fps" -> showFPS
        "memory" -> showMemory
        "cps" -> showCps
        "system_resources" -> showSystemResources
        "time" -> showTime
        "stopwatch" -> showStopwatch
        "playtime" -> showPlaytime
        "keystrokes" -> showKeystrokes
        "mousestrokes" -> showMousestrokes
        "ping" -> showPing
        "ram_graph" -> showRamGraph
        "session_stats" -> showSessionStats
        else -> showScreenshotButton
    }

    /** Group opacity from Advanced appearance. */
    private fun groupAlpha(): Float = AllSettings.hudAlpha.getValue().toFloat() / 100f

    /**
     * The Settings "module size" percent, which every module follows.
     *
     * It was written by its slider and read by nothing, so the slider moved and the HUD never
     * changed size - one of the "the size here is not the size in game" reports. The tuning
     * preview applies the same number, so the two stay equal.
     */
    private fun globalScale(): Float =
        (AllSettings.hudModuleScale.getValue() / 100f).takeIf { it > 0f } ?: 1f

    /** What the module really covers: the global size multiplier from Settings. */
    private fun effectiveScale(): Float = globalScale()

    /**
     * One scaling mechanism for every module: a view transform.
     *
     * This used to branch. TextViews were re-sized with `setTextSize`, everything else got
     * `scaleX`/`scaleY`, so two modules carrying the same stored scale could still end up
     * different sizes - the "the modules are not the same size as each other" report. It also
     * made the preview unable to match the game, because the preview draws measured bounds and
     * cannot know what `setTextSize` did.
     *
     * With a single transform the game's size for a module is exactly `measured × scale`, which
     * is the formula the tuning preview draws. Pumping it is the only thing keeping them equal.
     */
    private fun applyModuleScale(view: View) {
        val scale = effectiveScale()
        view.scaleX = scale
        view.scaleY = scale
        // A transform grows around the pivot, and the pivot defaults to the centre - which would
        // slide a module away from the corner it was placed in as it got bigger. Pin the top-left.
        view.pivotX = 0f
        view.pivotY = 0f
    }

    /**
     * The screen the game actually renders into.
     *
     * `resources.displayMetrics` is the *window* the launcher's own UI occupies; once a game is
     * running, that is not the same rectangle the HUD is laid out over. Asking for the real
     * display metrics is what keeps the column in the corner of the screen the game draws into.
     */
    private fun screenWidth(): Float = com.endiq.turtlelauncher.utils.anim.HudModules
        .screenMetrics(activity).widthPixels.toFloat()

    private fun screenHeight(): Float = com.endiq.turtlelauncher.utils.anim.HudModules
        .screenMetrics(activity).heightPixels.toFloat()

    private fun positionX(key: String, view: View): Float {
        // The size the module actually covers on screen: the transform scales it around the
        // top-left pivot, so the drawn width is the measured width times the scale.
        val width = (view.measuredWidth.takeIf { it > 0 }?.toFloat() ?: view.width.toFloat()) *
            effectiveScale()
        return defaultX(width, screenWidth())
    }

    private fun positionY(key: String, view: View): Float {
        return defaultY(key, screenHeight())
    }

    private fun defaultX(width: Float, screenWidth: Float): Float {
        val gravity = getHudGravity()
        val right = gravity == FxGravity.RIGHT_OR_TOP || gravity == FxGravity.RIGHT_OR_BOTTOM
        return if (right) (screenWidth - width).coerceAtLeast(0f) else 0f
    }

    /** The old column, reproduced as positions: same order, same gaps, same corner. */
    private fun defaultY(key: String, screenHeight: Float): Float {
        val index = HudModules.ORDER.indexOf(key)
        if (index < 0) return 0f
        val gravity = getHudGravity()
        val bottom = gravity == FxGravity.LEFT_OR_BOTTOM || gravity == FxGravity.RIGHT_OR_BOTTOM
        val density = activity.resources.displayMetrics.density
        val gap = 2f * density
        val fallback = 18f * density
        val heights = FloatArray(index)
        for (i in 0 until index) {
            val view = moduleViews[HudModules.ORDER[i]]
            val measured = (view?.measuredHeight ?: 0).toFloat()
            heights[i] = if (measured > 0f) measured else fallback
        }
        // defaultStack already returns an absolute y for the chosen corner; adding a top offset
        // on top of it would double-count the column height.
        return HudModules.defaultStack(index, heights, gap, screenHeight, bottom)
    }

    /** One module's window, once the view has a size. */
    private fun place(key: String) {
        val view = moduleViews[key] ?: return
        val window = moduleWindows[key] ?: return
        window.moveTo(positionX(key, view), positionY(key, view))
    }

    private fun startNewbieGuide(mainView: View) {
        if (NewbieGuideUtils.showOnlyOne(TAG)) return
        TapTargetView.showFor(
            activity,
            NewbieGuideUtils.getSimpleTarget(activity, mainView,
                activity.getString(R.string.setting_category_game_menu),
                activity.getString(R.string.newbie_guide_game_menu)
            )
        )
    }

    /** Controls only the menu button's visibility (e.g. hidden when the control layout already has its own menu button). */
    fun setVisibility(visible: Boolean) {
        this.buttonVisible = visible
        thinkForButtonVisibility()
    }

    /** Called when relevant settings (HUD module toggles, alpha, position, etc.) change. */
    fun refreshSettingsState() {
        refreshState()
        thinkForButtonVisibility()
        if (showInfo && !paused && !disposed) thinkForHudVisibility()
    }

    private fun thinkForButtonVisibility() {
        if (buttonVisible) {
            if (buttonScopeFx == null) {
                buttonScopeFx = getButtonWindow().apply {
                    show()
                    getView()?.let { startNewbieGuide(it) }
                }
            }
        } else {
            buttonScopeFx?.cancel()
            buttonScopeFx = null
        }
    }

    /** Any module on at all? Derived from the flags, so a new module cannot be forgotten here. */
    private fun thinkForHudVisibility() {
        val shouldShow = showMemory || showFPS || showCps || showKeystrokes || showMousestrokes ||
            showStopwatch || showPlaytime || showSystemResources || showTime ||
            showRamGraph || showPing || showScreenshotButton || showSessionStats

        if (shouldShow) {
            buildHudWindows()
        } else {
            moduleWindows.values.forEach { it.release() }
            moduleWindows.clear()
            moduleViews.clear()
            cancelInfoTimer()
        }
    }

    private fun refreshState() {
        showMemory = AllSettings.gameMenuShowMemory.getValue()
        showNativeMemory = AllSettings.gameMenuShowNativeMemory.getValue()
        showFPS = AllSettings.gameMenuShowFPS.getValue()
        showCps = AllSettings.showCpsHud.getValue()
        showKeystrokes = AllSettings.showKeystrokesHud.getValue()
        showMousestrokes = AllSettings.showMousestrokesHud.getValue()
        showStopwatch = AllSettings.showStopwatchHud.getValue()
        showPlaytime = AllSettings.showPlaytimeHud.getValue()
        showSystemResources = AllSettings.showSystemResourcesHud.getValue()
        showTime = AllSettings.showTimeHud.getValue()
        showRamGraph = AllSettings.showRamGraphHud.getValue()
        showPing = AllSettings.showPingHud.getValue()
        showScreenshotButton = AllSettings.showScreenshotButtonHud.getValue()
        showSessionStats = AllSettings.showSessionStatsHud.getValue()
    }

    /**
     * Wires the module windows that need an action.
     *
     * This and [refreshModules] replace the old single-window `updateInfoText(view)`: the lookups
     * happen once per rebuild here, and the reads happen on the timer there. Splitting them is
     * what lets each module live in its own window - there is no single view to search any more.
     */
    private fun bindModules() {
        (moduleViews["screenshot"] as? TextView)?.setOnClickListener {
            com.endiq.turtlelauncher.feature.turtle.ScreenshotHelper.takeScreenshot(activity)
        }
        (moduleViews["ping"] as? TextView)?.let { pingText ->
            pingText.contentDescription = activity.getString(R.string.hud_ping_target)
            pingText.setOnClickListener { showPingTargetDialog() }
        }
        if (showPing) {
            com.endiq.turtlelauncher.feature.turtle.PingTracker.start()
        } else {
            com.endiq.turtlelauncher.feature.turtle.PingTracker.stop()
        }
    }

    /**
     * One read pass over the modules that are on screen.
     *
     * Each branch reads the same source as before; what changed is that a module is reached
     * through its own window from [moduleViews] instead of by id in one shared layout, and every
     * branch is skipped when its module is off.
     */
    private fun refreshModules() {
        val memoryText = moduleViews["memory"] as? TextView
        val fpsText = moduleViews["fps"] as? TextView
        val cpsText = moduleViews["cps"] as? TextView
        val systemResourcesText = moduleViews["system_resources"] as? TextView
        val timeText = moduleViews["time"] as? TextView
        val stopwatchText = moduleViews["stopwatch"] as? TextView
        val playtimeText = moduleViews["playtime"] as? TextView
        val pingText = moduleViews["ping"] as? TextView
        val ramGraphView =
            moduleViews["ram_graph"] as? com.endiq.turtlelauncher.feature.turtle.RamGraphView
        val sessionTimeText = moduleViews["session_stats"]?.findViewById<TextView>(R.id.session_stats_time)
        val sessionKeysText = moduleViews["session_stats"]?.findViewById<TextView>(R.id.session_stats_keys)
        val sessionClicksText =
            moduleViews["session_stats"]?.findViewById<TextView>(R.id.session_stats_clicks)
        val keystrokes = moduleViews["keystrokes"]
        val mousestrokes = moduleViews["mousestrokes"]

        val heldColor = android.graphics.Color.parseColor("#9CCF93") // Status: Success, when held
        val idleColor = android.graphics.Color.parseColor("#33F2F5F0") // faint white when idle

        val keyStates = mutableMapOf<TextView, Boolean>()
        fun setKeyColor(key: TextView?, held: Boolean) {
            if (key == null) return
            if (keyStates.put(key, held) != held) {
                key.setBackgroundColor(if (held) heldColor else idleColor)
            }
        }
        val memoryInfo = ActivityManager.MemoryInfo()
        val activityManager = activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        var lastSlowUpdate = -1L
        var lastBatteryUpdate = -1L
        var batteryPercent = -1

        fun tick() {
            val now = SystemClock.uptimeMillis()
            val updateSlow = lastSlowUpdate < 0 || now - lastSlowUpdate >= 1000L
            if (updateSlow) lastSlowUpdate = now
            if (updateSlow && (showMemory || showRamGraph)) activityManager.getMemoryInfo(memoryInfo)
            if (showSystemResources && (lastBatteryUpdate < 0 || now - lastBatteryUpdate >= 30_000L)) {
                lastBatteryUpdate = now
                batteryPercent = getBatteryPercent()
            }
            if (showMemory && updateSlow && memoryText != null) {
                val nativeSuffix = if (showNativeMemory) {
                    val nativeMb = MemoryUtils.getNativeHeapAllocated() / (1024 * 1024)
                    " (N: ${nativeMb}M)"
                } else ""
                val memoryString = "${this@GameMenuViewWrapper.memoryText} ${formatFileSize(memoryInfo.totalMem - memoryInfo.availMem)}/${formatFileSize(memoryInfo.totalMem)}$nativeSuffix".let { string ->
                    if (string.length > 40) return@let string.take(40)
                    string
                }
                memoryText.text = memoryString
            }
            if (showFPS && updateSlow && fpsText != null) {
                fpsText.text = "FPS: ${CallbackBridge.getCurrentFps()}"
            }
            if (showCps && updateSlow && cpsText != null) {
                cpsText.text = "CPS: ${InputStatsTracker.getCps()}"
            }
            if (showSystemResources && updateSlow && systemResourcesText != null) {
                systemResourcesText.text =
                    if (batteryPercent >= 0) "Battery: $batteryPercent%" else "Battery: --"
            }
            if (showTime && updateSlow && timeText != null) {
                timeText.text = timeFormat.format(Date())
            }
            if (showStopwatch && updateSlow && stopwatchText != null) {
                stopwatchText.text =
                    "Session: ${SessionStatsTracker.formatDuration(SessionStatsTracker.getSessionElapsedMs())}"
            }
            if (showPlaytime && updateSlow && playtimeText != null) {
                playtimeText.text =
                    "Playtime: ${SessionStatsTracker.formatDuration(SessionStatsTracker.getTotalPlaytimeMs())}"
            }
            if (showSessionStats && updateSlow) {
                sessionTimeText?.text = activity.getString(
                    R.string.hud_session_stats_time,
                    SessionStatsTracker.formatDuration(SessionStatsTracker.getSessionElapsedMs())
                )
                sessionKeysText?.text =
                    activity.getString(R.string.hud_session_stats_keys, SessionStatsTracker.getSessionKeyPresses())
                sessionClicksText?.text =
                    activity.getString(R.string.hud_session_stats_clicks, SessionStatsTracker.getSessionClicks())
            }
            if (showKeystrokes) {
                val wHeld = InputStatsTracker.isKeyHeld(LwjglGlfwKeycode.GLFW_KEY_W.toInt())
                val aHeld = InputStatsTracker.isKeyHeld(LwjglGlfwKeycode.GLFW_KEY_A.toInt())
                val sHeld = InputStatsTracker.isKeyHeld(LwjglGlfwKeycode.GLFW_KEY_S.toInt())
                val dHeld = InputStatsTracker.isKeyHeld(LwjglGlfwKeycode.GLFW_KEY_D.toInt())
                val spaceHeld = InputStatsTracker.isKeyHeld(LwjglGlfwKeycode.GLFW_KEY_SPACE.toInt())
                setKeyColor(keystrokes?.findViewById(R.id.key_w), wHeld)
                setKeyColor(keystrokes?.findViewById(R.id.key_a), aHeld)
                setKeyColor(keystrokes?.findViewById(R.id.key_s), sHeld)
                setKeyColor(keystrokes?.findViewById(R.id.key_d), dHeld)
                setKeyColor(keystrokes?.findViewById(R.id.key_space), spaceHeld)
            }
            if (showMousestrokes) {
                val leftHeld = InputStatsTracker.isLeftMouseHeld()
                val rightHeld = InputStatsTracker.isRightMouseHeld()
                setKeyColor(mousestrokes?.findViewById(R.id.mouse_left), leftHeld)
                setKeyColor(mousestrokes?.findViewById(R.id.mouse_right), rightHeld)
            }
            if (showPing && updateSlow && pingText != null) {
                val ms = com.endiq.turtlelauncher.feature.turtle.PingTracker.getPingMs()
                val pingString = when {
                    com.endiq.turtlelauncher.feature.turtle.PingTracker.getTargetAddress().isEmpty() ->
                        activity.getString(R.string.hud_ping_tap_to_set)
                    ms >= 0 -> "Ping: $ms ms"
                    else -> "Ping: -- ms"
                }
                pingText.text = pingString
            }
            if (showRamGraph && updateSlow && ramGraphView != null) {
                val usedMb = (memoryInfo.totalMem - memoryInfo.availMem) / (1024 * 1024)
                val totalMb = memoryInfo.totalMem / (1024 * 1024)
                ramGraphView.pushSample(usedMb, totalMb)
            }
        }

        // Guarded: one failing widget read (e.g. a native bridge call) must not kill the timer.
        runCatching { tick() }
            .onFailure { android.util.Log.w(TAG, "HUD update failed", it) }
    }

    /**
     * The single HUD refresh loop.
     *
     * Started by [buildHudWindows] instead of being created inside the binding pass, and guarded
     * so a rebuild does not leave a second loop running. Two loops would mean two `postDelayed`
     * chains updating the same views forever, and cancelInfoTimer() could only stop the last.
     */
    private fun startHudTimer() {
        cancelInfoTimer()
        val needsTimer = showMemory || showFPS || showCps || showKeystrokes || showMousestrokes ||
            showStopwatch || showPlaytime || showSystemResources || showTime || showPing || showRamGraph
        if (!needsTimer) return
        val interval = HudRefreshPolicy.intervalMs(
            AllSettings.gameMenuInfoRefreshRate.getValue().toLong(),
            showKeystrokes || showMousestrokes
        )
        refreshTask = object : Runnable {
            override fun run() {
                if (disposed) return
                if (!paused) {
                    runCatching { refreshModules() }
                        .onFailure { android.util.Log.w(TAG, "HUD update failed", it) }
                }
                // Always reschedule. This used to return without re-posting when a tick landed
                // before the floating view had attached (common on slow devices during game
                // startup) or while paused, which killed every HUD readout - FPS included - for
                // the rest of the session. cancelInfoTimer() is the single stop path.
                handler.postDelayed(this, interval)
            }
        }.also { handler.postDelayed(it, interval) }
    }

    /** Lifecycle-owned polling: no HUD work or ping sockets while the game is hidden. */
    fun onResume() {
        if (disposed) return
        paused = false
        if (showInfo) thinkForHudVisibility()
    }

    fun onPause() {
        paused = true
        cancelInfoTimer()
    }

    fun dispose() {
        disposed = true
        onPause()
        moduleWindows.values.forEach { it.release() }
        moduleWindows.clear()
        moduleViews.clear()
        buttonScopeFx?.cancel()
        buttonScopeFx = null
    }

    private fun showPingTargetDialog() {
        val input = android.widget.EditText(activity).apply {
            setSingleLine(true)
            hint = activity.getString(R.string.hud_ping_target_hint)
            setText(com.endiq.turtlelauncher.feature.turtle.PingTracker.getTargetAddress())
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(activity)
            .setTitle(R.string.hud_ping_target)
            .setMessage(R.string.hud_ping_target_description)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (com.endiq.turtlelauncher.feature.turtle.PingTracker.setTarget(input.text.toString())) {
                    dialog.dismiss()
                } else input.error = activity.getString(R.string.hud_ping_target_invalid)
            }
        }
        dialog.show()
    }

    /** Reads the current battery intent synchronously (sticky intent, no receiver actually registered). */
    private fun getBatteryPercent(): Int {
        return try {
            val intent = activity.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) (level * 100) / scale else -1
        } catch (e: Exception) {
            -1
        }
    }

    private fun cancelInfoTimer() {
        refreshTask?.let { handler.removeCallbacks(it) }
        refreshTask = null
        com.endiq.turtlelauncher.feature.turtle.PingTracker.stop()
    }

    private fun getCurrentGravity(): FxGravity {
        buttonGravity?.let { return it }
        return when(AllSettings.gameMenuLocation.getValue()) {
            "left_or_top" -> FxGravity.LEFT_OR_TOP
            "left_or_bottom" -> FxGravity.LEFT_OR_BOTTOM
            "right_or_top" -> FxGravity.RIGHT_OR_TOP
            "right_or_bottom" -> FxGravity.RIGHT_OR_BOTTOM
            "top_or_center" -> FxGravity.TOP_OR_CENTER
            "bottom_or_center" -> FxGravity.BOTTOM_OR_CENTER
            "center" -> FxGravity.CENTER
            else -> FxGravity.CENTER
        }
    }

    /** Which corner the HUD column starts from. */
    private fun getHudGravity(): FxGravity {
        return when (AllSettings.gameMenuLocation.getValue()) {
            "left_or_top", "left_or_bottom" -> FxGravity.RIGHT_OR_TOP
            else -> FxGravity.LEFT_OR_TOP
        }
    }

}
