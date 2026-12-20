package com.endiq.turtlelauncher.launch

import android.app.Activity
import android.os.Handler
import android.os.Looper
import com.endiq.turtlelauncher.feature.log.Logging
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.setting.AllStaticSettings
import com.endiq.turtlelauncher.utils.platform.ThermalManager
import net.endiq.launcher.MinecraftGLSurface
import org.lwjgl.glfw.CallbackBridge
import java.lang.ref.WeakReference

/**
 * In-game monitor behind Dynamic Resolution Scaling and the Thermal Throttle Detector.
 *
 * Once the game is rendering, it reads the live FPS that the game already exposes to the
 * HUD and the platform thermal state every second, then applies the scale decided by
 * [DynamicResolutionController] through the same surface resize path the in-game
 * resolution slider uses. When the game closes it puts the user's resolution back.
 */
object GamePerformanceMonitor {
    private const val TAG = "GamePerformanceMonitor"

    private val handler = Handler(Looper.getMainLooper())
    private var surfaceRef: WeakReference<MinecraftGLSurface>? = null
    private var activityRef: WeakReference<Activity>? = null
    private var running = false
    private var paused = false
    private var state = DynamicResolutionController.State(100)
    private var lastLoggedScale = -1

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            if (!paused) {
                runCatching { sample() }
                    .onFailure { Logging.w(TAG, "Resolution monitor sample failed: ${it.message}") }
            }
            handler.postDelayed(this, DynamicResolutionController.POLL_INTERVAL_MS)
        }
    }

    @JvmStatic
    fun start(activity: Activity, surface: MinecraftGLSurface) {
        stop()
        activityRef = WeakReference(activity)
        surfaceRef = WeakReference(surface)
        val max = runCatching { AllSettings.resolutionRatio.getValue() }.getOrDefault(100).coerceIn(25, 100)
        state = DynamicResolutionController.State(max)
        running = true
        paused = false
        lastLoggedScale = -1
        handler.postDelayed(tick, DynamicResolutionController.POLL_INTERVAL_MS)
    }

    @JvmStatic
    fun onPause() {
        paused = true
    }

    @JvmStatic
    fun onResume() {
        paused = false
    }

    /** Stops the monitor and restores the user's configured resolution. */
    @JvmStatic
    fun stop() {
        running = false
        paused = false
        handler.removeCallbacks(tick)
        val surface = surfaceRef?.get()
        val activity = activityRef?.get()
        surfaceRef = null
        activityRef = null
        if (surface == null) return
        val max = runCatching { AllSettings.resolutionRatio.getValue() }.getOrDefault(100).coerceIn(25, 100)
        val maxScale = max / 100f
        if (AllStaticSettings.scaleFactor != maxScale) {
            AllStaticSettings.scaleFactor = maxScale
            val apply = Runnable { runCatching { surface.refreshSize() } }
            if (activity != null) activity.runOnUiThread(apply) else handler.post(apply)
        }
    }

    private fun sample() {
        val activity = activityRef?.get() ?: return
        val surface = surfaceRef?.get() ?: return
        val drs = runCatching { AllSettings.dynamicResolutionScaling.getValue() }.getOrDefault(false)
        val thermal = runCatching { AllSettings.thermalThrottleDetector.getValue() }.getOrDefault(false)
        val max = runCatching { AllSettings.resolutionRatio.getValue() }.getOrDefault(100).coerceIn(25, 100)
        if (!drs && !thermal) {
            // Nothing to manage: put the user's resolution back once.
            val maxScale = max / 100f
            if (AllStaticSettings.scaleFactor != maxScale) {
                AllStaticSettings.scaleFactor = maxScale
                activity.runOnUiThread { runCatching { surface.refreshSize() } }
            }
            return
        }
        val target = runCatching {
            AllSettings.dynamicResolutionTargetFps.getValue().toIntOrNull() ?: 60
        }.getOrDefault(60).coerceIn(15, 240)
        val fps = runCatching { CallbackBridge.getCurrentFps() }.getOrDefault(0)
        val thermalRisk = thermal && runCatching { ThermalManager.isThrottleRisk(activity) }.getOrDefault(false)
        val next = DynamicResolutionController.step(
            state = state,
            maxPercent = max,
            targetFps = target,
            fps = fps,
            thermalRisk = thermalRisk,
            drsEnabled = drs,
            thermalEnabled = thermal
        )
        state = next
        val scale = next.scalePercent
        if (scale != lastLoggedScale) {
            Logging.i(
                TAG,
                "Resolution scale ${scale}% (max ${max}%, fps=$fps, target=$target, thermalRisk=$thermalRisk)"
            )
            lastLoggedScale = scale
        }
        if (AllStaticSettings.scaleFactor != scale / 100f) {
            AllStaticSettings.scaleFactor = scale / 100f
            activity.runOnUiThread { runCatching { surface.refreshSize() } }
        }
    }
}
