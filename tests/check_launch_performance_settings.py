#!/usr/bin/env python3
"""Guard the user-facing launch-performance switches and their existing backends."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "TurtleLauncher/src/main"

hub = (MAIN / "res/layout/fragment_settings.xml").read_text()
fragment = (MAIN / "java/com/endiq/turtlelauncher/ui/fragment/settings/SettingsFragment.kt").read_text()
page = (MAIN / "java/com/endiq/turtlelauncher/ui/fragment/settings/LaunchPerformanceSettingsFragment.kt").read_text()
layout = (MAIN / "res/layout/settings_fragment_launch_performance.xml").read_text() + "\n" + "\n".join(
    path.read_text() for path in (MAIN / "res/layout").glob("setting_launch_performance_row_*.xml")
)
settings = (MAIN / "java/com/endiq/turtlelauncher/setting/AllSettings.kt").read_text()
prewarm = (MAIN / "java/com/endiq/turtlelauncher/launch/LaunchPrewarm.kt").read_text()
downloader = (MAIN / "java/net/endiq/launcher/tasks/MinecraftDownloader.java").read_text()
errors = []


def require(body: str, text: str, what: str) -> None:
    if text not in body:
        errors.append(f"missing {what}: {text}")


require(hub, "@+id/launch_performance_settings_row", "new settings hub card")
require(fragment, "LaunchPerformanceSettingsFragment::class.java", "hub navigation")
for unit, view in (
    ("fastBoot", "fastBoot"),
    ("verifyManifest", "verifyManifest"),
    ("checkLibraries", "checkLibraries"),
    ("smartWarmStart", "smartWarmStart"),
    ("preloadJavaLibraries", "preloadJavaLibraries"),
    ("jitWarmupEnabled", "jitWarmup"),
    ("modScanCacheEnabled", "modScanCache"),
):
    require(page, f"AllSettings.{unit}", f"{unit} setting binding")
    require(page, f"binding.{view}Layout", f"{unit} accessible row binding")
    require(layout, f"setting_launch_{'mod_scan_cache' if unit == 'modScanCacheEnabled' else 'preload_libraries' if unit == 'preloadJavaLibraries' else 'jit_warmup' if unit == 'jitWarmupEnabled' else 'verify_manifest' if unit == 'verifyManifest' else 'check_libraries' if unit == 'checkLibraries' else 'smart_warm_start' if unit == 'smartWarmStart' else 'fast_boot'}_", f"{unit} localized title/description")

require(settings, 'BooleanSettingUnit("fastBoot"', "existing Fast Boot setting")
require(prewarm, "if (preloadLibraries) warmJavaLibraries()", "Java/native preload toggle")
warmer = (MAIN / "java/com/endiq/turtlelauncher/feature/turtle/LauncherWarmStart.kt").read_text()
require(warmer, "if (!AllSettings.smartWarmStart.getValue()) return", "in-game startup page-cache warm toggle")
require(warmer, "warmMods(it)", "mod JAR page-cache warm before game startup")
require(warmer, "warmRendererLibraries()", "renderer page-cache warm before game startup")
require(prewarm, "if (jitWarmup) warmLaunchPath()", "launch-path warm-up toggle")
require(prewarm, "if (!enabled) return", "mod scan cache toggle")
require(downloader, "AllSettings.getFastBoot().getValue() && sha1 == null && targetFile.isFile()", "existing-file extraction/download fast path")

# The proposal must not advertise fragile or unavailable internals as implemented controls.
for forbidden in ("cdsClassSharing", "parallelExtraction", "lazyModLoading", "preloadWorldChunks"):
    if forbidden in settings or forbidden in page:
        errors.append(f"unsafe/unavailable control was added: {forbidden}")

if errors:
    print("Launch performance settings checks failed:")
    for error in errors:
        print("  - " + error)
    raise SystemExit(1)

print("Launch performance settings OK: one hub card binds seven existing safe controls")
