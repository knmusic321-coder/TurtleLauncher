#!/usr/bin/env python3
"""Guard "Adjust in the game menu", rebuilt as direct manipulation.

The old in-game layout panel was a list of pieces beside four offset sliders per piece
("horizontal offset -32 dp"): the user had to describe an arrangement in numbers for a screen
they could not see. The replacement draws the menu in a preview and lets the pieces be dragged
and pinched where they land.

This check keeps the replacement from silently reverting:

  * the entry point the settings row and the in-game drag handle both call still opens the
    direct-manipulation panel (not a slider sheet);
  * the panel draws a preview, tracks drag and pinch, and offers a switch per piece;
  * the layout is stored as fractions in the settings unit that already existed
    (``hudModulePositions``) instead of a second private preferences file;
  * the model still lists the modules the in-game renderer actually draws;
  * no slider writes the settings file on every progress tick (that is what made the first
    version of this panel lose the piece under the user's finger);
  * the in-game renderer actually reads the saved layout, and still explains what it cannot do.

The last point is a known gap, recorded on purpose. All twelve HUD modules live in one vertical
``LinearLayout`` inside one floating window, so per-module free placement needs one window per
module - eleven overlays instead of one, each intercepting touch in its own band. That is a
rewrite of the HUD window with a real device to test on, so the panel draws free placement and
the in-game HUD applies scale, opacity and the anchor corner. If someone later collapses this to
"only the panel looks right", the check below fails instead of shipping a layout that lies.
"""
from pathlib import Path
import re

repo = Path(__file__).resolve().parents[1]
main = repo / "TurtleLauncher/src/main"
java = main / "java"
res = main / "res"

errors = []


def read(path: Path) -> str:
    if not path.is_file():
        errors.append(f"missing file: {path.relative_to(repo)}")
        return ""
    return path.read_text(encoding="utf-8")


tuning = read(java / "com/endiq/turtlelauncher/utils/anim/LayoutTuning.kt")
panel = read(java / "com/endiq/turtlelauncher/utils/anim/MenuTuningPanel.kt")
model = read(java / "com/endiq/turtlelauncher/utils/anim/MenuTuningModel.kt")
settings = read(java / "com/endiq/turtlelauncher/setting/AllSettings.kt")
strings = read(res / "values/strings.xml")
vietnamese = read(res / "values-vi/strings.xml")
unit_test = read(
    repo / "TurtleLauncher/src/test/java/com/endiq/turtlelauncher/utils/anim/MenuTuningModelTest.kt"
)

# ── 1. The entry point opens the new panel ────────────────────────────────────
if "fun openGameMenu" not in tuning:
    errors.append("LayoutTuning.kt: the in-game entry point openGameMenu is gone")
if "MenuTuningPanel.show(activity)" not in tuning:
    errors.append(
        "LayoutTuning.kt: openGameMenu must hand over to MenuTuningPanel, or the settings row "
        "and the in-game drag handle keep opening the old slider sheet"
    )
# The slider sheet must not still be reachable from that entry point.
if "openPanel(activity, GAME, null)" in tuning:
    errors.append(
        "LayoutTuning.kt: the in-game entry point still opens the offset-slider sheet, so there "
        "are two editors writing the same layout"
    )

# ── 2. The panel is direct manipulation ──────────────────────────────────────
for needle, what in (
    ("onDraw(canvas: Canvas)", "a drawn preview of the menu"),
    ("ScaleGestureDetector", "pinch-to-resize on the preview"),
    ("MotionEvent.ACTION_MOVE", "dragging a piece in the preview"),
    ("onChanged(piece.key", "the drag landing in the stored layout"),
    ("MiuixSwitch", "a switch per piece"),
    ("MenuTuningModel.isVisible", "the switches reflecting the real settings"),
    ("menu_tuning_tab_hud", "the HUD tab chip"),
    ("menu_tuning_position", "the X% / Y% readout the preview updates"),
):
    if needle not in panel:
        errors.append(f"MenuTuningPanel.kt: missing {what} (`{needle}`)")

# The readout has to follow a drag, or dragging looks like it did nothing.
if "onPreviewDragged" not in panel:
    errors.append("MenuTuningPanel.kt: the X/Y readout is not updated from a preview drag")

# Sliders must not rebuild themselves mid-gesture (the bug in the first version), and must not
# persist on every tick.
if "renderDetail()" in panel.split("private fun sliderRow", 1)[0].split("onValue = {", 1)[-1][:400]:
    errors.append("MenuTuningPanel.kt: a slider still rebuilds the detail column while moving")
