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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val mode = systemMode(context)
        Log.i(TAG, "game mode = $mode")
        if (!AllSettings.gameModeApi.getValue()) return
        val sustained = AllSettings.sustainedPerformance.getValue() ||
            mode == GameManager.GAME_MODE_BATTERY
        window.setSustainedPerformanceMode(sustained)
    }
}
