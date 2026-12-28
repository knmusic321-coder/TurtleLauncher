#!/usr/bin/env python3
"""Guards the launcher-wide combined appearance and Liquid Glass removal."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
main = root / "TurtleLauncher/src/main"
errors = []

def require(text: str, token: str, message: str) -> None:
    if token not in text:
        errors.append(f"missing {message}: {token}")

settings = (main / "java/com/endiq/turtlelauncher/setting/AllSettings.kt").read_text()
require(settings, 'BooleanSettingUnit("neumorphicGlassEnabled", false)', "disabled-by-default combined mode")
require(settings, 'IntSettingUnit("appearanceGlassOpacity", 24)', "glass opacity control")
require(settings, 'IntSettingUnit("appearanceGlassBorder", 65)', "glass edge control")
require(settings, 'IntSettingUnit("appearanceNeumorphicDepth", 55)', "neumorphic depth control")

style = (main / "java/com/endiq/turtlelauncher/feature/theme/CombinedAppearance.kt").read_text()
for token in ("GradientDrawable", "StateListDrawable", "LayerDrawable", "MiuixSquircleDrawable",
              "appearanceGlassOpacity", "appearanceGlassBorder", "appearanceNeumorphicDepth",
              "isTactileControl", "addOnChildAttachStateChangeListener", "applyToDialog"):
    require(style, token, "shared appearance application behavior")

fragment = (main / "java/com/endiq/turtlelauncher/ui/fragment/settings/LauncherSettingsFragment.kt").read_text()
layout = (main / "res/layout/settings_fragment_launcher.xml").read_text()
require(fragment, "CombinedAppearanceDialog.show(host)", "dedicated advanced appearance editor")
require(fragment, "combinedAppearanceLayout", "appearance card binding")
require(fragment, "R.string.combined_appearance_enabled", "status summary")
require(layout, 'android:id="@+id/combined_appearance_layout"', "separate appearance card")
require(layout, "combined_appearance_group", "appearance group heading")
base_fragment = (main / "java/com/endiq/turtlelauncher/ui/fragment/BaseFragment.kt").read_text()
require(base_fragment, "CombinedAppearance.apply(root)", "appearance on all fragment screens")
for relative, token, label in (
    ("java/com/endiq/turtlelauncher/ui/fragment/settings/wrapper/ListSettingsWrapper.kt", "applyToDialog(dialog)", "settings selection dialogs"),
    ("java/com/endiq/turtlelauncher/ui/dialog/ChoicePickerDialog.kt", "CombinedAppearance.apply(content)", "custom choice dialogs"),
    ("java/com/endiq/turtlelauncher/ui/dialog/FullScreenDialog.kt", "CombinedAppearance.apply(rootView)", "full-screen dialogs"),
):
    require((main / relative).read_text(), token, label)

# Stale production code, settings, resource strings and tests are not allowed to reappear.
for folder in (main / "java", main / "res"):
    for path in folder.rglob("*"):
        if path.is_file() and path.suffix in {".kt", ".java", ".xml"}:
            source = path.read_text(errors="ignore").lower()
            if "liquidglass" in source or "liquid_glass" in source or "liquid glass" in source:
                errors.append(f"obsolete glass feature reference remains: {path.relative_to(root)}")

if errors:
    print("Combined appearance checks FAILED:")
    print("\n".join(f" - {error}" for error in errors))
    raise SystemExit(1)
print("Combined appearance checks passed: global surfaces, advanced settings card, control tuning, and obsolete feature removal.")
