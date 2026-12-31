package com.endiq.turtlelauncher.launch

import android.os.SystemClock
import com.endiq.turtlelauncher.feature.log.Logging
import java.util.concurrent.atomic.AtomicBoolean

/** Records the black-screen interval up to the first game render, without changing launch order. */
object GameStartupTiming {
    private const val TAG = "GameStartupTiming"

    @Volatile private var activityStartedAtMs = 0L
    @Volatile private var jvmLaunchCallAtMs = 0L
    @Volatile private var versionId = ""
    private val firstFrameLogged = AtomicBoolean(false)

    @JvmStatic
    fun begin(version: String) {
        versionId = version
        jvmLaunchCallAtMs = 0L
        activityStartedAtMs = SystemClock.elapsedRealtime()
        firstFrameLogged.set(false)
    }

    /** Called immediately before entering the native JVM launcher, not before argument/setup work. */
    @JvmStatic
    fun markJvmLaunchCall() {
        if (activityStartedAtMs == 0L) return
        jvmLaunchCallAtMs = SystemClock.elapsedRealtime()
    }

    /** Called by MainActivity's rendering-start callback, i.e. when the first game frame is ready. */
    @JvmStatic
    fun markFirstFrame() {
        val startedAt = activityStartedAtMs
        if (startedAt == 0L || !firstFrameLogged.compareAndSet(false, true)) return

        val now = SystemClock.elapsedRealtime()
        val jvmAt = jvmLaunchCallAtMs
        val beforeJvmMs = if (jvmAt > 0L) (jvmAt - startedAt).coerceAtLeast(0L) else -1L
        val jvmToFrameMs = if (jvmAt > 0L) (now - jvmAt).coerceAtLeast(0L) else -1L
        Logging.i(
            TAG,
            "First game frame for $versionId: total=${(now - startedAt).coerceAtLeast(0L)}ms " +
                "from game Activity; pre-JVM/setup=${beforeJvmMs}ms; " +
                "from JVM launch call=${jvmToFrameMs}ms"
        )
    }
}
