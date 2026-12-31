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
main_activity = (MAIN / "java/net/endiq/launcher/MainActivity.java").read_text()
jre_utils = (MAIN / "java/net/endiq/launcher/utils/JREUtils.java").read_text()
timing = (MAIN / "java/com/endiq/turtlelauncher/launch/GameStartupTiming.kt").read_text()
elapsed_overlay = (MAIN / "java/com/endiq/turtlelauncher/launch/GameLaunchElapsedOverlay.kt").read_text()
listener = (MAIN / "java/net/endiq/launcher/lifecycle/ContextAwareDoneListener.java").read_text()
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
    ("parallelModWarmup", "parallelModWarmup"),
    ("showLaunchElapsedOverlay", "showLaunchElapsedOverlay"),
    ("preloadJavaLibraries", "preloadJavaLibraries"),
    ("jitWarmupEnabled", "jitWarmup"),
    ("modScanCacheEnabled", "modScanCache"),
):
    require(page, f"AllSettings.{unit}", f"{unit} setting binding")
    require(page, f"binding.{view}Layout", f"{unit} accessible row binding")
    require(layout, f"setting_launch_{'mod_scan_cache' if unit == 'modScanCacheEnabled' else 'preload_libraries' if unit == 'preloadJavaLibraries' else 'jit_warmup' if unit == 'jitWarmupEnabled' else 'verify_manifest' if unit == 'verifyManifest' else 'check_libraries' if unit == 'checkLibraries' else 'smart_warm_start' if unit == 'smartWarmStart' else 'parallel_mod_warmup' if unit == 'parallelModWarmup' else 'elapsed_overlay' if unit == 'showLaunchElapsedOverlay' else 'fast_boot'}_", f"{unit} localized title/description")

require(settings, 'BooleanSettingUnit("fastBoot"', "existing Fast Boot setting")
require(settings, 'BooleanSettingUnit("showLaunchElapsedOverlay", false)', "opt-in visible launch timer toggle")
require(prewarm, "if (preloadLibraries) warmJavaLibraries()", "Java/native preload toggle")
warmer = (MAIN / "java/com/endiq/turtlelauncher/feature/turtle/LauncherWarmStart.kt").read_text()
require(warmer, "if (!AllSettings.smartWarmStart.getValue()) return", "in-game startup page-cache warm toggle")
require(warmer, "warmMods(it)", "mod JAR page-cache warm before game startup")
require(warmer, "warmRendererLibraries()", "renderer page-cache warm before game startup")
require(warmer, "AllSettings.parallelModWarmup.getValue()", "optional parallel mod-JAR prefetch toggle")
require(warmer, "modJars.asList().chunked(2)", "two-reader limit for optional mod-JAR prefetch")
require(warmer, "warmReadFile(jar)", "read-only file prefetch rather than parallel mod initialization")
require(prewarm, "if (jitWarmup) warmLaunchPath()", "launch-path warm-up toggle")
require(prewarm, "if (!enabled) return", "mod scan cache toggle")
require(downloader, "AllSettings.getFastBoot().getValue() && sha1 == null && targetFile.isFile()", "existing-file extraction/download fast path")
require(main_activity, "GameStartupTiming.begin(minecraftVersion.getVersionName())", "game-activity timing start")
require(main_activity, "GameStartupTiming.markFirstFrame()", "first rendered-frame timing mark")
require(jre_utils, "GameStartupTiming.markJvmLaunchCall()", "JVM-entry timing mark")
require(timing, "First game frame for $versionId", "phase timing in the diagnostic log")
require(elapsed_overlay, "DISPLAY_AFTER_STOP_MS = 10_000L", "ten-second result visibility")
require(elapsed_overlay, "AllSettings.showLaunchElapsedOverlay.getValue()", "visible launch timer toggle")
require(main_activity, "GameLaunchElapsedOverlay.stopAtFirstFrame()", "stop visible timer at first rendered game frame")
require(main_activity, "GameLaunchElapsedOverlay.showInGame(", "in-game live timer overlay")
require(listener, "GameLaunchElapsedOverlay.addStartTimestamp(mainIntent)", "monotonic launch timestamp passed across processes")
require(listener, "GameLaunchElapsedOverlay.cancel()", "clear launch overlay after preparation failure")

# The proposal must not advertise fragile or unavailable internals as implemented controls.
for forbidden in ("cdsClassSharing", "parallelExtraction", "lazyModLoading", "preloadWorldChunks"):
    if forbidden in settings or forbidden in page:
        errors.append(f"unsafe/unavailable control was added: {forbidden}")

if errors:
    print("Launch performance settings checks failed:")
    for error in errors:
        print("  - " + error)
    raise SystemExit(1)

print("Launch performance settings OK: one hub card binds eight safe controls and first-frame timing")