if "fun persist()" not in panel:
    errors.append("MenuTuningPanel.kt: slider changes never reach the settings file")
if "onReleased = { persist() }" not in panel:
    errors.append("MenuTuningPanel.kt: the layout must be saved when the gesture ends")

# ── 3. The model is the single table of pieces ───────────────────────────────
for needle, what in (
    ("val HUD_PIECES", "the HUD module table"),
    ("val MENU_PIECES", "the menu surface table"),
    ("fun decode(", "reading the stored layout"),
    ("fun encode(", "writing the stored layout"),
    ("fun sanitize(", "clamping a stored value"),
    ("MIN_SCALE", "a scale floor"),
    ("MIN_ALPHA", "an opacity floor"),
):
    if needle not in model:
        errors.append(f"MenuTuningModel.kt: missing {what} (`{needle}`)")

# Every module the in-game renderer reads must be arrangeable here.
renderer_modules = (
    "fps", "cps", "ping", "keystrokes", "mousestrokes", "ram_graph",
    "system_resources", "memory", "stopwatch", "playtime", "time", "screenshot",
)
for key in renderer_modules:
    if f'Piece("{key}"' not in model:
        errors.append(f"MenuTuningModel.kt: module '{key}' is drawn in game but not arrangeable")

# ── 4. Storage reuses the existing setting, not a new preferences file ───────
if 'StringSettingUnit("hudModulePositions"' not in settings:
    errors.append("AllSettings.kt: hudModulePositions is gone - the layout has nowhere to live")
if "AllSettings.hudModulePositions" not in model:
    errors.append("MenuTuningModel.kt: the layout must be stored in hudModulePositions")
if "getSharedPreferences" in model:
    errors.append(
        "MenuTuningModel.kt: the layout must not move to a private preferences file - it has to "
        "travel with a settings backup and be readable by the in-game renderer"
    )

# ── 5. The strings the panel renders exist in both languages, with the same placeholders ──
for key in (
    "menu_tuning_tab_hud", "menu_tuning_tab_menu", "menu_tuning_title", "menu_tuning_desc",
    "menu_tuning_preview_title", "menu_tuning_preview_hint", "menu_tuning_preview_empty",
    "menu_tuning_scale", "menu_tuning_opacity", "menu_tuning_position",
    "menu_tuning_reset_piece", "menu_tuning_reset_all", "menu_tuning_done",
    "menu_tuning_saved", "menu_tuning_not_running",
    "hud_editor_hint", "hud_editor_done", "hud_editor_cancel",
    "menu_tuning_drag_in_game", "menu_tuning_drag_in_game_desc",
):
    if f'name="{key}"' not in strings:
        errors.append(f"res/values/strings.xml: missing '{key}'")
    if f'name="{key}"' not in vietnamese:
        errors.append(f"res/values-vi/strings.xml: missing '{key}'")

# ── 6. The in-game HUD reads what the panel writes ──────────────────────────
#
# The first version of this feature arranged a layout the game could not reproduce: all twelve
# modules still lived in one vertical LinearLayout in one window, so the settings preview drew
# them apart and the game stacked them. The module registry below is what closed that gap, and
# these assertions are what stop it from coming back.
renderer = read(java / "com/endiq/turtlelauncher/ui/subassembly/view/GameMenuViewWrapper.kt")

for needle, what in (
    ("private fun buildHudWindows()",
     "one floating window per module - without it the game cannot show what the panel arranges"),
    ("isClickable = false",
     "a module not consuming touches - a clickable view eats the tap even with no listener"),
    ("private val moduleViews", "the live module views"),
    ("private val moduleWindows", "the handle to move each module's window"),
    ("HudModules.position(",
     "a stored fraction being turned back into a screen position"),
    ("fun openHudEditor()", "the in-game editor being reachable from the running menu"),
):
    if needle not in renderer:
        errors.append(f"GameMenuViewWrapper.kt: missing {what} (`{needle}`)")

if "MenuTuningModel.load()" not in renderer:
    errors.append("GameMenuViewWrapper.kt: the HUD never reads hudModulePositions")

