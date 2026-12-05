package com.endiq.turtlelauncher.feature.theme

import com.endiq.turtlelauncher.setting.AllSettings

/**
 * Master switch for the launcher's custom skin: theme packs, accent, icon shape, frosted
 * glass and the theme effects.
 *
 * Off (the default of a fresh install) means the stock launcher: the original dark palette,
 * classic icon corners and no glass layer. It is read from settings while the process attaches
 * (TurtleApplication.attachBaseContext -> LocaleHelper -> Settings.refreshSettings), so it is
 * already loaded before any screen inflates - which is why Settings -> Launcher applies it by
 * closing the launcher instead of repainting half a screen.
 */
object CustomInterface {
    @JvmStatic
    fun enabled(): Boolean = runCatching {
        AllSettings.customInterface.getValue()
    }.getOrDefault(false)
}
