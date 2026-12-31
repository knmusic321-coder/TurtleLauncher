package com.endiq.turtlelauncher.launch

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import java.util.Locale

/** Shows elapsed time from the launch request until Minecraft's first rendered frame. */
object GameLaunchElapsedOverlay {
    const val EXTRA_START_ELAPSED_MS = "com.endiq.turtlelauncher.extra.GAME_LAUNCH_START_ELAPSED_MS"

    private const val UPDATE_INTERVAL_MS = 100L
    private const val DISPLAY_AFTER_STOP_MS = 10_000L
    private const val MAX_RUNNING_DISPLAY_MS = 10 * 60 * 1000L

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var launchStartedAtMs = 0L
    private var launcherOverlay: FrameLayout? = null
    private var launcherLabel: TextView? = null
    private var launcherTicker: Runnable? = null
    private var gameOverlay: FrameLayout? = null
    private var gameLabel: TextView? = null
    private var gameTicker: Runnable? = null
    private var gameResultHidden = false
    /** Covers a first-frame callback arriving before the in-game badge is attached. */
    private var pendingFirstFrameAtMs = 0L

    /** Start at the Play action, preserving the monotonic timestamp for the separate game process. */
    @JvmStatic
    fun begin(activity: Activity) {
        cancel()
        if (!AllSettings.showLaunchElapsedOverlay.getValue()) return
        launchStartedAtMs = SystemClock.elapsedRealtime()
        showLauncherRunning(activity)
    }

    @JvmStatic
    fun addStartTimestamp(intent: Intent) {
        val startedAt = launchStartedAtMs
        if (startedAt > 0L) intent.putExtra(EXTRA_START_ELAPSED_MS, startedAt)
    }

    /** Recreate the live badge if an auth or permission screen returned to the launcher. */
    @JvmStatic
    fun resumeLauncherOverlay(activity: Activity) {
        val startedAt = launchStartedAtMs
        if (startedAt > 0L && AllSettings.showLaunchElapsedOverlay.getValue()) {
            showLauncherRunning(activity)
        }
    }

    /** Remove launcher UI when it loses the foreground; the timestamp remains for the game intent. */
    @JvmStatic
    fun pauseLauncherOverlay() {
        mainHandler.post {
            launcherTicker?.let(mainHandler::removeCallbacks)
            launcherTicker = null
            launcherOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
            launcherOverlay = null
            launcherLabel = null
        }
    }

    /** The intent now owns the timestamp; prevent a stale running badge when launcher resumes. */
    @JvmStatic
    fun completeLauncherHandoff() {
        launchStartedAtMs = 0L
        pauseLauncherOverlay()
    }

    @JvmStatic
    fun cancel() {
        launchStartedAtMs = 0L
        mainHandler.post {
            launcherTicker?.let(mainHandler::removeCallbacks)
            gameTicker?.let(mainHandler::removeCallbacks)
            launcherTicker = null
            gameTicker = null
            launcherOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
            gameOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
            launcherOverlay = null
            launcherLabel = null
            gameOverlay = null
            gameLabel = null
            gameResultHidden = false
            pendingFirstFrameAtMs = 0L
        }
    }

    /** Start the in-game badge; it keeps counting through the black/loading interval. */
    @JvmStatic
    fun showInGame(activity: Activity, startedAt: Long) {
        if (startedAt <= 0L || !AllSettings.showLaunchElapsedOverlay.getValue()) return
        // Publish the timestamp before posting view work so a very early render callback can
        // still stop the timer rather than being lost while the badge is being attached.
        launchStartedAtMs = startedAt
        mainHandler.post {
            gameOverlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
            gameResultHidden = false
            val root = activity.findViewById<ViewGroup>(R.id.content_frame) ?: return@post
            val (container, label) = createBadge(activity, activity.getString(R.string.launch_elapsed_running))
            root.addView(container, frameParams(activity, topMarginDp = 14))
            gameOverlay = container
            gameLabel = label
            val frameAt = pendingFirstFrameAtMs.takeIf { it >= startedAt } ?: 0L
            if (frameAt > 0L) freezeGameTimer(startedAt, frameAt)
            else {
                pendingFirstFrameAtMs = 0L
                updateGameTimer(startedAt)
            }
        }
    }

    /** Freeze on the first visible game frame and remove the result after ten seconds. */
    @JvmStatic
    fun stopAtFirstFrame() {
        val stoppedAt = SystemClock.elapsedRealtime()
        mainHandler.post {
            val startedAt = launchStartedAtMs
            if (startedAt <= 0L || gameResultHidden) return@post
            if (gameLabel == null) {
                pendingFirstFrameAtMs = stoppedAt
                return@post
            }
            freezeGameTimer(startedAt, stoppedAt)
        }
    }

