package com.endiq.turtlelauncher.utils.anim

import android.graphics.Bitmap
import android.graphics.Color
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
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.feature.background.BackgroundManager
import com.endiq.turtlelauncher.feature.background.BackgroundType
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.utils.image.ImageUtils
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * Liquid glass: the launcher's cards become panes of glass.
 *
 * With Settings -> Liquid glass on, each surface is drawn by [GlassPaneDrawable]: it samples the
 * wallpaper behind it, bends it under the rim (real SDF refraction - the model from
 * QWEA0/Liquid-Glass-Android), disperses the edge into a faint spectral fringe and lights the
 * bevel. There is no WebView and no page to load - the pane is one cached bitmap.
 *
 * Which surfaces turn to glass: the ids named in [surfaces] plus every card the screen happens
 * to be built from - anything with a rounded background and enough size. That is what makes the
 * glass cover the whole interface instead of a handful of islands: the home screen, the settings
 * hub, the in-game menu and the dialogs are all made of the same rounded cards.
 *
 * The switch is read here, on every refresh, instead of while the process starts, so flipping
 * it never closes the launcher: the screen cross-fades to glass (or back to the plain
 * backgrounds) as soon as it is looked at again.
 */
object LiquidGlass {
    /** Corner radius in dp for the surfaces that are glass even when their card is flat. */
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

    /** The smallest card that can carry a pane without turning into a smear. */
    private const val MIN_WIDTH_DP = 56f
    private const val MIN_HEIGHT_DP = 26f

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

