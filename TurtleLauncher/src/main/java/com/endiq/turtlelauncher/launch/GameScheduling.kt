package com.endiq.turtlelauncher.launch

import android.annotation.SuppressLint
import android.app.GameManager
import android.content.Context
import android.os.Build
import android.util.Log
import android.view.Window
import com.endiq.turtlelauncher.setting.AllSettings

/**
 * Android Game Mode API (12+). The app already declares itself as a game in the manifest and in
 * res/xml/game_mode_config.xml; the mode itself is picked by the user in the system game
 * dashboard, so the launcher only reads it back and adapts.
 */
object GameScheduling {
    private const val TAG = "GameScheduling"

    /** The mode the system runs us in, or -1 when the OS has no Game Mode support. */
    @SuppressLint("NewApi")
    fun systemMode(context: Context): Int =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) -1
        else context.getSystemService(GameManager::class.java)?.gameMode ?: -1

    /**
     * Called once the game window exists. Battery mode keeps the CPU at a steady, lower clock
     * (sustained performance), performance mode leaves every boost available.
     */
    @SuppressLint("NewApi")
    fun apply(context: Context, window: Window) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && AllSettings.gameModeApi.getValue()) {
            val mode = systemMode(context)
            Log.i(TAG, "game mode = $mode")
            val sustained = AllSettings.sustainedPerformance.getValue() ||
                mode == GameManager.GAME_MODE_BATTERY
            window.setSustainedPerformanceMode(sustained)
        }
        // GPU settings: Sustained performance + max refresh rate. Not tied to Game Mode API.
        if (AllSettings.gpuSustainedMaxRefresh.getValue()) {
            window.setSustainedPerformanceMode(true)
            applyMaxRefresh(context, window)
        }
    }

    /** Requests the panel's highest refresh mode for this game window (API 23+). */
    private fun applyMaxRefresh(context: Context, window: Window) {
        try {
            val displayManager = context.getSystemService(Context.DISPLAY_SERVICE)
                as? android.hardware.display.DisplayManager
            val display = displayManager?.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return
            val best = display.supportedModes.maxByOrNull { it.refreshRate } ?: return
            val attrs = window.attributes
            if (attrs.preferredDisplayModeId != best.modeId) {
                attrs.preferredDisplayModeId = best.modeId
                window.attributes = attrs
            }
            Log.i(TAG, "Max refresh mode ${best.modeId} (${best.refreshRate} Hz)")
        } catch (e: Throwable) {
            Log.w(TAG, "Could not set max refresh mode: ${e.message}")
        }
    }
}
