package com.endiq.turtlelauncher.utils.anim

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color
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
import com.endiq.turtlelauncher.R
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

/** Native View/Canvas overlay; no Compose UI or Compose rendering is involved. */
internal class LiquidGlassOverlay(
    context: Context,
    private val contentRoot: ViewGroup
) : FrameLayout(context) {
    private val originalBackgrounds = WeakHashMap<View, Drawable?>()
    private val clearedBackgrounds = WeakHashMap<View, Drawable>()
    private val panes = WeakHashMap<View, GlassPaneDrawable>()
    private val canvasView = GlassCanvasView(context)
    private var snapshotBitmap: Bitmap? = null
    private var softenedBitmap: Bitmap? = null
    private var lowResolutionBitmap: Bitmap? = null
    private var cachedInputBitmap: Bitmap? = null
    private var cachedFrameVersion = -1
    private var frameVersion = 0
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
        addView(canvasView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
    }

    fun start() {
        paused = false
        if (!running) {
            running = true
            removeCallbacks(captureFrame)
            captureAndPublish()
            postDelayed(captureFrame, CAPTURE_INTERVAL_MS)
        } else {
            // A native View has no Compose paramsKey cache: redraw now so a GPU-toggle change
            // selects the other Drawable path immediately instead of waiting for a stale frame.
            captureAndPublish()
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
        softenedBitmap?.takeUnless { it === snapshotBitmap }?.recycle()
        softenedBitmap = null
        lowResolutionBitmap?.recycle()
        lowResolutionBitmap = null
        panes.clear()
        (parent as? ViewGroup)?.removeView(this)
    }

    private fun captureAndPublish() {
        if (contentRoot.width <= 0 || contentRoot.height <= 0) return
        contentRoot.getLocationInWindow(rootLocation)
        val found = ArrayList<Pair<GlassSurface, GlassPaneDrawable>>(64)
        collectSurfaces(contentRoot, found)
        captureContent()
        val frame = snapshotBitmap?.takeUnless { it.isRecycled }?.let {
            soften(it, FIXED_BLUR_DP * resources.displayMetrics.density, frameVersion)
        }
        canvasView.setFrame(found, frame, contentRoot.width, contentRoot.height)
        frameVersion++
        invalidate()
    }

    private fun collectSurfaces(view: View, output: MutableList<Pair<GlassSurface, GlassPaneDrawable>>) {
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
                val surface = GlassSurface(
                    (viewLocation[0] - rootLocation[0]).toFloat(),
                    (viewLocation[1] - rootLocation[1]).toFloat(),
                    view.width.toFloat(), view.height.toFloat(), radius
                )
                val drawable = panes.getOrPut(view) {
                    GlassPaneDrawable(GlassPaneSpec(FloatArray(4) { radius }))
                }
                drawable.setBounds(
                    surface.left.toInt(), surface.top.toInt(),
                    (surface.left + surface.width).toInt(), (surface.top + surface.height).toInt()
                )
                output += surface to drawable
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
                .mapNotNull { roundedRadius(drawable.getStateDrawable(it)) }.maxOrNull()
            is RippleDrawable -> (0 until drawable.numberOfLayers)
                .mapNotNull { roundedRadius(drawable.getDrawable(it)) }.maxOrNull()
            is InsetDrawable -> roundedRadius(drawable.drawable)
            is LayerDrawable -> (0 until drawable.numberOfLayers)
                .mapNotNull { roundedRadius(drawable.getDrawable(it)) }.maxOrNull()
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
            cachedInputBitmap = null
        }
        val bitmap = snapshotBitmap ?: return
        snapshotCanvas.setBitmap(bitmap)
        snapshotCanvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
        snapshotCanvas.save()
        snapshotCanvas.scale(bitmapWidth / width.toFloat(), bitmapHeight / height.toFloat())
        val oldVisibility = visibility
        visibility = View.INVISIBLE
        try {
            contentRoot.draw(snapshotCanvas)
        } catch (_: RuntimeException) {
            // Video/Surface-backed wallpaper may not be software-capturable; retain last snapshot.
        } finally {
            visibility = oldVisibility
            snapshotCanvas.restore()
            snapshotCanvas.setBitmap(null)
        }
    }

    private fun soften(source: Bitmap, blurRadiusPx: Float, version: Int): Bitmap {
        if (blurRadiusPx < 1f) return source
        if (cachedInputBitmap === source && cachedFrameVersion == version && softenedBitmap?.isRecycled == false) {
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
        val work = AndroidCanvas(small)
        work.drawBitmap(source, null, android.graphics.RectF(0f, 0f, lowWidth.toFloat(), lowHeight.toFloat()),
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        val expanded = softenedBitmap!!
        AndroidCanvas(expanded).drawBitmap(small, null,
            android.graphics.RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()),
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        cachedInputBitmap = source
        cachedFrameVersion = version
        return expanded
    }

    private fun restoreOriginals() {
        originalBackgrounds.entries.toList().forEach { (view, background) ->
            if (view.isAttachedToWindow && view.background === clearedBackgrounds[view]) view.background = background
        }
        originalBackgrounds.clear()
        clearedBackgrounds.clear()
    }

    private inner class GlassCanvasView(context: Context) : View(context) {
        private var panes = emptyList<Pair<GlassSurface, GlassPaneDrawable>>()
        private var wallpaper: Bitmap? = null
        private var viewportWidth = 1
        private var viewportHeight = 1

        fun setFrame(
            panes: List<Pair<GlassSurface, GlassPaneDrawable>>,
            wallpaper: Bitmap?,
            viewportWidth: Int,
            viewportHeight: Int
        ) {
            this.panes = panes
            this.wallpaper = wallpaper
            this.viewportWidth = viewportWidth.coerceAtLeast(1)
            this.viewportHeight = viewportHeight.coerceAtLeast(1)
            panes.forEach { (_, drawable) -> drawable.setBackdrop(wallpaper, this.viewportWidth, this.viewportHeight) }
            invalidate()
        }

        override fun onDraw(canvas: AndroidCanvas) {
            super.onDraw(canvas)
            panes.forEach { (_, drawable) -> drawable.draw(canvas) }
        }
    }

    companion object {
        private const val CAPTURE_INTERVAL_MS = 180L
        private const val MAX_SNAPSHOT_DIMENSION = 900
        private const val MIN_SURFACE_DP = 40f
        private const val MIN_CORNER_DP = 8f
        private const val FIXED_BLUR_DP = 5f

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

/** Locate the owning Activity without assuming the View has an Activity context directly. */
internal fun Context.findLiquidGlassActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
