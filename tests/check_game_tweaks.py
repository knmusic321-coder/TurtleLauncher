#!/usr/bin/env python3
"""Guard the game tweaks the launcher can really apply.

Only two kinds are allowed here, because only these two can work without an in-game mod:

  * a vanilla ``options.txt`` key, written before the game reads the file;
  * a bundled resource pack, installed into ``resourcepacks/`` and listed after "vanilla".

A row that is stored but read by nothing (the v44 module-size slider) is exactly what this check
exists to stop: it looks like a feature and changes nothing.
"""
from pathlib import Path
import re
import zipfile

repo = Path(__file__).resolve().parents[1]
main = repo / "TurtleLauncher/src/main"
java = main / "java"
res = main / "res"
assets = main / "assets"

errors = []


def read(path: Path) -> str:
    if not path.is_file():
        errors.append(f"missing file: {path.relative_to(repo)}")
        return ""
    return path.read_text(encoding="utf-8")


model = read(java / "com/endiq/turtlelauncher/feature/GameTweaks.kt")
settings = read(java / "com/endiq/turtlelauncher/setting/AllSettings.kt")
fragment = read(java / "com/endiq/turtlelauncher/ui/fragment/settings/HudSettingsFragment.kt")
activity = read(java / "net/endiq/launcher/MainActivity.java")
layout = read(res / "layout/settings_fragment_hud.xml")
strings = read(res / "values/strings.xml")
vietnamese = read(res / "values-vi/strings.xml")

if "object GameTweaks" not in model:
    errors.append("GameTweaks.kt: the tweak table is gone")

# ── Every tweak is a real setting, off by default ─────────────────────────────
keys = re.findall(r"AllSettings\.(tweak\w+)", model)
if len(keys) != 8:
    errors.append(f"GameTweaks.kt: expected 8 tweaks, found {len(keys)}: {keys}")
for name in keys:
    if f"val {name}" not in settings:
        errors.append(f"AllSettings.kt: {name} is used but not declared")
if re.search(r'tweak\w+\s*=\s*BooleanSettingUnit\("tweak\w+",\s*true\)', settings):
    errors.append("AllSettings.kt: a game tweak defaults to on - every tweak must start off")

# ── options.txt: a real key with a real value ─────────────────────────────────
options = re.findall(r'Option\(AllSettings\.\w+,\s*"(\w+)",\s*"([^"]+)"', model)
if len(options) != 5:
    errors.append(f"GameTweaks.kt: expected 5 options.txt tweaks, found {len(options)}")
allowed = {
    "gamma": {"1.0"},
    "renderClouds": {"false"},
    "bobView": {"false"},
    "particles": {"minimal"},
    "toggleCrouch": {"true"},
}
for name, value in options:
    if name not in allowed:
        errors.append(f"GameTweaks.kt: '{name}' is not a vanilla options.txt key this check knows")
    elif value not in allowed[name]:
        errors.append(f"GameTweaks.kt: {name} is set to '{value}', which the game does not accept")
if "options.writeText" not in model:
    errors.append("GameTweaks.kt: the options.txt values are never written")
if "ABSENT" not in model or "applied" not in model:
    errors.append(
        "GameTweaks.kt: no rollback of the user's own value - turning a tweak off must restore it"
    )

# ── Resource packs: the zip exists and holds the file it promises ─────────────
packs = re.findall(r'PackTweak\(AllSettings\.\w+,\s*"([\w.]+\.zip)"', model)
if len(packs) != 3:
    errors.append(f"GameTweaks.kt: expected 3 packs, found {packs}")
expected = {
    "turtle_low_fire.zip": "assets/minecraft/textures/block/fire_0.png",
    "turtle_no_pumpkin_blur.zip": "assets/minecraft/textures/misc/pumpkinblur.png",
    "turtle_no_vignette.zip": "assets/minecraft/textures/misc/vignette.png",
}
for name in packs:
    path = assets / name
    if not path.is_file():
        errors.append(f"assets/{name} is missing")
        continue
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        meta = z.read("pack.mcmeta").decode("utf-8")
    if "pack_format" not in meta:
        errors.append(f"assets/{name}: pack.mcmeta has no pack_format")
    want = expected.get(name)
    if want and want not in names:
        errors.append(f"assets/{name}: does not contain {want}")
