package com.endiq.turtlelauncher.feature.shizuku

import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.endiq.turtlelauncher.BuildConfig
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.feature.log.Logging
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.setting.unit.StringSettingUnit
import com.endiq.turtlelauncher.task.TaskExecutors
import org.json.JSONArray

/**
 * Force-stops the apps the user picked, right before a game launch, over Shizuku's shell.
 *
 * `am force-stop` is what Settings > Apps > Force stop does: the app's whole process tree dies
 * and its RAM is actually returned to the system. `am kill` / `am kill-all` are not used on
 * purpose - they only reclaim processes Android already considers disposable, which is exactly
 * the set that was not holding the memory the game needs.
 *
 * Nothing here is required for the launcher to work: with no Shizuku, no picked apps or the
 * switch off, every entry point returns without spawning a thread.
 */
object BackgroundAppKiller {
    private const val TAG = "BackgroundAppKiller"

    data class App(val packageName: String, val label: String)

    /** Launchable apps the user can pick from, sorted by label. */
    fun installedApps(context: Context): List<App> = runCatching {
        val manager = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        manager.queryIntentActivities(launcherIntent, 0)
            .mapNotNull { it.activityInfo?.applicationInfo }
            .map { App(it.packageName, manager.getApplicationLabel(it).toString()) }
            .filter { it.packageName != BuildConfig.APPLICATION_ID }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }.onFailure {
        Logging.w(TAG, "Could not list the installed apps", it)
    }.getOrDefault(emptyList())

    fun killList(): Set<String> = stored(AllSettings.shizukuKillPackages.getValue())

    fun whitelist(): Set<String> = stored(AllSettings.shizukuKillWhitelist.getValue())

    /** Never force-stopped: this launcher, plus everything on the whitelist. */
    fun protectedPackages(): Set<String> = whitelist() + BuildConfig.APPLICATION_ID

    /** Apps that will actually be stopped on the next launch. */
    fun killTargets(): List<String> = killList().filterNot { it in protectedPackages() }

    fun storeKillList(packages: Collection<String>) = store(AllSettings.shizukuKillPackages, packages)

    fun storeWhitelist(packages: Collection<String>) = store(AllSettings.shizukuKillWhitelist, packages)

    /**
     * Called from the launch path. Off the launch thread for the same reason as
     * [ShizukuActions.applyBeforeLaunchIfEnabled]: a shell command must never delay starting
     * the game, and nothing waits for the result.
     */
    @JvmStatic
    fun killOnLaunchIfEnabled() {
        if (!AllSettings.shizukuEnabled.getValue()) return
        if (!AllSettings.shizukuKillOnLaunch.getValue()) return
        if (!ShizukuManager.isReady) return
        val targets = killTargets()
        if (targets.isEmpty()) return

        Thread({
            runCatching { kill(targets) }
                .onFailure { Logging.w(TAG, "Could not stop the picked apps before launch", it) }
        }, "turtle-shizuku-kill").apply { isDaemon = true; start() }
    }

    /**
     * The in-game one-tap clean. Reports back with a toast, so the player never has to leave
     * the game to free the RAM.
     */
    @JvmStatic
    fun cleanNow(context: Context) {
        val appContext = context.applicationContext
        if (!AllSettings.shizukuEnabled.getValue() || !ShizukuManager.isReady) {
            Toast.makeText(appContext, R.string.option_adb_clean_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        val targets = killTargets()
        if (targets.isEmpty()) {
            Toast.makeText(appContext, R.string.option_adb_clean_empty, Toast.LENGTH_LONG).show()
            return
        }

        Thread({
            val outcomes = runCatching { kill(targets) }.getOrElse { error ->
                Logging.w(TAG, "Could not stop the picked apps from the in-game menu", error)
                emptyList()
            }
            val stopped = outcomes.count { it.ok }
            TaskExecutors.runInUIThread {
                Toast.makeText(
                    appContext,
                    appContext.getString(R.string.option_adb_clean_done, stopped, outcomes.size),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }, "turtle-shizuku-kill-now").apply { isDaemon = true; start() }
    }

    /** Force-stops each package. The whitelist and this launcher are filtered out here too, so
     *  a stale selection can never take them down. */
    fun kill(packages: Collection<String>): List<ShizukuActions.ActionOutcome> {
        val protected = protectedPackages()
        return packages.distinct().filterNot { it in protected }.map { packageName ->
            val result = runCatching { ShizukuShell.run("am force-stop $packageName") }
                .getOrElse { error ->
                    Logging.w(TAG, "Could not force-stop $packageName", error)
                    ShizukuShell.Result("", error.message ?: "failed", -1, ran = false)
                }
            ShizukuActions.ActionOutcome(packageName, result.ok, result.summary())
        }
    }

    private fun stored(json: String): Set<String> = runCatching {
        val array = JSONArray(json)
        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet()
    }.getOrDefault(emptySet())

    private fun store(unit: StringSettingUnit, packages: Collection<String>) {
        val array = JSONArray()
        packages.filter { it.isNotBlank() }.distinct().sorted().forEach(array::put)
        unit.put(array.toString()).save()
    }
}
