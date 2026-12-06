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
 * The pane shows the wallpaper that sits behind it - the shrunk copy in [wallpaper], which is
 * already blurred by the time it is stretched over the pane - and bends it the way a thick
 * sheet does: the middle is magnified a little, and a band along the rim is sampled with a
 * stronger magnification, so the picture squeezes at the edge and the rim reads as the pane's
 * thickness. A tint goes over it and a bright gradient rim closes it.
 *
 * All of that is rendered once into a bitmap, because the glass does not move: a frame is one
 * blit, which is what lets the animating sheen ride on top of eleven surfaces.
 *
 * The values come from Settings -> Liquid glass -> Advanced parameters, so the pane is rebuilt
 * from the same numbers the sheet shows.
 */
class GlassPaneDrawable(
    private val wallpaper: Bitmap,
    private val source: RectF,
    private val radius: Float
) : Drawable() {

    private var pane: Bitmap? = null
    private var paneWidth = 0
    private var paneHeight = 0
    private var alpha = 255
    private var filter: ColorFilter? = null

    private val shader = BitmapShader(wallpaper, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val sampled = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        shader = this@GlassPaneDrawable.shader
    }
    private val blit = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val matrix = Matrix()
    private val clip = Path()
    private val band = Path()
    private val rect = RectF()
    private val outer = RectF()
    private val inner = RectF()
    private val target = RectF()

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

        val edge = AllSettings.liquidGlassEdgeIntensity.getValue()
        val span = AllSettings.liquidGlassEdgeDistance.getValue()
        val lens = 1f + edge * 2f

        // The middle of the pane: the wallpaper, a touch larger than life.
        magnify(width, height, lens)
        canvas.drawRect(rect, sampled)

        // The rim: ten rings of the same picture, each squeezed harder than the last, so the
        // band between the face and the border bends instead of ending on a hard line.
        val width2 = (span * min(width, height)).coerceIn(2f, min(width, height) / 2f)
        val rings = 10
        for (index in 0 until rings) {
            val outside = width2 * (1f - (index + 1f) / rings)
            val inside = width2 * (1f - index.toFloat() / rings)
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
            magnify(width, height, lens + edge * 14f * depth * depth)
            canvas.drawRect(rect, sampled)
            canvas.restore()
        }

        // Tint: the wash that keeps white labels readable over a bright picture.
        val opacity = AllSettings.liquidGlassTintOpacity.getValue().coerceIn(0f, 1f)
        val wash = 0.3f + opacity * 0.45f
        tint.shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            intArrayOf(black(wash * 0.85f), black(wash)), Shader.TileMode.CLAMP
        )
        canvas.drawRect(rect, tint)

        // The pane thickens toward its bottom edge and shades what is under it.
        val base = AllSettings.liquidGlassBaseIntensity.getValue()
        val baseSpan = AllSettings.liquidGlassBaseDistance.getValue().coerceIn(0.05f, 1f)
        shade.shader = LinearGradient(
            0f, height * (1f - baseSpan), 0f, height.toFloat(),
            intArrayOf(0, black(base * 4f)), Shader.TileMode.CLAMP
        )
        canvas.drawRect(rect, shade)

        // A hairline around the edge: the light the pane's thickness catches.
        val bright = (0.16f + AllSettings.liquidGlassRimIntensity.getValue() * 1.6f +
            AllSettings.liquidGlassCornerBoost.getValue()).coerceIn(0f, 1f)
        val thickness = (radius * 0.06f).coerceAtLeast(1.5f) *
            (0.6f + AllSettings.liquidGlassRimDistance.getValue() * 0.4f)
        rim.strokeWidth = thickness
        rim.shader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(white(bright), white(bright * 0.28f), white(bright)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        val half = thickness / 2f
        outer.set(rect)
        outer.inset(half, half)
        canvas.drawRoundRect(outer, (radius - half).coerceAtLeast(0f),
            (radius - half).coerceAtLeast(0f), rim)

        pane = bitmap
        paneWidth = width
        paneHeight = height
    }

    /**
     * Maps the pane's slice of the wallpaper onto a rectangle [zoom] times the pane, centred on
     * it: drawing that is what makes the sheet of glass look like it has a curved face.
     */
    private fun magnify(width: Int, height: Int, zoom: Float) {
        val centerX = width / 2f
        val centerY = height / 2f
        target.set(
            centerX - width * zoom / 2f, centerY - height * zoom / 2f,
            centerX + width * zoom / 2f, centerY + height * zoom / 2f
        )
        matrix.setRectToRect(source, target, Matrix.ScaleToFit.FILL)
        shader.setLocalMatrix(matrix)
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

    @Deprecated("Deprecated in the platform since API 29, kept for older hosts")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
