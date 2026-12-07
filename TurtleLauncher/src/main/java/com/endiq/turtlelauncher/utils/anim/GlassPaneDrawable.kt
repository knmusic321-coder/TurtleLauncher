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
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import com.endiq.turtlelauncher.setting.AllSettings
import kotlin.math.min

/**
 * One pane of liquid glass, drawn by the platform instead of a WebView.
 *
 * The pane is built from four layers, all of them visible on a dark launcher:
 *
 *  * the face - the wallpaper behind the pane, bent at the rim (a band of rings sampled with a
 *    stronger magnification) when a wallpaper can be sampled, or a soft light fill when it
 *    cannot, so the switch always changes the screen even without a picture;
 *  * the gloss - a bright band of light across the top half, the way a thick sheet catches a
 *    window;
 *  * the tint - a wash whose strength is the "Tint" slider, so white labels stay readable over
 *    a bright wallpaper;
 *  * the rim - a bright hairline with a dark line inside it, which is what makes the pane read
 *    as a separate piece of material instead of a colour change.
 *
 * Everything is rendered once into a bitmap: a frame is one blit, which is what lets the
 * travelling sheen ride on top of eleven surfaces.
 *
 * The numbers come from Settings -> Liquid glass -> Advanced parameters; each one drives a
 * different layer, so moving a slider is noticeable the next time the home screen is looked at.
 */
