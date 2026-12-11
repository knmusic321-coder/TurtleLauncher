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

# ── 3. the sheen moves, on both surfaces, gated by appearance ─────────────────
sheen = read(main / "com/endiq/turtlelauncher/utils/anim/LiquidSheen.kt")
require(sheen, "ValueAnimator.INFINITE", "the looping sheen")
require(sheen, "view.overlay.add(sheen)", "the sheen drawn above the surface's children")
require(sheen, "AllSettings.animation.getValue()", "the animations gate")
require(sheen, "addRoundRect", "the sheen staying inside the surface's corners")

menu = read(main / "net/endiq/launcher/fragments/MainMenuFragment.java")
require(menu, "LiquidGlass.refresh(binding.getRoot())", "the launcher glass surfaces")

activity = read(main / "net/endiq/launcher/MainActivity.java")
require(activity, "LiquidGlass.panel(mGameMenuBinding.getRoot())",
        "the in-game menu glass surfaces")

# The surfaces themselves have to change, not only the light on top of them.
glass = read(main / "com/endiq/turtlelauncher/utils/anim/LiquidGlass.kt")
require(glass, "TransitionDrawable", "the cross-fade between the original and the glass surface")
require(glass, "LiquidSheen.setEnabled(view, radiusDp, false)", "the sheen removed with the glass")
require(glass, "LiquidSheen.setEnabled(view, radiusDp, true)", "the sheen added with the glass")
require(glass, "GlassPaneDrawable.spec(side, radius, light = light(paper?.blurred, slice))",
        "the pane taking the wallpaper and its light when there is one")
require(glass, "private fun light(picture: Bitmap?",
        "the backdrop's average light reaching the pane")
require(glass, "private fun want(view: View): Float?", "every rounded card on a screen turning to glass")
require(glass, "is StateListDrawable -> cornerOf(drawable.current)",
        "selector backgrounds being measured for their corner radius")
require(glass, "fun panel(root: View?)", "the in-game menu going through the same path")
require(glass, "fadeOut(view)", "the switch taking the glass off the surface again")
require(glass, "R.id.play_button", "the Play button turning into glass")
require(glass, "startTransition(260)", "the in-place cross-fade")
require(glass, "liquidGlassBlurRadius", "the blur slider reaching the sampled wallpaper")

# The pane has to look like glass on any phone: a light face when no wallpaper can be
# sampled, and every advanced value driving one of its layers.
pane = read(main / "com/endiq/turtlelauncher/utils/anim/GlassPaneDrawable.kt")
require(pane, "private val wallpaper: Bitmap?", "a pane that still draws without a wallpaper")
require(pane, "private fun sdf", "the rounded-rect SDF the lens is built on")
require(pane, "private fun channel", "bilinear sampling of the wallpaper under the rim")
require(pane, "pow(-falloff)", "the inverse-power refraction profile")
require(pane, "dispersion * slope", "the chromatic fringe at the rim")
require(pane, "private fun glow(opacity: Float)", "the reflections taking the backdrop's colour")
for knob in ("liquidGlassEdgeIntensity", "liquidGlassEdgeDistance", "liquidGlassRimIntensity",
             "liquidGlassRimDistance", "liquidGlassBaseIntensity", "liquidGlassBaseDistance",
             "liquidGlassCornerBoost", "liquidGlassTintOpacity", "liquidGlassFalloff",
             "liquidGlassDispersion", "liquidGlassGloss", "liquidGlassSpecular",
             "liquidGlassReflection"):
    require(pane, knob, f"the {knob} slider reaching the pane")

# The sheet has to show the pane it is editing, from the drafts, while a slider moves.
dialog = read(main / "com/endiq/turtlelauncher/ui/dialog/LiquidGlassDialog.kt")
require(dialog, "preview.background = GlassPaneDrawable(",
        "the live preview redrawn from the draft values")
