package com.endiq.turtlelauncher.utils.anim

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Switch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min

/** A card's location in the Activity content root, in physical pixels. */
internal data class GlassSurface(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val detectedCornerRadius: Float
)

/** Values exposed by the Liquid Glass settings controls. */
internal data class GlassParameters(
    val blurRadius: Float,
    val refraction: Float,
    val saturation: Float,
    val tintAlpha: Float,
    val rim: Float,
    val cornerRadiusDp: Float
)

/**
 * Compose owns one transparent canvas below the legacy View tree. It paints the glass for every
 * rounded View after the original card fills have been cleared; all text, images, click targets,
 * and page transitions remain the existing Android Views.
 *
 * A reduced-resolution snapshot of the real Activity content is refreshed about 5.5 times/sec.
 * RuntimeShader and Paint are retained by one renderer, not recreated per frame or per card.
 */
internal class LiquidGlassComposeOverlay(
    context: Context,
    private val contentRoot: ViewGroup
) : FrameLayout(context) {
    private val composeView = ComposeView(context)
    private val originalBackgrounds = WeakHashMap<View, Drawable?>()
    private val clearedBackgrounds = WeakHashMap<View, Drawable>()
    private var surfaces by mutableStateOf<List<GlassSurface>>(emptyList())
    private var backdrop by mutableStateOf<Bitmap?>(null)
    private var frameVersion by mutableStateOf(0)
    private var parameters by mutableStateOf(readParameters())
    private var snapshotBitmap: Bitmap? = null
    private var running = false
    private var paused = false

    private val rootLocation = IntArray(2)
    private val viewLocation = IntArray(2)
    private val snapshotCanvas = AndroidCanvas()

    private val captureFrame = object : Runnable {
        override fun run() {
            if (!running || paused || !isAttachedToWindow) return
            captureAndPublish()
            postDelayed(this, CAPTURE_INTERVAL_MS)
        }
    }

    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isFocusable = false
        setBackgroundColor(Color.TRANSPARENT)
        addView(
            composeView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        composeView.setContent {
            LiquidGlassCanvas(surfaces, backdrop, parameters, frameVersion)
        }
    }

    fun start() {
        paused = false
        if (!running) {
            running = true
            removeCallbacks(captureFrame)
            post(captureFrame)
        }
    }

    fun pauseCapture() {
        paused = true
        removeCallbacks(captureFrame)
    }

    fun dispose() {
        running = false
        paused = true
        removeCallbacks(captureFrame)
        restoreOriginals()
        snapshotBitmap?.recycle()
        snapshotBitmap = null
        backdrop = null
        (parent as? ViewGroup)?.removeView(this)
    }

    private fun captureAndPublish() {
        if (contentRoot.width <= 0 || contentRoot.height <= 0) return
        val found = ArrayList<GlassSurface>(64)
        contentRoot.getLocationInWindow(rootLocation)
        collectSurfaces(contentRoot, found)
        surfaces = found
        parameters = readParameters()
        captureContent()
        frameVersion++
        invalidate()
    }

    private fun collectSurfaces(view: View, output: MutableList<GlassSurface>) {
        if (view === this || view.visibility != View.VISIBLE) return
        if (view.id != R.id.background_view && view.id != R.id.background_video &&
            view !is EditText && view !is ProgressBar && view !is SeekBar && view !is Switch) {
            val radius = wantsGlass(view)
            if (radius != null && view.width > 0 && view.height > 0) {
                if (view.background !== clearedBackgrounds[view]) {
                    originalBackgrounds[view] = view.background
                    val transparent = ColorDrawable(Color.TRANSPARENT)
                    clearedBackgrounds[view] = transparent
                    view.background = transparent
                }
                view.getLocationInWindow(viewLocation)
                output += GlassSurface(
                    (viewLocation[0] - rootLocation[0]).toFloat(),
                    (viewLocation[1] - rootLocation[1]).toFloat(),
                    view.width.toFloat(),
                    view.height.toFloat(),
                    radius
                )
            }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) collectSurfaces(view.getChildAt(index), output)
        }
    }

    private fun wantsGlass(view: View): Float? {
        val density = view.resources.displayMetrics.density
        FORCED_SURFACES[view.id]?.let { return it * density }
        if (view.width < MIN_SURFACE_DP * density || view.height < MIN_SURFACE_DP * density) return null
        val original = if (originalBackgrounds.containsKey(view)) originalBackgrounds[view] else view.background
        val radius = roundedRadius(original) ?: roundedViewOutline(view) ?: return null
        return radius.takeIf { it >= MIN_CORNER_DP * density }
    }

    private fun roundedRadius(drawable: Drawable?): Float? {
        if (drawable == null) return null
        val radius = when (drawable) {
            is GradientDrawable -> {
                val uniform = drawable.cornerRadius
                if (uniform > 0f) uniform else drawable.cornerRadii?.maxOrNull()?.takeIf { it > 0f }
            }
            is StateListDrawable -> (0 until drawable.stateCount)
                .mapNotNull { roundedRadius(drawable.getStateDrawable(it)) }
                .maxOrNull()
            is RippleDrawable -> (0 until drawable.numberOfLayers)
                .mapNotNull { roundedRadius(drawable.getDrawable(it)) }
                .maxOrNull()
            is InsetDrawable -> roundedRadius(drawable.drawable)
            is LayerDrawable -> (0 until drawable.numberOfLayers)
                .mapNotNull { roundedRadius(drawable.getDrawable(it)) }
                .maxOrNull()
            else -> null
        }
        if (radius != null) return radius
        return runCatching {
            android.graphics.Outline().also(drawable::getOutline).radius.takeIf { it > 0f }
        }.getOrNull()
    }

    private fun roundedViewOutline(view: View): Float? = runCatching {
        android.graphics.Outline().also { view.outlineProvider.getOutline(view, it) }
            .radius.takeIf { it > 0f }
    }.getOrNull()

    private fun captureContent() {
        val width = contentRoot.width
        val height = contentRoot.height
        val scale = min(1f, MAX_SNAPSHOT_DIMENSION.toFloat() / max(width, height).toFloat())
        val bitmapWidth = (width * scale).toInt().coerceAtLeast(1)
        val bitmapHeight = (height * scale).toInt().coerceAtLeast(1)
        if (snapshotBitmap?.width != bitmapWidth || snapshotBitmap?.height != bitmapHeight) {
            snapshotBitmap?.recycle()
            snapshotBitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
            backdrop = snapshotBitmap
        }
        val bitmap = snapshotBitmap ?: return
        snapshotCanvas.setBitmap(bitmap)
        snapshotCanvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
        snapshotCanvas.save()
        snapshotCanvas.scale(bitmapWidth / width.toFloat(), bitmapHeight / height.toFloat())
        val oldVisibility = visibility
        visibility = View.INVISIBLE
        try {
            // Card backgrounds have been made transparent, so this records the true content
            // behind all glass surfaces without recursively recording the Compose glass itself.
            contentRoot.draw(snapshotCanvas)
        } catch (_: RuntimeException) {
            // A SurfaceView/TextureView may not be software-capturable; keep the last good frame.
        } finally {
            visibility = oldVisibility
            snapshotCanvas.restore()
            snapshotCanvas.setBitmap(null)
        }
    }

    private fun restoreOriginals() {
        originalBackgrounds.entries.toList().forEach { (view, background) ->
            if (view.isAttachedToWindow && view.background === clearedBackgrounds[view]) {
                view.background = background
            }
        }
        originalBackgrounds.clear()
        clearedBackgrounds.clear()
    }

    private fun readParameters() = GlassParameters(
        blurRadius = AllSettings.liquidGlassBlur.getValue().coerceIn(0, 100) * 0.18f,
        refraction = AllSettings.liquidGlassRefraction.getValue().coerceIn(0, 120).toFloat(),
        saturation = AllSettings.liquidGlassSaturation.getValue().coerceIn(100, 300) / 100f,
        tintAlpha = AllSettings.liquidGlassTint.getValue().coerceIn(0, 50) / 100f,
        rim = AllSettings.liquidGlassRim.getValue().coerceIn(0, 100) / 100f,
        cornerRadiusDp = AllSettings.liquidGlassCornerRadius.getValue().coerceIn(0, 120).toFloat()
    )

    companion object {
        private const val CAPTURE_INTERVAL_MS = 180L
        private const val MAX_SNAPSHOT_DIMENSION = 900
        private const val MIN_SURFACE_DP = 40f
        private const val MIN_CORNER_DP = 8f

        private val FORCED_SURFACES = mapOf(
            R.id.home_top_bar to 32f,
            R.id.play_layout to 24f,
            R.id.play_button to 27f,
            R.id.version to 14f,
            R.id.manager_profile_button to 14f,
            R.id.custom_control_button to 14f,
            R.id.install_jar_button to 14f,
            R.id.friends_button to 14f,
            R.id.modpack_import_button to 14f,
            R.id.quick_actions_rail to 27f,
            R.id.menu_island to 22f
        )
    }
}