    private fun freezeGameTimer(startedAt: Long, stoppedAt: Long) {
        val label = gameLabel ?: run {
            pendingFirstFrameAtMs = stoppedAt
            return
        }
        if (startedAt <= 0L || gameResultHidden) return
        gameResultHidden = true
        pendingFirstFrameAtMs = 0L
        gameTicker?.let(mainHandler::removeCallbacks)
        gameTicker = null
        label.text = formatResult(label.context, stoppedAt - startedAt)
        label.contentDescription = label.text
        val overlay = gameOverlay
        val remainingDisplayMs = (DISPLAY_AFTER_STOP_MS - (SystemClock.elapsedRealtime() - stoppedAt))
            .coerceAtLeast(0L)
        mainHandler.postDelayed({
            overlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
            if (gameOverlay === overlay) {
                gameOverlay = null
                gameLabel = null
            }
            if (launchStartedAtMs == startedAt) launchStartedAtMs = 0L
        }, remainingDisplayMs)
    }

    private fun showLauncherRunning(activity: Activity) {
        mainHandler.post {
            if (launchStartedAtMs <= 0L || activity.isFinishing) return@post
            val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return@post
            val (container, label) = createBadge(activity, activity.getString(R.string.launch_elapsed_running))
            root.addView(container, frameParams(activity, topMarginDp = 56))
            launcherOverlay = container
            launcherLabel = label
            updateLauncherTimer(launchStartedAtMs)
        }
    }

    private fun updateLauncherTimer(startedAt: Long) {
        val label = launcherLabel ?: return
        val elapsed = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
        if (elapsed >= MAX_RUNNING_DISPLAY_MS || launchStartedAtMs != startedAt) {
            pauseLauncherOverlay()
            return
        }
        label.text = formatRunning(label.context, elapsed)
        label.contentDescription = label.text
        val next = Runnable { updateLauncherTimer(startedAt) }
        launcherTicker = next
        mainHandler.postDelayed(next, UPDATE_INTERVAL_MS)
    }

    private fun updateGameTimer(startedAt: Long) {
        val label = gameLabel ?: return
        val elapsed = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
        if (gameResultHidden) return
        if (elapsed >= MAX_RUNNING_DISPLAY_MS) {
            freezeGameTimer(startedAt, startedAt + MAX_RUNNING_DISPLAY_MS)
            return
        }
        label.text = formatRunning(label.context, elapsed)
        label.contentDescription = label.text
        val next = Runnable { updateGameTimer(startedAt) }
        gameTicker = next
        mainHandler.postDelayed(next, UPDATE_INTERVAL_MS)
    }

    private fun createBadge(activity: Activity, initialText: String): Pair<FrameLayout, TextView> {
        val density = activity.resources.displayMetrics.density
        val label = TextView(activity).apply {
            text = initialText
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding((14 * density).toInt(), (8 * density).toInt(), (14 * density).toInt(), (8 * density).toInt())
            background = GradientDrawable().apply {
                setColor(Color.argb(224, 24, 28, 38))
                cornerRadius = 24 * density
                setStroke((1 * density).toInt().coerceAtLeast(1), Color.argb(90, 255, 255, 255))
            }
            elevation = 8 * density
            isClickable = false
            isFocusable = false
            contentDescription = initialText
        }
        val container = FrameLayout(activity).apply {
            isClickable = false
            isFocusable = false
            addView(
                label,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.CENTER_HORIZONTAL
                )
            )
        }
        return container to label
    }

    private fun frameParams(activity: Activity, topMarginDp: Int) = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.TOP or Gravity.CENTER_HORIZONTAL
    ).apply {
        topMargin = (topMarginDp * activity.resources.displayMetrics.density).toInt()
        leftMargin = (12 * activity.resources.displayMetrics.density).toInt()
        rightMargin = leftMargin
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
    }

    private fun formatRunning(context: Context, elapsedMs: Long): String =
        context.getString(R.string.launch_elapsed_running) + " " + String.format(Locale.ROOT, "%.1f s", elapsedMs / 1000.0)

    private fun formatResult(context: Context, elapsedMs: Long): String =
        context.getString(R.string.launch_elapsed_result, String.format(Locale.ROOT, "%.2f s", elapsedMs / 1000.0))
}