# Every module must have its own layout file: that file is the module.
#
# The key -> layout map is looked up in one place only (HudModules.layoutOf), because the tuning
# preview measures that same file to draw the module at its real size. A second copy of the map
# in the renderer is how the preview and the game drifted apart in the first place, so its
# absence is asserted rather than tolerated.
hud_modules = read(java / "com/endiq/turtlelauncher/utils/anim/HudModules.kt")
layout = res / "layout"
for key in renderer_modules:
    module_layout = layout / f"hud_module_{key}.xml"
    if not module_layout.is_file():
        errors.append(f"res/layout/hud_module_{key}.xml is missing - the module has no window")
    elif f"hud_module_{key}" not in hud_modules:
        errors.append(f"HudModules.kt: module '{key}' has no layout in layoutOf()")

if "HudModules.layoutOf(key)" not in renderer:
    errors.append("GameMenuViewWrapper.kt: modules are not inflated through HudModules.layoutOf")

if "HudModules.layoutOf(piece.key)" not in read(
    java / "com/endiq/turtlelauncher/utils/anim/MenuTuningPanel.kt"
):
    errors.append("MenuTuningPanel.kt: the preview does not measure the module's real layout")

# The same key list lives in three places (the stack order, the panel's piece table and the
# renderer's own set). They are compared here so adding a module means adding it everywhere,
# instead of a module that toggles in Settings and draws nothing.
model_source = read(java / "com/endiq/turtlelauncher/utils/anim/MenuTuningModel.kt")
hud_pieces_block = model_source[model_source.index("val HUD_PIECES"):]
hud_pieces_block = hud_pieces_block[:hud_pieces_block.index("val MENU_PIECES")]
ordering = set(re.findall(r'"([a-z_]+)"', hud_modules[hud_modules.index("val ORDER"):]))
drawable = set(re.findall(r'"([a-z_]+)"', renderer[renderer.index("private val appliedKeys"):]
                          [:renderer[renderer.index("private val appliedKeys"):].index(")")]))
for name, a, b in (("HudModules.ORDER", ordering, drawable),
                   ("MenuTuningModel.HUD_PIECES", set(re.findall(
                       r'Piece\("([a-z_]+)"', hud_pieces_block)), drawable)):
    if a != b:
        errors.append(f"{name} does not match the modules the renderer draws: {sorted(a ^ b)}")

# Every piece needs a switch, or it can never be turned on: the tuning panel would show it, the
# renderer would skip it, and Settings would have no row to flip. That was a real v44 bug -
# session_stats shipped with a preview entry and no toggle.
toggles_block = model_source[model_source.index("private val TOGGLES"):]
toggles_block = toggles_block[:toggles_block.index("fun isVisible")]
for key in sorted(drawable):
    if f'"{key}" to ' not in toggles_block:
        errors.append(f"MenuTuningModel.kt: '{key}' has no switch, so it can never be turned on")
if "showSessionStatsHud_layout" not in read(res / "layout/settings_fragment_hud.xml"):
    errors.append("settings_fragment_hud.xml: the new module has no Settings row")

# A module the renderer draws but thinkForHudVisibility() does not know about is a module that
# never builds a window: it toggles on in Settings and nothing appears.
visibility = renderer[renderer.index("private fun thinkForHudVisibility"):]
visibility = visibility[:visibility.index("private fun refreshState")]
for flag in (
    "showMemory", "showFPS", "showCps", "showKeystrokes", "showMousestrokes",
    "showStopwatch", "showPlaytime", "showSystemResources", "showTime",
    "showRamGraph", "showPing", "showScreenshotButton", "showSessionStats",
):
    if flag not in visibility:
        errors.append(
            f"GameMenuViewWrapper.kt: {flag} is missing from the 'is any module on?' check"
        )

# One scaling mechanism: a per-type branch here is what made two modules with the same stored
# scale render at different sizes in game.
if "view.scaleX = scale" not in renderer or "setTextSize(" in renderer:
    errors.append(
        "GameMenuViewWrapper.kt: scaling must be one transform for every module, not a "
        "TextView/other branch"
    )

# The old limitation note must be gone now that the limitation is: leaving it would document a
# bug that no longer exists, and would let a real regression hide behind it.
if "twelve modules live in one vertical" in renderer:
    errors.append(
        "GameMenuViewWrapper.kt: the note about all modules sharing one window is stale - "
        "per-module windows exist now"
    )