@Composable
private fun LiquidGlassCanvas(
    surfaces: List<GlassSurface>,
    backdrop: Bitmap?,
    parameters: GlassParameters,
    frameVersion: Int
) {
    val runtimeRenderer = androidx.compose.runtime.remember {
        if (Build.VERSION.SDK_INT >= 33) runCatching { Api33LiquidGlassRenderer() }.getOrNull() else null
    }
    val fallbackRenderer = androidx.compose.runtime.remember { FallbackLiquidGlassRenderer() }
    val density = LocalDensity.current.density

    Canvas(Modifier.fillMaxSize()) {
        drawIntoCanvas { composeCanvas ->
            val canvas = composeCanvas.nativeCanvas
            val image = backdrop?.takeUnless { it.isRecycled }
            val renderer = runtimeRenderer
            if (renderer != null && image != null) {
                renderer.draw(canvas, size.width, size.height, image, surfaces, parameters, density)
            } else {
                fallbackRenderer.draw(
                    canvas, size.width, size.height, image, surfaces, parameters, density, frameVersion
                )
            }
        }
    }
}

/** API 26-32 fallback: softened live screenshot crop with frost tint and rim; no edge refraction. */
private class FallbackLiquidGlassRenderer {
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(58, 17, 23, 28) }
    private val frostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(24, 238, 243, 247) }
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 25, 33, 39) }
    private val blurScalePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val blurExpandPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val blurScaleCanvas = AndroidCanvas()
    private val blurExpandCanvas = AndroidCanvas()
    private var lowResolutionBitmap: Bitmap? = null
    private var softenedBitmap: Bitmap? = null
    private var cachedInputBitmap: Bitmap? = null
    private var cachedFrameVersion = -1
    private var cachedBlurRadiusPx = -1f
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = Color.argb(88, 255, 255, 255)
    }
    private val path = Path()
    private val rect = RectF()
    private val source = Rect()
    private val inset = RectF()

    fun draw(
        canvas: AndroidCanvas,
        canvasWidth: Float,
        canvasHeight: Float,
        bitmap: Bitmap?,
        surfaces: List<GlassSurface>,
        parameters: GlassParameters,
        density: Float,
        frameVersion: Int
    ) {
        if (bitmap == null || canvasWidth <= 0f || canvasHeight <= 0f) {
            surfaces.forEach { surface ->
                val radius = radiusFor(surface, parameters, density)
                rect.set(surface.left, surface.top, surface.left + surface.width, surface.top + surface.height)
                canvas.drawRoundRect(rect, radius, radius, fallbackPaint)
                drawRim(canvas, rect, radius)
            }
            return
        }
        val backdropImage = softenedBackdrop(bitmap, parameters.blurRadius * density, frameVersion)
        val scaleX = backdropImage.width / canvasWidth
        val scaleY = backdropImage.height / canvasHeight
        surfaces.forEach { surface ->
            val radius = radiusFor(surface, parameters, density)
            rect.set(surface.left, surface.top, surface.left + surface.width, surface.top + surface.height)
            source.set(
                (rect.left * scaleX).toInt().coerceIn(0, backdropImage.width - 1),
                (rect.top * scaleY).toInt().coerceIn(0, backdropImage.height - 1),
                (rect.right * scaleX).toInt().coerceIn(1, backdropImage.width),
                (rect.bottom * scaleY).toInt().coerceIn(1, backdropImage.height)
            )
            path.reset()
            path.addRoundRect(rect, radius, radius, Path.Direction.CW)
            val save = canvas.save()
            canvas.clipPath(path)
            canvas.drawBitmap(backdropImage, source, rect, imagePaint)
            canvas.drawRoundRect(rect, radius, radius, shadePaint)
            canvas.drawRoundRect(rect, radius, radius, frostPaint)
            canvas.restoreToCount(save)
            drawRim(canvas, rect, radius)
        }
    }

    private fun softenedBackdrop(source: Bitmap, blurRadiusPx: Float, frameVersion: Int): Bitmap {
        if (blurRadiusPx < 1f) return source
        if (cachedInputBitmap === source && cachedFrameVersion == frameVersion &&
            cachedBlurRadiusPx == blurRadiusPx && softenedBitmap?.isRecycled == false) {
            return softenedBitmap!!
        }

        val divisor = (blurRadiusPx / 3f).coerceIn(1f, 12f)
        val lowWidth = (source.width / divisor).toInt().coerceAtLeast(1)
        val lowHeight = (source.height / divisor).toInt().coerceAtLeast(1)
        if (lowResolutionBitmap?.width != lowWidth || lowResolutionBitmap?.height != lowHeight ||
            lowResolutionBitmap?.isRecycled != false) {
            lowResolutionBitmap?.takeUnless { it.isRecycled }?.recycle()
            lowResolutionBitmap = Bitmap.createBitmap(lowWidth, lowHeight, Bitmap.Config.ARGB_8888)
        }
        if (softenedBitmap?.width != source.width || softenedBitmap?.height != source.height ||
            softenedBitmap?.isRecycled != false) {
            softenedBitmap?.takeUnless { it.isRecycled }?.recycle()
            softenedBitmap = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        }

        val small = lowResolutionBitmap!!
        blurScaleCanvas.setBitmap(small)
        blurScaleCanvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
        blurScaleCanvas.drawBitmap(
            source,
            null,
            RectF(0f, 0f, lowWidth.toFloat(), lowHeight.toFloat()),
            blurScalePaint
        )
        blurScaleCanvas.setBitmap(null)

        val expanded = softenedBitmap!!
        blurExpandCanvas.setBitmap(expanded)
        blurExpandCanvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
        blurExpandCanvas.drawBitmap(
            small,
            null,
            RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()),
            blurExpandPaint
        )
        blurExpandCanvas.setBitmap(null)

        cachedInputBitmap = source
        cachedFrameVersion = frameVersion
        cachedBlurRadiusPx = blurRadiusPx
        return expanded
    }

    private fun drawRim(canvas: AndroidCanvas, rect: RectF, radius: Float) {
        inset.set(rect)
        inset.inset(0.5f, 0.5f)
        canvas.drawRoundRect(inset, (radius - 0.5f).coerceAtLeast(0f), (radius - 0.5f).coerceAtLeast(0f), rimPaint)
    }

    private fun radiusFor(surface: GlassSurface, parameters: GlassParameters, density: Float): Float =
        min(surface.detectedCornerRadius, parameters.cornerRadiusDp * density)
            .coerceIn(0f, min(surface.width, surface.height) / 2f)
}

/** Locate the owning Activity without assuming the View has an Activity context directly. */
internal fun Context.findLiquidGlassActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