require(dialog, "spec(knobs, side.toFloat()", "the preview built from the drafts")
require(dialog, "repaint()", "the preview following the slider")
require(dialog, "MiuixSwitch", "the on/off switch inside the advanced sheet")

# Two panes, both on screen at once: the preview on the left, the parameters on the right.
# The pane used to sit above one long list, which meant the preview was visible but the sliders
# ran off the bottom, and a scroll could start on a slider and change the wrong value.
require(dialog, "val previewColumn", "the preview in a column of its own")
require(dialog, "val body = LinearLayout(activity).apply {\n            orientation = LinearLayout.HORIZONTAL",
        "the sheet split into two side-by-side panes")
require(dialog, "body.addView(previewColumn, LinearLayout.LayoutParams(0, MATCH, 1f)",
        "the preview beside the parameters rather than above them")
require(dialog, "body.addView(scroll, LinearLayout.LayoutParams(0, MATCH, 1f))",
        "only the parameters scrolling, in their own column")
# Empty space at the top and bottom of the parameter column: a flick has to be able to start on
# bare glass, not on a thumb, or the list is scrolled by accident while aiming at a slider.
require(dialog, "LinearLayout.LayoutParams(MATCH, dp(activity, 18))",
        "breathing room around the sliders so a drag can start off a thumb")
require(dialog, "requestDisallowInterceptTouchEvent(true)",
        "a slider keeping the gesture instead of handing it to the scrolling column")

# Group 16: both layouts are arranged by hand on the live screens.
tuning = read(main / "com/endiq/turtlelauncher/utils/anim/LayoutTuning.kt")
require(tuning, "R.id.play_layout", "the launch panel being draggable")
require(tuning, "R.id.quick_actions_rail", "the dock being draggable")
require(tuning, "R.id.tab_btn_debug", "the in-game menu pieces being draggable")
require(tuning, "ScaleGestureDetector", "pinch to resize")
require(tuning, "setOnTouchListener", "the pieces taking the gesture")
require(tuning, "private fun hide(view: View)", "taking a piece off the screen")
require(tuning, ".putBoolean(key(view.id, \"h\"), true)", "the hidden piece staying hidden")
require(tuning, "private fun addSheet", "putting a hidden piece back")
require(tuning, "private fun clampX", "a piece never leaving its parent")
require(tuning, "isAttachedToWindow && root.isShown", "the editor waiting for the screen it is editing")
require(tuning, "requestDisallowInterceptTouchEvent", "a drag not being stolen by a scrolling parent")
require(tuning, "LOCK_MODE_LOCKED_OPEN", "the in-game drawer staying open while a piece is dragged")
require(tuning, "private fun openPanel", "the tuning panel opening on hold and from Settings")
require(tuning, "layout_editor_item_title", "the panel naming the piece it tunes")
require(tuning, "MiuixSwitch", "a switch per piece inside the panel")
require(tuning, "layout_editor_piece_list", "the panel listing every piece")
require(tuning, "layout_editor_opacity_title", "opacity beside size and position")
require(tuning, "fun openGameMenu", "the in-game panel opening without a running game")
require(tuning, "AllSettings.directLayoutEditing.getValue()", "the master switch gating the editor")
require(tuning, "popBackStack(null, 0)", "walking back to the home screen instead of closing it")
require(tuning, "onViewDetachedFromWindow", "the editor ending with the screen it edits")
require(read(root / "TurtleLauncher/src/main/java/com/endiq/turtlelauncher/setting/AllSettings.kt"),
        'BooleanSettingUnit("directLayoutEditing", true)', "the layout lock switch")
require(read(res / "layout/settings_fragment_layout_tuning.xml"),
        '@+id/layoutTuningGame_layout', "the in-game layout row")
require(read(root / "TurtleLauncher/src/main/java/net/endiq/launcher/MainActivity.java"), "LayoutTuning",
        "the in-game menu applying the layout values")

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
