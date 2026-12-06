package com.endiq.turtlelauncher.utils.anim

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.TransitionDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.feature.background.BackgroundManager
import com.endiq.turtlelauncher.feature.background.BackgroundType
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.utils.image.ImageUtils
import java.util.WeakHashMap
import kotlin.math.max

/**
 * Liquid glass: the launcher's cards become panes of glass.
 *
 * With Settings -> Liquid glass on, each surface is drawn by [GlassPaneDrawable]: it samples and
 * blurs the wallpaper behind it, bends it at the rim and tints it. There is no WebView and no
 * page to load - the pane is one cached bitmap, so glass costs about what a picture costs.
 *
 * The switch is read here, on every refresh, instead of while the process starts, so flipping
 * it never closes the launcher: the home screen cross-fades to glass (or back to the plain
 * backgrounds) as soon as it is looked at again. The in-game menu has no wallpaper behind it
 * and keeps [gradient] instead.
 */
object LiquidGlass {
    /** Corner radius in dp for every surface that should turn into glass. */
    private val surfaces: Map<Int, Float> = mapOf(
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

    /** The background each surface had before it turned to glass, so off can come back. */
    private val originals = WeakHashMap<View, Drawable>()
    private val panes = WeakHashMap<View, Pane>()

    /** The wallpaper, shrunk once: every pane samples this same blurry copy. */
    private var soft: Bitmap? = null
    private var softKey: String? = null
    /** Glide hands the wallpaper over a moment after the screen is built: keep asking. */
    private var attempts = 0

    private class Paper(
        val view: ImageView,
        val bitmap: Bitmap,
        val blurred: Bitmap,
        val key: String
    )

    private class Pane(val transition: TransitionDrawable, val key: String, var lit: Boolean)

    /**
     * Applies the current setting to [root] and every glass surface below it. Called after a
     * screen is inflated and again on resume, so surfaces created later are picked up and a
     * switch flipped in Settings shows up as soon as the screen is looked at.
     */
    @JvmStatic
    fun refresh(root: View?) {
        if (root == null) return
        val on = AllSettings.liquidGlass.getValue()
        val paper = if (on) paper(root) else null
        if (on && paper == null) {
            // The wallpaper is still decoding: come back for it instead of staying flat.
            if (attempts++ < 8) root.postDelayed({ if (root.isAttachedToWindow) refresh(root) }, 300L)
        } else {
            attempts = 0
        }
        chase(root, paper)
    }

    /**
     * The in-game menu: the panel itself - a large rounded slab - plus every surface inside it.
     * The launcher root is not a surface, so it only gets [refresh].
     */
    @JvmStatic
    fun panel(root: View?) {
        if (root == null) return
        apply(root, 26f, null)
        chase(root, null)
    }

    private fun chase(view: View, paper: Paper?) {
        surfaces[view.id]?.let { apply(view, it, paper) }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) chase(view.getChildAt(index), paper)
        }
    }

    private fun apply(view: View, radiusDp: Float, paper: Paper?) {
        val on = AllSettings.liquidGlass.getValue()
        val radius = radiusDp * view.resources.displayMetrics.density
        val accent = view.id == R.id.play_button
        val slice = if (on && !accent) paper?.let { source(it, view) } else null
        // One string says everything the pane was drawn from: a new wallpaper, a new size or a
        // moved slider rebuilds it, and nothing else does.
        val key = buildString {
            append(if (on) "on" else "off")
            append(':').append(paper?.key)
            append(':').append(radiusDp)
            append(':').append(slice != null)
            append(':').append(paramsKey())
        }
        val known = panes[view]
        if (known == null || known.key != key) {
            val original = originals.getOrPut(view) {
                view.background ?: ColorDrawable(Color.TRANSPARENT)
            }
            val glass = if (slice != null) {
                GlassPaneDrawable(paper!!.blurred, slice, radius)
            } else {
                gradient(radius, accent)
            }
            val transition = TransitionDrawable(arrayOf(original, glass)).apply {
                isCrossFadeEnabled = true
            }
            view.background = transition
            panes[view] = Pane(transition, key, false)
        }
        LiquidSheen.setEnabled(view, radiusDp, on)
        val pane = panes[view] ?: return
        if (pane.lit == on) return
        pane.lit = on
        if (on) pane.transition.startTransition(260) else pane.transition.reverseTransition(260)
    }

    /** The wallpaper behind the launcher, shrunk; null when there is none to sample. */
    private fun paper(root: View): Paper? {
        val view = backgroundView(root) ?: return null
        if (view.width <= 0 || view.height <= 0 || view.visibility != View.VISIBLE) return null
        // A clip is a TextureView: the panes cannot sample it, so they keep the gradient.
        if (BackgroundManager.hasBackgroundVideo(BackgroundType.MAIN_MENU)) return null
        val bitmap = ImageUtils.getBitmapFromImageView(view) ?: return null
        val blur = AllSettings.liquidGlassBlurRadius.getValue()
        val key = System.identityHashCode(bitmap).toString() + ':' + blur
        var shrunk = soft
        if (shrunk == null || key != softKey) {
            shrunk = blurred(bitmap, blur)
            soft = shrunk
            softKey = key
        }
        return Paper(view, bitmap, shrunk, key)
    }

    /** The wallpaper image sits in the activity layout, above a screen's own view tree. */
    private fun backgroundView(view: View): ImageView? {
        var node: View? = view
        while (node != null) {
            val found = node.findViewById<View>(R.id.background_view)
            if (found is ImageView) return found
            node = node.parent as? View
        }
        return null
    }

    /**
     * The wallpaper, shrunk by the blur radius. The pane stretches this copy when it draws, so
     * the bilinear filter is the blur: one small bitmap, no blur pass per frame.
     */
    private fun blurred(bitmap: Bitmap, radius: Float): Bitmap {
        val factor = 1f + radius.coerceIn(1f, 15f) * 0.3f
        val width = (bitmap.width / factor).toInt().coerceIn(48, bitmap.width)
        val height = (bitmap.height * width / bitmap.width).coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    /** The pane's rectangle in the shrunk wallpaper, following the wallpaper's center-crop. */
    private fun source(paper: Paper, view: View): RectF? {
        val image = paper.bitmap
        val viewWidth = paper.view.width
        val viewHeight = paper.view.height
        val scale = max(viewWidth / image.width.toFloat(), viewHeight / image.height.toFloat())
        if (scale <= 0f || view.width <= 0 || view.height <= 0) return null
        val cropLeft = (viewWidth - image.width * scale) / 2f
        val cropTop = (viewHeight - image.height * scale) / 2f
        val origin = IntArray(2).also { paper.view.getLocationInWindow(it) }
        val spot = IntArray(2).also { view.getLocationInWindow(it) }
        val ratio = paper.blurred.width / image.width.toFloat()
        val left = (spot[0] - origin[0] - cropLeft) / scale * ratio
        val top = (spot[1] - origin[1] - cropTop) / scale * ratio
        return RectF(
            left, top,
            left + view.width / scale * ratio,
            top + view.height / scale * ratio
        )
    }

    /** Everything the pane is drawn from, so a moved slider rebuilds it on the next refresh. */
    private fun paramsKey(): String = listOf(
        AllSettings.liquidGlassEdgeIntensity.getValue(),
        AllSettings.liquidGlassRimIntensity.getValue(),
        AllSettings.liquidGlassBaseIntensity.getValue(),
        AllSettings.liquidGlassEdgeDistance.getValue(),
        AllSettings.liquidGlassRimDistance.getValue(),
        AllSettings.liquidGlassBaseDistance.getValue(),
        AllSettings.liquidGlassCornerBoost.getValue(),
        AllSettings.liquidGlassBlurRadius.getValue(),
        AllSettings.liquidGlassTintOpacity.getValue()
    ).joinToString(",")

    /**
     * The pane where nothing can be sampled - the in-game menu, the Play button: a translucent
     * milky fill with a bright hairline rim. The Play button keeps its accent tone so its dark
     * label stays legible.
     */
    private fun gradient(radius: Float, accent: Boolean): GradientDrawable {
        val top = if (accent) 0xD9EDF7DE.toInt() else 0xA6505850.toInt()
        val bottom = if (accent) 0xC7AED2A3.toInt() else 0x99222921.toInt()
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)
        ).apply {
            cornerRadius = radius
            setStroke(
                (radius * 0.05f).coerceAtLeast(2f).toInt(),
                if (accent) 0x99FFFFFF.toInt() else 0x8CFFFFFF.toInt()
            )
        }
    }
}
