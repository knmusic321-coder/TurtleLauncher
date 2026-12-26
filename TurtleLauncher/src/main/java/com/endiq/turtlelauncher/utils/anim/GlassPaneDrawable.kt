package com.endiq.turtlelauncher.utils.anim

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import com.endiq.turtlelauncher.setting.AllSettings

/** Fixed visual parameters; the former Liquid Glass sliders were deliberately retired. */
internal data class GlassPaneSpec(
    val cornerRadii: FloatArray,
    val bevel: Float = 18f,
    val refraction: Float = 14f,
    val dispersion: Float = 0.035f,
    val opaque: Boolean = false
)

/** Draws one pane. Each instance owns its own API-33 refraction and highlight RuntimeShaders. */
internal class GlassPaneDrawable(
    private val spec: GlassPaneSpec
) : Drawable() {
    private var backdrop: Bitmap? = null
    private var viewportWidth = 0f
    private var viewportHeight = 0f
    private var backdropShader: BitmapShader? = null
    private var shaderBitmap: Bitmap? = null
    private var gpuPainter: Api33LiquidGlassPainter? = null
    private var alpha = 255
    private var colorFilter: ColorFilter? = null

    private val matrix = Matrix()
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixSaturation.VIBRANT
    }
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 25, 33, 39) }
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(58, 17, 23, 28) }
    private val frostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(24, 238, 243, 247) }
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = Color.argb(88, 255, 255, 255)
    }
    private val hairlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.75f
        color = Color.argb(48, 255, 255, 255)
    }
    private val boundsF = RectF()
    private val finishPath = Path()

    fun setBackdrop(bitmap: Bitmap?, canvasWidth: Int, canvasHeight: Int) {
        backdrop = bitmap?.takeUnless { it.isRecycled }
        viewportWidth = canvasWidth.toFloat().coerceAtLeast(1f)
        viewportHeight = canvasHeight.toFloat().coerceAtLeast(1f)
        if (backdrop !== shaderBitmap) {
            shaderBitmap = backdrop
            backdropShader = backdrop?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        }
        invalidateSelf()
    }

    @Suppress("NewApi")
    override fun draw(canvas: Canvas) {
        val b = bounds
        val width = b.width().toFloat()
        val height = b.height().toFloat()
        if (width <= 0f || height <= 0f) return
        val radii = spec.cornerRadii
        val radius = radii.firstOrNull()?.coerceIn(0f, minOf(width, height) / 2f) ?: 0f
        boundsF.set(0f, 0f, width, height)
        val save = canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())

        val image = backdrop
        val useGpu = AllSettings.liquidGlassGpu.getValue() &&
            Build.VERSION.SDK_INT >= 33 && canvas.isHardwareAccelerated && image != null && !spec.opaque
        if (useGpu) {
            val painter = gpuPainter ?: createGpuPainter().also { gpuPainter = it }
            if (painter != null) {
                painter.draw(
                    canvas = canvas,
                    bitmap = image!!,
                    viewportWidth = viewportWidth,
                    viewportHeight = viewportHeight,
                    left = b.left.toFloat(),
                    top = b.top.toFloat(),
                    width = width,
                    height = height,
                    radii = radii,
                    spec = spec
                )
            } else {
                drawCpu(canvas, image, b, width, height, radius)
            }
        } else {
            drawCpu(canvas, image, b, width, height, radius)
        }
        drawSharedFinish(canvas, width, height, radius)
        canvas.restoreToCount(save)
    }

    private fun drawCpu(canvas: Canvas, image: Bitmap?, b: Rect, width: Float, height: Float, radius: Float) {
        val shader = image?.let(::shaderFor)
        if (shader == null) {
            imagePaint.shader = null
            imagePaint.colorFilter = null
            imagePaint.color = Color.WHITE
            canvas.drawRoundRect(boundsF, radius, radius, fallbackPaint)
        } else {
            val scaleX = image.width / viewportWidth
            val scaleY = image.height / viewportHeight
            matrix.setValues(floatArrayOf(
                scaleX, 0f, b.left * scaleX,
                0f, scaleY, b.top * scaleY,
                0f, 0f, 1f
            ))
            shader.setLocalMatrix(matrix)
            imagePaint.shader = shader
            imagePaint.alpha = alpha
            imagePaint.colorFilter = colorFilter ?: ColorMatrixSaturation.VIBRANT
            canvas.drawRoundRect(boundsF, radius, radius, imagePaint)
            imagePaint.shader = null
        }
    }

    private fun shaderFor(bitmap: Bitmap): BitmapShader? {
        if (bitmap.isRecycled) return null
        if (bitmap !== shaderBitmap || backdropShader == null) {
            shaderBitmap = bitmap
            backdropShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        return backdropShader
    }

    private fun drawSharedFinish(canvas: Canvas, width: Float, height: Float, radius: Float) {
        // Shared tint, gloss, rim and hairline treatment for both CPU and GPU paths.
        canvas.drawRoundRect(boundsF, radius, radius, tintPaint)
        canvas.drawRoundRect(boundsF, radius, radius, frostPaint)
        glossPaint.shader = LinearGradient(
            0f, 0f, 0f, height,
            intArrayOf(Color.argb(40, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.72f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(boundsF, radius, radius, glossPaint)
        glossPaint.shader = null
        val inset = RectF(boundsF).apply { inset(0.5f, 0.5f) }
        canvas.drawRoundRect(inset, (radius - 0.5f).coerceAtLeast(0f), (radius - 0.5f).coerceAtLeast(0f), rimPaint)
        if (height > 2f) {
            finishPath.reset()
            finishPath.moveTo(radius.coerceAtMost(width / 2f), 0.75f)
            finishPath.lineTo((width - radius).coerceAtLeast(width / 2f), 0.75f)
            canvas.drawPath(finishPath, hairlinePaint)
        }
    }

    @Suppress("NewApi")
    private fun createGpuPainter(): Api33LiquidGlassPainter? =
        if (Build.VERSION.SDK_INT >= 33) runCatching { Api33LiquidGlassPainter() }.getOrNull() else null

    override fun setAlpha(alpha: Int) {
        this.alpha = alpha.coerceIn(0, 255)
        imagePaint.alpha = this.alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        this.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

private object ColorMatrixSaturation {
    // Android ColorMatrix equivalent of Backdrop's colorControls(saturation = 1.5f).
    val VIBRANT = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(floatArrayOf(
        1.3935f, -0.3575f, -0.036f, 0f, 0f,
        -0.1065f, 1.1425f, -0.036f, 0f, 0f,
        -0.1065f, -0.3575f, 1.464f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )))
}
