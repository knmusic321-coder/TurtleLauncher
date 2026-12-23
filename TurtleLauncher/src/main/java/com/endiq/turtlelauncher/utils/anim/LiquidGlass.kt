package com.endiq.turtlelauncher.utils.anim

import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.TransitionDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Switch
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.utils.image.ImageUtils
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.max

/** Applies the same simple frosted-glass surface to every rounded launcher card. */
object LiquidGlass {
    private val forcedSurfaces = mapOf(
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

    private const val MIN_WIDTH_DP = 40f
    private const val MIN_HEIGHT_DP = 20f
    private const val RETRY_DELAY_MS = 250L
    private const val LAYOUT_REFRESH_DELAY_MS = 180L

    private data class Paper(
        val backgroundView: View,
        val bitmap: Bitmap,
        val frosted: Bitmap,
        val key: String
    )

    private data class Applied(val drawable: Drawable, val key: String)

    private val originals = WeakHashMap<View, Drawable>()
    private val applied = WeakHashMap<View, Applied>()
    private val watchedRoots = WeakHashMap<View, ViewTreeObserver.OnGlobalLayoutListener>()
    private val refreshPending = WeakHashMap<View, Boolean>()
    private val retryCounts = WeakHashMap<View, Int>()

    private var cachedBackdrop: Bitmap? = null
    private var cachedBackdropKey: String? = null

    /** Called by activity and fragment lifecycle hooks; layout changes pick up recycled/new rows. */
    @JvmStatic
    fun refresh(root: View?) {
        if (root == null) return
        watchForNewCards(root)
        if (!AllSettings.liquidGlass.getValue()) {
            restoreTree(root)
            return
        }

        val paper = paper(root)
        if (paper == null) {
            retryCounts[root] = (retryCounts[root] ?: 0) + 1
            if ((retryCounts[root] ?: 0) <= 6 && root.isAttachedToWindow) {
                root.postDelayed({ if (root.isAttachedToWindow) refresh(root) }, RETRY_DELAY_MS)
            }
        } else {
            retryCounts.remove(root)
        }
        applyTree(root, paper)
    }

    /** Frosts the in-game overlay too; when the game surface cannot be sampled, use a matte pane. */
    @JvmStatic
    fun panel(root: View?) {
        if (root == null) return
        watchForNewCards(root)
        if (AllSettings.liquidGlass.getValue()) {
            applyTree(root, null, forceRootRadius = 26f)
        } else {
            restoreTree(root)
        }
    }

    private fun watchForNewCards(root: View) {
        if (watchedRoots.containsKey(root)) return
        val rootReference = WeakReference(root)
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            rootReference.get()?.let(::scheduleRefresh)
        }
        watchedRoots[root] = listener
        root.viewTreeObserver.addOnGlobalLayoutListener(listener)
    }

    private fun scheduleRefresh(root: View) {
        if (refreshPending[root] == true) return
        refreshPending[root] = true
        root.postDelayed({
            refreshPending.remove(root)
            if (root.isAttachedToWindow) refresh(root)
        }, LAYOUT_REFRESH_DELAY_MS)
    }

