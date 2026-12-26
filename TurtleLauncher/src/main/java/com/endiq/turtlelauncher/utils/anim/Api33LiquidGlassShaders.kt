/*
 * Copyright 2025 Kyant
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Adapted from Kyant0/AndroidLiquidGlass 2.0.2 (commit e09a0cb02de6d566c9de0070fcd3329d759ea005).
 * Modified for Android Canvas/Drawable input sampling, per-pane RuntimeShader ownership, and the
 * fixed TurtleLauncher glass spec; no Backdrop or Compose dependency is used.
 */
package com.endiq.turtlelauncher.utils.anim

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import kotlin.math.PI

/** The Backdrop AGSL source fragments used by the API 33+ Canvas renderer. */
@RequiresApi(33)
internal object Api33LiquidGlassShaders {
    private const val RoundedRectSDF = """
float radiusAt(float2 centeredCoord, float4 radii) {
    if (centeredCoord.x >= 0.0) {
        if (centeredCoord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (centeredCoord.y <= 0.0) return radii.x;
        else return radii.w;
    }
}
float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}
float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}"""

    val RoundedRectRefractionWithDispersionShaderString = """
uniform shader content;
uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float chromaticAberration;
$RoundedRectSDF
float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadii);
    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) return content.eval(coord);
    sd = min(sd, 0.0);
    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius)
        + depthEffect * normalize(centeredCoord));
    float2 refractedCoord = coord + d * grad;
    float dispersionIntensity = chromaticAberration
        * ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));
    float2 dispersedCoord = d * grad * dispersionIntensity;
    half4 color = half4(0.0);
    half4 red = content.eval(refractedCoord + dispersedCoord);
    color.r += red.r / 3.5; color.a += red.a / 7.0;
    half4 orange = content.eval(refractedCoord + dispersedCoord * (2.0 / 3.0));
    color.r += orange.r / 3.5; color.g += orange.g / 7.0; color.a += orange.a / 7.0;
    half4 yellow = content.eval(refractedCoord + dispersedCoord * (1.0 / 3.0));
    color.r += yellow.r / 3.5; color.g += yellow.g / 3.5; color.a += yellow.a / 7.0;
    half4 green = content.eval(refractedCoord);
    color.g += green.g / 3.5; color.a += green.a / 7.0;
    half4 cyan = content.eval(refractedCoord - dispersedCoord * (1.0 / 3.0));
    color.g += cyan.g / 3.5; color.b += cyan.b / 3.0; color.a += cyan.a / 7.0;
    half4 blue = content.eval(refractedCoord - dispersedCoord * (2.0 / 3.0));
    color.b += blue.b / 3.0; color.a += blue.a / 7.0;
    half4 purple = content.eval(refractedCoord - dispersedCoord);
    color.r += purple.r / 7.0; color.b += purple.b / 3.0; color.a += purple.a / 7.0;
    return color;
}""".replace("$RoundedRectSDF", RoundedRectSDF)

    val DefaultHighlightShaderString = """
uniform float2 size;
uniform float4 cornerRadii;
layout(color) uniform half4 color;
uniform float angle;
uniform float falloff;
$RoundedRectSDF
half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = coord - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadii);
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = gradSdRoundedRect(centeredCoord, halfSize, gradRadius);
    float2 normal = float2(cos(angle), sin(angle));
    float d = dot(grad, normal);
    float intensity = pow(abs(d), falloff);
    return color * intensity;
}""".replace("$RoundedRectSDF", RoundedRectSDF)
}

/** One instance per pane/drawable: no shader state or bitmap mapping is shared across surfaces. */
@RequiresApi(33)
internal class Api33LiquidGlassPainter {
    private val refractionShader = RuntimeShader(Api33LiquidGlassShaders.RoundedRectRefractionWithDispersionShaderString)
    private val highlightShader = RuntimeShader(Api33LiquidGlassShaders.DefaultHighlightShaderString)
    private var bitmapShader: BitmapShader? = null
    private var inputBitmap: Bitmap? = null
    private val inputMatrix = Matrix()
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.PLUS }
    private val saturation = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
        1.3935f, -0.3575f, -0.036f, 0f, 0f,
        -0.1065f, 1.1425f, -0.036f, 0f, 0f,
        -0.1065f, -0.3575f, 1.464f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )))

    fun draw(
        canvas: Canvas,
        bitmap: Bitmap,
        viewportWidth: Float,
        viewportHeight: Float,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        radii: FloatArray,
        spec: GlassPaneSpec
    ) {
        if (bitmap.isRecycled || width <= 0f || height <= 0f) return
        if (inputBitmap !== bitmap || bitmapShader == null) {
            inputBitmap = bitmap
            bitmapShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            refractionShader.setInputShader("content", bitmapShader!!)
        }
        val content = bitmapShader!!
        inputMatrix.setValues(floatArrayOf(
            bitmap.width / viewportWidth, 0f, left * bitmap.width / viewportWidth,
            0f, bitmap.height / viewportHeight, top * bitmap.height / viewportHeight,
            0f, 0f, 1f
        ))
        content.setLocalMatrix(inputMatrix)

        refractionShader.setFloatUniform("size", width, height)
        refractionShader.setFloatUniform("offset", 0f, 0f)
        refractionShader.setFloatUniform("cornerRadii", radii[0], radii[1], radii[2], radii[3])
        refractionShader.setFloatUniform("refractionHeight", spec.bevel)
        refractionShader.setFloatUniform("refractionAmount", -spec.refraction)
        refractionShader.setFloatUniform("depthEffect", 0f)
        refractionShader.setFloatUniform("chromaticAberration", spec.dispersion * 2f)
        shaderPaint.shader = refractionShader
        shaderPaint.colorFilter = saturation
        val save = canvas.save()
        canvas.drawRoundRect(0f, 0f, width, height, radii[0], radii[0], shaderPaint)

        highlightShader.setFloatUniform("size", width, height)
        highlightShader.setFloatUniform("cornerRadii", radii[0], radii[1], radii[2], radii[3])
        highlightShader.setColorUniform("color", Color.argb(97, 255, 255, 255))
        highlightShader.setFloatUniform("angle", (PI / 4.0).toFloat())
        highlightShader.setFloatUniform("falloff", 1f)
        highlightPaint.shader = highlightShader
        canvas.drawRoundRect(0f, 0f, width, height, radii[0], radii[0], highlightPaint)
        canvas.restoreToCount(save)
        shaderPaint.shader = null
        shaderPaint.colorFilter = null
        highlightPaint.shader = null
    }
}
