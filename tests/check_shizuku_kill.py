#!/usr/bin/env python3
"""Guard the Shizuku free-RAM pass (apps to close + whitelist) and its launch hook.

What must stay true:

  * the kill list and the whitelist are stored settings, defaulting to empty;
  * only `am force-stop` is used (that is what actually returns RAM);
  * the whitelist - and this launcher - are filtered out at kill time, not only in the UI,
    so a stale selection or an imported settings file can never take them down;
  * with Shizuku off, the switch off, or an empty list, no thread is started;
  * the pass runs from the launch path even when the keep-alive tweaks are disabled;
  * the settings screen exposes three rows (toggle, apps to close, whitelist) and both
    locales have the strings.
"""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
main = root / "TurtleLauncher/src/main/java/com/endiq/turtlelauncher"
res = root / "TurtleLauncher/src/main/res"

errors = []


def read(path: Path) -> str:
    return path.read_text()


def require(text: str, needle: str, what: str) -> None:
    if needle not in text:
        errors.append(f"missing {what}: {needle}")


settings = read(main / "setting/AllSettings.kt")
for line, what in (
    ('BooleanSettingUnit("shizukuKillOnLaunch", false)', "kill-on-launch switch"),
    ('StringSettingUnit("shizukuKillPackages", "[]")', "kill list"),
    ('StringSettingUnit("shizukuKillWhitelist", "[]")', "whitelist"),
):
    require(settings, line, what)

killer = read(main / "feature/shizuku/BackgroundAppKiller.kt")
require(killer, "am force-stop ", "the force-stop command")
require(killer, "protectedPackages()", "whitelist/protected lookup")
require(killer, "fun kill(packages: Collection<String>)", "kill entry point")
kill_body = killer[killer.index("fun kill(packages"):]
kill_body = kill_body[:kill_body.index("private fun stored")]
if "filterNot { it in protected }" not in kill_body:
    errors.append("kill() must filter the whitelist itself, not trust the caller")
if "fun killTargets(): List<String> = killList().filterNot { it in protectedPackages() }" not in killer:
    errors.append("killTargets must exclude the whitelist and this launcher")
if "BuildConfig.APPLICATION_ID" not in killer:
    errors.append("the launcher itself must never be force-stopped")

on_launch = killer[killer.index("fun killOnLaunchIfEnabled()"):]
on_launch = on_launch[:on_launch.index("fun kill(")]
for guard in ("shizukuEnabled", "shizukuKillOnLaunch", "ShizukuManager.isReady", "targets.isEmpty()"):
    if guard not in on_launch:
        errors.append(f"killOnLaunchIfEnabled must bail out on {guard}")
if "isDaemon = true" not in on_launch:
    errors.append("the kill pass must not keep the process alive")

actions = read(main / "feature/shizuku/ShizukuActions.kt")
launch_hook = actions.index("fun applyBeforeLaunchIfEnabled()")
hook_body = actions[launch_hook:launch_hook + 800]
if "BackgroundAppKiller.killOnLaunchIfEnabled()" in hook_body:
    errors.append(
        "the kill pass must run in the launch path (prepareLaunch), not fire-and-forget "
        "next to the heap plan"
    )

# The pass runs from the launch path even when the keep-alive tweaks are off, and it must be
# waited for before the heap is planned - see tests/check_launch_order.py.
jre = read(root / "TurtleLauncher/src/main/java/net/endiq/launcher/utils/JREUtils.java")
if "BackgroundAppKiller.prepareLaunch()" not in jre:
    errors.append("the launch path no longer runs the app-kill pass")

layout = read(res / "layout/settings_fragment_shizuku.xml")
for view_id in ("shizuku_kill_on_launch_layout", "shizuku_kill_apps_layout", "shizuku_whitelist_layout"):
    require(layout, f'@+id/{view_id}', f"the {view_id} row")

fragment = read(main / "ui/fragment/settings/ShizukuSettingsFragment.kt")
for binding in ("binding.shizukuKillOnLaunchLayout", "binding.shizukuKillAppsLayout",
                "binding.shizukuWhitelistLayout", "AllSettings.shizukuKillOnLaunch"):
    require(fragment, binding, f"the {binding} binding")
require(fragment, "AppPickerDialog(", "the app picker")
require(fragment, "BackgroundAppKiller.storeWhitelist(", "whitelist persistence")

manifest = read(root / "TurtleLauncher/src/main/AndroidManifest.xml")
queries = manifest[manifest.index("<queries>"):]
queries = queries[:queries.index("</queries>")]
if "android.intent.category.LAUNCHER" not in queries:
    errors.append("the manifest does not expose launchable apps (package visibility)")

english = read(res / "values/strings.xml")
vietnamese = read(res / "values-vi/strings.xml")
for name in ("setting_category_shizuku_memory", "setting_shizuku_kill_on_launch_title",
             "setting_shizuku_kill_on_launch_desc", "setting_shizuku_kill_apps_title",
             "setting_shizuku_kill_apps_desc", "setting_shizuku_whitelist_title",
             "setting_shizuku_whitelist_desc", "shizuku_apps_count",
             "shizuku_apps_pick_title", "shizuku_whitelist_pick_title",
             "shizuku_apps_pick_empty"):
    for locale, text in (("values", english), ("values-vi", vietnamese)):
        if f'name="{name}"' not in text:
            errors.append(f"{locale} is missing {name}")

if errors:
    print("Shizuku kill-list checks failed:")
    for error in errors:
        print("  - " + error)
    raise SystemExit(1)

print("Shizuku kill-list OK: settings, force-stop, whitelist, launch hook, UI and translations")