    private class Pane(val transition: TransitionDrawable, val key: String)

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
            // The wallpaper is still decoding (Glide hands it over a moment later): come back
            // for it instead of staying light-empty.
            if (attempts++ < 12) {
                root.postDelayed({ if (root.isAttachedToWindow) refresh(root) }, 250L)
            }
        } else {
            attempts = 0
        }
        chase(root, paper)
    }

    /**
     * The in-game menu: the panel itself plus every card inside it. The panel has no launcher
     * wallpaper behind it, so its panes are drawn from the light face but keep the refraction,
     * gloss and rim of the wallpaper panes.
     */
    @JvmStatic
    fun panel(root: View?) {
        if (root == null) return
        apply(root, 26f, null)
        chase(root, null)
    }

    private fun chase(view: View, paper: Paper?) {
        want(view)?.let { apply(view, it, paper) }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) chase(view.getChildAt(index), paper)
        }
    }

    /** The radius in dp this view should be glass at, or null when it stays a normal card. */
    private fun want(view: View): Float? {
        if (view.id == R.id.background_view) return null
        if (view.visibility != View.VISIBLE) return null
        if (view is EditText || view is ProgressBar) return null
        if (view.javaClass.simpleName.contains("Switch")) return null
        val density = view.resources.displayMetrics.density
        surfaces[view.id]?.let { return it }
        if (view.width < MIN_WIDTH_DP * density || view.height < MIN_HEIGHT_DP * density) return null
        // A card already wearing a pane keeps it: its original background is what we measure.
        val background = originals[view] ?: view.background
        val radius = cornerOf(background) ?: return null
        if (radius < 8f * density) return null
        return radius / density
    }

    /** The corner radius hiding inside a card background, whatever wrapper it is packed in. */
    private fun cornerOf(drawable: Drawable?): Float? = when (drawable) {
        null -> null
        is GradientDrawable -> drawable.cornerRadius.takeIf { it > 0f }
        is RippleDrawable -> cornerOf(drawable.getDrawable(0))
        is StateListDrawable -> cornerOf(drawable.current)
        is TransitionDrawable -> cornerOf(drawable.getDrawable(0))
        is InsetDrawable -> cornerOf(drawable.drawable)
        is LayerDrawable -> (0 until drawable.numberOfLayers)
            .mapNotNull { cornerOf(drawable.getDrawable(it)) }
            .maxOrNull()
        else -> null
    }

    private fun apply(view: View, radiusDp: Float, paper: Paper?) {
        if (!AllSettings.liquidGlass.getValue()) {
            if (surfaces.containsKey(view.id)) LiquidSheen.setEnabled(view, radiusDp, false)
            // Back to the background the surface had before it turned to glass. The settings
            // sheet and the launcher share one process, so this is the switch being felt, not
            // a restart.
            fadeOut(view)
            return
        }
        val radius = radiusDp * view.resources.displayMetrics.density
        val accent = view.id == R.id.play_button
        val slice = if (accent) null else paper?.let { source(it, view) }
        // One string says everything the pane was drawn from: a new wallpaper, a new size, a
        // moved slider or a rotated screen rebuilds it, and nothing else does.
        val key = buildString {
            append(paper?.key)
            append(':').append(radiusDp)
            append(':').append(view.width).append('x').append(view.height)
            append(':').append(paramsKey())
        }
        val known = panes[view]
        if (known == null || known.key != key) {
            val original = originals.getOrPut(view) {
                view.background ?: ColorDrawable(Color.TRANSPARENT)
            }
            // Everything except the Play button samples the wallpaper; the Play button keeps its
            // accent tint so its dark label stays readable, with the same gloss and rim.
            val glass: Drawable = if (accent) {
                gradient(radius, true)
            } else {
                val side = min(view.width, view.height).toFloat()
                GlassPaneDrawable(
                    paper?.blurred,
                    slice,
                    GlassPaneDrawable.spec(side, radius, light = light(paper?.blurred, slice))
                )
            }
            val from: Drawable = known?.transition ?: original
            val fade = TransitionDrawable(arrayOf<Drawable>(from, glass)).apply {
                isCrossFadeEnabled = true
            }
            view.background = fade
            panes[view] = Pane(fade, key)
            fade.startTransition(260)
        }
        // Only the eleven named surfaces get the travelling sheen: one animator each, and the
        // list rows are far too many for that.
        if (surfaces.containsKey(view.id)) LiquidSheen.setEnabled(view, radiusDp, true)
    }

    /** Cross-fades one surface from the glass back to the background it had before. */
    private fun fadeOut(view: View) {
        val pane = panes.remove(view) ?: return
        val original = originals[view] ?: return
        val fade = TransitionDrawable(arrayOf<Drawable>(pane.transition, original)).apply {
            isCrossFadeEnabled = true
        }
        view.background = fade
        fade.startTransition(260)
    }

    /** The wallpaper behind the launcher, shrunk; null when there is none to sample. */
    private fun paper(root: View): Paper? {
        val view = backgroundView(root) ?: return null
        if (view.width <= 0 || view.height <= 0 || view.visibility != View.VISIBLE) return null
        // A clip is a TextureView: the panes cannot sample it, so they keep the light face.
        if (BackgroundManager.hasBackgroundVideo(BackgroundType.MAIN_MENU)) return null
        val bitmap = ImageUtils.getBitmapFromImageView(view) ?: return null
        // A cross-fade can hand over a placeholder for a moment: sample nothing until the real
        // wallpaper is in place and let the retries above pick it up.
        if (bitmap.width < 32 || bitmap.height < 32) return null
        val blur = AllSettings.liquidGlassBlurRadius.getValue()
        val key = System.identityHashCode(bitmap).toString() + ':' + blur
        val shrunk = soft?.takeIf { key == softKey }
            ?: blurred(bitmap, blur).also { soft = it; softKey = key }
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
     * the bilinear filter is the blur: one small bitmap, no blur pass per frame. The multiplier
     * is tuned so the default radius (7) reads as a ~20 px blur - the iOS 26 / visionOS band -
     * and the slider's top end (15) goes past 30 px for a fully frosted look.
     */
    private fun blurred(bitmap: Bitmap, radius: Float): Bitmap {
        val factor = 1f + radius.coerceIn(1f, 15f) * 0.9f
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
        AllSettings.liquidGlassTintOpacity.getValue(),
        AllSettings.liquidGlassFalloff.getValue(),
        AllSettings.liquidGlassDispersion.getValue(),
        AllSettings.liquidGlassGloss.getValue(),
        AllSettings.liquidGlassSpecular.getValue(),
        AllSettings.liquidGlassReflection.getValue(),
        AllSettings.liquidGlassReduceTransparency.getValue()
    ).joinToString(",")

    /**
     * Average light of the picture a pane covers (a 3x3 sample of the same blurred wallpaper it
     * refracts). The rim and the sheen take this colour, so a warm backdrop warms the glass and
     * a dark one keeps its reflections quiet - the pane is lit by the room it hangs in.
     */
    private fun light(picture: Bitmap?, slice: RectF?, fallback: Int = 0xE9EDF2.toInt()): Int {
        if (picture == null || picture.isRecycled || picture.width < 1 || picture.height < 1) {
            return fallback
        }
        val box = slice ?: RectF(0f, 0f, picture.width.toFloat(), picture.height.toFloat())
        var red = 0
        var green = 0
        var blue = 0
        var taken = 0
        for (row in 0 until 3) {
            for (column in 0 until 3) {
                val x = (box.left + box.width() * (column + 0.5f) / 3f)
                    .toInt().coerceIn(0, picture.width - 1)
                val y = (box.top + box.height() * (row + 0.5f) / 3f)
                    .toInt().coerceIn(0, picture.height - 1)
                val pixel = runCatching { picture.getPixel(x, y) }.getOrNull() ?: continue
                red += (pixel shr 16) and 0xFF
                green += (pixel shr 8) and 0xFF
                blue += pixel and 0xFF
                taken++
            }
        }
        if (taken == 0) return fallback
        return Color.rgb(red / taken, green / taken, blue / taken)
    }

    /**
     * The Play button's pane: it is the one surface that keeps its accent tone, so the dark label
     * on it stays legible, with a translucent top half and a bright hairline rim like the rest.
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
