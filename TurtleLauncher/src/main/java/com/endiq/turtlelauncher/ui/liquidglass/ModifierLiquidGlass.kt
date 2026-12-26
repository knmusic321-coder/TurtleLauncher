package com.endiq.turtlelauncher.ui.liquidglass

import android.annotation.SuppressLint
import android.graphics.BitmapShader
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

/**
 * Draws a glass surface from the shared [LocalGlassBackdrop] image. No per-card screenshot is
 * captured here: the caller installs one [LiquidGlassEnvironment] above the glass subtree.
 * Apply this modifier before content/background modifiers so content is painted over the pane.
 */
@SuppressLint("NewApi")
fun Modifier.liquidGlass(
    shape: Shape,
    blurRadius: Dp = 24.dp,
    refraction: Float = 0.32f,
    tint: Color = Color.White.copy(alpha = 0.12f),
    highlightIntensity: Float = 0.38f,
    quality: GlassQuality? = null
): Modifier = composed {
    val environmentQuality = LocalGlassQuality.current
    val selectedQuality = quality ?: environmentQuality
    val backdrop = LocalGlassBackdrop.current
    val tilt = LocalGlassTilt.current
    val reduceTransparency = LocalReduceTransparency.current || backdrop?.reducedTransparency == true
    var rootPosition by remember { mutableStateOf(Offset.Zero) }
    val api33Shader = remember { createApi33GlassShader() }
    val effectiveQuality = when {
        selectedQuality == GlassQuality.HIGH && (Build.VERSION.SDK_INT < 33 || api33Shader == null) ->
            if (Build.VERSION.SDK_INT >= 31) GlassQuality.MEDIUM else GlassQuality.LOW
        selectedQuality == GlassQuality.MEDIUM && Build.VERSION.SDK_INT < 31 -> GlassQuality.LOW
        else -> selectedQuality
    }

    this.onGloballyPositioned { rootPosition = it.positionInRoot() }
        .drawWithCache {
            val width = size.width
            val height = size.height
            val outline = shape.createOutline(size, layoutDirection, this)
            val path = outline.toComposePath(width, height)
            val androidPath = path.asAndroidPath()
            val radii = outline.cornerRadii(width, height)
            val radius = radii.maxOrNull()?.coerceIn(0f, min(width, height) / 2f) ?: 0f
            val destination = RectF(0f, 0f, width, height)
            val basePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val saturation = ColorMatrix(floatArrayOf(
                1.12f, -0.06f, -0.06f, 0f, 0f,
                -0.03f, 1.06f, -0.03f, 0f, 0f,
                -0.03f, -0.06f, 1.09f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            ))
            basePaint.colorFilter = ColorMatrixColorFilter(saturation)
            val mediumEffect = if (Build.VERSION.SDK_INT >= 31 && effectiveQuality == GlassQuality.MEDIUM) {
                RenderEffect.createBlurEffect(
                    blurRadius.toPx().coerceIn(0f, 48f),
                    blurRadius.toPx().coerceIn(0f, 48f),
                    Shader.TileMode.CLAMP
                )
            } else null
            val mediumNode = if (mediumEffect != null && width > 0f && height > 0f) {
                RenderNode("LiquidGlassMediumBackdrop").apply {
                    setPosition(0, 0, width.toInt().coerceAtLeast(1), height.toInt().coerceAtLeast(1))
                    setRenderEffect(mediumEffect)
                }
            } else null
            val mediumBitmap = when (effectiveQuality) {
                GlassQuality.LOW -> backdrop?.lowQualityBitmap ?: backdrop?.bitmap
                GlassQuality.MEDIUM, GlassQuality.HIGH -> backdrop?.bitmap
            }
            val mediumShader = mediumBitmap?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            val lowBitmap = backdrop?.lowQualityBitmap ?: backdrop?.bitmap
            val lowShader = if (lowBitmap === mediumBitmap) mediumShader else lowBitmap?.let {
                BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            val matrix = android.graphics.Matrix()
            val adjustedTint = if (reduceTransparency) tint.copy(alpha = max(tint.alpha, 0.62f)) else tint
            val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = adjustedTint.toArgb()
            }
            val noBackdropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, width, height,
                    intArrayOf(
                        AndroidColor.argb(if (reduceTransparency) 218 else 132, 36, 52, 61),
                        AndroidColor.argb(if (reduceTransparency) 196 else 88, 21, 30, 40)
                    ), null, Shader.TileMode.CLAMP
                )
            }
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.argb(32, 0, 0, 0)
                setShadowLayer(blurRadius.toPx().coerceIn(4f, 18f), 0f, 2f, AndroidColor.argb(65, 0, 0, 0))
            }
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.dp.toPx()
                shader = LinearGradient(
                    0f, 0f, width, height,
                    intArrayOf(AndroidColor.argb(190, 255, 255, 255), AndroidColor.argb(34, 16, 24, 32)),
                    null, Shader.TileMode.CLAMP
                )
            }
            val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.75.dp.toPx()
                color = AndroidColor.argb(72, 255, 255, 255)
            }
            val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, width * 0.85f, height * 0.75f,
                    intArrayOf(
                        AndroidColor.argb((255 * highlightIntensity.coerceIn(0f, 1f)).toInt(), 255, 255, 255),
                        AndroidColor.TRANSPARENT
                    ), floatArrayOf(0f, 0.72f), Shader.TileMode.CLAMP
                )
                xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
            }

            onDrawWithContent {
                drawIntoCanvas { composeCanvas ->
                    val canvas = composeCanvas.nativeCanvas
                    val save = canvas.save()
                    canvas.drawPath(androidPath, shadowPaint)
                    canvas.clipPath(androidPath)
                    val frame = backdrop
                    if (effectiveQuality == GlassQuality.HIGH && Build.VERSION.SDK_INT >= 33 &&
                        canvas.isHardwareAccelerated && api33Shader != null && frame != null
                    ) {
                        api33Shader.draw(
                            canvas = canvas,
                            bitmap = frame.bitmap,
                            rootX = rootPosition.x + frame.rootOffsetPx.x,
                            rootY = rootPosition.y + frame.rootOffsetPx.y,
                            width = width,
                            height = height,
                            rootWidth = frame.rootSizePx.width.toFloat(),
                            rootHeight = frame.rootSizePx.height.toFloat(),
                            cornerRadii = radii,
                            blurPx = blurRadius.toPx(),
                            refraction = refraction,
                            tint = adjustedTint,
                            highlightIntensity = highlightIntensity,
                            tilt = tilt
                        )
                    } else if (frame != null) {
                        val useCpuLow = effectiveQuality == GlassQuality.LOW || !canvas.isHardwareAccelerated
                        val shader = if (useCpuLow) lowShader else mediumShader
                        val bitmap = if (useCpuLow) lowBitmap else mediumBitmap
                        if (shader != null && bitmap != null) {
                            val scaleX = bitmap.width / frame.rootSizePx.width.coerceAtLeast(1).toFloat()
                            val scaleY = bitmap.height / frame.rootSizePx.height.coerceAtLeast(1).toFloat()
                            val backdropX = rootPosition.x + frame.rootOffsetPx.x
                            val backdropY = rootPosition.y + frame.rootOffsetPx.y
                            matrix.setValues(floatArrayOf(
                                scaleX, 0f, backdropX * scaleX,
                                0f, scaleY, backdropY * scaleY,
                                0f, 0f, 1f
                            ))
                            shader.setLocalMatrix(matrix)
                            basePaint.shader = shader
                            val useRenderEffect = Build.VERSION.SDK_INT >= 31 && canvas.isHardwareAccelerated &&
                                effectiveQuality == GlassQuality.MEDIUM && mediumNode != null
                            if (useRenderEffect) {
                                val node = mediumNode!!
                                val recordingCanvas = node.beginRecording(
                                    width.toInt().coerceAtLeast(1), height.toInt().coerceAtLeast(1)
                                )
                                val nodeSave = recordingCanvas.save()
                                recordingCanvas.clipPath(androidPath)
                                recordingCanvas.drawRoundRect(destination, radius, radius, basePaint)
                                recordingCanvas.drawRoundRect(destination, radius, radius, tintPaint)
                                recordingCanvas.restoreToCount(nodeSave)
                                node.endRecording()
                                canvas.drawRenderNode(node)
                            } else {
                                canvas.drawRoundRect(destination, radius, radius, basePaint)
                                canvas.drawRoundRect(destination, radius, radius, tintPaint)
                            }
                        } else {
                            canvas.drawRoundRect(destination, radius, radius, noBackdropPaint)
                        }
                        basePaint.shader = null
                        canvas.drawRoundRect(destination, radius, radius, tintPaint)
                    } else {
                        canvas.drawRoundRect(destination, radius, radius, noBackdropPaint)
                    }
                    canvas.restoreToCount(save)
                }

                // Content remains sharp/readable above the sampled backdrop.
                drawContent()

                drawIntoCanvas { composeCanvas ->
                    val canvas = composeCanvas.nativeCanvas
                    canvas.drawPath(androidPath, borderPaint)
                    if (effectiveQuality != GlassQuality.HIGH || backdrop == null ||
                        Build.VERSION.SDK_INT < 33 || !canvas.isHardwareAccelerated
                    ) {
                        canvas.drawPath(androidPath, highlightPaint)
                    }
                    canvas.drawPath(androidPath, innerPaint)
                }
            }
        }
}

private fun Outline.toComposePath(width: Float, height: Float): Path = when (this) {
    is Outline.Rectangle -> Path().apply { addRect(rect) }
    is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
    is Outline.Generic -> path
}

private fun Outline.cornerRadii(width: Float, height: Float): FloatArray {
    val fallback = min(width, height) / 2f
    val rounded = this as? Outline.Rounded ?: return FloatArray(4) { fallback }
    val rect = rounded.roundRect
    return floatArrayOf(
        rect.topLeftCornerRadius.x,
        rect.topRightCornerRadius.x,
        rect.bottomRightCornerRadius.x,
        rect.bottomLeftCornerRadius.x
    )
}

@SuppressLint("NewApi")
private fun createApi33GlassShader(): Api33GlassShader? =
    if (Build.VERSION.SDK_INT >= 33) runCatching { Api33GlassShader() }.getOrNull() else null
