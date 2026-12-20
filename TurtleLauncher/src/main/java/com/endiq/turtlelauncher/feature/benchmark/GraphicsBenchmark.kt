package com.endiq.turtlelauncher.feature.benchmark

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import com.endiq.turtlelauncher.feature.log.Logging
import kotlin.math.max

/**
 * A sustained GPU benchmark used to decide graphics settings.
 *
 * It renders a full-screen quad with a deliberately expensive fragment shader in an
 * offscreen EGL pbuffer for about 35 seconds, which is long enough to see real sustained
 * throughput and any thermal drop instead of a short burst. It then measures GL draw-call
 * overhead with many small draw calls.
 *
 * What it measures:
 *  - sustained fill rate (megapixels/s) -> score + tier
 *  - peak (first chunk) vs last chunk -> thermal drop percent
 *  - GL draw calls per second -> call overhead score
 *
 * The score is intentionally coarse (roughly 0-1000+). It is only compared against
 * [com.endiq.turtlelauncher.launch.GraphicsTuning]'s tier boundaries.
 *
 * Call [run] from a background thread: it blocks for roughly 35-38 seconds and creates
 * its own EGL context (never touching whatever context the caller may be using).
 */
object GraphicsBenchmark {
    private const val TAG = "GraphicsBenchmark"

    /** Keep the probe resolution fixed so scores compare across phones. */
    private const val WIDTH = 480
    private const val HEIGHT = 270
    private const val WARMUP_FRAMES = 3
    private const val CHUNK_FRAMES = 30

    /** The sustained fill-rate run. The whole benchmark stays inside the 30-45 s target. */
    const val TARGET_DURATION_MS = 35_000L

    /** Time spent on the GL draw-call overhead probe after the fill-rate run. */
    private const val CALL_OVERHEAD_MS = 2_500L
    private const val CALL_OVERHEAD_VIEWPORT = 16
    private const val CALLS_PER_BATCH = 200

    data class Result(
        /** Higher is faster; normalised to roughly 1000 on a 2020-era flagship. */
        val score: Int,
        /** Raw megapixels per second, for the log/UI detail line. */
        val megapixelsPerSecond: Int,
        /** Total milliseconds the benchmark ran. */
        val durationMs: Long,
        val glRenderer: String?,
        val glVersion: String?,
        /** Fill-rate score from the first chunk (peak, before heat builds up). */
        val peakScore: Int = 0,
        /** GL draw calls per second measured by the call-overhead probe. */
        val callOverheadScore: Int = 0,
        /** How far the last chunk fell below the first chunk, in percent (thermal throttling). */
        val thermalDropPercent: Int = 0,
        /** True when the probe could not run at all (no GLES2 context, driver refusal). */
        val failed: Boolean = false,
        val failureReason: String? = null
    ) {
        val tier: String
            get() = when {
                failed -> "unavailable"
                score < 150 -> "low"
                score < 600 -> "mid"
                else -> "high"
            }
    }

    private const val VERTEX_SHADER = """
        attribute vec2 position;
        void main() {
            gl_Position = vec4(position, 0.0, 1.0);
        }
    """

    // Fixed, resolution-independent per-pixel cost. Kept in GLSL ES 1.00 (GLES2) so it
    // runs on every device this launcher supports, including old GL4ES devices.
    private const val FRAGMENT_SHADER = """
        precision mediump float;
        uniform float uSeed;
        void main() {
            vec2 uv = gl_FragCoord.xy * 0.01 + uSeed;
            float acc = 0.0;
            for (int i = 0; i < 8; i++) {
                float fi = float(i) + 1.0;
                acc += sin(uv.x * fi) * cos(uv.y * fi) / fi;
                acc += pow(abs(sin(uv.x * uv.y * fi)), 0.5) * 0.05;
                acc += mod(uv.x * 97.0 + uv.y * 31.0 + acc, 1.0) * 0.01;
            }
            gl_FragColor = vec4(acc, acc * 0.5, 1.0 - acc, 1.0);
        }
    """

