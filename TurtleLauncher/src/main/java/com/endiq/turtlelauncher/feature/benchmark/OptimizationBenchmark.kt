package com.endiq.turtlelauncher.feature.benchmark

import com.endiq.turtlelauncher.feature.log.Logging
import com.endiq.turtlelauncher.launch.DynamicResolutionController
import com.endiq.turtlelauncher.utils.platform.ThermalManager
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Frame-pacing and new-feature benchmark for the *Optimization* screen.
 *
 * Runs for about 35 seconds and measures:
 *  - raw frame-delivery jitter at a 60 Hz cadence (the current behaviour);
 *  - paced jitter and added latency when every frame is held to the next tick
 *    (the Frame Pacing Controller's effect);
 *  - Dynamic Resolution Scaling response using the real [DynamicResolutionController]:
 *    how long it takes to step resolution down when FPS drops and back up on recovery;
 *  - platform thermal status/headroom after the sustained load.
 *
 * No GL context and no game process are involved, so this is safe to run at any time and
 * cannot disturb the renderer the user is evaluating.
 *
 * Call [run] from a background thread: it blocks for roughly 35 seconds.
 */
object OptimizationBenchmark {
    private const val TAG = "OptimizationBenchmark"

    private const val FRAME_TARGET_MS = 16.66
    private const val WARMUP_FRAMES = 5
    private const val UNITS_PER_FRAME = 120_000

    /** The whole benchmark targets 30-45 seconds. */
    const val TARGET_DURATION_MS = 35_000L

    enum class Tier { STABLE, MODERATE, UNSTABLE, UNAVAILABLE }

    data class Result(
        val averageFrameMs: Double,
        val worstFrameMs: Double,
        /** Standard deviation as a percentage of the average frame interval. */
        val jitterPercent: Double,
        val frames: Int,
        /** Jitter after presenting every frame on the next display tick. */
        val pacedJitterPercent: Double = 0.0,
        /** Average delay the pacing controller adds, in milliseconds. */
        val pacingLatencyMs: Double = 0.0,
        /** Time DRS needs to step down under load and recover, in milliseconds. */
        val drsResponseMs: Int = 0,
        /** PowerManager thermal status at the end of the run. */
        val thermalStatus: Int = 0,
        val thermalRisk: Boolean = false,
        val durationMs: Long = 0,
        val failed: Boolean = false,
        val failureReason: String? = null
    ) {
        val tier: Tier
            get() = when {
                failed -> Tier.UNAVAILABLE
                jitterPercent < 8.0 -> Tier.STABLE
                jitterPercent < 20.0 -> Tier.MODERATE
                else -> Tier.UNSTABLE
            }

        /** 0-100, higher is steadier. Shown in the settings row. */
        val score: Int
            get() = if (failed) 0 else (100.0 - jitterPercent).toInt().coerceIn(0, 100)

        val averageFps: Int
            get() = if (averageFrameMs <= 0.0) 0 else (1000.0 / averageFrameMs).toInt()
    }

    private fun workload(units: Int): Int {
        var value = 1
        for (index in 0 until units) {
            value = value * 31 + index
            value = value xor (value ushr 7)
        }
        return value
    }

    private fun frame(): Long {
        val started = System.nanoTime()
        workload(UNITS_PER_FRAME)
        return System.nanoTime() - started
    }

    /**
     * Simulates holding each frame to the next display tick: the frame is ready after its
     * work time, but is presented on the next tick boundary. Returns paced jitter (%)
     * and average added latency (ms).
     */
    internal fun pacedStats(workMs: List<Double>, targetMs: Double): Pair<Double, Double> {
        if (workMs.isEmpty() || targetMs <= 0.0) return 0.0 to 0.0
        val presented = DoubleArray(workMs.size)
        var previousPresent = 0.0
        var nextTick = 0.0
        var totalDelay = 0.0
        for (index in workMs.indices) {
            val ready = previousPresent + workMs[index]
            while (nextTick < ready) nextTick += targetMs
            val present = nextTick
            totalDelay += (present - ready).coerceAtLeast(0.0)
            presented[index] = present
            previousPresent = present
            nextTick += targetMs
        }
        val intervals = DoubleArray(presented.size - 1)
        for (index in 1 until presented.size) {
            intervals[index - 1] = presented[index] - presented[index - 1]
        }
        if (intervals.isEmpty()) return 0.0 to totalDelay / workMs.size
        val average = intervals.average()
        val variance = intervals.sumOf { (it - average) * (it - average) } / intervals.size
        val jitter = sqrt(max(0.0, variance)) / max(0.001, average) * 100.0
        return jitter to totalDelay / workMs.size
    }

    /**
     * Runs the real DRS controller through a short synthetic load pattern (40 FPS for
     * 5 seconds, then 60 FPS until it recovers) and returns step-down + recovery time.
     */
    internal fun drsResponseMs(maxPercent: Int = 100, targetFps: Int = 60): Int {
        var state = DynamicResolutionController.State(maxPercent)
        var ticks = 0
        var dropTicks = -1
        repeat(5) {
            if (dropTicks < 0) {
                state = DynamicResolutionController.step(
                    state, maxPercent, targetFps, 40, false, true, false
                )
                ticks++
                if (state.scalePercent < maxPercent) dropTicks = ticks
            }
        }
        if (dropTicks < 0) return 0
        var recoverTicks = 0
        while (state.scalePercent < maxPercent && recoverTicks < 20) {
            state = DynamicResolutionController.step(
                state, maxPercent, targetFps, 60, false, true, false
            )
            recoverTicks++
        }
        return (dropTicks + recoverTicks) * DynamicResolutionController.POLL_INTERVAL_MS.toInt()
    }

    fun run(): Result {
        return try {
            val startedNs = System.nanoTime()
            repeat(WARMUP_FRAMES) {
                frame()
                Thread.sleep(FRAME_TARGET_MS.toLong())
            }

            val intervals = ArrayList<Double>()
            val workMs = ArrayList<Double>()
            var last = System.nanoTime()
            val deadline = last + TARGET_DURATION_MS * 1_000_000L
            while (System.nanoTime() < deadline) {
                val workedNs = frame()
                val worked = workedNs / 1_000_000.0
                // Wait out the rest of the frame, the way a vsync-limited game does.
                val remainingMs = FRAME_TARGET_MS - worked
                if (remainingMs > 0.5) Thread.sleep(remainingMs.toLong())
                val now = System.nanoTime()
                intervals += (now - last) / 1_000_000.0
                workMs += worked
                last = now
            }

            val average = intervals.average()
            val worst = intervals.maxOrNull() ?: average
            val variance = intervals.sumOf { (it - average) * (it - average) } / intervals.size
            val jitter = sqrt(max(0.0, variance)) / max(0.001, average) * 100.0
            val (pacedJitter, pacingLatency) = pacedStats(workMs, FRAME_TARGET_MS)
            val drsResponse = drsResponseMs()

            var thermalStatus = 0
            var thermalRisk = false
            runCatching {
                val context = com.endiq.turtlelauncher.context.ContextExecutor.getApplication()
                thermalStatus = ThermalManager.getCurrentThermalStatus(context)
                thermalRisk = ThermalManager.isThrottleRisk(context)
            }

            val durationMs = max(1L, (System.nanoTime() - startedNs) / 1_000_000L)
            Logging.i(
                TAG,
                "Frame probe: avg $average ms, worst $worst ms, jitter $jitter% | " +
                    "paced jitter $pacedJitter% (+$pacingLatency ms) | DRS response ${drsResponse}ms | " +
                    "thermal status $thermalStatus risk=$thermalRisk | ${durationMs}ms"
            )
            Result(
                averageFrameMs = average,
                worstFrameMs = worst,
                jitterPercent = jitter,
                frames = intervals.size,
                pacedJitterPercent = pacedJitter,
                pacingLatencyMs = pacingLatency,
                drsResponseMs = drsResponse,
                thermalStatus = thermalStatus,
                thermalRisk = thermalRisk,
                durationMs = durationMs
            )
        } catch (e: Throwable) {
            Logging.w(TAG, "Optimization benchmark failed: ${e.message}")
            Result(
                averageFrameMs = 0.0,
                worstFrameMs = 0.0,
                jitterPercent = 0.0,
                frames = 0,
                failed = true,
                failureReason = e.message ?: e.javaClass.simpleName
            )
        }
    }
}
