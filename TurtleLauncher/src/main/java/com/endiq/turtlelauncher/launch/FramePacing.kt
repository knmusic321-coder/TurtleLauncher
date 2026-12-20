package com.endiq.turtlelauncher.launch

import android.content.Context
import android.view.WindowManager
import com.endiq.turtlelauncher.setting.AllSettings
import kotlin.math.roundToInt

/**
 * Frame pacing: instead of letting frames arrive in bursts, the game is held on the display's
 * own rhythm - vsync on plus a cap that is a whole multiple of the panel refresh, so every
 * frame lands on a refresh tick. The average FPS stays where it was; the fast-slow-fast
 * alternation (which the eye reads as stutter) is what goes away.
 *
 * The cap is written into options.txt by [GameFpsOptions] and rolled back when pacing is
 * turned off, so this never becomes a permanent change to the player's game settings.
 */
object FramePacing {

    /** Panel refresh rate, rounded to a whole FPS. */
    @JvmStatic
    fun targetFps(context: Context): Int {
        val rate = runCatching {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.refreshRate
        }.getOrDefault(60f)
        // A handful of panels report garbage (0, 1000); keep it inside what a game can pace.
        return rate.roundToInt().coerceIn(30, 240)
    }

    /** Cap to write at launch, or 0 when pacing is off or the user asked for uncapped FPS. */
    @JvmStatic
    fun desiredCapFps(context: Context): Int =
        if ((AllSettings.framePacing.getValue() || AllSettings.framePacingController.getValue()) &&
            !AllSettings.unlimitedFps.getValue()
        ) {
            targetFps(context)
        } else 0
}
