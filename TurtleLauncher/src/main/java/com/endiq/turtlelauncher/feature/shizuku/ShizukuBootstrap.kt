package com.endiq.turtlelauncher.feature.shizuku

import android.app.Application
import android.content.Context
import android.os.Build
import com.endiq.turtlelauncher.feature.log.Logging
import rikka.shizuku.ShizukuProvider
import java.io.File

/**
 * Wires Shizuku into whichever process just started.
 *
 * The game activity is declared with `android:process=":game"`, so the in-game menu, the
 * pre-launch app kill and the priority boost all run in a second process. Shizuku hands its
 * binder to ONE process - the one hosting ShizukuProvider (the main one) - so in `:game`
 * `Shizuku.pingBinder()` was false even on a device where Shizuku was running and this app
 * was authorized, and every privileged action silently reported "Shizuku is not ready".
 *
 * The API's own multi-process support fixes that: every process announces itself, and a
 * non-provider process asks the provider process for the binder.
 */
object ShizukuBootstrap {
    private const val TAG = "ShizukuBootstrap"

    /** Call once, from Application.onCreate, before anything reads [ShizukuManager.status]. */
    @JvmStatic
    fun install(context: Context) {
        val providerProcess = currentProcessName(context) == mainProcessName(context)
        runCatching { ShizukuProvider.enableMultiProcessSupport(providerProcess) }
            .onFailure { Logging.w(TAG, "Could not enable Shizuku's multi-process support", it) }
        ShizukuManager.init(context)
        if (!providerProcess) {
            // Synchronous hand-off: the provider process answers with the binder it holds, so
            // the first privileged action in this process does not have to wait for a broadcast.
            runCatching { ShizukuProvider.requestBinderForNonProviderProcess(context) }
                .onFailure { Logging.w(TAG, "Could not ask the main process for the Shizuku binder", it) }
        }
    }

    private fun mainProcessName(context: Context): String =
        context.applicationInfo.processName ?: context.packageName

    private fun currentProcessName(context: Context): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else runCatching {
            // /proc/self/cmdline is the process name followed by a NUL
            File("/proc/self/cmdline").readText().substringBefore('\u0000').trim()
        }.onFailure {
            Logging.w(TAG, "Could not read this process name", it)
        }.getOrNull()
}
