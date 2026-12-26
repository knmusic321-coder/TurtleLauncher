package com.endiq.turtlelauncher.ui.liquidglass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI

/** API 33+ AGSL; RuntimeShader objects are retained per modifier instance. */
@RequiresApi(33)
internal class Api33GlassShader {
    private val lens = RuntimeShader(LENS_SHADER)
    private val highlight = RuntimeShader(HIGHLIGHT_SHADER)
    private var inputBitmap: Bitmap? = null
    private var input: BitmapShader? = null
    private val inputMatrix = Matrix()
    private val lensPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            1.18f, -0.09f, -0.09f, 0f, 0f,
            -0.045f, 1.09f, -0.045f, 0f, 0f,
            -0.045f, -0.09f, 1.135f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )))
    }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.PLUS }

    fun draw(
        canvas: Canvas,
        bitmap: Bitmap,
        rootX: Float,
        rootY: Float,
        width: Float,
        height: Float,
        rootWidth: Float,
        rootHeight: Float,
        cornerRadii: FloatArray,
        blurPx: Float,
        refraction: Float,
        tint: ComposeColor,
        highlightIntensity: Float,
        tilt: GlassTilt
    ) {
        if (bitmap.isRecycled || width <= 0f || height <= 0f) return
        if (inputBitmap !== bitmap || input == null) {
            inputBitmap = bitmap
            input = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            lens.setInputShader("content", input!!)
        }
        val shader = input!!
        val scaleX = bitmap.width / rootWidth.coerceAtLeast(1f)
        val scaleY = bitmap.height / rootHeight.coerceAtLeast(1f)
        inputMatrix.setValues(floatArrayOf(
            scaleX, 0f, rootX * scaleX,
            0f, scaleY, rootY * scaleY,
            0f, 0f, 1f
        ))
        shader.setLocalMatrix(inputMatrix)

        lens.setFloatUniform("size", width, height)
        lens.setFloatUniform("offset", 0f, 0f)
        lens.setFloatUniform("cornerRadii", cornerRadii[0], cornerRadii[1], cornerRadii[2], cornerRadii[3])
        lens.setFloatUniform("blurRadius", blurPx.coerceIn(0f, 64f))
        lens.setFloatUniform("refractionHeight", 18f)
        lens.setFloatUniform("refractionAmount", -refraction.coerceIn(0f, 0.65f) * 24f)
        lens.setFloatUniform("chromaticAberration", 0.025f)
        lens.setColorUniform("tint", tint.toArgb())
        lensPaint.shader = lens
        canvas.drawRoundRect(0f, 0f, width, height, cornerRadii[0], cornerRadii[0], lensPaint)

        highlight.setFloatUniform("size", width, height)
        highlight.setFloatUniform("cornerRadii", cornerRadii[0], cornerRadii[1], cornerRadii[2], cornerRadii[3])
        val tiltAngle = (PI / 4.0 + tilt.rollRadians * 0.7f - tilt.pitchRadians * 0.35f).toFloat()
        highlight.setFloatUniform("angle", tiltAngle)
        highlight.setFloatUniform("falloff", 1.25f)
        highlight.setColorUniform("color", Color.argb(
            (255 * highlightIntensity.coerceIn(0f, 0.7f)).toInt(), 255, 255, 255
        ))
        highlightPaint.shader = highlight
        canvas.drawRoundRect(0f, 0f, width, height, cornerRadii[0], cornerRadii[0], highlightPaint)
        lensPaint.shader = null
        highlightPaint.shader = null
    }

    private companion object {
        val LENS_SHADER = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float blurRadius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float chromaticAberration;
layout(color) uniform half4 tint;
float radiusAt(float2 p, float4 r) {
    if (p.x < 0.0) return p.y < 0.0 ? r.x : r.w;
    return p.y < 0.0 ? r.y : r.z;
}
float sdRoundRect(float2 p, float2 h, float r) {
    float2 q = abs(p) - (h - float2(r));
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float2 gradRoundRect(float2 p, float2 h, float r) {
    float2 q = abs(p) - (h - float2(r));
    if (q.x >= 0.0 || q.y >= 0.0) return sign(p) * normalize(max(q, 0.0));
    float gx = step(q.y, q.x);
    return sign(p) * float2(gx, 1.0 - gx);
}
half4 softSample(float2 p) {
    float2 b = float2(blurRadius);
    half4 c = content.eval(p) * 0.28;
    c += content.eval(p + float2(b.x, 0.0)) * 0.12;
    c += content.eval(p - float2(b.x, 0.0)) * 0.12;
    c += content.eval(p + float2(0.0, b.y)) * 0.12;
    c += content.eval(p - float2(0.0, b.y)) * 0.12;
    c += content.eval(p + b) * 0.06;
    c += content.eval(p - b) * 0.06;
    c += content.eval(p + float2(b.x, -b.y)) * 0.06;
    c += content.eval(p + float2(-b.x, b.y)) * 0.06;
    return c;
}
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centered = coord + offset - halfSize;
    float radius = radiusAt(centered, cornerRadii);
    float sd = sdRoundRect(centered, halfSize, radius);
    float inside = max(-sd, 0.0);
    float edge = 1.0 - smoothstep(0.0, max(refractionHeight, 1.0), inside);
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 normal = gradRoundRect(centered, halfSize, gradRadius);
    float2 refracted = coord + normal * (refractionAmount * edge);
    float2 dispersion = normal * chromaticAberration * edge;
    half4 base = softSample(refracted);
    half4 red = softSample(refracted + dispersion);
    half4 blue = softSample(refracted - dispersion);
    base.r = mix(base.r, red.r, 0.22);
    base.b = mix(base.b, blue.b, 0.22);
    half luminance = dot(base.rgb, half3(0.213, 0.715, 0.072));
    base.rgb = mix(half3(luminance), base.rgb, 1.15);
    base.rgb = mix(base.rgb, tint.rgb, tint.a);
    return half4(base.rgb, max(base.a, tint.a));
}""".trimIndent()

        val HIGHLIGHT_SHADER = """
uniform float2 size;
uniform float4 cornerRadii;
uniform float angle;
uniform float falloff;
layout(color) uniform half4 color;
float radiusAt(float2 p, float4 r) {
    if (p.x < 0.0) return p.y < 0.0 ? r.x : r.w;
    return p.y < 0.0 ? r.y : r.z;
}
float2 gradRoundRect(float2 p, float2 h, float r) {
    float2 q = abs(p) - (h - float2(r));
    if (q.x >= 0.0 || q.y >= 0.0) return sign(p) * normalize(max(q, 0.0));
    float gx = step(q.y, q.x);
    return sign(p) * float2(gx, 1.0 - gx);
}
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centered = coord - halfSize;
    float radius = radiusAt(centered, cornerRadii);
    float r = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = gradRoundRect(centered, halfSize, r);
    float2 normal = float2(cos(angle), sin(angle));
    return color * pow(abs(dot(grad, normal)), falloff);
}""".trimIndent()
    }
}