    /**
     * Run the benchmark. Returns a `failed` result instead of throwing when the
     * device cannot create a GLES2 context at all (some runtime-generated renderer
     * plugin combinations do refuse it).
     */
    fun run(): Result {
        val previousDisplay = EGL14.eglGetCurrentDisplay()
        val previousContext = EGL14.eglGetCurrentContext()
        val previousRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        val previousDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var glRenderer: String? = null
        var glVersion: String? = null
        var initialized = false
        return try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return failure("eglGetDisplay returned no display")
            val version = IntArray(2)
            if (display != previousDisplay) {
                if (!EGL14.eglInitialize(display, version, 0, version, 1)) return failure("eglInitialize failed")
                initialized = true
            }

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) ||
                numConfigs[0] == 0
            ) return failure("no EGL config with a pbuffer surface")
            val config = configs[0] ?: return failure("eglChooseConfig returned a null config")

            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (context == EGL14.EGL_NO_CONTEXT) return failure("could not create a GLES2 context")

            val surfaceAttribs = intArrayOf(
                EGL14.EGL_WIDTH, WIDTH, EGL14.EGL_HEIGHT, HEIGHT, EGL14.EGL_NONE
            )
            surface = EGL14.eglCreatePbufferSurface(display, config, surfaceAttribs, 0)
            if (surface == EGL14.EGL_NO_SURFACE) return failure("could not create a pbuffer surface")
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                return failure("eglMakeCurrent failed")
            }

            glRenderer = GLES20.glGetString(GLES20.GL_RENDERER)
            glVersion = GLES20.glGetString(GLES20.GL_VERSION)
            Logging.i(TAG, "Probe context: $glRenderer / $glVersion")

            val program = buildProgram() ?: return failure("shader compilation failed")
            GLES20.glUseProgram(program)
            val seedLocation = GLES20.glGetUniformLocation(program, "uSeed")

            val quad = java.nio.ByteBuffer.allocateDirect(8 * 4)
                .order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
            quad.put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
            val positionLocation = GLES20.glGetAttribLocation(program, "position")
            GLES20.glEnableVertexAttribArray(positionLocation)
            GLES20.glVertexAttribPointer(positionLocation, 2, GLES20.GL_FLOAT, false, 0, quad)

            GLES20.glViewport(0, 0, WIDTH, HEIGHT)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)

            fun drawFrames(count: Int, seed: Float) {
                for (frame in 0 until count) {
                    GLES20.glUniform1f(seedLocation, seed + frame * 0.01f)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                }
            }

            // Warm-up: first frames pay shader/pipeline setup and thermal ramp-up.
            drawFrames(WARMUP_FRAMES, 0f)
            GLES20.glFinish()

            val startedNs = System.nanoTime()
            val fillDeadlineNs = startedNs + TARGET_DURATION_MS * 1_000_000L
            var totalPixels = 0L
            var peakMpix = 0
            var lastMpix = 0
            var frameSeed = 1f
            var chunkIndex = 0

            while (System.nanoTime() < fillDeadlineNs) {
                val chunkStartNs = System.nanoTime()
                drawFrames(CHUNK_FRAMES, frameSeed)
                frameSeed += CHUNK_FRAMES * 0.01f
                GLES20.glFinish()
                val chunkNs = max(1L, System.nanoTime() - chunkStartNs)
                val chunkPixels = WIDTH.toLong() * HEIGHT.toLong() * CHUNK_FRAMES
                totalPixels += chunkPixels
                val mpix = (chunkPixels * 1000L / chunkNs).toInt()
                if (chunkIndex == 0) peakMpix = mpix
                lastMpix = mpix
                chunkIndex++
            }

            val fillStartNs = System.nanoTime()
            // Use wall time from the beginning of the fill run through the end of the call
            // probe, so the reported duration matches the real time spent.
            val megapixelsPerSecond = run {
                val elapsed = max(1L, fillStartNs - startedNs)
                (totalPixels * 1000L / elapsed).toInt()
            }
            val score = (megapixelsPerSecond / 10).coerceIn(0, 5000)
            val peakScore = (peakMpix / 10).coerceIn(0, 5000)
            val thermalDropPercent = if (peakMpix > 0) {
                ((peakMpix - lastMpix).coerceAtLeast(0) * 100 / peakMpix)
            } else 0

            // GL draw-call overhead probe: many small draws, timed to completion.
            GLES20.glViewport(0, 0, CALL_OVERHEAD_VIEWPORT, CALL_OVERHEAD_VIEWPORT)
            val callStartNs = System.nanoTime()
            val callDeadlineNs = callStartNs + CALL_OVERHEAD_MS * 1_000_000L
            var calls = 0L
            while (System.nanoTime() < callDeadlineNs) {
                for (index in 0 until CALLS_PER_BATCH) {
                    GLES20.glUniform1f(seedLocation, index * 0.01f)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                }
                GLES20.glFinish()
                calls += CALLS_PER_BATCH
            }
            val callNs = max(1L, System.nanoTime() - callStartNs)
            val callOverheadScore = (calls * 1_000_000_000L / callNs).toInt().coerceIn(0, 1_000_000)

            GLES20.glDisableVertexAttribArray(positionLocation)
            GLES20.glDeleteProgram(program)

            val durationMs = max(1L, (System.nanoTime() - startedNs) / 1_000_000L)
            Result(
                score = score,
                megapixelsPerSecond = megapixelsPerSecond,
                durationMs = durationMs,
                glRenderer = glRenderer,
                glVersion = glVersion,
                peakScore = peakScore,
                callOverheadScore = callOverheadScore,
                thermalDropPercent = thermalDropPercent
            )
        } catch (e: Throwable) {
            Logging.w(TAG, "Graphics benchmark failed: ${e.message}")
            failure(e.message ?: e.javaClass.simpleName, glRenderer, glVersion)
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                if (previousDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(previousDisplay, previousDraw, previousRead, previousContext)
                }
                if (initialized) EGL14.eglTerminate(display)
            }
        }
    }

    private fun buildProgram(): Int? {
        fun compile(type: Int, source: String): Int? {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                Logging.w(TAG, "Shader compile failed: ${GLES20.glGetShaderInfoLog(shader)}")
                GLES20.glDeleteShader(shader)
                return null
            }
            return shader
        }

        val vertex = compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER) ?: return null
        val fragment = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER) ?: run {
            GLES20.glDeleteShader(vertex)
            return null
        }
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        if (status[0] == 0) {
            Logging.w(TAG, "Program link failed: ${GLES20.glGetProgramInfoLog(program)}")
            GLES20.glDeleteProgram(program)
            return null
        }
        return program
    }

    private fun failure(
        reason: String,
        glRenderer: String? = null,
        glVersion: String? = null
    ): Result = Result(
        score = 0,
        megapixelsPerSecond = 0,
        durationMs = 0,
        glRenderer = glRenderer,
        glVersion = glVersion,
        failed = true,
        failureReason = reason
    )

    /** Convenience for the settings UI: "412 (mid) - 137 MPix/s, 1080x720 probe". */
    fun describe(result: Result): String = if (result.failed) {
        "unavailable (${result.failureReason})"
    } else {
        "${result.score}, ${result.tier} - ${result.megapixelsPerSecond} MPix/s in ${result.durationMs} ms"
    }

    /** Rounded score for display. */
    fun displayScore(result: Result): Int = if (result.failed) 0 else result.score
}
