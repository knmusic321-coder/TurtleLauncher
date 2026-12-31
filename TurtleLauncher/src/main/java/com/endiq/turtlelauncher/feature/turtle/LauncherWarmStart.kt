package com.endiq.turtlelauncher.feature.turtle

import android.content.Context
import android.os.Process
import androidx.tracing.Trace
import com.endiq.turtlelauncher.feature.accounts.AccountUtils
import com.endiq.turtlelauncher.feature.accounts.AccountsManager
import com.endiq.turtlelauncher.feature.log.Logging
import com.endiq.turtlelauncher.feature.version.VersionsManager
import com.endiq.turtlelauncher.renderer.Renderers
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.task.TaskExecutors
import com.endiq.turtlelauncher.utils.path.PathManager
import net.endiq.launcher.Tools
import net.endiq.launcher.authenticator.listener.DoneListener
import net.endiq.launcher.authenticator.listener.ErrorListener
import net.endiq.launcher.multirt.MultiRTUtils
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

object LauncherWarmStart {
    private const val TAG = "LauncherWarmStart"
    private const val WARM_READ_CHUNK = 64 * 1024
    // How long a cached Microsoft profile (username/UUID/skin, refreshed by
    // MicrosoftBackgroundLogin) is trusted before warmAuthentication bothers re-fetching it.
    // preLaunch() always re-validates for real before actually starting the game, so this only
    // controls how often the launcher does a *silent background* refresh on open/foreground.
    private const val MICROSOFT_PROFILE_CACHE_TTL_MS = 10 * 60 * 1000L

