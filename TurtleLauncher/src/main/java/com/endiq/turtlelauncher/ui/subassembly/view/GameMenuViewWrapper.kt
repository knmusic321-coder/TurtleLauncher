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

        /**
         * The pieces this renderer actually draws.
         *
         * Kept beside the code that binds them because it is the definition of what "a HUD
         * module" means in game; MenuTuningModel lists the same twelve keys for the panel, and
         * `tests/check_menu_tuning.py` fails if the two lists drift apart.
         */
        private val appliedKeys = setOf(
            "fps", "cps", "ping", "keystrokes", "mousestrokes", "ram_graph",
            "system_resources", "memory", "stopwatch", "playtime", "time", "screenshot",
            "session_stats"
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private var refreshTask: Runnable? = null
    private var paused = false
    private var disposed = false
    private val memoryText: String = AllSettings.gameMenuMemoryText.getValue()

    /** The layout currently cached in hudAlpha / hudModuleScale, read once per apply pass. */
    private var hudPlacements: Map<String, com.endiq.turtlelauncher.utils.anim.MenuTuningModel.Placement> =
        emptyMap()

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
     * One floating window per HUD module.
     *
     * Each module is inflated from its own small layout and owns one window, which is what makes
     * the twelve modules independent: they can sit anywhere, and the in-game editor can drag one
     * without touching the others. Before this, all twelve lived in one vertical `LinearLayout` in
     * one window, so the settings preview could draw them apart while the game always stacked
     * them - the mismatch this class used to document as a limitation.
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

    /** The live menu, so the tuning panel can offer the editor while a game is running. */
    private val hostBridge = object : com.endiq.turtlelauncher.utils.anim.GameMenuHost.Host {
        override fun openHudEditor() = this@GameMenuViewWrapper.openHudEditor()
    }

    init {
        com.endiq.turtlelauncher.utils.anim.GameMenuHost.current = hostBridge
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

    /**
     * One file per module: that file *is* the module.
     *
     * The mapping lives in [HudModules] so the tuning panel measures the same file the game
     * inflates - that shared source is what makes the preview's size the game's size.
     */
    private fun moduleLayout(key: String): Int =
        HudModules.layoutOf(key) ?: R.layout.hud_module_screenshot

    private fun buildHudWindows() {
        moduleWindows.values.forEach { it.release() }
        moduleWindows.clear()
        moduleViews.clear()

        hudPlacements = runCatching {
            com.endiq.turtlelauncher.utils.anim.MenuTuningModel.load()
        }.getOrDefault(emptyMap())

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
            // One alpha, one place: the shared container used to also carry the group alpha,
            // which multiplied to alpha^2 in game and made the HUD look different from the
            // preview (which applies it once).
            view.alpha = groupAlpha() * moduleAlpha(key)
            applyModuleScale(key, view)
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
            // Placed after a layout pass, not here: a stored position is a fraction of the screen
            // minus the module's own size, and a view that has never been laid out has no size
            // yet - measuring it as zero would put every module slightly off its edge.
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

    /** Group opacity from Advanced appearance, multiplied by the module's own. */
    private fun groupAlpha(): Float = AllSettings.hudAlpha.getValue().toFloat() / 100f

    private fun moduleAlpha(key: String): Float = hudPlacements[key]?.alpha ?: 1f

    private fun moduleScale(key: String): Float = hudPlacements[key]?.scale ?: 1f

    /**
     * The Settings "module size" percent, which every module follows.
     *
     * It was written by its slider and read by nothing, so the slider moved and the HUD never
     * changed size - one of the "the size here is not the size in game" reports. The tuning
     * preview applies the same number, so the two stay equal.
     */
    private fun globalScale(): Float =
        (AllSettings.hudModuleScale.getValue() / 100f).takeIf { it > 0f } ?: 1f

    /** What the module really covers: the stored scale times the global multiplier. */
    private fun effectiveScale(key: String): Float = moduleScale(key) * globalScale()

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
    private fun applyModuleScale(key: String, view: View) {
        val scale = effectiveScale(key)
        view.scaleX = scale
        view.scaleY = scale
        // A transform grows around the pivot, and the pivot defaults to the centre - which would
        // slide a module away from the corner it was placed in as it got bigger. Pin the top-left.
        view.pivotX = 0f
        view.pivotY = 0f
    }

    /**
     * Where a module goes.
     *
     * The stored value is a fraction of the screen minus the module's own size, so a module parked
     * on the right edge stores 1.0 and returns to that edge on a different screen. A module with
     * nothing stored falls back to the slot it had in the old stacked column, which is what keeps
     * the HUD unchanged for someone who never opened the editor.
     */
    /**
     * The screen the game actually renders into.
     *
     * `resources.displayMetrics` is the *window* the launcher's own UI occupies; once a game is
     * running, that is not the same rectangle the HUD is laid out over. Asking for the real
     * display metrics is what keeps a stored fraction landing on the same pixel as the tuning
     * preview, which also measures the real display.
     */
    private fun screenWidth(): Float = com.endiq.turtlelauncher.utils.anim.HudModules
        .screenMetrics(activity).widthPixels.toFloat()

    private fun screenHeight(): Float = com.endiq.turtlelauncher.utils.anim.HudModules
        .screenMetrics(activity).heightPixels.toFloat()

    private fun positionX(key: String, view: View): Float {
        val screen = screenWidth()
        val stored = hudPlacements[key]
        // The size the module actually covers on screen: the transform scales it around the
        // top-left pivot, so the drawn width is the measured width times the stored scale.
        val width = (view.measuredWidth.takeIf { it > 0 }?.toFloat() ?: view.width.toFloat()) *
            effectiveScale(key)
        return if (stored == null) defaultX(width, screen)
        else HudModules.position(stored.x, width, screen)
    }

    private fun positionY(key: String, view: View): Float {
        val screen = screenHeight()
        val stored = hudPlacements[key]
        val height = (view.measuredHeight.takeIf { it > 0 }?.toFloat() ?: view.height.toFloat()) *
            effectiveScale(key)
        return if (stored == null) defaultY(key, screen)
        else HudModules.position(stored.y, height, screen)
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

    /** Puts every module back, e.g. after the editor changed the layout. */
    private fun placeAllModules() {
        for (key in moduleViews.keys.toList()) place(key)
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
                // Reads keep running while the editor is open: the live numbers are what give
                // each piece the size the user is dragging.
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
        // Leaving the game while arranging modules would throw the drag away; closing the editor
        // first is what makes "drag, then quit" keep the layout.
        com.endiq.turtlelauncher.utils.anim.HudLayoutEditor.closeIfActive()
        disposed = true
        onPause()
        moduleWindows.values.forEach { it.release() }
        moduleWindows.clear()
        moduleViews.clear()
        buttonScopeFx?.cancel()
        buttonScopeFx = null
        if (com.endiq.turtlelauncher.utils.anim.GameMenuHost.current === hostBridge) {
            com.endiq.turtlelauncher.utils.anim.GameMenuHost.current = null
        }
    }

    /**
     * Hands the live modules to the in-game editor.
     *
     * The editor drags these same views, so the arrangement it produces is literally what is on
     * screen - there is no second layout that can disagree with it.
     */
    fun openHudEditor() {
        if (moduleViews.isEmpty()) buildHudWindows()
        val pieces = moduleViews.mapNotNull { (key, view) ->
            val window = moduleWindows[key] ?: return@mapNotNull null
            // `view.x`/`view.y` are the same coordinates the editor writes back. Screen
            // coordinates were offset by the content view's own position, so the module jumped
            // the first time it was picked up.
            com.endiq.turtlelauncher.utils.anim.HudLayoutEditor.HudWindowHost.Piece(
                key = key,
                view = view,
                window = window,
                originX = view.x,
                originY = view.y
            )
        }
        com.endiq.turtlelauncher.utils.anim.HudLayoutEditor.open(
            activity,
            object : com.endiq.turtlelauncher.utils.anim.HudLayoutEditor.HudWindowHost {
                override fun editorPieces() = pieces

                override fun applyEditorLayout(
                    positions: Map<String, com.endiq.turtlelauncher.utils.anim.MenuTuningModel.Placement>
                ) {
                    // One settings write for the whole gesture, then a rebuild: the windows are
                    // recreated from the stored values, so screen and file cannot disagree.
                    com.endiq.turtlelauncher.utils.anim.MenuTuningModel.storeMany(positions)
                    buildHudWindows()
                }
            }
        )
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

    /**
     * Which corner the untouched HUD column starts from.
     *
     * This no longer moves a window: every module carries its own position now. It only decides
     * the edge the default column is built against for modules nobody has moved yet, so an
     * update looks like the HUD the user already had. [AllSettings.gameMenuLocation] still reads
     * as "the opposite corner", kept as-is so nobody's HUD flips sides on update.
     */
    private fun getHudGravity(): FxGravity {
        return when (AllSettings.gameMenuLocation.getValue()) {
            "left_or_top", "left_or_bottom" -> FxGravity.RIGHT_OR_TOP
            else -> FxGravity.LEFT_OR_TOP
        }
    }

}
