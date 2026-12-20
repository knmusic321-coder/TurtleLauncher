package com.endiq.turtlelauncher.feature.benchmark

import com.endiq.turtlelauncher.feature.log.Logging
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLongArray
import kotlin.math.max

/**
 * CPU/memory benchmark for the *Phone settings* screen.
 *
 * Runs for about 35 seconds: a short single-core pass, a sustained all-core pass that
 * shows whether the CPU holds its speed (sustained drop), and a memory pre-warm probe
 * that measures page-fault/commit cost the same way -XX:+AlwaysPreTouch pays it.
 *
 * Broken into a pure work loop ([workload]) and timing wrappers so the numbers are
 * reproducible and the class stays unit-testable on a plain JVM.
 *
 * Call [run] from a background thread: it blocks for roughly 35 seconds.
 */
object DeviceBenchmark {
    private const val TAG = "DeviceBenchmark"

    private const val WARMUP_UNITS = 60_000
    private const val CHUNK_UNITS = 200_000

    /** The whole benchmark targets 30-45 seconds. */
    const val TARGET_DURATION_MS = 35_000L
    private const val SINGLE_CORE_MS = 4_000L
    private const val MULTI_CORE_MS = 27_000L
    private const val PREWARM_BYTES = 32 * 1024 * 1024
    private const val PAGE = 4096

    data class Result(
        /** Millions of work units per second on one core. */
        val singleThreadScore: Int,
        /** Millions of work units per second across all cores (sustained). */
        val multiThreadScore: Int,
        val cores: Int,
        val totalRamBytes: Long,
        val freeRamBytes: Long,
        /** Estimated cost to pre-touch 64 MB of heap, in milliseconds. */
        val prewarmMsPer64Mb: Int = 0,
        /** Memory commit bandwidth measured by the pre-warm probe, MB/s. */
        val prewarmBandwidthMbPerSec: Int = 0,
        /** How far the last second of the all-core pass fell below the first, in percent. */
        val sustainedDropPercent: Int = 0,
        val durationMs: Long = 0,
        val failed: Boolean = false,
        val failureReason: String? = null
    ) {
        val tier: String
            get() = when {
                failed -> "unavailable"
                multiThreadScore >= 1200 -> "high"
                multiThreadScore >= 400 -> "mid"
                else -> "low"
            }

        /**
         * Cores the launcher may hand to the game. One is left for the system and the
         * launcher's own UI thread, and the value never goes past eight because beyond
         * that Minecraft's own worker pools gain nothing and the shared clusters overheat.
         */
        val suggestedCores: Int
            get() = if (cores <= 3) cores else (cores - 1).coerceAtMost(8)
    }

    /** Mixed integer/average math; `checksum` keeps ART from eliminating the loop. */
    private fun workload(units: Int): Int {
        var value = 1
        for (index in 0 until units) {
            value = value * 31 + index
            value = value xor (value ushr 7)
        }
        return value
    }

    private fun prewarmProbe(): Pair<Int, Int> {
        var buffer: ByteBuffer? = null
        return try {
            val started = System.nanoTime()
            buffer = ByteBuffer.allocateDirect(PREWARM_BYTES)
            // Touch one byte per page: this is what pre-touching a heap actually costs.
            var offset = 0
            while (offset < PREWARM_BYTES) {
                buffer.put(offset, 1.toByte())
                offset += PAGE
            }
            val elapsedNs = max(1L, System.nanoTime() - started)
            val sizeMb = PREWARM_BYTES / (1024 * 1024)
            val msPer64Mb = (elapsedNs * 64L / sizeMb / 1_000_000L).toInt()
            val bandwidth = (sizeMb.toLong() * 1_000_000_000L / elapsedNs).toInt()
            msPer64Mb to bandwidth
        } catch (e: Throwable) {
            Logging.w(TAG, "Memory pre-warm probe skipped: ${e.message}")
            0 to 0
        } finally {
            buffer = null
        }
    }

    /** @param totalRamBytes / @param freeRamBytes from [android.app.ActivityManager.MemoryInfo]. */
    fun run(totalRamBytes: Long, freeRamBytes: Long): Result {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        return try {
            val startedNs = System.nanoTime()
            workload(WARMUP_UNITS)

            // Single-core pass: ~4 seconds.
            val singleStartNs = System.nanoTime()
            val singleDeadline = singleStartNs + SINGLE_CORE_MS * 1_000_000L
            var singleUnits = 0L
            while (System.nanoTime() < singleDeadline) {
                workload(CHUNK_UNITS)
                singleUnits += CHUNK_UNITS
            }
            val singleNs = max(1L, System.nanoTime() - singleStartNs)
            // M units/s = units * 1000 / nanoseconds.
            val single = (singleUnits * 1000L / singleNs).toInt()

            // All-core sustained pass: ~27 seconds, one bucket per elapsed second.
            val buckets = AtomicLongArray(64)
            val multiStartNs = System.nanoTime()
            val multiDeadline = multiStartNs + MULTI_CORE_MS * 1_000_000L
            val threads = (0 until cores).map { index ->
                Thread({
                    while (System.nanoTime() < multiDeadline) {
                        workload(CHUNK_UNITS)
                        val second = ((System.nanoTime() - multiStartNs) / 1_000_000_000L)
                            .toInt().coerceIn(0, buckets.length() - 1)
                        buckets.addAndGet(second, CHUNK_UNITS.toLong())
                    }
                }, "bench-cpu-$index")
            }
            threads.forEach { it.start() }
            threads.forEach { it.join() }
            val multiNs = max(1L, System.nanoTime() - multiStartNs)
            var multiUnits = 0L
            for (index in 0 until buckets.length()) multiUnits += buckets.get(index)
            val multi = (multiUnits * 1000L / multiNs).toInt()

            val firstSecond = buckets.get(0)
            var lastBucket = 0
            for (index in 0 until buckets.length()) {
                if (buckets.get(index) > 0) lastBucket = index
            }
            val lastSecond = buckets.get(lastBucket)
            val sustainedDrop = if (firstSecond > 0 && lastBucket > 0) {
                ((firstSecond - lastSecond).coerceAtLeast(0) * 100 / firstSecond).toInt()
            } else 0

            val (prewarmMs, prewarmBandwidth) = prewarmProbe()

            val durationMs = max(1L, (System.nanoTime() - startedNs) / 1_000_000L)
            Logging.i(
                TAG,
                "CPU probe: $cores cores | single $single / multi $multi M units/s | " +
                    "sustained drop $sustainedDrop% | prewarm ${prewarmMs}ms/64MB (${prewarmBandwidth} MB/s) | " +
                    "RAM ${freeRamBytes / (1024 * 1024)}/${totalRamBytes / (1024 * 1024)} MB | ${durationMs}ms"
            )
            Result(
                singleThreadScore = single,
                multiThreadScore = multi,
                cores = cores,
                totalRamBytes = totalRamBytes,
                freeRamBytes = freeRamBytes,
                prewarmMsPer64Mb = prewarmMs,
                prewarmBandwidthMbPerSec = prewarmBandwidth,
                sustainedDropPercent = sustainedDrop,
                durationMs = durationMs
            )
        } catch (e: Throwable) {
            Logging.w(TAG, "Device benchmark failed: ${e.message}")
            Result(
                singleThreadScore = 0,
                multiThreadScore = 0,
                cores = cores,
                totalRamBytes = totalRamBytes,
                freeRamBytes = freeRamBytes,
                failed = true,
                failureReason = e.message ?: e.javaClass.simpleName
            )
        }
    }
}
