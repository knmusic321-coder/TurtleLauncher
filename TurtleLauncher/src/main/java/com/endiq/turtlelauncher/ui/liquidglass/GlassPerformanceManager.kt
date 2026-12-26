package com.endiq.turtlelauncher.ui.liquidglass

import android.app.ActivityManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.max

private val Context.liquidGlassPreferences by preferencesDataStore(name = "liquid_glass_performance")
private val QUALITY_MODE_KEY = stringPreferencesKey("quality_mode")

data class GlassDeviceProfile(
    val apiLevel: Int,
    val totalRamMb: Long,
    val refreshRateHz: Float,
    /** Null unless a GL-backed renderer supplied an actual value. Android has no universal GPU query API. */
    val gpuRenderer: String? = null
)

data class GlassDowngradeEvent(
    val from: GlassQuality,
    val to: GlassQuality,
    val measuredFps: Float
)

/**
 * Tự đề xuất chất lượng, lưu lựa chọn, đo frame và điều khiển tilt sensor.
 * Gọi [bindLifecycle] theo vòng đời host; [setGameRunning] tắt sampler/cảm biến trong lúc chơi.
 */
class GlassPerformanceManager(
    context: Context,
    private val gpuRendererInfo: () -> String? = { null }
) : SensorEventListener, AutoCloseable {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val rotationMatrix = FloatArray(9)
    private val orientationValues = FloatArray(3)
    private val _tilt = MutableStateFlow(GlassTilt())
    val tilt: StateFlow<GlassTilt> = _tilt
    private val _fps = MutableStateFlow(0f)
    val fps: StateFlow<Float> = _fps
    private val _downgrades = MutableSharedFlow<GlassDowngradeEvent>(extraBufferCapacity = 2)
    val downgrades = _downgrades.asSharedFlow()

    val deviceProfile: GlassDeviceProfile = detectProfile(appContext, gpuRendererInfo())
    private val recommended = recommend(deviceProfile)
    private val autoFloor = MutableStateFlow(recommended)
    val qualityMode: StateFlow<GlassQualityMode> = appContext.liquidGlassPreferences.data
        .map { prefs -> prefs[QUALITY_MODE_KEY]?.let { it.valueOfOrNull() } ?: GlassQualityMode.RECOMMENDED }
        .stateIn(scope, SharingStarted.Eagerly, GlassQualityMode.RECOMMENDED)
    val quality: StateFlow<GlassQuality> = combine(qualityMode, autoFloor) { mode, floor ->
        if (mode == GlassQualityMode.AUTO) maxQuality(recommended, floor) else mode.asQuality(recommended)
    }.stateIn(scope, SharingStarted.Eagerly, recommended)

    private var lifecycleOwner: LifecycleOwner? = null
    private var hostStarted = false
    private var glassEnabled = false
    private var gameRunning = false
    private var sampling = false
    private var sensorRegistered = false
    private var lastFrameNanos = 0L
    private var windowFrames = 0
    private var windowDurationNanos = 0L
    private var lowFpsSinceMs = 0L
    private var lastDowngradeAtMs = 0L
    private val lifecycleObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                hostStarted = true
                updateActiveLoops()
            }
            Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                hostStarted = false
                updateActiveLoops()
            }
            else -> Unit
        }
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!sampling) return
            if (lastFrameNanos != 0L) {
                windowDurationNanos += frameTimeNanos - lastFrameNanos
                windowFrames++
                if (windowFrames >= FRAME_WINDOW) {
                    val measured = windowFrames * 1_000_000_000f / windowDurationNanos.coerceAtLeast(1L)
                    _fps.value = measured
                    inspectFrameRate(measured)
                    windowFrames = 0
                    windowDurationNanos = 0L
                }
            }
            lastFrameNanos = frameTimeNanos
            if (sampling) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        scope.launch { quality.collect { updateActiveLoops() } }
        scope.launch { qualityMode.collect { updateActiveLoops() } }
    }

    fun bindLifecycle(owner: LifecycleOwner) {
        lifecycleOwner?.lifecycle?.removeObserver(lifecycleObserver)
        lifecycleOwner = owner
        owner.lifecycle.addObserver(lifecycleObserver)
        hostStarted = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        updateActiveLoops()
    }

    /** Saves the recommended fixed quality, opt-in AUTO, or a manually selected quality. */
    suspend fun setQualityMode(mode: GlassQualityMode) {
        appContext.liquidGlassPreferences.edit { it[QUALITY_MODE_KEY] = mode.name }
        if (mode == GlassQualityMode.AUTO) autoFloor.value = recommended
    }

    /** Turns frame/sensor work on only while the feature and its host are active. */
    fun setGlassEnabled(enabled: Boolean) {
        glassEnabled = enabled
        updateActiveLoops()
    }

    /** Explicit hook for the launcher/game bridge; while true no frame or sensor work is scheduled. */
    fun setGameRunning(running: Boolean) {
        gameRunning = running
        updateActiveLoops()
    }

    /** Reset the current automatic downgrade after wallpaper/theme changes or an explicit retry. */
    fun resetAutomaticQuality() {
        autoFloor.value = recommended
        lowFpsSinceMs = 0L
        lastDowngradeAtMs = 0L
    }

    private fun updateActiveLoops() {
        val shouldRun = hostStarted && glassEnabled && !gameRunning
        val shouldSampleFrames = shouldRun && qualityMode.value == GlassQualityMode.AUTO
        if (shouldSampleFrames) startFrameSampling() else stopFrameSampling()
        val shouldUseTilt = shouldRun && Build.VERSION.SDK_INT >= 33 && quality.value == GlassQuality.HIGH
        if (shouldUseTilt) startTiltSensor() else stopTiltSensor()
    }

    private fun startFrameSampling() {
        if (sampling) return
        sampling = true
        lastFrameNanos = 0L
        windowFrames = 0
        windowDurationNanos = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stopFrameSampling() {
        if (!sampling) return
        sampling = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        lastFrameNanos = 0L
        windowFrames = 0
        windowDurationNanos = 0L
        _fps.value = 0f
    }

    private fun inspectFrameRate(measured: Float) {
        val now = SystemClock.elapsedRealtime()
        if (measured >= MIN_ACCEPTABLE_FPS) {
            lowFpsSinceMs = 0L
            return
        }
        if (lowFpsSinceMs == 0L) lowFpsSinceMs = now
        if (now - lowFpsSinceMs < LOW_FPS_HOLD_MS || now - lastDowngradeAtMs < LOW_FPS_HOLD_MS) return
        if (qualityMode.value != GlassQualityMode.AUTO) return
        val previous = quality.value
        val next = previous.lower() ?: return
        autoFloor.value = next
        lastDowngradeAtMs = now
        lowFpsSinceMs = now
        _downgrades.tryEmit(GlassDowngradeEvent(previous, next, measured))
        updateActiveLoops()
    }

    private fun startTiltSensor() {
        val sensor = rotationSensor ?: return
        if (sensorRegistered) return
        sensorRegistered = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    private fun stopTiltSensor() {
        if (!sensorRegistered) return
        sensorManager.unregisterListener(this)
        sensorRegistered = false
        _tilt.value = GlassTilt()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!sensorRegistered || gameRunning || event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientationValues)
        _tilt.value = GlassTilt(
            pitchRadians = orientationValues[1].coerceIn(-0.7f, 0.7f),
            rollRadians = orientationValues[2].coerceIn(-0.7f, 0.7f)
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun close() {
        stopFrameSampling()
        stopTiltSensor()
        lifecycleOwner?.lifecycle?.removeObserver(lifecycleObserver)
        lifecycleOwner = null
        scope.cancel()
    }

    companion object {
        private const val FRAME_WINDOW = 30
        private const val MIN_ACCEPTABLE_FPS = 45f
        private const val LOW_FPS_HOLD_MS = 3_000L

        fun detectProfile(context: Context, gpuRenderer: String? = null): GlassDeviceProfile {
            val memoryInfo = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memoryInfo)
            val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val refresh = runCatching { windowManager.defaultDisplay.refreshRate }.getOrDefault(60f)
            return GlassDeviceProfile(
                apiLevel = Build.VERSION.SDK_INT,
                totalRamMb = memoryInfo.totalMem / (1024L * 1024L),
                refreshRateHz = refresh.takeIf { it.isFinite() && it > 0f } ?: 60f,
                gpuRenderer = gpuRenderer?.takeIf { it.isNotBlank() }
            )
        }

        fun recommend(profile: GlassDeviceProfile): GlassQuality = when {
            profile.apiLevel < 31 -> GlassQuality.LOW
            profile.totalRamMb < 3_000L -> GlassQuality.LOW
            profile.apiLevel < 33 -> GlassQuality.MEDIUM
            profile.totalRamMb < 4_000L || profile.refreshRateHz < 50f -> GlassQuality.MEDIUM
            else -> GlassQuality.HIGH
        }

        private fun maxQuality(a: GlassQuality, b: GlassQuality): GlassQuality =
            if (a.ordinal >= b.ordinal) a else b
    }
}

private fun GlassQuality.lower(): GlassQuality? = when (this) {
    GlassQuality.HIGH -> GlassQuality.MEDIUM
    GlassQuality.MEDIUM -> GlassQuality.LOW
    GlassQuality.LOW -> null
}

private fun GlassQualityMode.asQuality(recommended: GlassQuality): GlassQuality = when (this) {
    GlassQualityMode.RECOMMENDED -> recommended
    GlassQualityMode.HIGH -> GlassQuality.HIGH
    GlassQualityMode.MEDIUM -> GlassQuality.MEDIUM
    GlassQualityMode.LOW, GlassQualityMode.AUTO -> GlassQuality.LOW
}

private fun String.valueOfOrNull(): GlassQualityMode? =
    runCatching { GlassQualityMode.valueOf(this) }.getOrNull()