if 'val vanilla = list.indexOf("vanilla")' not in model:
    errors.append(
        "GameTweaks.kt: the pack must be added right after vanilla, or vanilla wins and the "
        "toggle does nothing"
    )
if "MCOptions.save()" not in model:
    errors.append("GameTweaks.kt: the resourcePacks list is never saved")

# ── Version-aware option encodings and invalid stale values ──────────────────
sanitizer = read(java / "com/endiq/turtlelauncher/launch/MinecraftOptionsSanitizer.kt")
preset = read(java / "com/endiq/turtlelauncher/launch/LighterGraphicsPreset.kt")
if '"particles" to MinecraftOptionsSanitizer.lowParticlesValue(mcVersionId)' not in preset:
    errors.append("LighterGraphicsPreset.kt: particles must use the selected Minecraft version's encoding")
for needle in ("fun lowParticlesValue(mcVersionId: String)", '"minimal", "minimal_particles" -> "2"',
               '"gamma" -> if (modernOptionEncoding) sanitizeGamma(oldValue) else null',
               '"simulationDistance" -> sanitizeSimulationDistance(oldValue, modernOptionEncoding)'):
    if needle not in sanitizer:
        errors.append(f"MinecraftOptionsSanitizer.kt: missing compatibility repair {needle}")
if "MinecraftOptionsSanitizer.sanitize(gameDir, mcVersionId)" not in read(java / "com/endiq/turtlelauncher/launch/LaunchGame.kt"):
    errors.append("LaunchGame.kt: invalid persisted Minecraft values are not repaired before JVM launch")

# ── The launch hook runs before the game reads options.txt ───────────────────
if "GameTweaks.INSTANCE.applyOnLaunch(this, minecraftVersion.getVersionName())" not in activity:
    errors.append("MainActivity.java: the game tweaks are never applied at launch")
elif activity.index("GameTweaks.INSTANCE.applyOnLaunch") > activity.index("initLayout();"):
    errors.append("MainActivity.java: tweaks must be applied before the layout/game starts")

# ── The settings screen shows every row ──────────────────────────────────────
if 'android:id="@+id/gameTweaksRows"' not in layout:
    errors.append("settings_fragment_hud.xml: the game tweak rows have no container")
if "renderGameTweaks()" not in fragment:
    errors.append("HudSettingsFragment.kt: the game tweak rows are never built")
for needle in ("GameTweaks.OPTIONS", "GameTweaks.PACKS", "R.layout.item_settings_switch"):
    if needle not in fragment:
        errors.append(f"HudSettingsFragment.kt: missing {needle}")

# ── Both languages ───────────────────────────────────────────────────────────
for key in (
    "setting_category_game_tweaks", "setting_game_tweaks_desc",
    "setting_game_tweaks_group_options", "setting_game_tweaks_group_packs",
):
    for body, language in ((strings, "en"), (vietnamese, "vi")):
        if f'name="{key}"' not in body:
            errors.append(f"strings ({language}): missing '{key}'")
for title_key, desc_key in re.findall(
    r"R\.string\.(setting_tweak_\w+_title),\s*R\.string\.(setting_tweak_\w+_desc)", model
):
    for key in (title_key, desc_key):
        for body, language in ((strings, "en"), (vietnamese, "vi")):
            if f'name="{key}"' not in body:
                errors.append(f"strings ({language}): missing '{key}'")

if errors:
    print("Game tweaks check failed:")
    for error in errors:
        print(f"  - {error}")
    raise SystemExit(1)

print("Game tweaks passed: 5 options.txt keys, 3 packs, off by default, in both languages.")
