#!/usr/bin/env python3
"""Guard Frame Pacing and the liquid-glass sheen.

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

# ── 3. the playground shader is the only Liquid Glass implementation ─────────
sheen = read(main / "com/endiq/turtlelauncher/utils/anim/LiquidSheen.kt")
require(sheen, "ValueAnimator.INFINITE", "the optional looping surface sheen")
require(sheen, "view.overlay.add(sheen)", "the sheen drawn above the surface's children")
require(sheen, "AllSettings.animation.getValue()", "the animations gate")
require(sheen, "addRoundRect", "the sheen staying inside the surface's corners")

menu = read(main / "net/endiq/launcher/fragments/MainMenuFragment.java")
require(menu, "LiquidGlass.refresh(binding.getRoot())", "the launcher glass surfaces")

activity = read(main / "net/endiq/launcher/MainActivity.java")
require(activity, "LiquidGlass.panel(mGameMenuBinding.getRoot())",
        "the in-game menu glass surfaces")

glass = read(main / "com/endiq/turtlelauncher/utils/anim/LiquidGlass.kt")
require(glass, "TransitionDrawable", "the cross-fade between original and glass backgrounds")
require(glass, "LiquidGlassCardDrawable(", "the playground shader adapted to card backgrounds")
require(glass, "BACKDROP_DOWNSAMPLE", "fixed shader quality without an advanced setting")
require(glass, "private fun want(view: View): Float?", "rounded cards being converted to glass")
require(glass, "fun panel(root: View?)", "the in-game menu using the same glass adapter")
require(glass, "fadeOut(view)", "the switch taking glass off the surface")
require(glass, "R.id.play_button", "the Play button getting the glass treatment")

card = read(main / "com/endiq/turtlelauncher/utils/anim/LiquidGlassCardDrawable.kt")
require(card, "RuntimeShader(LiquidGlassShader.AGSL)", "the playground AGSL running on each card")
require(card, "setInputShader(\"uBackdrop\", input)", "the shader sampling the wallpaper crop")
require(card, "matrix.setRectToRect(src, dst, Matrix.ScaleToFit.FILL)",
        "the wallpaper crop mapped source-to-card")
require(card, "override fun onStateChange(state: IntArray)", "the press spring on glass surfaces")

shader = read(main / "com/endiq/turtlelauncher/utils/anim/LiquidGlassShader.kt")
for token in ("uniform float uTime", "uniform float uPress", "sdRoundRect", "uBackdrop.eval(p)",
              "float3 normal", "float spec1", "float fresnel", "float2 faceBend",
              "float dispersion", "float glossSweep", "float topReflection"):
    require(shader, token, f"playground shader feature {token}")

settings = read(main / "com/endiq/turtlelauncher/ui/fragment/settings/LiquidGlassSettingsFragment.kt")
settings_xml = read(res / "layout/settings_fragment_liquid_glass.xml")
require(settings, "AllSettings.liquidGlass", "the single Liquid Glass setting")
require(settings, "SwitchSettingsWrapper", "the on/off switch binding")
require(settings_xml, 'android:id=\"@+id/liquidGlass\"', "the only Liquid Glass control")
for obsolete in ("Advanced", "Reset", "LiquidGlassDialog", "liquidGlassEdgeIntensity",
                 "liquidGlassBlurRadius", "liquidGlassReduceTransparency"):
    if obsolete in settings or obsolete in settings_xml or obsolete in glass:
        errors.append(f"obsolete advanced Liquid Glass setting remains: {obsolete}")
if (main / "com/endiq/turtlelauncher/ui/dialog/LiquidGlassDialog.kt").exists():
    errors.append("the removed advanced Liquid Glass dialog still exists")
if (main / "com/endiq/turtlelauncher/utils/anim/GlassPaneDrawable.kt").exists():
    errors.append("the superseded GlassPaneDrawable still exists")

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

print("Frame pacing and liquid glass are wired through launch, Phone Settings and both surfaces.")
