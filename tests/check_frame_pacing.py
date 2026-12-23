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
overlay = read(main / "com/endiq/turtlelauncher/utils/anim/LiquidGlassComposeOverlay.kt")
renderer = read(main / "com/endiq/turtlelauncher/utils/anim/Api33LiquidGlassRenderer.kt")
for token, description in (
    ("fun effectsSuppressed(): Boolean", "the effect gate used by local UI motion"),
    ("fun panel(root: View?)", "the in-game menu using the shared glass treatment"),
    ("current?.dispose()", "the off switch restoring original surfaces"),
):
    require(glass, token, description)
for token, description in (
    ("private fun wantsGlass(view: View): Float?", "rounded-card detection across pages"),
    ("private fun collectSurfaces(view: View, output: MutableList<GlassSurface>)", "new/recycled cards picked up on refresh"),
    ("AllSettings.liquidGlassBlur.getValue()", "the user-selected blur strength"),
    ("MAX_SNAPSHOT_DIMENSION", "bounded screenshot capture for the shared backdrop"),
    ("restoreOriginals()", "the off switch restoring card backgrounds"),
    ("drawable.cornerRadii?.maxOrNull()", "cards with non-uniform rounded corners"),
    ("drawable.stateCount", "selector cards detected in every state"),
    ("roundedViewOutline(view)", "custom rounded cards detected from their outline"),
):
    require(overlay, token, description)
require(renderer, "RuntimeShader(AGSL)", "the API 33+ AGSL glass renderer")
require(renderer, "uRefraction", "screen-space edge refraction")
require(renderer, "uBackdrop.eval", "the real Activity backdrop sampled by the shader")
require(overlay, "canvas.drawBitmap(backdropImage, source, rect, imagePaint)",
        "the API 26-32 screenshot-backed fallback")
require(overlay, "softenedBackdrop", "the minSdk-compatible softened screenshot fallback")
require(overlay, "Color.argb(58, 17, 23, 28)", "the neutral charcoal glass veil")
require(overlay, "Color.argb(24, 238, 243, 247)", "the subtle neutral frost tint")

settings = read(main / "com/endiq/turtlelauncher/ui/fragment/settings/LiquidGlassSettingsFragment.kt")
settings_xml = read(res / "layout/settings_fragment_liquid_glass.xml")
all_settings = read(main / "com/endiq/turtlelauncher/setting/AllSettings.kt")
require(all_settings, 'BooleanSettingUnit("liquidGlass", false)', "Liquid Glass disabled by default")
require(all_settings, 'IntSettingUnit("liquidGlassBlur", 15)', "persisted blur radius in tenths of dp")
require(all_settings, 'IntSettingUnit("liquidGlassSaturation", 100)', "persisted saturation control")
require(all_settings, 'IntSettingUnit("liquidGlassRefraction", 120)', "persisted refraction control")
require(all_settings, 'IntSettingUnit("liquidGlassCornerRadius", 32)', "persisted corner-radius control")
require(all_settings, 'IntSettingUnit("liquidGlassTint", 12)', "persisted opacity control")
require(all_settings, 'IntSettingUnit("liquidGlassRim", 70)', "persisted rim-light control")
require(settings, "SwitchSettingsWrapper", "the on/off switch")
require(settings, "private fun bindSlider(", "the shared six-control slider binder")
for name, maximum in (("Blur", 150), ("Saturation", 200), ("Refraction", 120),
                      ("CornerRadius", 120), ("Tint", 50), ("Rim", 100)):
    require(settings_xml, f'android:id="@+id/liquidGlass{name if name != "Blur" else "Blur"}"',
            f"the {name} slider")
    require(settings_xml, f'android:max="{maximum}"', f"the {name} slider range")
require(settings_xml, 'android:id="@+id/liquidGlass"', "the Liquid Glass toggle")

for obsolete in ("LiquidGlassShader.kt", "LiquidGlassCardDrawable.kt", "LiquidSheen.kt",
                 "GlassPaneDrawable.kt", "LiquidGlassDialog.kt"):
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
