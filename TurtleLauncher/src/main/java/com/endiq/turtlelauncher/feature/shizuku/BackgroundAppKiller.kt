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
import java.io.File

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

    /**
     * What the pre-launch pass did, for the notice shown when the player presses play:
     * whether privileged cleanup was usable, how many apps were stopped and how much RAM
     * the system actually handed back.
     */
    data class LaunchReport(val adb: Boolean, val targets: Int, val stopped: Int, val freedMb: Long)

    /** Written by the kill thread, read after [prepareLaunch] joined it. */
    @Volatile
    private var lastStopped = 0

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
     * Stops the picked apps, waits for the kill, then reads /proc/meminfo.
     *
     * Called on the launch thread right before the heap is planned. The kill used to run
     * fire-and-forget next to that plan, so the planner measured the RAM before the apps
     * were gone and the game then started with the memory still taken.
     *
     * @return what happened, for the notice shown when the player presses play.
     */
    @JvmStatic
    fun prepareLaunch(): LaunchReport {
        val freeBefore = freeRamMb()
        killOnLaunchIfEnabled()?.join(2_000)
        val freeAfter = freeRamMb()
        val freed = if (freeBefore >= 0 && freeAfter >= 0) (freeAfter - freeBefore).coerceAtLeast(0) else 0
        Logging.d(TAG, "Free RAM after the pre-launch cleanup: $freeAfter MB (was $freeBefore MB)")
        return LaunchReport(
            adb = AllSettings.shizukuEnabled.getValue() && ShizukuManager.isReady,
            targets = killTargets().size,
            stopped = lastStopped,
            freedMb = freed
        )
    }

    /**
     * Starts the launch kill pass.
     *
     * @return the kill thread so [prepareLaunch] can wait for it before the heap is planned,
     * or null when there is nothing to do (Shizuku off, switch off, no picked apps).
     */
    @JvmStatic
    fun killOnLaunchIfEnabled(): Thread? {
        if (!AllSettings.shizukuEnabled.getValue()) return null
        if (!AllSettings.shizukuKillOnLaunch.getValue()) return null
        if (!ShizukuManager.readyNow()) return null
        val targets = killTargets()
        if (targets.isEmpty()) return null

        return Thread({
            runCatching { kill(targets) }
                .onSuccess { outcomes -> lastStopped = outcomes.count { it.ok } }
                .onFailure { Logging.w(TAG, "Could not stop the picked apps before launch", it) }
        }, "turtle-shizuku-kill").apply { isDaemon = true; start() }
    }

    /** MemAvailable from /proc/meminfo, in MB; -1 when it cannot be read. */
    private fun freeRamMb(): Long = runCatching {
        File("/proc/meminfo").useLines { lines ->
            lines.firstOrNull { it.startsWith("MemAvailable:") }
                ?.trim()?.split(Regex("\\s+"))?.getOrNull(1)?.toLongOrNull()?.div(1024)
        }
    }.getOrNull() ?: -1L

    /**
     * The in-game one-tap clean: stops the picked apps, clears Android's cached background
     * processes, then reports how much RAM came back.
     */
    @JvmStatic
    fun cleanNow(context: Context) {
        val appContext = context.applicationContext
        if (!AllSettings.shizukuEnabled.getValue()) {
            Toast.makeText(appContext, R.string.option_adb_clean_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        // The cached status can be minutes old: Shizuku may have started, or the permission
        // may have been granted, after this process initialised. A button that claims "not
        // ready" for a running Shizuku is worse than a press that takes a moment longer.
        val status = if (ShizukuManager.isReady) ShizukuManager.status else ShizukuManager.refreshNow()
        if (!ShizukuManager.isReady) {
            val asked = status.state == ShizukuState.PERMISSION_DENIED && ShizukuManager.requestPermission()
            Toast.makeText(
                appContext,
                if (asked) R.string.option_adb_clean_permission else R.string.option_adb_clean_unavailable,
                Toast.LENGTH_LONG
            ).show()
            return
        }

        Thread({
            val freeBefore = freeRamMb()
            val stopped = runCatching { kill(killTargets()).count { it.ok } }.getOrNull()
            if (stopped == null) {
                TaskExecutors.runInUIThread {
                    Toast.makeText(appContext, R.string.option_adb_clean_failed, Toast.LENGTH_LONG).show()
                }
            } else {
                // Cached/background processes are what Android drops first under memory
                // pressure; this asks for it now. Foreground apps are never touched.
                val cached = runCatching { ShizukuShell.run("am kill-all") }
                    .onFailure { Logging.w(TAG, "Could not clear the cached background apps", it) }
                    .getOrNull()
                val freeAfter = freeRamMb()
                val freed = if (freeBefore >= 0 && freeAfter >= 0)
                    (freeAfter - freeBefore).coerceAtLeast(0) else 0
                Logging.d(
                    TAG,
                    "In-game cleanup: $stopped apps stopped, cached=${cached?.summary()}, " +
                        "free RAM $freeBefore -> $freeAfter MB"
                )
                TaskExecutors.runInUIThread {
                    Toast.makeText(
                        appContext,
                        appContext.getString(R.string.option_adb_clean_done, stopped, freed),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }, "turtle-shizuku-kill-now").apply { isDaemon = true; start() }
    }

    /** Force-stops each package. The whitelist and this launcher are filtered out here too, so
     *  a stale selection can never take them down. */
    @JvmStatic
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