    private val threadNumber = AtomicInteger(0)
    private val backgroundThreadFactory = ThreadFactory { runnable ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            runnable.run()
        }, "WarmStart-${threadNumber.incrementAndGet()}")
    }
    private val executor = Executors.newFixedThreadPool(2, backgroundThreadFactory)
    /** Optional, bounded read-ahead only. It never runs mod code or changes loader ordering. */
    private val modJarWarmExecutor = Executors.newFixedThreadPool(2) { runnable ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            runnable.run()
        }, "ModJarWarm").apply { isDaemon = true }
    }
    private val alreadyRunning = AtomicBoolean(false)

    /** User intent wins over speculative page-cache work as soon as Play is tapped. */
    private val launchRequested = AtomicBoolean(false)

    @JvmStatic
    fun onGameLaunchRequested() {
        launchRequested.set(true)
    }

    /** Clear the launch gate after the game returns or the launch pipeline fails. */
    @JvmStatic
    fun onLaunchEnded() {
        launchRequested.set(false)
    }

    @JvmStatic
    fun warmStart(context: Context) {
        if (TaskExecutors.isGameSessionActive || launchRequested.get()) return
        if (!AllSettings.smartWarmStart.getValue()) return
        if (!alreadyRunning.compareAndSet(false, true)) return

        executor.execute {
            Trace.beginSection("LauncherWarmStart.warmStart")
            try {
                if (shouldStopWarmup()) return@execute
                warmRendererLibraries()
                if (shouldStopWarmup()) return@execute
                val currentVersion = VersionsManager.getCurrentVersion()
                currentVersion?.let { warmJavaRuntime(it) }
                if (shouldStopWarmup()) return@execute
                currentVersion?.let { warmMods(it) }
                if (!shouldStopWarmup()) warmAuthentication(context)
            } finally {
                Trace.endSection()
                alreadyRunning.set(false)
            }
        }
    }

    private fun shouldStopWarmup(): Boolean = launchRequested.get() || TaskExecutors.isGameSessionActive

    /** Page-cache-warms the currently selected renderer's main library plus anything
     *  it declares needing dlopen'd alongside it. */
    private fun warmRendererLibraries() {
        runCatching {
            if (!Renderers.isCurrentRendererValid()) return
            val renderer = Renderers.getCurrentRenderer()
            val libNames = mutableListOf(renderer.getRendererLibrary())
            runCatching { libNames.addAll(renderer.getDlopenLibrary().value) }
            libNames.forEach { libName ->
                if (shouldStopWarmup()) return
                if (libName.isNotBlank() && !libName.startsWith("/")) {
                    warmReadFile(File(PathManager.DIR_NATIVE_LIB, libName))
                }
            }
        }.onFailure { e -> Logging.i(TAG, "Renderer warm skipped: ${e.message}") }
    }

    /**
     * Page-cache-warms every mod jar in the currently selected version's mods folder, so that
     * when the JVM actually starts and the mod loader (Fabric/Forge/NeoForge/Quilt) reads each
     * jar off disk for discovery/classloading, it's already sitting in the OS page cache instead
     * of requiring a cold read. This doesn't run the mod loader itself - true mod initialization
     * only happens once the game JVM is up. Whether this helps depends on the device and storage;
     * all such reads yield immediately when the player taps Play.
     */
    private fun warmMods(version: com.endiq.turtlelauncher.feature.version.Version) {
        runCatching {
            val modsDir = File(version.getGameDir(), "mods")
            if (!modsDir.isDirectory) return
            val modJars = modsDir.listFiles { f -> f.isFile && f.extension.equals("jar", ignoreCase = true) } ?: return
            val startedAt = android.os.SystemClock.elapsedRealtime()
            val parallel = AllSettings.parallelModWarmup.getValue()
            if (parallel) {
                // A pair of read-only file streams can get the storage page cache ready sooner
                // on some devices. Keep the fan-out at two: higher concurrency competes with
                // the game JVM and often makes flash I/O slower. This is not parallel mod init.
                for (batch in modJars.asList().chunked(2)) {
                    if (shouldStopWarmup()) return
                    batch.map { jar ->
                        modJarWarmExecutor.submit {
                            if (!shouldStopWarmup()) warmReadFile(jar)
                        }
                    }.forEach { future ->
                        runCatching { future.get() }
                            .onFailure { error -> Logging.i(TAG, "Mod JAR page-cache read skipped: ${error.message}") }
                    }
                }
            } else {
                for (jar in modJars) {
                    if (shouldStopWarmup()) return
                    warmReadFile(jar)
                }
            }
            Logging.i(
                TAG,
                "Warmed ${modJars.size} mod jar(s) for ${version.getVersionName()} " +
                    "(parallel=$parallel, ${android.os.SystemClock.elapsedRealtime() - startedAt}ms)"
            )
        }.onFailure { e -> Logging.i(TAG, "Mods warm skipped: ${e.message}") }
    }

    private fun warmJavaRuntime(version: com.endiq.turtlelauncher.feature.version.Version) {
        runCatching {
            val javaDir = version.getJavaDir()
            if (javaDir.isNullOrEmpty() || !javaDir.startsWith(Tools.LAUNCHERPROFILES_RTPREFIX)) return
            val runtimeName = javaDir.removePrefix(Tools.LAUNCHERPROFILES_RTPREFIX)
            if (runtimeName.isEmpty()) return
            val home = MultiRTUtils.getRuntimeHome(runtimeName)
            if (!home.isDirectory) return
            findFileByName(home, "libjvm.so", maxDepth = 5)?.let { warmReadFile(it) }
        }.onFailure { e -> Logging.i(TAG, "Runtime warm skipped: ${e.message}") }
    }

    /** Silent, best-effort proactive MSA token refresh - see class doc for why this is
     *  safe to fire-and-forget here. */
    private fun warmAuthentication(context: Context) {
        runCatching {
            val account = AccountsManager.currentAccount ?: return
            if (!AccountUtils.isMicrosoftAccount(account)) return
            val cacheAgeMs = System.currentTimeMillis() - account.lastMicrosoftProfileRefreshMs
            if (account.lastMicrosoftProfileRefreshMs > 0 && cacheAgeMs < MICROSOFT_PROFILE_CACHE_TTL_MS) {
                Logging.i(TAG, "Auth warm skipped: cached Microsoft profile is only ${cacheAgeMs / 1000}s old")
                return
            }
            AccountUtils.microsoftLogin(
                context,
                account,
                DoneListener { /* silent: preLaunch() re-checks for real at launch time */ },
                ErrorListener { e -> Logging.i(TAG, "Background auth warm skipped: ${e.message}") }
            )
        }.onFailure { e -> Logging.i(TAG, "Auth warm skipped: ${e.message}") }
    }

    private fun findFileByName(root: File, targetName: String, maxDepth: Int): File? {
        if (maxDepth < 0 || shouldStopWarmup()) return null
        val children = root.listFiles() ?: return null
        for (child in children) {
            if (child.isFile && child.name == targetName) return child
        }
        for (child in children) {
            if (child.isDirectory) {
                findFileByName(child, targetName, maxDepth - 1)?.let { return it }
            }
        }
        return null
    }

    private fun warmReadFile(file: File) {
        if (!file.isFile) return
        runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(WARM_READ_CHUNK)
                while (!shouldStopWarmup() && input.read(buffer) >= 0) {
                    // Stop paging large runtime/renderer libraries into RAM once Play wins.
                }
            }
        }
    }
}
