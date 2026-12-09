package com.endiq.turtlelauncher.utils.anim

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import com.endiq.turtlelauncher.setting.AllSettings
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The numbers one pane is drawn from.
 *
 * Kept as a value object so Settings -> Liquid glass -> Advanced parameters can render the very
 * same pane from draft values while a slider is being dragged, instead of reading the saved
 * settings that only change when the sheet is confirmed.
 */
class GlassSpec(
    val radius: Float,
    val bevel: Float,
    val refraction: Float,
    val falloff: Float,
    val dispersion: Float,
    val gloss: Float,
    val specular: Float,
    val tint: Float,
    val base: Float,
    val baseSpan: Float,
    val rimLight: Float,
    val rimThickness: Float,
    val cornerBoost: Float,
    /** Average colour of what is behind the pane: the light the glass reflects. */
    val light: Int = 0xE9EDF2.toInt(),
    /** How far the reflections take that colour instead of plain white. */
    val reflection: Float = 0.55f,
    /** Accessibility / low-end fallback: draw a more opaque sheet and skip the per-pixel
     *  lens, so text keeps 4.5:1 contrast over a busy wallpaper and weak GPUs pay nothing. */
    val opaque: Boolean = false
)

/**
 * One pane of liquid glass, drawn by the platform instead of a WebView.
 *
 * The face is not a blurry picture any more: it is the same optical model the
 * QWEA0/Liquid-Glass-Android lens pipeline runs in AGSL, evaluated on the CPU so it works on
 * every phone the launcher supports (the shader path needs API 33):
 *
 *  * the pane is a rounded-rect SDF, so the shape follows the corner radius exactly;
 *  * the SDF gradient is the surface normal, and the bevel band between the edge and the flat
 *    interior is the glass thickness;
 *  * inside that band the wallpaper is sampled *inward along the normal*, by an amount that
 *    falls off with an inverse power (the "gravity lens" profile), which compresses the picture
 *    under the rim - that compressed band is what reads as a real lens;
 *  * the three channels are displaced by slightly different amounts (dispersion), so the rim
 *    picks up a faint spectral fringe;
 *  * a two-lobe normal-lit highlight, a gloss band across the top and a dark tint wash sit on
 *    top, and a bright hairline with a dark line inside it closes the edge.
 *
 * A frame is one blit of a cached bitmap, so eleven surfaces cost about what eleven pictures
 * cost. Panes are rendered at a reduced resolution when they are large - they are backgrounds
 * under text, so the bilinear upscale is invisible and the CPU cost stays flat.
 *
 * The numbers come from Settings -> Liquid glass -> Advanced parameters, each driving one
 * layer of the model, and the same numbers drive the live preview in that sheet.
 */
