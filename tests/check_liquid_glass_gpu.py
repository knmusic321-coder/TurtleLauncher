#!/usr/bin/env python3
"""Guard the optional Backdrop-derived Android 13+ Liquid Glass renderer."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
java = root / "TurtleLauncher/src/main/java/com/endiq/turtlelauncher"
res = root / "TurtleLauncher/src/main/res"
settings = (java / "setting/AllSettings.kt").read_text()
renderer = (java / "utils/anim/Api33LiquidGlassShaders.kt").read_text()
drawable = (java / "utils/anim/GlassPaneDrawable.kt").read_text()
overlay = (java / "utils/anim/LiquidGlassOverlay.kt").read_text()
fragment = (java / "ui/fragment/settings/LiquidGlassSettingsFragment.kt").read_text()
layout = (res / "layout/settings_fragment_liquid_glass.xml").read_text()
workflow = (root / ".github/workflows/build.yml").read_text()
gradle = (root / "TurtleLauncher/build.gradle.kts").read_text()

checks = {
    "GPU setting defaults off": 'BooleanSettingUnit("liquidGlassGpu", false)' in settings,
    "AGSL implementation retains Kyant Apache copyright": "Copyright 2025 Kyant" in renderer,
    "modified-source notice identifies Backdrop 2.0.2": "AndroidLiquidGlass 2.0.2" in renderer and "Modified" in renderer,
    "rounded-rectangle refraction and SDF source exist": "RoundedRectRefractionWithDispersionShaderString" in renderer and "gradSdRoundedRect" in renderer,
    "default highlight source exists": "DefaultHighlightShaderString" in renderer,
    "shader state is owned per drawable": "private var gpuPainter: Api33LiquidGlassPainter?" in drawable and "RuntimeShader(Api33LiquidGlassShaders.RoundedRectRefractionWithDispersionShaderString)" in renderer,
    "GPU path gates toggle/API/hardware/backdrop/opacity": all(token in drawable for token in (
        "AllSettings.liquidGlassGpu.getValue()", "Build.VERSION.SDK_INT >= 33",
        "canvas.isHardwareAccelerated", "image != null", "!spec.opaque")),
    "input image is CLAMP sampled and mapped to pane-local coordinates": "TileMode.CLAMP" in drawable and "inputMatrix.setValues" in renderer,
    "uniform geometry, refraction sign and dispersion follow requested contract": all(token in renderer for token in (
        'setFloatUniform("offset", 0f, 0f)', 'setFloatUniform("refractionHeight", spec.bevel)',
        'setFloatUniform("refractionAmount", -spec.refraction)',
        'setFloatUniform("chromaticAberration", spec.dispersion * 2f)')),
    "GPU and CPU paths share gloss/tint/rim/hairline": "drawSharedFinish(canvas" in drawable and "drawSharedFinish(canvas, width, height, radius)" in drawable,
    "vibrancy and PLUS highlight are present": "ColorMatrixSaturation.VIBRANT" in drawable and "BlendMode.PLUS" in renderer,
    "GPU switch is API-gated with a user-facing reason": "Build.VERSION.SDK_INT < 33" in fragment and "setting_liquid_glass_gpu_requires_api33" in fragment,
    "Settings expose the GPU toggle": 'android:id="@+id/liquidGlassGpu"' in layout,
    "previous native overlay stays separate while the Compose core is enabled":
        "ComposeView" not in overlay and "compose = true" in gradle and "androidx.compose.material3:material3" in gradle,
    "workflow runs the GPU regression guard with the full check suite": "for CHECK in tests/check_*.py" in workflow,
}

failed = [name for name, passed in checks.items() if not passed]
if failed:
    print("Liquid Glass GPU checks failed:")
    for item in failed:
        print(f"  - {item}")
    raise SystemExit(1)
print(f"Liquid Glass GPU checks passed: {len(checks)} requirements")
