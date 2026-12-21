package com.endiq.turtlelauncher.utils.anim;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Liquid glass panel as a full-screen custom View.
 * The AGSL shader draws the animated background and the glass panel (refraction,
 * corner bending, specular highlights). Drag to move, press squishes, release bounces.
 *
 * Requires API 33+ for RuntimeShader; older devices get a plain gradient + translucent panel.
 *
 * Usage (XML):  <com.endiq.turtlelauncher.utils.anim.LiquidGlassView
 *                   android:layout_width="match_parent" android:layout_height="match_parent"/>
 */
public class LiquidGlassView extends View {

    public static final String AGSL =
            "uniform float2 uRes;\n" +
            "uniform float uTime;\n" +
            "uniform float4 uRect;\n" +
            "uniform float uRadius;\n" +
            "uniform float uDpr;\n" +
            "uniform float2 uVel;\n" +
            "uniform float uPress;\n" +
            "uniform shader uBackdrop;\n" +
            "uniform float uHasBackdrop;\n" +
            "uniform float uCardMode;\n" +
            "uniform float uAccent;\n" +
            "float sdRR(float2 p, float2 b, float r) {\n" +
            "  float2 q = abs(p) - b + r;\n" +
            "  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
            "}\n" +
            "float glow(float2 uv, float2 c, float r) {\n" +
            "  float2 d = (uv - c) * float2(uRes.x / uRes.y, 1.0);\n" +
            "  return exp(-dot(d, d) / (r * r)) * 0.75;\n" +
            "}\n" +
            "float3 bg(float2 p) {\n" +
            "  float2 uv = p / uRes;\n" +
            "  float t = uTime * 0.5;\n" +
            "  float3 c = mix(float3(0.165, 0.039, 0.29), float3(0.07, 0.02, 0.12), uv.y);\n" +
            "  c += float3(0.49, 0.23, 0.93) * glow(uv, float2(0.25 + 0.06 * sin(t), 0.2 + 0.05 * cos(t * 1.2)), 0.55);\n" +
            "  c += float3(1.0, 0.48, 0.10) * glow(uv, float2(0.85 + 0.04 * cos(t * 0.8), 0.4 + 0.05 * sin(t)), 0.5);\n" +
            "  c += float3(1.0, 0.24, 0.50) * glow(uv, float2(0.4 + 0.05 * cos(t), 0.9 + 0.03 * sin(t * 1.5)), 0.5);\n" +
            "  float3 backdrop = uBackdrop.eval(p).rgb;\n" +
            "  return mix(c, backdrop, clamp(uHasBackdrop, 0.0, 1.0));\n" +
            "}\n" +
            "half4 main(float2 coord) {\n" +
            "  float2 p = coord;\n" +
            "  float sc = 1.0 - 0.06 * uPress;\n" +
            "  float2 c = uRect.xy;\n" +
            "  float2 hs = uRect.zw * sc;\n" +
            "  float rad = uRadius * sc;\n" +
            "  float d = sdRR(p - c, hs, rad);\n" +
            "  if (d > 0.0) {\n" +
            "    if (uCardMode > 0.5) return half4(half3(bg(p)), 1.0);\n" +
            "    return half4(0.0);\n" +
            "  }\n" +
            "  float2 e = float2(1.0, 0.0);\n" +
            "  float2 g = float2(sdRR(p + e.xy - c, hs, rad) - sdRR(p - e.xy - c, hs, rad),\n" +
            "                    sdRR(p + e.yx - c, hs, rad) - sdRR(p - e.yx - c, hs, rad));\n" +
            "  g = normalize(g + 1e-5);\n" +
            "  float B = 46.0 * uDpr;\n" +
            "  float t = clamp(-d / B, 0.0, 1.0);\n" +
            "  float a = 1.0 - t;\n" +
            "  float h = sqrt(max(1.0 - a * a, 0.0));\n" +
            "  float dh = min(a / max(sqrt(max(1.0 - a * a, 1e-4)), 1e-3), 3.0);\n" +
            "  float3 N = normalize(float3(g * dh * 0.35, 1.0));\n" +
            "  float2 ap = abs(p - c);\n" +
            "  float2 corner = max(ap - (hs - float2(rad)), 0.0);\n" +
            "  float cf = clamp(length(corner) / rad, 0.0, 1.0);\n" +
            "  float edgeK = 1.0 - h;\n" +
            "  float2 off = -N.xy * 36.0 * uDpr * (1.0 + 0.9 * cf)\n" +
            "    + float2(sin(uTime * 1.6 + p.y * 0.02), cos(uTime * 1.3 + p.x * 0.02)) * 6.0 * uDpr * edgeK\n" +
            "    + uVel * edgeK * 0.8;\n" +
            "  float3 col;\n" +
            "  col.r = bg(p + off + N.xy * 2.0 * uDpr).r;\n" +
            "  col.g = bg(p + off).g;\n" +
            "  col.b = bg(p + off - N.xy * 2.0 * uDpr).b;\n" +
            "  float s = mix(2.0, 12.0, edgeK) * uDpr;\n" +
            "  float3 soft = (bg(p + off + float2(s, 0.0)) + bg(p + off - float2(s, 0.0)) +\n" +
            "                 bg(p + off + float2(0.0, s)) + bg(p + off - float2(0.0, s))) * 0.25;\n" +
            "  col = mix(col, soft, 0.3 + 0.4 * edgeK);\n" +
            "  col = col * mix(0.9, 1.0, h) * 0.94 + float3(0.05, 0.03, 0.08) + uPress * 0.03;\n" +
            "  float shimmer = 0.9 + 0.1 * sin(uTime * 1.5 + p.x * 0.01);\n" +
            "  float3 H1 = normalize(normalize(float3(-0.45, -0.6, 0.66)) + float3(0.0, 0.0, 1.0));\n" +
            "  float3 H2 = normalize(normalize(float3(0.5, 0.6, 0.6)) + float3(0.0, 0.0, 1.0));\n" +
            "  float spec1 = pow(max(dot(N, H1), 0.0), 60.0) * shimmer;\n" +
            "  float spec2 = pow(max(dot(N, H2), 0.0), 80.0) * 0.25;\n" +
            "  float fres = pow(1.0 - N.z, 2.0);\n" +
            "  col += spec1 * 0.9 + spec2 + fres * 0.35;\n" +
            "  col = mix(col, float3(0.48, 0.85, 0.60), clamp(uAccent, 0.0, 1.0) * 0.38);\n" +
            "  return half4(half3(clamp(col, 0.0, 1.0)), 1.0);\n" +
            "}\n";

