#!/usr/bin/env python3
"""Guard the replacement Compose Glass core and the removal of the old global overlay."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
module = root / "TurtleLauncher"
main = module / "src/main/java/com/endiq/turtlelauncher"
res = module / "src/main/res"
workflow = (root / ".github/workflows/build.yml").read_text()
gradle = (module / "build.gradle.kts").read_text()
launcher_settings = (main / "ui/fragment/settings/LauncherSettingsFragment.kt").read_text()
launcher_layout = (res / "layout/settings_fragment_launcher.xml").read_text()
hub_layout = (res / "layout/fragment_settings.xml").read_text()
all_settings = (main / "setting/AllSettings.kt").read_text()
manager = (main / "ui/liquidglass/GlassPerformanceManager.kt").read_text()
modifier = (main / "ui/liquidglass/ModifierLiquidGlass.kt").read_text()
shader = (main / "ui/liquidglass/Api33GlassShader.kt").read_text()
panel = (main / "ui/liquidglass/LiquidGlassSettingsPanel.kt").read_text()

obsolete = (
    "utils/anim/LiquidGlass.kt",
    "utils/anim/LiquidGlassOverlay.kt",
    "utils/anim/GlassPaneDrawable.kt",
    "utils/anim/Api33LiquidGlassShaders.kt",
    "ui/fragment/settings/LiquidGlassSettingsFragment.kt",
)
checks = {
    "new setting uses a separate opt-in preference, old state cannot auto-enable it":
        'BooleanSettingUnit("liquidGlassEnabled", false)' in all_settings and "AllSettings.liquidGlass," not in launcher_settings,
    "standalone Liquid Glass row is gone from Settings hub": "liquid_glass_settings_row" not in hub_layout,
    "new Compose panel is embedded in Launcher Settings": 'android:id="@+id/liquid_glass_panel"' in launcher_layout and "LiquidGlassSettingsPanel(" in launcher_settings,
    "panel uses Compose modifier and shared backdrop environment": "Modifier.liquidGlass(" in panel and "LiquidGlassEnvironment(manager, backdrop)" in panel,
    "quality choices are persisted through DataStore": 'preferencesDataStore(name = "liquid_glass_performance")' in manager and "setQualityMode(choice)" in panel,
    "auto downgrade is opt-in and sampling requires enabled feature": "GlassQualityMode.RECOMMENDED" in manager and "qualityMode.value == GlassQualityMode.AUTO" in manager and "glassEnabled && !gameRunning" in manager,
    "45 FPS for three seconds emits downgrade notice": "MIN_ACCEPTABLE_FPS = 45f" in manager and "LOW_FPS_HOLD_MS = 3_000L" in manager and "liquid_glass_downgrade_notice" in panel,
    "device recommendation and supported API fallbacks remain in core": "fun recommend(profile: GlassDeviceProfile)" in manager and "Build.VERSION.SDK_INT >= 33" in modifier and "Build.VERSION.SDK_INT >= 31" in modifier,
    "AGSL lens and highlight remain in new package": "RuntimeShader(LENS_SHADER)" in shader and "HIGHLIGHT_SHADER" in shader and "chromaticAberration" in shader,
    "Compose and Material3 dependencies stay pinned": 'id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"' in gradle and "androidx.compose.material3:material3" in gradle,
    "native regression suite includes this guard": "for CHECK in tests/check_*.py" in workflow,
}
for path in obsolete:
    checks[f"legacy implementation removed: {path}"] = not (main / path).exists()

failed = [name for name, ok in checks.items() if not ok]
if failed:
    print("Liquid Glass replacement checks failed:")
    for item in failed:
        print(f"  - {item}")
    raise SystemExit(1)
print(f"Liquid Glass replacement checks passed: {len(checks)} requirements")
