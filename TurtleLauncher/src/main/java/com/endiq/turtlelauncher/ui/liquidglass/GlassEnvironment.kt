package com.endiq.turtlelauncher.ui.liquidglass

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Presets are deliberately few; AUTO is a manager mode, not a rendering quality. */
enum class GlassQuality { HIGH, MEDIUM, LOW }
enum class GlassQualityMode { RECOMMENDED, AUTO, HIGH, MEDIUM, LOW }

data class GlassTilt(val pitchRadians: Float = 0f, val rollRadians: Float = 0f)

/** One shared backdrop frame, measured in root-local Compose pixels. */
data class GlassBackdropSnapshot(
    val bitmap: Bitmap,
    val lowQualityBitmap: Bitmap? = null,
    val rootSizePx: IntSize,
    val frameId: Long,
    val reducedTransparency: Boolean = false,
    /** Origin of the Compose host within the captured source view, in source-view pixels. */
    val rootOffsetPx: IntOffset = IntOffset.Zero
) {
    val scaleX: Float get() = bitmap.width / rootSizePx.width.coerceAtLeast(1).toFloat()
    val scaleY: Float get() = bitmap.height / rootSizePx.height.coerceAtLeast(1).toFloat()
}

val LocalGlassQuality = staticCompositionLocalOf { GlassQuality.LOW }
val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdropSnapshot?> { null }
val LocalGlassTilt = staticCompositionLocalOf { GlassTilt() }
val LocalReduceTransparency = staticCompositionLocalOf { false }

/**
 * Provides the same backdrop/quality/tilt to a subtree instead of capturing or blurring each card.
 * A future View screen can host this composable with ComposeView without replacing its adapters.
 */
@Composable
fun LiquidGlassEnvironment(
    manager: GlassPerformanceManager,
    backdrop: GlassBackdropSnapshot?,
    reduceTransparency: Boolean = backdrop?.reducedTransparency ?: false,
    content: @Composable () -> Unit
) {
    val quality by manager.quality.collectAsState()
    val tilt by manager.tilt.collectAsState()
    CompositionLocalProvider(
        LocalGlassQuality provides quality,
        LocalGlassBackdrop provides backdrop,
        LocalGlassTilt provides tilt,
        LocalReduceTransparency provides reduceTransparency,
        content = content
    )
}

/**
 * Builds a cached low-quality fallback frame off the UI thread. The caller should retain it with
 * the source frameId and regenerate only when the wallpaper/backdrop changes.
 */
suspend fun createPreblurredGlassBitmap(
    source: ImageBitmap,
    downsampleScale: Float = 0.18f
): ImageBitmap = withContext(Dispatchers.Default) {
    val original = source.asAndroidBitmap()
    require(!original.isRecycled && original.width > 0 && original.height > 0) { "Backdrop bitmap is empty or recycled" }
    val ownsInputCopy = original.config == Bitmap.Config.HARDWARE
    val input = (if (ownsInputCopy) original.copy(Bitmap.Config.ARGB_8888, false) else original)
        ?: error("Could not copy hardware backdrop into a software bitmap")
    val scale = downsampleScale.coerceIn(0.05f, 0.5f)
    val smallWidth = (input.width * scale).toInt().coerceAtLeast(1)
    val smallHeight = (input.height * scale).toInt().coerceAtLeast(1)
    val small = Bitmap.createBitmap(smallWidth, smallHeight, Bitmap.Config.ARGB_8888)
    val filtered = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    Canvas(small).drawBitmap(input, null, RectF(0f, 0f, smallWidth.toFloat(), smallHeight.toFloat()), filtered)
    val expanded = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
    val expandedCanvas = Canvas(expanded)
    expandedCanvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
    // Use the low-resolution image, enlarged once, as the cached blur approximation.
    expandedCanvas.drawBitmap(small, null,
        RectF(0f, 0f, input.width.toFloat(), input.height.toFloat()), filtered)
    small.recycle()
    if (ownsInputCopy) input.recycle()
    expanded.asImageBitmap()
}