class GlassPaneDrawable(
    private val wallpaper: Bitmap?,
    private val source: RectF?,
    private val radius: Float
) : Drawable() {

    private var pane: Bitmap? = null
    private var paneWidth = 0
    private var paneHeight = 0
    private var alpha = 255
    private var filter: ColorFilter? = null

    private val shader: BitmapShader? =
        wallpaper?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    private val sampled = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val blit = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val edgeLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val matrix = Matrix()
    private val clip = Path()
    private val band = Path()
    private val rect = RectF()
    private val outer = RectF()
    private val inner = RectF()
    private val target = RectF()

    init {
        sampled.shader = shader
    }

    override fun draw(canvas: Canvas) {
        val box = bounds
        val width = box.width()
        val height = box.height()
        if (width <= 0 || height <= 0) return
        if (pane == null || paneWidth != width || paneHeight != height) render(width, height)
        val bitmap = pane ?: return
        blit.alpha = alpha
        blit.colorFilter = filter
        canvas.drawBitmap(bitmap, box.left.toFloat(), box.top.toFloat(), blit)
    }

    private fun render(width: Int, height: Int) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.clipPath(clip)

        val edge = AllSettings.liquidGlassEdgeIntensity.getValue().coerceIn(0f, 0.12f)
        val span = AllSettings.liquidGlassEdgeDistance.getValue().coerceIn(0.02f, 0.5f)
        val lens = 1f + edge * 4f

        val slice = source
        if (shader != null && slice != null) {
            // The face: the wallpaper behind the pane, a little larger than life.
            magnify(width, height, lens, slice)
            canvas.drawRect(rect, sampled)

            // The rim: rings of the same picture, each squeezed harder than the last, so the
            // band between the face and the border bends instead of ending on a hard line.
            val bandWidth = (span * min(width, height)).coerceIn(2f, min(width, height) / 2f)
            val rings = 12
            for (index in 0 until rings) {
                val outside = bandWidth * (1f - (index + 1f) / rings)
                val inside = bandWidth * (1f - index.toFloat() / rings)
                val depth = 1f - index.toFloat() / rings
                band.reset()
                band.fillType = Path.FillType.EVEN_ODD
                outer.set(rect)
                outer.inset(outside, outside)
                inner.set(rect)
                inner.inset(inside, inside)
                band.addRoundRect(outer, (radius - outside).coerceAtLeast(0f),
                    (radius - outside).coerceAtLeast(0f), Path.Direction.CW)
                band.addRoundRect(inner, (radius - inside).coerceAtLeast(0f),
                    (radius - inside).coerceAtLeast(0f), Path.Direction.CW)
                canvas.save()
                canvas.clipPath(band)
                magnify(width, height, lens + edge * 30f * depth * depth, slice)
                canvas.drawRect(rect, sampled)
                canvas.restore()
            }
        } else {
            // Nothing to sample (no wallpaper, a video background): the pane is still a light
            // sheet, so turning the switch on changes the screen everywhere.
            face.shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                intArrayOf(white(0.22f), white(0.05f)), null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, face)
        }

        val rimAmount = AllSettings.liquidGlassRimIntensity.getValue().coerceIn(0f, 0.25f)
        val corner = AllSettings.liquidGlassCornerBoost.getValue().coerceIn(0f, 0.15f)

        // Gloss: the light reflected off the front face, brightest right under the top edge.
        val glossTop = (0.10f + rimAmount * 2.2f).coerceIn(0f, 0.62f)
        gloss.shader = LinearGradient(
            0f, 0f, 0f, height * 0.62f,
            intArrayOf(white(glossTop), white(0f)), null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(rect, gloss)

        // Tint: the wash that keeps the labels readable. Zero leaves the wallpaper clean.
        val tintAmount = AllSettings.liquidGlassTintOpacity.getValue().coerceIn(0f, 1f)
        tint.shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            intArrayOf(black(0.04f + tintAmount * 0.26f), black(0.10f + tintAmount * 0.52f)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(rect, tint)

        // The pane thickens toward its bottom edge and shades what is under it.
        val base = AllSettings.liquidGlassBaseIntensity.getValue().coerceIn(0f, 0.06f)
        val baseSpan = AllSettings.liquidGlassBaseDistance.getValue().coerceIn(0.03f, 0.4f)
        shade.shader = LinearGradient(
            0f, height * (1f - baseSpan), 0f, height.toFloat(),
            intArrayOf(0, black((base * 9f).coerceIn(0f, 0.55f))), null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(rect, shade)

        // The hairline around the edge - the light the pane's thickness catches - and the dark
        // line just inside it, which is what separates the pane from a light picture.
        val bright = (0.32f + rimAmount * 2.6f + corner * 3f).coerceIn(0.1f, 1f)
        val rimDistance = AllSettings.liquidGlassRimDistance.getValue().coerceIn(0f, 2.5f)
        val thickness = (radius * 0.08f).coerceAtLeast(1.4f) * (0.5f + rimDistance * 0.5f)
        rim.strokeWidth = thickness
        rim.shader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(white(bright), white(bright * 0.22f), white(bright * 0.95f)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        val half = thickness / 2f
        outer.set(rect)
        outer.inset(half, half)
        canvas.drawRoundRect(outer, (radius - half).coerceAtLeast(0f),
            (radius - half).coerceAtLeast(0f), rim)

        edgeLine.strokeWidth = (thickness * 0.7f).coerceAtLeast(1f)
        edgeLine.color = black(0.24f)
        val inset = thickness + edgeLine.strokeWidth / 2f
        outer.set(rect)
        outer.inset(inset, inset)
        canvas.drawRoundRect(outer, (radius - inset).coerceAtLeast(0f),
            (radius - inset).coerceAtLeast(0f), edgeLine)

        pane = bitmap
        paneWidth = width
        paneHeight = height
    }

    /**
     * Maps the pane's slice of the wallpaper onto a rectangle [zoom] times the pane, centred on
     * it: drawing that is what makes the sheet of glass look like it has a curved face.
     */
    private fun magnify(width: Int, height: Int, zoom: Float, slice: RectF) {
        val centerX = width / 2f
        val centerY = height / 2f
        target.set(
            centerX - width * zoom / 2f, centerY - height * zoom / 2f,
            centerX + width * zoom / 2f, centerY + height * zoom / 2f
        )
        matrix.setRectToRect(slice, target, Matrix.ScaleToFit.FILL)
        shader?.setLocalMatrix(matrix)
    }

    private fun black(opacity: Float): Int =
        Color.argb((opacity * 255f).toInt().coerceIn(0, 255), 0, 0, 0)

    private fun white(opacity: Float): Int =
        Color.argb((opacity * 255f).toInt().coerceIn(0, 255), 255, 255, 255)

    override fun setAlpha(alpha: Int) {
        this.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        filter = colorFilter
        invalidateSelf()
    }

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
