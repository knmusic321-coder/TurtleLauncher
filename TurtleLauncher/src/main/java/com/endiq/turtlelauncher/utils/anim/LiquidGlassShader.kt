package com.endiq.turtlelauncher.utils.anim

/** AGSL port of the standalone Liquid Glass Playground shader. */
internal object LiquidGlassShader {
    val AGSL = """
        uniform float2 uRes;
        uniform float uTime;
        uniform float4 uRect;
        uniform float uRadius;
        uniform float uDpr;
        uniform float2 uVel;
        uniform float uPress;
        uniform shader uBackdrop;
        uniform float uHasBackdrop;
        uniform float uCardMode;

        float sdRoundRect(float2 p, float2 halfSize, float r) {
            float2 q = abs(p) - halfSize + r;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
        }

        float glow(float2 uv, float2 center, float radius) {
            float2 d = (uv - center) * float2(uRes.x / uRes.y, 1.0);
            return exp(-dot(d, d) / (radius * radius));
        }

        float ring(float2 uv, float2 center, float radius, float thickness) {
            float2 d = (uv - center) * float2(uRes.x / uRes.y, 1.0);
            return 1.0 - smoothstep(thickness, thickness + 0.003, abs(length(d) - radius));
        }

        float3 backdrop(float2 p) {
            float2 uv = p / uRes;
            float t = uTime * 0.22;
            float3 c = mix(float3(0.055, 0.16, 0.25), float3(0.10, 0.42, 0.51), smoothstep(0.0, 1.0, uv.y));
            c = mix(c, float3(0.27, 0.20, 0.48), smoothstep(0.22, 0.95, uv.x) * 0.52);
            c += float3(0.10, 0.48, 0.55) * glow(uv, float2(0.14 + 0.025 * sin(t), 0.22), 0.34) * 0.65;
            c += float3(0.51, 0.31, 0.72) * glow(uv, float2(0.83, 0.76 + 0.02 * cos(t)), 0.39) * 0.62;
            c += float3(0.95, 0.61, 0.34) * glow(uv, float2(0.58, 0.08), 0.25) * 0.40;

            float2 grid = abs(fract(uv * float2(15.0, 10.0)) - 0.5);
            float lines = 1.0 - smoothstep(0.008, 0.022, min(grid.x, grid.y));
            c += float3(0.35, 0.82, 0.86) * lines * 0.10;
            float wave = sin(uv.y * 19.0 + sin(uv.x * 8.0 + t) * 1.35 + t * 1.4);
            float waveLine = 1.0 - smoothstep(0.035, 0.10, abs(wave));
            c += float3(0.35, 0.92, 0.82) * waveLine * 0.12;
            float wave2 = sin((uv.x + uv.y * 0.7) * 23.0 - t * 1.1);
            c += float3(0.85, 0.65, 1.0) * (1.0 - smoothstep(0.04, 0.11, abs(wave2))) * 0.09;

            float2 cell = fract(uv * float2(17.0, 11.0)) - 0.5;
            float dots = 1.0 - smoothstep(0.035, 0.075, length(cell));
            c += float3(0.77, 0.96, 0.90) * dots * 0.20;
            c += float3(0.55, 0.86, 1.0) * ring(uv, float2(0.76, 0.27), 0.105, 0.0025) * 0.56;
            c += float3(0.85, 0.68, 1.0) * ring(uv, float2(0.26, 0.76), 0.16, 0.0022) * 0.44;
            c += float3(0.70, 0.92, 1.0) * ring(uv, float2(0.54, 0.47), 0.29, 0.0017) * 0.28;
            float sparkle = pow(max(0.0, sin(uv.x * 41.0 + 1.0) * cos(uv.y * 37.0 - 0.3)), 18.0);
            c += float3(0.82, 0.96, 1.0) * sparkle * 0.22;

            float3 sampled = uBackdrop.eval(p).rgb;
            return clamp(mix(c, sampled, clamp(uHasBackdrop, 0.0, 1.0)), 0.0, 1.0);
        }

        half4 main(float2 coord) {
            float2 p = coord;
            float squeeze = 1.0 - 0.055 * uPress;
            float2 center = uRect.xy;
            float2 halfSize = uRect.zw * squeeze;
            float radius = uRadius * squeeze;
            float d = sdRoundRect(p - center, halfSize, radius);
            if (d > 0.0) {
                if (uCardMode > 0.5) return half4(half3(backdrop(p)), 1.0);
                return half4(0.0);
            }

            float2 e = float2(1.0, 0.0);
            float2 g = float2(
                sdRoundRect(p + e.xy - center, halfSize, radius) - sdRoundRect(p - e.xy - center, halfSize, radius),
                sdRoundRect(p + e.yx - center, halfSize, radius) - sdRoundRect(p - e.yx - center, halfSize, radius)
            );
            g = normalize(g + 1e-5);
            float bevelWidth = 54.0 * uDpr;
            float bevel = clamp(-d / bevelWidth, 0.0, 1.0);
            float h = sqrt(max(1.0 - (1.0 - bevel) * (1.0 - bevel), 0.0));
            float slope = min((1.0 - bevel) / max(sqrt(max(1.0 - (1.0 - bevel) * (1.0 - bevel), 1e-4)), 1e-3), 3.0);
            float3 normal = normalize(float3(g * slope * 0.40, 1.0));
            float2 corner = max(abs(p - center) - (halfSize - float2(radius)), 0.0);
            float cornerBoost = clamp(length(corner) / max(radius, 1.0), 0.0, 1.0);
            float edge = 1.0 - h;

            // A real lens bends the image across its face, not only on a one-pixel rim.
            // Keep a gentle inward bulge through the pane, then add stronger normal-based
            // refraction at the bevel so wallpaper details visibly move under the glass.
            float2 panelPosition = (p - center) / max(halfSize, 1.0);
            float panelRadius = length(panelPosition);
            float2 faceBend = -panelPosition * (24.0 * uDpr) * smoothstep(0.04, 0.90, panelRadius);
            float2 rimBend = -normal.xy * 44.0 * uDpr * (1.0 + 0.9 * cornerBoost) * edge;
            float2 ripple = float2(sin(uTime * 1.2 + p.y * 0.012), cos(uTime * 1.05 + p.x * 0.012)) * 3.0 * uDpr * edge;
            float2 offset = faceBend + rimBend + ripple + uVel * edge * 0.65;

            // Separate RGB samples create a controlled chromatic split at the curved rim.
            float dispersion = (1.2 + 4.8 * edge + 1.5 * panelRadius) * uDpr;
            float3 color;
            color.r = backdrop(p + offset + normal.xy * dispersion).r;
            color.g = backdrop(p + offset).g;
            color.b = backdrop(p + offset - normal.xy * dispersion).b;
            float blur = mix(1.0, 5.5, edge) * uDpr;
            float3 soft = (backdrop(p + offset + float2(blur, 0.0)) + backdrop(p + offset - float2(blur, 0.0))
                         + backdrop(p + offset + float2(0.0, blur)) + backdrop(p + offset - float2(0.0, blur))) * 0.25;
            color = mix(color, soft, 0.10 + 0.24 * edge);
            color = color * mix(0.92, 1.0, h) + float3(0.035, 0.055, 0.075) + uPress * 0.018;

            // Soft reflected studio lights make the pane read as glass rather than a pasted crop.
            float2 faceUv = panelPosition * 0.5 + 0.5;
            float diagonal = faceUv.x * 0.72 + faceUv.y * 0.28;
            float sweepCenter = 0.32 + 0.10 * sin(uTime * 0.7);
            float glossSweep = exp(-pow((diagonal - sweepCenter) * 7.0, 2.0));
            float topReflection = exp(-pow((faceUv.y - 0.035) * 17.0, 2.0));
            float shimmer = 0.92 + 0.08 * sin(uTime * 1.25 + p.x * 0.009);
            float3 light1 = normalize(normalize(float3(-0.45, -0.62, 0.64)) + float3(0.0, 0.0, 1.0));
            float3 light2 = normalize(normalize(float3(0.55, 0.50, 0.64)) + float3(0.0, 0.0, 1.0));
            float spec1 = pow(max(dot(normal, light1), 0.0), 62.0) * shimmer;
            float spec2 = pow(max(dot(normal, light2), 0.0), 82.0) * 0.24;
            float fresnel = pow(1.0 - normal.z, 2.0);
            color = mix(color, float3(0.70, 0.88, 0.98), clamp(fresnel * 0.46 + edge * 0.07, 0.0, 0.34));
            color += float3(1.0) * (spec1 * 0.55 + spec2 + fresnel * 0.26 + glossSweep * 0.095 + topReflection * 0.045);
            color += float3(0.30, 0.75, 0.66) * (0.02 + 0.08 * edge);
            return half4(half3(clamp(color, 0.0, 1.0)), 1.0);
        }
    """.trimIndent()
}