    private final float density;
    private final float maxPanelW, maxPanelH, radiusPx;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fbGlass = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fbStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private RuntimeShader shader;   // null below API 33
    private LinearGradient fbBg;    // fallback background

    // Panel state (view pixels, top-left origin)
    private float panelW, panelH;
    private float x, y;            // current position (spring-followed)
    private float tx, ty;          // target position (from touch)
    private float vx, vy;          // velocity (for lag/refraction)
    private float press, pv;       // press amount with spring
    private float pressTarget;
    private boolean dragging, placed;
    private float dragOffX, dragOffY;
    private final long startNs = System.nanoTime();

    // Per-frame physics and redraw; re-posts itself while attached
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            step();
            invalidate();
            if (isAttachedToWindow()) postOnAnimation(this);
        }
    };

    public LiquidGlassView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        maxPanelW = 300 * density;
        maxPanelH = 320 * density;
        radiusPx = 36 * density;

        fbGlass.setColor(0x1FFFFFFF);
        fbStroke.setStyle(Paint.Style.STROKE);
        fbStroke.setStrokeWidth(density);
        fbStroke.setColor(0x4DFFFFFF);

        if (Build.VERSION.SDK_INT >= 33) {
            shader = new RuntimeShader(AGSL);
        }
        setContentDescription("Tấm kính liquid glass, kéo để di chuyển");
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        panelW = Math.min(w * 0.7f, maxPanelW);
        panelH = Math.min(h * 0.4f, maxPanelH);
        fbBg = new LinearGradient(0, 0, w, h,
                new int[]{0xFF7C3AED, 0xFFFF7A1A, 0xFFFF3D7F},
                new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP);
        if (!placed) {
            x = (w - panelW) / 2f;
            y = (h - panelH) / 2f;
            tx = x;
            ty = y;
            placed = true;
        } else {
            setTarget(tx, ty);
            x = tx;
            y = ty;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (shader != null) {
            float time = (System.nanoTime() - startNs) / 1e9f;
            if (fbBg != null) shader.setInputShader("uBackdrop", fbBg);
            shader.setFloatUniform("uHasBackdrop", 0f);
            shader.setFloatUniform("uCardMode", 1f);
            shader.setFloatUniform("uAccent", 0f);
            shader.setFloatUniform("uRes", w, h);
            shader.setFloatUniform("uTime", time);
            shader.setFloatUniform("uRect", x + panelW / 2f, y + panelH / 2f, panelW / 2f, panelH / 2f);
            shader.setFloatUniform("uRadius", radiusPx);
            shader.setFloatUniform("uDpr", density);
            shader.setFloatUniform("uVel",
                    clamp(vx * density * 2f, -20 * density, 20 * density),
                    clamp(vy * density * 2f, -20 * density, 20 * density));
            shader.setFloatUniform("uPress", press);
            paint.setShader(shader);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        } else {
            paint.setShader(fbBg);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            rect.set(x, y, x + panelW, y + panelH);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, fbGlass);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, fbStroke);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (e.getX() >= x && e.getX() <= x + panelW && e.getY() >= y && e.getY() <= y + panelH) {
                    dragging = true;
                    dragOffX = e.getX() - x;
                    dragOffY = e.getY() - y;
                    pressTarget = 1f;   // squish
                    return true;
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (dragging) setTarget(e.getX() - dragOffX, e.getY() - dragOffY);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                pressTarget = 0f;   // release: spring back with a bounce
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        postOnAnimation(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    private void setTarget(float nx, float ny) {
        tx = clamp(nx, 0, getWidth() - panelW);
        ty = clamp(ny, 0, getHeight() - panelH);
    }

    /** Position follows the target with a soft lag; press is an underdamped spring. */
    private void step() {
        float nx = x + (tx - x) * 0.22f;
        float ny = y + (ty - y) * 0.22f;
        vx = vx * 0.7f + (nx - x) * 0.3f;
        vy = vy * 0.7f + (ny - y) * 0.3f;
        x = nx;
        y = ny;
        pv = (pv + (pressTarget - press) * 0.2f) * 0.72f;
        press += pv;
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
