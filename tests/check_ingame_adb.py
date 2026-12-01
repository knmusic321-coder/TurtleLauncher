#!/usr/bin/env python3
"""Guard the in-game ADB tab and the "pick a video from the list" fix.

What must stay true:

  * the in-game menu has a fifth group (ADB) with its own page and one button;
  * that button reaches BackgroundAppKiller.cleanNow, which reuses the same kill list and
    whitelist as the launch pass, runs off the UI thread and reports back by toast;
  * a video file can be selected in the background file list (it used to be greyed out,
    because only images were accepted), but only on the main-menu surface;
  * both locales have the new strings.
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


layout = read(res / "layout/view_game_menu.xml")
for view_id in ("tab_btn_adb", "tab_page_adb", "adb_clean_ram"):
    require(layout, f'@+id/{view_id}', f"in-game menu view {view_id}")

menu_activity = read(root / "TurtleLauncher/src/main/java/net/endiq/launcher/MainActivity.java")
require(menu_activity, "this.binding.tabBtnAdb.setOnClickListener", "ADB chip listener")
require(menu_activity, "binding.tabPageAdb", "ADB page in the tab switch")
require(menu_activity, "BackgroundAppKiller.cleanNow(MainActivity.this)", "one-tap clean action")

killer = read(main / "feature/shizuku/BackgroundAppKiller.kt")
require(killer, "fun cleanNow(context: Context)", "in-game clean entry point")
require(killer, "killTargets()", "cleanNow must reuse the kill list")
require(killer, '"am force-stop $packageName"', "force-stop only")
# The game session deprioritises the shared pool, so this must not be queued there.
require(killer, "Thread({", "cleanNow must run off the UI thread")

background = read(main / "ui/fragment/CustomBackgroundFragment.kt")
require(background, "BackgroundManager.isVideo(file)", "video detection in the file list")
require(background, "image || video", "video files must be selectable in the list")

for folder, language in (("values", "en"), ("values-vi", "vi")):
    body = read(res / folder / "strings.xml")
    for key in ("option_category_adb", "option_adb_clean_ram", "option_adb_clean_ram_hint",
                "option_adb_clean_done", "option_adb_clean_unavailable", "option_adb_clean_empty"):
        require(body, f'name="{key}"', f"{language} string {key}")

if errors:
    print("In-game ADB tab / video pick check FAILED:")
    for error in errors:
        print("  -", error)
    raise SystemExit(1)

print("In-game ADB tab OK: fifth menu group, one-tap clean, video files selectable")
