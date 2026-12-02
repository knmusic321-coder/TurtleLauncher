#!/usr/bin/env python3
"""Shizuku must actually work where the shop happens, not only in the settings screen.

The game activity runs in `:game`. Shizuku hands its binder to the process that hosts
ShizukuProvider only, so without the multi-process hand-off every privileged action started
from the game (in-game clean, pre-launch kill, priority boost) saw a null binder and reported
"Shizuku is not ready" on a device where Shizuku was connected and authorized.
"""
from pathlib import Path
import re
import sys

root = Path(__file__).resolve().parent.parent
main = root / "TurtleLauncher/src/main/java"
res = root / "TurtleLauncher/src/main/res"
errors = []

app = (main / "net/endiq/launcher/TurtleApplication.java").read_text()
if "ShizukuBootstrap.install(this)" not in app:
    errors.append("Application must install the Shizuku bootstrap")
if "ShizukuManager.INSTANCE.init(" in app:
    errors.append("Application must not initialise ShizukuManager on its own")

boot_path = main / "com/endiq/turtlelauncher/feature/shizuku/ShizukuBootstrap.kt"
if not boot_path.exists():
    errors.append("ShizukuBootstrap.kt is missing")
else:
    boot = boot_path.read_text()
    for needle in (
        "enableMultiProcessSupport",
        "requestBinderForNonProviderProcess",
        "ShizukuManager.init(",
        "Application.getProcessName()",
    ):
        if needle not in boot:
            errors.append(f"ShizukuBootstrap must contain {needle}")
    if "processName" not in boot:
        errors.append("ShizukuBootstrap must tell the provider process from the others")

manager = (main / "com/endiq/turtlelauncher/feature/shizuku/ShizukuManager.kt").read_text()
if "fun readyNow(" not in manager:
    errors.append("ShizukuManager must expose readyNow()")

shell = (main / "com/endiq/turtlelauncher/feature/shizuku/ShizukuShell.kt").read_text()
if "readyNow()" not in shell:
    errors.append("ShizukuShell must re-read a stale state before giving up")

killer = (main / "com/endiq/turtlelauncher/feature/shizuku/BackgroundAppKiller.kt").read_text()
if "readyNow()" not in killer:
    errors.append("the pre-launch kill must re-read a stale state")

fragment = (
    main / "com/endiq/turtlelauncher/ui/fragment/settings/ShizukuSettingsFragment.kt"
).read_text()
if "readyNow()" not in fragment:
    errors.append("the settings actions must re-read the state")
if "refreshNow()" not in fragment:
    errors.append("opening the settings screen must re-read the state")

# The user-facing text says Shizuku, not ADB: the tab, the play notice and the status label.
for folder in ("values", "values-vi"):
    xml = (res / folder / "strings.xml").read_text()
    for key in (
        "option_category_adb",
        "launch_adb_report_on",
        "launch_adb_report_off",
        "shizuku_status_ready_adb",
    ):
        match = re.search(r'<string name="%s">(.*?)</string>' % key, xml)
        if not match:
            errors.append(f"{folder}: {key} is missing")
        elif "ADB" in match.group(1):
            errors.append(f"{folder}: {key} still says ADB")

if errors:
    print("Shizuku readiness FAILED:")
    for error in errors:
        print("  -", error)
    sys.exit(1)

print("Shizuku readiness OK: binder shared with every process, stale states re-read, UI says Shizuku")