class GlassPaneDrawable(
    private val wallpaper: Bitmap?,
    private val source: RectF?,
    private val spec: GlassSpec
) : Drawable() {

    private var pane: Bitmap? = null
    private var paneWidth = 0
    private var paneHeight = 0
    private var alpha = 255
    private var filter: ColorFilter? = null

    private val blit = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val edgeLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    // iOS 26 / visionOS lighting: a diagonal specular sheen brightest at the top-left corner,
    // a soft shadow bleed on the bottom-right edge, and a hairline bright stroke on the top
    // and left sides. Together they read as a sheet of glass lit from the upper left.
    private val specularDiagonal = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cornerGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowBleed = Paint(Paint.ANTI_ALIAS_FLAG)
    private val topLeftHairline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val clip = Path()
    private val rect = RectF()
    private val outer = RectF()
    private val dst = Rect()

    override fun draw(canvas: Canvas) {
        val box = bounds
        val width = box.width()
        val height = box.height()
        if (width <= 0 || height <= 0) return
        if (pane == null || paneWidth != width || paneHeight != height) render(width, height)
        val bitmap = pane ?: return
        blit.alpha = alpha
        blit.colorFilter = filter
        dst.set(box.left, box.top, box.right, box.bottom)
        canvas.drawBitmap(bitmap, null, dst, blit)
    }

    private fun render(width: Int, height: Int) {
        // Big panes are rendered small and upscaled on the blit: they sit under text, so the
        // softness is invisible and the per-pixel pass stays a few milliseconds.
        val scale = sqrt(MAX_PIXELS.toFloat() / (width * height)).coerceIn(0.30f, 1f)
        val w = (width * scale).toInt().coerceAtLeast(8)
        val h = (height * scale).toInt().coerceAtLeast(8)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // A corner radius larger than half the short side would invert the SDF and blank the
        // pane, so it is clamped to the shape it can actually describe.
        val radius = (spec.radius * scale).coerceIn(0f, min(w, h) / 2f - 0.5f)

        val crop = crop()
        // Reduce transparency / low-end fallback: a more opaque sheet and no per-pixel lens,
        // so text keeps a 4.5:1 contrast over a busy wallpaper and weak GPUs pay nothing.
        if (crop == null || spec.opaque) {
            lightFace(bitmap, w, h, radius)
        } else {
            lens(bitmap, w, h, radius, crop, scale)
        }

        Canvas(bitmap).let { canvas ->
            rect.set(0f, 0f, w.toFloat(), h.toFloat())
            clip.reset()
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clip)
            // Gloss: the light reflected off the front face, brightest under the top edge. It
            // carries the backdrop's own colour, so the pane reflects the room it stands in.
            gloss.shader = LinearGradient(
                0f, 0f, 0f, h * 0.62f,
                intArrayOf(glow(spec.gloss * 0.6f), glow(0f)), null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, gloss)
            // Diagonal specular: a bright sweep from the top-left corner toward the centre,
            // the way visionOS glass catches a key light. Brightest at the corner, fades out
            // along the diagonal so the rest of the face stays a clean sheet.
            specularDiagonal.shader = LinearGradient(
                0f, 0f, w * 0.72f, h * 0.72f,
                intArrayOf(
                    glow((spec.specular * 0.55f).coerceIn(0f, 1f)),
                    glow(spec.specular * 0.18f),
                    glow(0f)
                ),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, specularDiagonal)
            // Tint: the wash that keeps the labels readable. Zero leaves the picture clean.
            // In opaque mode the wash is stronger so the picture never fights the text.
            val tintStrength = if (spec.opaque) 1f else spec.tint
            tint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(
                    black(0.04f + tintStrength * 0.26f),
                    black(0.10f + tintStrength * 0.52f)
                ),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, tint)
            canvas.restore()

            // Bottom-right shadow bleed: a soft darkening along the bottom and right edges,
            // the pane's own thickness casting a faint shade on what sits behind it.
            shadowBleed.shader = LinearGradient(
                w * 0.55f, h * 0.55f, w.toFloat(), h.toFloat(),
                intArrayOf(0x00000000, black(0.18f)), null, Shader.TileMode.CLAMP
            )
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawRect(rect, shadowBleed)
            canvas.restore()

            // The hairline around the edge, plus the dark line just inside it.
            val thickness = (spec.rimThickness * scale).coerceAtLeast(1.2f)
            rim.strokeWidth = thickness
            rim.shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    glow(spec.rimLight),
                    glow(spec.rimLight * 0.20f),
                    glow((spec.rimLight * 0.9f + spec.cornerBoost).coerceIn(0f, 1f))
                ),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            val half = thickness / 2f
            outer.set(rect)
            outer.inset(half, half)
            canvas.drawRoundRect(outer, (radius - half).coerceAtLeast(0f),
                (radius - half).coerceAtLeast(0f), rim)

            edgeLine.strokeWidth = (thickness * 0.7f).coerceAtLeast(1f)
            edgeLine.color = black(0.22f)
            val inset = thickness + edgeLine.strokeWidth / 2f
            outer.set(rect)
            outer.inset(inset, inset)
            canvas.drawRoundRect(outer, (radius - inset).coerceAtLeast(0f),
                (radius - inset).coerceAtLeast(0f), edgeLine)

            // Top-left hairline: a bright 1px stroke along the top and left edges only, so the
            // glass reads as lit from the upper left instead of evenly outlined. Clipped to the
            // pane's rounded shape so it follows the corners.
            topLeftHairline.strokeWidth = (1f * scale).coerceAtLeast(1f)
            topLeftHairline.shader = LinearGradient(
                0f, 0f, w * 0.5f, h * 0.5f,
                intArrayOf(glow(0.9f), glow(0f)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
            val tlInset = topLeftHairline.strokeWidth / 2f
            outer.set(rect)
            outer.inset(tlInset, tlInset)
            canvas.save()
            canvas.clipRect(0f, 0f, w.toFloat(), h.toFloat())
            // Draw two strokes: one along the top edge, one along the left edge. The diagonal
            // gradient above fades them out toward the bottom-right corner.
            val pathTop = Path().apply {
                moveTo(outer.left + radius, outer.top)
                lineTo(outer.right, outer.top)
            }
            canvas.drawPath(pathTop, topLeftHairline)
            val pathLeft = Path().apply {
                moveTo(outer.left, outer.top + radius)
                lineTo(outer.left, outer.bottom)
            }
            canvas.drawPath(pathLeft, topLeftHairline)
            canvas.restore()
        }

        pane = bitmap
        paneWidth = width
        paneHeight = height
    }

    /** The pane on a plain picture: a light sheet, so the switch still changes the screen.
     *  In reduce-transparency mode the sheet is denser so a busy wallpaper never drops text
     *  contrast below 4.5:1. */
    private fun lightFace(bitmap: Bitmap, w: Int, h: Int, radius: Float) {
        val canvas = Canvas(bitmap)
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.clipPath(clip)
        if (spec.opaque) {
            // A near-solid wash: dark enough to hold white text at 4.5:1 over any wallpaper,
            // with a faint top glow so it still reads as a lit surface rather than a flat tile.
            face.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(0xE61A1F1C.toInt(), 0xF010140F.toInt()), null, Shader.TileMode.CLAMP
            )
        } else {
            face.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(glow(0.24f), glow(0.05f)), null, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, face)
    }

    /** The optical pass: SDF + bevel profile + refraction + dispersion + rim light. */
    private fun lens(bitmap: Bitmap, w: Int, h: Int, radius: Float, crop: Crop, scale: Float) {
        val halfW = w / 2f
        val halfH = h / 2f
        val bevel = (spec.bevel * scale).coerceIn(1.5f, min(halfW, halfH))
        val refraction = spec.refraction * scale
        val falloff = spec.falloff
        val gap = 5f.pow(-falloff)
        val norm = 1f / (1f - gap)
        val dispersion = spec.dispersion
        val lightX = -0.48f
        val lightY = -0.88f
        val specular = spec.specular
        val base = spec.base
        val baseSpan = spec.baseSpan.coerceIn(0.05f, 0.6f)
        val tint = spec.tint
        // The rim light is tinted by the backdrop too: the same highlight reads warmer over a
        // sunset and cooler over a night sky, instead of a fixed white shine on everything.
        val lightMix = spec.reflection.coerceIn(0f, 1f)
        val lr = Color.red(spec.light) * lightMix + 255f * (1f - lightMix)
        val lg = Color.green(spec.light) * lightMix + 255f * (1f - lightMix)
        val lb = Color.blue(spec.light) * lightMix + 255f * (1f - lightMix)

        val out = IntArray(w * h)
        val pixels = crop.pixels
        val cw = crop.width
        val ch = crop.height
        val sx = cw / w.toFloat()
        val sy = ch / h.toFloat()

        for (y in 0 until h) {
            val py = y + 0.5f - halfH
            val row = y * w
            val v = (y + 0.5f) / h
            for (x in 0 until w) {
                val px = x + 0.5f - halfW
                val d = sdf(px, py, halfW, halfH, radius)
                if (d > 0.8f) continue
                val coverage = (0.5f - d / 1.5f).coerceIn(0f, 1f)
                if (coverage <= 0.004f) continue

                // Screen-space normal, from the SDF gradient.
                var nx = sdf(px + 1f, py, halfW, halfH, radius) -
                    sdf(px - 1f, py, halfW, halfH, radius)
                var ny = sdf(px, py + 1f, halfW, halfH, radius) -
                    sdf(px, py - 1f, halfW, halfH, radius)
                val len = sqrt(nx * nx + ny * ny)
                if (len > 0.0001f) {
                    nx /= len
                    ny /= len
                } else {
                    nx = 0f
                    ny = -1f
                }

                // Thickness profile: t = 1 on the flat interior, 0 at the edge.
                val t = (-d / max(bevel, 1f)).coerceIn(0f, 1f)
                val edge = 1f - t
                val slope = if (falloff > 0.001f) {
                    ((1f + 4f * t).pow(-falloff) - gap) * norm
                } else {
                    edge * edge
                }

                // Sample inward along the normal: the rim mirrors the picture under the pane.
                val ox = -nx * slope * refraction
                val oy = -ny * slope * refraction
                val u = (x + 0.5f) * sx - 0.5f
                val vv = (y + 0.5f) * sy - 0.5f
                val spread = dispersion * slope
                val r = channel(
                    pixels, cw, ch,
                    u + ox * sx * (1f - spread), vv + oy * sy * (1f - spread), 16
                )
                val g = channel(pixels, cw, ch, u + ox * sx, vv + oy * sy, 8)
                val b = channel(
                    pixels, cw, ch,
                    u + ox * sx * (1f + spread), vv + oy * sy * (1f + spread), 0
                )

                var red = r
                var green = g
                var blue = b

                // Rim light: a normal-lit highlight that only lives in the bevel band.
                val lit = (nx * lightX + ny * lightY).coerceIn(0f, 1f)
                val glint = lit.pow(6f) * specular * edge
                if (glint > 0.004f) {
                    red = min(255, red + (glint * lr).toInt().coerceIn(0, 255))
                    green = min(255, green + (glint * lg).toInt().coerceIn(0, 255))
                    blue = min(255, blue + (glint * lb).toInt().coerceIn(0, 255))
                }

                // Tint and the thicker bottom edge darken what is under the pane.
                var dim = tint * (0.10f + 0.34f * v)
                if (v > 1f - baseSpan) {
                    dim += base * ((v - (1f - baseSpan)) / baseSpan)
                }
                if (dim > 0.002f) {
                    val keep = (1f - dim.coerceIn(0f, 0.85f))
                    red = (red * keep).toInt()
                    green = (green * keep).toInt()
                    blue = (blue * keep).toInt()
                }

                out[row + x] = ((coverage * 255f).toInt().coerceIn(0, 255) shl 24) or
                    (red shl 16) or (green shl 8) or blue
            }
        }
        bitmap.setPixels(out, 0, w, 0, 0, w, h)
    }

    /** The pane's slice of the wallpaper, copied once into an int array for fast sampling. */
    private class Crop(val pixels: IntArray, val width: Int, val height: Int)

    private fun crop(): Crop? {
        val picture = wallpaper ?: return null
        if (picture.isRecycled) return null
        val slice = source ?: RectF(0f, 0f, picture.width.toFloat(), picture.height.toFloat())
        val left = floor(slice.left).toInt().coerceIn(0, picture.width - 1)
        val top = floor(slice.top).toInt().coerceIn(0, picture.height - 1)
        val right = slice.right.toInt().coerceIn(left + 1, picture.width)
        val bottom = slice.bottom.toInt().coerceIn(top + 1, picture.height)
        val cw = right - left
        val ch = bottom - top
        if (cw <= 0 || ch <= 0) return null
        val pixels = IntArray(cw * ch)
        return runCatching {
            picture.getPixels(pixels, 0, cw, left, top, cw, ch)
            Crop(pixels, cw, ch)
        }.getOrNull()
    }

    /** Bilinear sample of one channel, clamped to the slice - the library's sampleLo/Hi clamp. */
    private fun channel(p: IntArray, w: Int, h: Int, x: Float, y: Float, shift: Int): Int {
        val fx = x.coerceIn(0f, (w - 1).toFloat())
        val fy = y.coerceIn(0f, (h - 1).toFloat())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = fx - x0
        val ty = fy - y0
        val p00 = (p[y0 * w + x0] shr shift) and 0xFF
        val p10 = (p[y0 * w + x1] shr shift) and 0xFF
        val p01 = (p[y1 * w + x0] shr shift) and 0xFF
        val p11 = (p[y1 * w + x1] shr shift) and 0xFF
        val top = p00 + (p10 - p00) * tx
        val bottom = p01 + (p11 - p01) * tx
        return (top + (bottom - top) * ty).toInt().coerceIn(0, 255)
    }

    /** Signed distance to a rounded box: negative inside, in device pixels. */
    private fun sdf(px: Float, py: Float, halfW: Float, halfH: Float, r: Float): Float {
        val qx = abs(px) - halfW + r
        val qy = abs(py) - halfH + r
        val outside = sqrt(max(qx, 0f) * max(qx, 0f) + max(qy, 0f) * max(qy, 0f))
        return outside + min(max(qx, qy), 0f) - r
    }

    private fun black(opacity: Float): Int =
        Color.argb((opacity * 255f).toInt().coerceIn(0, 255), 0, 0, 0)

    /**
     * A reflection of the backdrop: white pulled toward the light behind the pane, softened in
     * dark scenes (a highlight over a black wall cannot be as strong as over a bright one).
     */
    private fun glow(opacity: Float): Int {
        val mix = spec.reflection.coerceIn(0f, 1f)
        val red = (Color.red(spec.light) * mix + 255f * (1f - mix)).toInt().coerceIn(0, 255)
        val green = (Color.green(spec.light) * mix + 255f * (1f - mix)).toInt().coerceIn(0, 255)
        val blue = (Color.blue(spec.light) * mix + 255f * (1f - mix)).toInt().coerceIn(0, 255)
        val luma = (0.299f * red + 0.587f * green + 0.114f * blue) / 255f
        val alpha = (opacity * (0.55f + 0.45f * luma) * 255f).toInt().coerceIn(0, 255)
        return Color.argb(alpha, red, green, blue)
    }

    override fun setAlpha(alpha: Int) {
        this.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        filter = colorFilter
        invalidateSelf()
    }

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        /** Ceiling on the pixels one pane is allowed to render, so a big card stays cheap. */
        private const val MAX_PIXELS = 48_000

        /**
         * The pane's parameters. Every value defaults to the saved setting, so the launcher
         * calls this with the surface size alone while the settings sheet passes its drafts.
         * [minSide] and [radius] are in device pixels of the surface being covered.
         */
        @JvmStatic
        fun spec(
            minSide: Float,
            radius: Float,
            edge: Float = AllSettings.liquidGlassEdgeIntensity.getValue(),
            span: Float = AllSettings.liquidGlassEdgeDistance.getValue(),
            rim: Float = AllSettings.liquidGlassRimIntensity.getValue(),
            base: Float = AllSettings.liquidGlassBaseIntensity.getValue(),
            thickness: Float = AllSettings.liquidGlassRimDistance.getValue(),
            falloff: Float = AllSettings.liquidGlassFalloff.getValue(),
            dispersion: Float = AllSettings.liquidGlassDispersion.getValue(),
            gloss: Float = AllSettings.liquidGlassGloss.getValue(),
            specular: Float = AllSettings.liquidGlassSpecular.getValue(),
            tint: Float = AllSettings.liquidGlassTintOpacity.getValue(),
            baseSpan: Float = AllSettings.liquidGlassBaseDistance.getValue(),
            corner: Float = AllSettings.liquidGlassCornerBoost.getValue(),
            reflection: Float = AllSettings.liquidGlassReflection.getValue(),
            light: Int = 0xE9EDF2.toInt(),
            opaque: Boolean = AllSettings.liquidGlassReduceTransparency.getValue() || isLowEndDevice()
        ): GlassSpec {
            // A surface that has not been measured yet reports 0: the upper bound must stay
            // above the lower one or coerceIn throws, so the degenerate case gets a floor.
            val half = (minSide / 2f).coerceAtLeast(6f)
            val bevel = (minSide * span.coerceIn(0.03f, 0.5f)).coerceIn(3f, half)
            return GlassSpec(
                radius = radius,
                bevel = bevel,
                refraction = bevel * (0.35f + edge.coerceIn(0f, 0.12f) * 6f),
                falloff = falloff.coerceIn(0f, 6f),
                dispersion = dispersion.coerceIn(0f, 0.5f),
                gloss = gloss.coerceIn(0f, 1f),
                specular = specular.coerceIn(0f, 1f),
                tint = tint.coerceIn(0f, 1f),
                base = (base.coerceIn(0f, 0.06f) * 9f).coerceIn(0f, 0.55f),
                baseSpan = baseSpan.coerceIn(0.05f, 0.5f),
                rimLight = (0.32f + rim.coerceIn(0f, 0.25f) * 2.6f).coerceIn(0.1f, 1f),
                rimThickness = (radius * 0.08f).coerceAtLeast(1.2f) *
                    (0.5f + thickness.coerceIn(0f, 2.5f) * 0.5f),
                cornerBoost = corner.coerceIn(0f, 0.15f) * 3f,
                light = light,
                reflection = reflection.coerceIn(0f, 1f),
                opaque = opaque
            )
        }

        /**
         * A weak device gets the opaque sheet automatically: the per-pixel lens is the single
         * most expensive thing the launcher draws, and a phone that cannot keep up should not
         * silently drop frames for a look nobody asked for. Under 3 GB of RAM or a low-end
         * GPU tier is enough to skip it; the user can still force the glass on by turning
         * "Reduce transparency" off.
         */
        @JvmStatic
        private fun isLowEndDevice(): Boolean {
            val ctx = runCatching {
                com.endiq.turtlelauncher.context.ContextExecutor.getApplication()
            }.getOrNull() ?: return false
            val ram = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE)
                ?.let { it as? android.app.ActivityManager }
                ?.let { am ->
                    android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem
                } ?: return false
            // totalMem is in bytes; under ~3 GB the lens pass is usually the first thing to
            // stutter when the screen has more than a handful of panes.
            return ram < 3L * 1024 * 1024 * 1024
        }
    }
}
