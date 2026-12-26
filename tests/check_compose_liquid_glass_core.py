#!/usr/bin/env python3
"""Static contract checks for the first Compose Liquid Glass core step."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
module = root / "TurtleLauncher"
source = module / "src/main/java/com/endiq/turtlelauncher/ui/liquidglass"
quality = (source / "GlassEnvironment.kt").read_text()
shader = (source / "Api33GlassShader.kt").read_text()
modifier = (source / "ModifierLiquidGlass.kt").read_text()
manager = (source / "GlassPerformanceManager.kt").read_text()
gradle = (module / "build.gradle.kts").read_text()
docs = (root / "docs/liquid-glass-compose-core.md").read_text()

checks = {
    "quality and modifier API": all(s in quality + modifier for s in ("HIGH", "MEDIUM", "LOW", "fun Modifier.liquidGlass(", "blurRadius: Dp", "refraction: Float", "highlightIntensity: Float")),
    "one shared backdrop via CompositionLocal": "LocalGlassBackdrop" in quality and "staticCompositionLocalOf<GlassBackdropSnapshot?>" in quality,
    "Backdrop shader uses RuntimeShader and bounded sampling": "RuntimeShader(LENS_SHADER)" in shader and "softSample" in shader and 'setInputShader("content"' in shader,
    "fringe and tilt highlight uniforms": all(s in shader for s in ("chromaticAberration", 'setFloatUniform("angle", tiltAngle)', "HIGHLIGHT_SHADER")),
    "quality fallback gates RenderEffect and API 33 shader": all(s in modifier for s in ("Build.VERSION.SDK_INT >= 33", "Build.VERSION.SDK_INT >= 31", "RenderEffect.createBlurEffect", "GlassQuality.LOW")),
    "preblur work runs off the main thread": "withContext(Dispatchers.Default)" in quality and "createPreblurredGlassBitmap" in quality,
    "device profile avoids pretending to query GPU globally": "gpuRendererInfo: () -> String?" in manager and "Android has no universal GPU query API" in manager,
    "DataStore defaults to fixed recommendation and requires opt-in AUTO": "GlassQualityMode.RECOMMENDED" in manager and "setQualityMode" in manager and "if (mode == GlassQualityMode.AUTO)" in manager,
    "DataStore preference persists auto/manual mode": "preferencesDataStore(name = \"liquid_glass_performance\")" in manager and "setQualityMode" in manager,
    "FPS sampling only runs after AUTO opt-in": "shouldRun && qualityMode.value == GlassQualityMode.AUTO" in manager and "MIN_ACCEPTABLE_FPS = 45f" in manager,
    "FPS threshold and sustained downgrade event": "MIN_ACCEPTABLE_FPS = 45f" in manager and "LOW_FPS_HOLD_MS = 3_000L" in manager and "GlassDowngradeEvent" in manager,
    "lifecycle and game hooks stop sensor/frame work": all(s in manager for s in ("bindLifecycle", "setGameRunning", "stopFrameSampling()", "stopTiltSensor()")),
    "Compose and Material3 pinned without toolchain bump": 'id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"' in gradle and 'compose-bom:2024.09.03' in gradle and 'androidx.compose.material3:material3' in gradle,
    "steps and Compose backdrop limitation documented": "Bước 1–2" in docs and "Compose không cung cấp backdrop blur native" in docs,
}

failed = [name for name, ok in checks.items() if not ok]
if failed:
    print("Compose Liquid Glass core checks failed:")
    for item in failed:
        print(f"  - {item}")
    raise SystemExit(1)
print(f"Compose Liquid Glass core checks passed: {len(checks)} requirements")