# (7.) The in-game editor itself: drag, absolute positioning, one settings write.
editor = read(java / "com/endiq/turtlelauncher/utils/anim/HudLayoutEditor.kt")
modules = read(java / "com/endiq/turtlelauncher/utils/anim/HudModules.kt")
for needle, what in (
    ("MotionEvent.ACTION_MOVE", "a module following the finger"),
    ("window.moveTo(", "the module being moved"),
    ("fitOnScreen", "a module being kept fully on screen"),
    ("fun finish(save: Boolean)", "the drag being committed or discarded"),
    ("setOnTouchListener(null)", "the editor removing its listener so the HUD stops eating taps"),
):
    if needle not in editor:
        errors.append(f"HudLayoutEditor.kt: missing {what} (`{needle}`)")

for needle, what in (
    ("fun fraction(", "position -> stored fraction"),
    ("fun position(", "stored fraction -> position"),
    ("fun fitOnScreen(", "the on-screen guard"),
    ("fun defaultStack(", "the upgrade path keeping the old column"),
):
    if needle not in modules:
        errors.append(f"HudModules.kt: missing {what} (`{needle}`)")

# storeMany: one settings write for a whole gesture, not one per module.
if "fun storeMany(" not in model:
    errors.append(
        "MenuTuningModel.kt: storeMany is gone - the editor would rewrite the settings file once "
        "per module and could leave half an arrangement on disk"
    )

# The JVM test must stay away from anything that needs a Context: referencing AllSettings there
# throws ExceptionInInitializerError (AllSettings builds Settings.Manager, which builds a Gson
# instance over android.net.Uri) and takes the whole test task down.
for forbidden in ("MenuTuningModel.isVisible", "MenuTuningModel.setVisible", "AllSettings."):
    if forbidden in unit_test:
        errors.append(
            f"MenuTuningModelTest.kt: uses {forbidden} - that needs a Context and fails the JVM "
            "test with ExceptionInInitializerError"
        )

# ── 7. The behaviour is covered by a JVM unit test, which CI runs ────────────
for needle, what in (
    ("class MenuTuningModelTest", "the model unit test"),
    ("round-trips a layout", "the stored format being pinned"),
    ("NaN", "corrupt values being handled"),
    ("every piece key is unique", "the piece table being pinned"),
):
    if needle not in unit_test:
        errors.append(f"MenuTuningModelTest.kt: missing {what} (`{needle}`)")


# ── 8. The two crashes that shipped in v42 ──────────────────────────────────
#
# (a) LiquidGlassDialog added the same row twice: ViewGroup.addView throws
#     "The specified child already has a parent" and the advanced sheet died on every open.
# (b) The HUD was drawn in FloatingX windows, whose container is always clickable - a
#     transparent sheet over the game that swallowed every tap ("cannot do anything in game").
# Neither is visible in a screenshot, so both are pinned here.
dialog = read(java / "com/endiq/turtlelauncher/ui/dialog/LiquidGlassDialog.kt")
seen_adds = {}
for index, line in enumerate(dialog.splitlines(), 1):
    marker = ".addView("
    if marker in line:
        name = line.split(marker, 1)[1].split(",")[0].split(")")[0].strip()
        if name.isidentifier():
            seen_adds.setdefault(name, []).append(index)
for name, lines in seen_adds.items():
    if len(lines) > 1:
        errors.append(
            f"LiquidGlassDialog.kt: '{name}' is added to a parent more than once (lines {lines})"
            " - addView throws 'The specified child already has a parent'"
        )

if "FxScopeHelper" in renderer.split("getHudWindow", 1)[-1] and "hud_window" in renderer:
    errors.append("GameMenuViewWrapper.kt: the HUD still uses floating windows, which eat touches")

for needle, what in (
    ("HudModuleHandle", "the module handle the renderer and the editor share"),
    ("content.addView(view)", "modules being parented so they cannot swallow touches"),
    ("android.R.id.content", "the activity's own content view as the parent"),
    ("override fun release()", "a module being removed when it is turned off"),
    ("private fun startHudTimer()", "one refresh loop, started once per rebuild"),
):
    if needle not in renderer:
        errors.append(f"GameMenuViewWrapper.kt: missing {what} (`{needle}`)")

if "cancelInfoTimer()" not in renderer[renderer.index("private fun startHudTimer()"):
                                      renderer.index("private fun startHudTimer()") + 400]:
    errors.append(
        "GameMenuViewWrapper.kt: startHudTimer does not cancel the previous loop, so a rebuild"
        " leaves two loops updating the same views"
    )

if errors:
    print("Menu tuning (in-game layout panel) check failed:")
    for error in errors:
        print(f"  - {error}")
    raise SystemExit(1)

print("Menu tuning passed: direct-manipulation panel wired, stored in hudModulePositions, model tested.")
