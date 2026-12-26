#!/usr/bin/env python3
"""Guard Frame Pacing and the launcher-wide frosted-glass treatment.

Regressions this keeps out:

  * the "Frame Pacing" row existing in Settings while the flag only pre-touched the Java heap
    and never touched the game's swap interval. Pacing must write vsync on plus a cap that
    matches the display refresh, and must roll the values back on disable;
  * the setting being reachable only from the old optimization page, not Phone Settings;
  * the glass style going back to a still surface: the sheen has to be attached to both the
    launcher's island and the in-game menu panel, and both appearance switches must gate it.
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

# ── 3. one frosted-glass implementation, applied through all screen lifecycles ─
menu = read(main / "net/endiq/launcher/fragments/MainMenuFragment.java")
require(menu, "LiquidGlass.refresh(binding.getRoot())", "the launcher glass surfaces")
activity = read(main / "net/endiq/launcher/MainActivity.java")
require(activity, "LiquidGlass.panel(mGameMenuBinding.getRoot())",
        "the in-game menu glass surfaces")
base_activity = read(main / "com/endiq/turtlelauncher/ui/activity/BaseActivity.java")
require(base_activity, "LiquidGlass.refresh(getWindow().getDecorView())",
        "glass applied to every activity window")

glass = read(main / "com/endiq/turtlelauncher/utils/anim/LiquidGlass.kt")
overlay = read(main / "com/endiq/turtlelauncher/utils/anim/LiquidGlassOverlay.kt")
renderer = read(main / "com/endiq/turtlelauncher/utils/anim/Api33LiquidGlassShaders.kt")
drawable = read(main / "com/endiq/turtlelauncher/utils/anim/GlassPaneDrawable.kt")
for token, description in (
    ("fun effectsSuppressed(): Boolean", "the effect gate used by local UI motion"),
    ("fun panel(root: View?)", "the in-game menu using the shared glass treatment"),
    ("current?.dispose()", "the off switch restoring original surfaces"),
):
    require(glass, token, description)
for token, description in (
    ("private fun wantsGlass(view: View): Float?", "rounded-card detection across pages"),
    ("private fun collectSurfaces(view: View, output: MutableList<Pair<GlassSurface, GlassPaneDrawable>>)", "new/recycled cards picked up on refresh"),
    ("MAX_SNAPSHOT_DIMENSION", "bounded screenshot capture for the shared backdrop"),
    ("restoreOriginals()", "the off switch restoring original surfaces"),
    ("drawable.cornerRadii?.maxOrNull()", "cards with non-uniform rounded corners"),
    ("drawable.stateCount", "selector cards detected in every state"),
    ("roundedViewOutline(view)", "custom rounded cards detected from their outline"),
    ("class GlassCanvasView(context: Context) : View(context)", "native Android View rendering without Compose"),
):
    require(overlay, token, description)
require(renderer, "RuntimeShader(Api33LiquidGlassShaders.RoundedRectRefractionWithDispersionShaderString)",
        "the Backdrop-derived API 33+ refraction shader")
require(renderer, "DefaultHighlightShaderString", "the PLUS highlight shader")
require(drawable, "AllSettings.liquidGlassGpu.getValue()", "the opt-in GPU gate")
require(drawable, "canvas.isHardwareAccelerated", "hardware Canvas gating")
require(drawable, "spec.opaque", "opaque panes staying on the CPU path")
require(drawable, "TileMode.CLAMP", "clamped wallpaper sampling")
require(drawable, "ColorMatrixSaturation.VIBRANT", "fixed 1.5x vibrancy")
require(overlay, "FIXED_BLUR_DP", "fixed CPU backdrop softness without retired sliders")
require(drawable, "Color.argb(58, 17, 23, 28)", "the neutral charcoal glass veil")
require(drawable, "Color.argb(24, 238, 243, 247)", "the subtle neutral frost tint")

settings = read(main / "com/endiq/turtlelauncher/ui/fragment/settings/LiquidGlassSettingsFragment.kt")
settings_xml = read(res / "layout/settings_fragment_liquid_glass.xml")
all_settings = read(main / "com/endiq/turtlelauncher/setting/AllSettings.kt")
require(all_settings, 'BooleanSettingUnit("liquidGlass", false)', "Liquid Glass disabled by default")
require(all_settings, 'BooleanSettingUnit("liquidGlassGpu", false)', "GPU glass disabled by default")
require(settings, "SwitchSettingsWrapper", "the on/off switches")
require(settings, "Build.VERSION.SDK_INT < 33", "the GPU toggle disabled below API 33")
require(settings, "setting_liquid_glass_gpu_requires_api33", "the API requirement explanation")
require(settings_xml, 'android:id="@+id/liquidGlass"', "the Liquid Glass master toggle")
require(settings_xml, 'android:id="@+id/liquidGlassGpu"', "the opt-in GPU toggle")
for retired in ("liquidGlassBlur", "liquidGlassSaturation", "liquidGlassRefraction",
                "liquidGlassCornerRadius", "liquidGlassTint", "liquidGlassRim"):
    if retired in all_settings or retired in settings_xml:
        errors.append(f"retired Liquid Glass slider setting remains: {retired}")

for obsolete in ("LiquidGlassShader.kt", "LiquidGlassCardDrawable.kt", "LiquidSheen.kt",
                 "LiquidGlassComposeOverlay.kt", "Api33LiquidGlassRenderer.kt", "LiquidGlassDialog.kt"):
    if any(p.name == obsolete for p in (main / "com/endiq/turtlelauncher/utils/anim").rglob("*")):
        errors.append(f"superseded Liquid Glass implementation remains: {obsolete}")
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

# With the glass on, the launcher's own appearance knobs must stop reaching the screen.
require(read(main / "com/endiq/turtlelauncher/feature/theme/Appearance.kt"), "paneOwnsTheLook",
        "the launcher appearance knobs pausing while the glass is on")
transitions = read(main / "com/endiq/turtlelauncher/utils/anim/TurtleTransitions.kt")
require(transitions, "pageMotionAllowed() && !AllSettings.liquidGlass.getValue()",
        "non-page animations paused while glass is enabled")
require(transitions, "fun isPageTransitionEnabled(): Boolean = pageMotionAllowed()",
        "page transitions remaining available while glass is enabled")
require(read(main / "com/endiq/turtlelauncher/ui/miuix/MiuixSpring.kt"),
        "if (LiquidGlass.effectsSuppressed())", "control spring effects paused while glass is enabled")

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

print("Frame pacing and launcher-wide frosted glass checks passed.")