    private fun applyTree(view: View, paper: Paper?, forceRootRadius: Float? = null) {
        val radius = forceRootRadius ?: wantsGlass(view)
        if (radius != null) apply(view, radius, paper) else restore(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) applyTree(view.getChildAt(index), paper)
        }
    }

    private fun restoreTree(view: View) {
        restore(view)
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) restoreTree(view.getChildAt(index))
        }
    }

    /** Any sizeable rounded surface is treated as a card, not just a hand-picked set of ids. */
    private fun wantsGlass(view: View): Float? {
        if (view.id == R.id.background_view || view.id == R.id.background_video) return null
        if (view.visibility != View.VISIBLE || view is EditText || view is ProgressBar || view is SeekBar || view is Switch) return null
        val density = view.resources.displayMetrics.density
        forcedSurfaces[view.id]?.let { return it }
        if (view.width < MIN_WIDTH_DP * density || view.height < MIN_HEIGHT_DP * density) return null
        val original = originals[view] ?: view.background
        val radius = roundedRadius(original) ?: roundedViewOutline(view) ?: return null
        return radius.takeIf { it >= 8f * density }?.div(density)
    }

    /** Read every drawable state, not just the currently selected state of a selector. */
    private fun roundedRadius(drawable: Drawable?): Float? {
        if (drawable == null) return null
        val direct = when (drawable) {
            is GradientDrawable -> {
                val uniform = drawable.cornerRadius
                if (uniform > 0f) uniform else drawable.cornerRadii?.maxOrNull()?.takeIf { it > 0f }
            }
            is RippleDrawable -> (0 until drawable.numberOfLayers)
                .mapNotNull { roundedRadius(drawable.getDrawable(it)) }
                .maxOrNull()
            is StateListDrawable -> (0 until drawable.stateCount)
                .mapNotNull { roundedRadius(drawable.getStateDrawable(it)) }
                .maxOrNull()
            is InsetDrawable -> roundedRadius(drawable.drawable)
            is LayerDrawable -> (0 until drawable.numberOfLayers)
                .mapNotNull { roundedRadius(drawable.getDrawable(it)) }
                .maxOrNull()
            else -> null
        }
        if (direct != null) return direct
        return runCatching {
            val outline = Outline()
            drawable.getOutline(outline)
            outline.radius.takeIf { it > 0f }
        }.getOrNull()
    }

    /** Some Material/custom cards expose their rounded shape through the View outline only. */
    private fun roundedViewOutline(view: View): Float? = runCatching {
        val outline = Outline()
        view.outlineProvider.getOutline(view, outline)
        outline.radius.takeIf { it > 0f }
    }.getOrNull()

    private fun apply(view: View, radiusDp: Float, paper: Paper?) {
        val radiusPx = radiusDp * view.resources.displayMetrics.density
        val source = paper?.let { sourceRect(it, view) }
        val key = buildString {
            append(paper?.key ?: "matte")
            append(':').append(radiusDp)
            append(':').append(view.width).append('x').append(view.height)
        }
        if (applied[view]?.key == key) return

        val original = originals.getOrPut(view) {
            view.background?.mutate() ?: ColorDrawable(android.graphics.Color.TRANSPARENT)
        }
        val glass = FrostedGlassDrawable(
            view.context,
            paper?.frosted,
            source,
            radiusPx
        )
        val transition = TransitionDrawable(arrayOf(original, glass)).apply {
            isCrossFadeEnabled = true
        }
        view.background = transition
        applied[view] = Applied(transition, key)
        transition.startTransition(150)
    }

    private fun restore(view: View) {
        val old = applied.remove(view) ?: return
        originals[view]?.let { original ->
            val fade = TransitionDrawable(arrayOf(old.drawable, original)).apply {
                isCrossFadeEnabled = true
            }
            view.background = fade
            fade.startTransition(140)
        }
    }

    /** Capture the launcher wallpaper once, then create a shared low-resolution frosted copy. */
    private fun paper(root: View): Paper? {
        val image = findImageBackground(root) ?: return null
        if (image.width <= 0 || image.height <= 0 || image.visibility != View.VISIBLE) return null
        val bitmap = ImageUtils.getBitmapFromImageView(image) ?: return null
        if (bitmap.width < 16 || bitmap.height < 16) return null

        val intensity = AllSettings.liquidGlassBlur.getValue().coerceIn(0, 100)
        val sourceKey = System.identityHashCode(image.drawable).toString() + ":" +
            "${image.width}x${image.height}:$intensity"
        val frosted = cachedBackdrop?.takeIf { sourceKey == cachedBackdropKey }
            ?: downsampleForBlur(bitmap, intensity).also {
                cachedBackdrop = it
                cachedBackdropKey = sourceKey
            }
        return Paper(image, bitmap, frosted, sourceKey)
    }

    private fun findImageBackground(view: View): android.widget.ImageView? {
        var node: View? = view
        while (node != null) {
            val background = node.findViewById<View>(R.id.background_view)
            if (background is android.widget.ImageView) return background
            node = node.parent as? View
        }
        return null
    }

    /** Pyramid-style down/up-sampling provides a real frosted blur without an expensive per-card pass. */
    private fun downsampleForBlur(bitmap: Bitmap, intensity: Int): Bitmap {
        if (intensity <= 0) return bitmap
        val factor = 1f + intensity / 100f * 15f
        val width = (bitmap.width / factor).toInt().coerceIn(1, bitmap.width)
        val height = (bitmap.height / factor).toInt().coerceIn(1, bitmap.height)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    /** Map a card's window position to the matching rectangle in the downsampled wallpaper. */
    private fun sourceRect(paper: Paper, view: View): RectF? {
        val image = paper.backgroundView
        val viewWidth = image.width
        val viewHeight = image.height
        if (viewWidth <= 0 || viewHeight <= 0 || view.width <= 0 || view.height <= 0) return null
        val scale = max(viewWidth / paper.bitmap.width.toFloat(), viewHeight / paper.bitmap.height.toFloat())
        if (scale <= 0f) return null
        val cropLeft = (viewWidth - paper.bitmap.width * scale) / 2f
        val cropTop = (viewHeight - paper.bitmap.height * scale) / 2f
        val origin = IntArray(2).also { image.getLocationInWindow(it) }
        val spot = IntArray(2).also { view.getLocationInWindow(it) }
        val ratio = paper.frosted.width / paper.bitmap.width.toFloat()
        val left = (spot[0] - origin[0] - cropLeft) / scale * ratio
        val top = (spot[1] - origin[1] - cropTop) / scale * ratio
        return RectF(left, top, left + view.width / scale * ratio, top + view.height / scale * ratio)
    }
}
