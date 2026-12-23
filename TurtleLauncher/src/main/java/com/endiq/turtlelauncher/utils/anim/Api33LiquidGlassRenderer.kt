package com.endiq.turtlelauncher.utils.anim

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import kotlin.math.min

/** One RuntimeShader and Paint per Activity overlay; uniforms are refreshed per surface draw. */
@RequiresApi(33)
internal class Api33LiquidGlassRenderer {
    private val runtimeShader = RuntimeShader(AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private var inputBitmap: Bitmap? = null
    private var inputShader: BitmapShader? = null

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        bitmap: Bitmap,
        surfaces: List<GlassSurface>,
        parameters: GlassParameters,
        density: Float
    ) {
        if (width <= 0f || height <= 0f || bitmap.isRecycled) return
        if (inputBitmap !== bitmap || inputShader == null) {
            inputBitmap = bitmap
            inputShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            runtimeShader.setInputShader("uBackdrop", inputShader!!)
        }

        runtimeShader.setFloatUniform("uResolution", width, height)
        runtimeShader.setFloatUniform("uBackdropScale", bitmap.width / width, bitmap.height / height)
        runtimeShader.setFloatUniform("uBlurRadius", parameters.blurRadius * density)
        runtimeShader.setFloatUniform("uRefraction", parameters.refraction * density)
        runtimeShader.setFloatUniform("uSaturation", parameters.saturation)
        runtimeShader.setFloatUniform("uTintAlpha", parameters.tintAlpha)
        runtimeShader.setFloatUniform("uRim", parameters.rim)
        paint.shader = runtimeShader

        surfaces.forEach { surface ->
            val radius = min(surface.detectedCornerRadius, parameters.cornerRadiusDp * density)
                .coerceIn(0f, min(surface.width, surface.height) / 2f)
            runtimeShader.setFloatUniform(
                "uRect", surface.left, surface.top, surface.width, surface.height
            )
            runtimeShader.setFloatUniform("uRadius", radius)
            rect.set(surface.left, surface.top, surface.left + surface.width, surface.top + surface.height)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
        paint.shader = null
    }

    private companion object {
        val AGSL = """
            uniform shader uBackdrop;
            uniform float2 uResolution;
            uniform float2 uBackdropScale;
            uniform float4 uRect;
            uniform float uRadius;
            uniform float uBlurRadius;
            uniform float uRefraction;
            uniform float uSaturation;
            uniform float uTintAlpha;
            uniform float uRim;

            float sdRoundRect(float2 p, float2 halfSize, float r) {
                float2 q = abs(p) - halfSize + r;
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
            }

            half4 sampleAt(float2 screenPos) {
                return uBackdrop.eval(clamp(screenPos, float2(0.0), uResolution) * uBackdropScale);
            }

            half4 blurred(float2 p) {
                float2 step = uBlurRadius * uBackdropScale;
                half4 sum = sampleAt(p) * 0.20;
                sum += (sampleAt(p + float2(step.x, 0.0)) + sampleAt(p - float2(step.x, 0.0))
                     + sampleAt(p + float2(0.0, step.y)) + sampleAt(p - float2(0.0, step.y))) * 0.10;
                sum += (sampleAt(p + step) + sampleAt(p - step)
                     + sampleAt(p + float2(step.x, -step.y)) + sampleAt(p + float2(-step.x, step.y))) * 0.10;
                return sum;
            }

            half4 main(float2 coord) {
                float2 origin = uRect.xy;
                float2 size = uRect.zw;
                float2 center = origin + size * 0.5;
                float2 local = coord - center;
                float2 halfSize = size * 0.5;
                float d = sdRoundRect(local, halfSize, uRadius);

                float2 q = abs(local) - (halfSize - uRadius);
                float2 outside = max(q, 0.0);
                float2 signs = float2(local.x < 0.0 ? -1.0 : 1.0,
                                      local.y < 0.0 ? -1.0 : 1.0);
                float2 normal;
                if (length(outside) > 0.001) {
                    normal = normalize(outside * signs);
                } else if (q.x > q.y) {
                    normal = float2(signs.x, 0.0);
                } else {
                    normal = float2(0.0, signs.y);
                }

                float edge = 1.0 - smoothstep(0.0, max(uRefraction * 1.8, 1.0), max(-d, 0.0));
                float2 displaced = coord - normal * (uRefraction * edge * 0.48);
                half3 color = blurred(displaced).rgb;

                half luminance = dot(color, half3(0.299, 0.587, 0.114));
                color = mix(half3(luminance), color, half(uSaturation));
                color = mix(color, half3(1.0), half(uTintAlpha));
                color *= half3(0.88, 0.90, 0.92);

                float edgeBand = smoothstep(-2.5, 0.0, d);
                float light = 0.40 + 0.60 * max(dot(normal, normalize(float2(-0.55, -0.75))), 0.0);
                color += half3(uRim * edgeBand * light * 0.22);
                return half4(clamp(color, 0.0, 1.0), 1.0);
            }
        """.trimIndent()
    }
}
