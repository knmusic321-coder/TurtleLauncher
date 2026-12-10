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
):
    if f'name="{key}"' not in strings:
        errors.append(f"res/values/strings.xml: missing '{key}'")
    if f'name="{key}"' not in vietnamese:
        errors.append(f"res/values-vi/strings.xml: missing '{key}'")

# ── 6. The in-game HUD reads what the panel writes ──────────────────────────
renderer = read(java / "com/endiq/turtlelauncher/ui/subassembly/view/GameMenuViewWrapper.kt")
if "fun applyHudLayout" not in renderer:
    errors.append(
        "GameMenuViewWrapper.kt: the in-game HUD does not read the saved layout, so the panel "
        "would arrange a layout that never appears in game"
    )
if "MenuTuningModel.load()" not in renderer:
    errors.append("GameMenuViewWrapper.kt: the HUD never reads hudModulePositions")
for key in renderer_modules:
    if f'"{key}" to R.id.' not in renderer:
        errors.append(f"GameMenuViewWrapper.kt: module '{key}' has no view binding to lay out")
# The honest note about the one-window limitation must survive: it is the difference between a
# documented gap and a bug report.
if "twelve modules live in one vertical" not in renderer:
    errors.append(
        "GameMenuViewWrapper.kt: the note explaining that all modules share one window is gone - "
        "either per-module windows now exist (update this check) or the limitation was forgotten"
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

if errors:
    print("Menu tuning (in-game layout panel) check failed:")
    for error in errors:
        print(f"  - {error}")
    raise SystemExit(1)

print("Menu tuning passed: direct-manipulation panel wired, stored in hudModulePositions, model tested.")
