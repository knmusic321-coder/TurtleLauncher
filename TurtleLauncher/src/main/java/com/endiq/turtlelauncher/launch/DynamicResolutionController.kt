package com.endiq.turtlelauncher.launch

/**
 * Pure decision logic for Dynamic Resolution Scaling and the Thermal Throttle Detector.
 *
 * The user's resolution ratio is the maximum: scaling only ever goes down from it.
 * FPS below the target steps the scale down; sustained FPS at the target steps it back up.
 * A thermal risk cap lowers the scale before Android starts throttling and restores it
 * once the device is cool again. Kept free of Android imports so the rules stay testable
 * and the benchmark can exercise the same code.
 */
object DynamicResolutionController {
    /** How often the in-game monitor reads FPS and thermal state. */
    const val POLL_INTERVAL_MS = 1000L

    private const val LOW_FPS_RATIO = 0.90
    private const val HIGH_FPS_RATIO = 0.98
    private const val LOW_SAMPLES_TO_STEP = 2
    private const val HIGH_SAMPLES_TO_STEP = 3
    private const val STEP_DOWN = 10
    private const val STEP_UP = 5
    private const val THERMAL_CAP_RATIO = 0.70

    /** Lowest scale DRS may use for [maxPercent]: half the user's ratio, never under 50%. */
    fun floorPercent(maxPercent: Int): Int =
        maxOf(50, maxPercent / 2).coerceAtMost(maxPercent.coerceAtLeast(25))

    /** Scale cap while the device is at thermal risk: 70% of the user's ratio. */
    fun thermalCapPercent(maxPercent: Int): Int =
        maxOf(floorPercent(maxPercent), (maxPercent * THERMAL_CAP_RATIO).toInt())

    data class State(
        val scalePercent: Int,
        val lowSamples: Int = 0,
        val highSamples: Int = 0
    )

    fun step(
        state: State,
        maxPercent: Int,
        targetFps: Int,
        fps: Int,
        thermalRisk: Boolean,
        drsEnabled: Boolean,
        thermalEnabled: Boolean
    ): State {
        val max = maxPercent.coerceIn(25, 100)
        val floor = floorPercent(max)
        var scale = state.scalePercent.coerceIn(floor, max)
        var low = state.lowSamples
        var high = state.highSamples

        if (thermalEnabled && thermalRisk) {
            val cap = thermalCapPercent(max)
            if (scale > cap) scale = maxOf(cap, scale - STEP_DOWN)
            return State(scale, 0, 0)
        }

        if (!drsEnabled) {
            // DRS off, no thermal risk: return to the user's own resolution one small step at a time.
            if (scale < max) scale = minOf(max, scale + STEP_UP)
            return State(scale, 0, 0)
        }

        if (fps <= 0 || targetFps <= 0) return State(scale, low, high)

        val lowThreshold = (targetFps * LOW_FPS_RATIO).toInt().coerceAtLeast(1)
        val highThreshold = (targetFps * HIGH_FPS_RATIO).toInt().coerceAtLeast(1)
        when {
            fps < lowThreshold -> {
                low++
                high = 0
                if (low >= LOW_SAMPLES_TO_STEP) {
                    scale = (scale - STEP_DOWN).coerceAtLeast(floor)
                    low = 0
                }
            }
            fps >= highThreshold -> {
                high++
                low = 0
                if (high >= HIGH_SAMPLES_TO_STEP) {
                    scale = (scale + STEP_UP).coerceAtMost(max)
                    high = 0
                }
            }
            else -> {
                low = 0
                high = 0
            }
        }
        return State(scale, low, high)
    }
}
