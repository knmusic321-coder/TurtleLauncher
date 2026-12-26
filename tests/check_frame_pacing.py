#!/usr/bin/env python3
"""Guard game frame pacing and the relocated Compose Liquid Glass preview.

Checks cover the actual options.txt pacing writes, the Phone Settings switch, the new
Launcher Settings Compose panel, default-off quality behavior, and removal of the former
window-wide View/Canvas renderer and its standalone Settings page.
"""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
main = root / "TurtleLauncher/src/main/java"
res = root / "TurtleLauncher/src/main/res"

errors = []


def read(path: Path) -> str:
    return path.read_text()


def require(text: str, needle: str, what: str) -> None:
    if needle not in text:
        errors.append(f"missing {what}: {needle}")


# ── 1. real pacing, not a heap pre-touch ──────────────────────────────────────
pacing = read(main / "com/endiq/turtlelauncher/launch/FramePacing.kt")
require(pacing, "fun targetFps(context: Context): Int", "the display-refresh target")
require(pacing, "defaultDisplay.refreshRate", "the panel refresh read")
require(pacing, "fun desiredCapFps(context: Context): Int", "the cap used at launch")

fps = read(main / "com/endiq/turtlelauncher/launch/GameFpsOptions.kt")
require(fps, "fun apply(gameDir: File, uncapped: Boolean, pacingFps: Int = 0)", "the pacing-aware writer")
require(fps, '"enableVsync" to "true"', "vsync switched on by pacing")
require(fps, 'pacingFps.toString()', "the refresh-matched FPS cap")
require(fps, "APPLIED_SUFFIX", "the applied-value record so rollback is safe")

launch = read(main / "com/endiq/turtlelauncher/launch/LaunchGame.kt")
require(launch, "FramePacing.desiredCapFps(context)", "the launch path asking for the cap")
require(launch, "GameFpsOptions.apply(gameDir, uncapped, pacingCap)", "the cap reaching options.txt")
if "applyUncappedFpsOptions" in launch:
    errors.append("LaunchGame still calls the old uncapped-only writer name")

# ── 2. the row lives in Phone Settings ────────────────────────────────────────
phone_xml = read(res / "layout/settings_fragment_phone.xml")
for view in ("framePacing_layout", "framePacing_title", "framePacing_summary", "framePacing"):
    require(phone_xml, f'android:id="@+id/{view}"', f"Phone Settings row part {view}")
require(phone_xml, "@string/setting_fps_frame_pacing_title", "the row title")

phone = read(main / "com/endiq/turtlelauncher/ui/fragment/settings/PhoneSettingsFragment.kt")
require(phone, "AllSettings.framePacing, binding.framePacingLayout, binding.framePacing",
        "the Phone Settings switch binding")
require(phone, "FramePacing.targetFps(requireContext())", "the summary showing the real cap")
require(phone, "binding.framePacing.isChecked = AllSettings.framePacing.getValue()",
        "the toggle refresh after a benchmark")

# ── 3. the old global overlay is removed; the new Compose preview lives in Launcher Settings ──
settings_hub = read(res / "layout/fragment_settings.xml")
if "liquid_glass_settings_row" in settings_hub:
    errors.append("Liquid Glass still has a separate row in the Settings hub")
launcher_xml = read(res / "layout/settings_fragment_launcher.xml")
require(launcher_xml, "androidx.compose.ui.platform.ComposeView", "the Compose panel inside Launcher Settings")
require(launcher_xml, 'android:id="@+id/liquid_glass_panel"', "the embedded glass panel")
launcher_settings = read(main / "com/endiq/turtlelauncher/ui/fragment/settings/LauncherSettingsFragment.kt")
require(launcher_settings, "LiquidGlassSettingsPanel(", "the new Compose settings controls")
require(launcher_settings, "AllSettings.liquidGlassEnabled.put(enabled).save()", "the persisted feature switch")
require(launcher_settings, "glassManager.bindLifecycle(viewLifecycleOwner)", "the glass manager respecting screen lifecycle")
all_settings = read(main / "com/endiq/turtlelauncher/setting/AllSettings.kt")
require(all_settings, 'BooleanSettingUnit("liquidGlassEnabled", false)', "new glass preview off by default")
manager = read(main / "com/endiq/turtlelauncher/ui/liquidglass/GlassPerformanceManager.kt")
require(manager, "GlassQualityMode.RECOMMENDED", "automatic downgrade off by default")
require(manager, "MIN_ACCEPTABLE_FPS = 45f", "the opt-in low-FPS threshold")
require(manager, "LOW_FPS_HOLD_MS = 3_000L", "the sustained low-FPS window")
require(manager, "setGlassEnabled(enabled: Boolean)", "glass sampling disabled with the master switch")
panel = read(main / "com/endiq/turtlelauncher/ui/liquidglass/LiquidGlassSettingsPanel.kt")
require(panel, "Modifier.liquidGlass(", "the new preview using the Compose glass modifier")
require(panel, "manager.setQualityMode(choice)", "quality choices saved through DataStore")

for obsolete in (
    "com/endiq/turtlelauncher/utils/anim/LiquidGlass.kt",
    "com/endiq/turtlelauncher/utils/anim/LiquidGlassOverlay.kt",
    "com/endiq/turtlelauncher/utils/anim/GlassPaneDrawable.kt",
    "com/endiq/turtlelauncher/utils/anim/Api33LiquidGlassShaders.kt",
    "com/endiq/turtlelauncher/ui/fragment/settings/LiquidGlassSettingsFragment.kt",
):
    if (main / obsolete).exists():
        errors.append(f"legacy standalone glass implementation remains: {obsolete}")
for old_call in ("LiquidGlass.refresh(", "LiquidGlass.panel(", "LiquidGlass.pause(", "LiquidGlass.dispose("):
    for filename in (
        "net/endiq/launcher/fragments/MainMenuFragment.java",
        "net/endiq/launcher/MainActivity.java",
        "com/endiq/turtlelauncher/ui/activity/BaseActivity.java",
    ):
        if old_call in read(main / filename):
            errors.append(f"legacy global glass hook remains in {filename}")

for layout in ("fragment_ai_chat.xml", "fragment_download_resource.xml", "fragment_versions_list.xml",
               "fragment_install_game.xml", "fragment_mods.xml"):
    body = read(res / "layout" / layout)
    if all(token not in body for token in ("background_card", "background_grid_card", "background_item")):
        errors.append(f"expected a rounded card surface in {layout}")

# The in-game HUD is back to the v30 single window, hosted in the content view so the game
# keeps every touch that misses the screenshot button.
wrapper = read(main / "com/endiq/turtlelauncher/ui/subassembly/view/GameMenuViewWrapper.kt")
require(wrapper, "R.layout.view_game_info_hud", "the one HUD layout")
require(wrapper, "content.addView(view", "the HUD placed in the content view")
if "LayoutTuning" in wrapper:
    errors.append("GameMenuViewWrapper.kt: the layout editor is back in the HUD")

# ── 4. the description matches what the switch does ──────────────────────────
english = read(res / "values/strings.xml")
vietnamese = read(res / "values-vi/strings.xml")
require(english, 'name="setting_fps_frame_pacing_target"', "the English cap summary")
require(vietnamese, 'name="setting_fps_frame_pacing_target"', "the Vietnamese cap summary")
if "Pre-touches eligible Java heaps" in english:
    errors.append("the frame pacing description still describes heap pre-touching")

if errors:
    print("Frame pacing / liquid glass check failed:")
    for error in errors:
        print(f"  - {error}")
    raise SystemExit(1)

print("Frame pacing and relocated Compose glass checks passed.")
