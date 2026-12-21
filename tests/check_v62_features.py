#!/usr/bin/env python3
"""Guard the v62 performance features, GPU settings, benchmark fix and 35 s benchmark runs."""
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
main = root / "TurtleLauncher/src/main/java"
res = root / "TurtleLauncher/src/main/res"
errors = []


def read(path: Path) -> str:
    return path.read_text()


def need(body: str, needle: str, what: str) -> None:
    if needle not in body:
        errors.append(f"missing {what}: `{needle}`")


# ── 1. Benchmark Apply crash fix: no Context.getDisplay() on an app context ──
auto = read(main / "com/endiq/turtlelauncher/launch/AutoSettingsOptimizer.kt")
if "context.display" in auto:
    errors.append("AutoSettingsOptimizer still calls Context.getDisplay() (crashes on application context)")
need(auto, "DisplayManager", "DisplayManager refresh-rate lookup")
need(auto, "queryRefreshRate", "safe refresh-rate helper")
need(auto, "thermalDropPercent", "graphics recommendation reading thermal drop")
need(auto, "framePacingController", "optimization recommendation tuning the controller")
need(auto, "memoryPrewarm", "device recommendation tuning memory pre-warming")

# ── 2. New features exist and are default OFF ────────────────────────────────
settings = read(main / "com/endiq/turtlelauncher/setting/AllSettings.kt")
for key in (
    "dynamicResolutionScaling", "dynamicResolutionTargetFps", "framePacingController",
    "memoryPrewarm", "glCallOverheadOptimizer", "thermalThrottleDetector",
    "gpuFpsBoost", "mesaGlThread", "biggerShaderCache", "zinkLazyDescriptors",
    "lighterGraphicsPreset", "gpuSustainedMaxRefresh",
):
    need(settings, f'BooleanSettingUnit("{key}", false)' if key != "dynamicResolutionTargetFps"
         else 'StringSettingUnit("dynamicResolutionTargetFps", "60")', f"setting {key}")

drc = read(main / "com/endiq/turtlelauncher/launch/DynamicResolutionController.kt")
need(drc, "floorPercent", "DRS floor below the user maximum")
need(drc, "thermalCapPercent", "thermal cap")
monitor = read(main / "com/endiq/turtlelauncher/launch/GamePerformanceMonitor.kt")
need(monitor, "CallbackBridge.getCurrentFps()", "live FPS read for DRS")
need(monitor, "surface.refreshSize()", "applying the new resolution to the game surface")
need(monitor, "ThermalManager.isThrottleRisk", "thermal throttle detector hook")
activity = read(main / "net/endiq/launcher/MainActivity.java")
need(activity, "GamePerformanceMonitor.start(MainActivity.this", "monitor started when rendering starts")
need(activity, "GamePerformanceMonitor.INSTANCE.stop()", "monitor stopped on destroy")

thermal = read(main / "com/endiq/turtlelauncher/utils/platform/ThermalManager.kt")
need(thermal, "getThermalHeadroom", "thermal headroom early warning")

# ── 3. Frame Pacing Controller, memory pre-warm, lighter preset ──────────────
launch = read(main / "com/endiq/turtlelauncher/launch/LaunchGame.kt")
need(launch, "AllSettings.memoryPrewarm.getValue()", "memory pre-warm toggle at launch")
need(launch, "-XX:+AlwaysPreTouch", "heap pre-touch flag")
need(launch, "freeMb", "free RAM guard for memory pre-warming")
need(launch, "LighterGraphicsPreset.apply", "lighter graphics preset applied at launch")
need(read(main / "com/endiq/turtlelauncher/launch/LighterGraphicsPreset.kt"),
     "graphicsMode", "lighter preset options.txt keys")
need(read(main / "com/endiq/turtlelauncher/launch/FramePacing.kt"),
     "AllSettings.framePacingController.getValue()", "controller driving the FPS cap")

# ── 4. Real env flags per renderer/GPU ───────────────────────────────────────
jre = read(main / "net/endiq/launcher/utils/JREUtils.java")
for token in ("LIBGL_FASTMATH", "LIBGL_NOERROR", "mesa_glthread", "ZINK_DESCRIPTORS",
              "MESA_SHADER_CACHE_MAX_SIZE", "MESA_GLSL_CACHE_MAX_SIZE",
              "getGlCallOverheadOptimizer", "getMesaGlThread", "getBiggerShaderCache",
              "getZinkLazyDescriptors", "getFramePacingController"):
    need(jre, token, f"renderer/env wiring {token}")

sched = read(main / "com/endiq/turtlelauncher/launch/GameScheduling.kt")
need(sched, "applyMaxRefresh", "max refresh rate window mode")
need(sched, "gpuSustainedMaxRefresh", "sustained + max refresh setting")
need(sched, "preferredDisplayModeId", "highest refresh mode applied")

# ── 5. GPU settings card wires every toggle and adapts to GPU/renderer ───────
video_kt = read(main / "com/endiq/turtlelauncher/ui/fragment/settings/VideoSettingsFragment.kt")
video_xml = read(res / "layout/settings_fragment_video.xml")
video_layout = ET.fromstring(video_xml)
scroll_views = [element for element in video_layout.iter() if element.tag.rsplit("}", 1)[-1] == "ScrollView"]
if len(scroll_views) != 1 or len(list(scroll_views[0])) != 1:
    errors.append("video settings ScrollView must contain exactly one direct child")
for binding in ("gpuSettingsTitle", "gpuSettingsSubtitle", "gpuFpsBoost", "glCallOverhead",
                "mesaGlThread", "gpuUncapFps", "lighterGraphicsPreset", "biggerShaderCache",
                "zinkLazyDescriptors", "gpuBigCoreAffinity", "gpuSustainedMaxRefresh",
                "dynamicResolutionScaling", "dynamicResolutionTargetFps",
                "thermalThrottleDetector"):
    need(video_kt, f"binding.{binding}", f"Video GPU binding {binding}")
need(video_kt, "GraphicsTuning.gpuFamily", "GPU family title")
need(video_kt, "rendererIdOf", "renderer-specific visibility")
need(video_xml, "@+id/gpuSettingsTitle", "GPU card title view")
for name in ("setting_drs_title", "setting_thermal_guard_title", "setting_gpu_master_title",
             "setting_gpu_zink_lazy_title", "setting_memory_prewarm_title",
             "setting_fps_frame_pacing_controller_title"):
    for lang, path in (("en", res / "values/strings.xml"), ("vi", res / "values-vi/strings.xml")):
        need(read(path), f'name="{name}"', f"{lang} string {name}")

phone_xml = read(res / "layout/settings_fragment_phone.xml")
need(phone_xml, "@+id/memoryPrewarm_layout", "Phone memory pre-warm row")
opt_xml = read(res / "layout/settings_fragment_optimization.xml")
need(opt_xml, "@+id/framePacingController_layout", "Optimization controller row")

# ── 6. Benchmarks: 30-45 s duration and new-feature measurements ─────────────
graphics = read(main / "com/endiq/turtlelauncher/feature/benchmark/GraphicsBenchmark.kt")
need(graphics, "TARGET_DURATION_MS = 35_000L", "35 s graphics benchmark")
need(graphics, "callOverheadScore", "GL call overhead measurement")
need(graphics, "thermalDropPercent", "thermal drop measurement")
device = read(main / "com/endiq/turtlelauncher/feature/benchmark/DeviceBenchmark.kt")
need(device, "TARGET_DURATION_MS = 35_000L", "35 s device benchmark")
need(device, "prewarmMsPer64Mb", "memory pre-warm measurement")
need(device, "sustainedDropPercent", "sustained CPU drop measurement")
opt = read(main / "com/endiq/turtlelauncher/feature/benchmark/OptimizationBenchmark.kt")
need(opt, "TARGET_DURATION_MS = 35_000L", "35 s optimization benchmark")
need(opt, "pacedStats", "paced jitter simulation")
need(opt, "drsResponseMs", "DRS response measurement")
need(opt, "thermalRisk", "thermal measurement")
row = read(main / "com/endiq/turtlelauncher/feature/benchmark/BenchmarkRow.kt")
need(row, "applyGraphicsRecommendation(appContext, \"\", result)", "graphics apply with measurement")

if errors:
    print("v62 feature checks failed:")
    for error in errors:
        print("  - " + error)
    raise SystemExit(1)

print("v62 features OK: DRS, pacing controller, memory pre-warm, GL optimizer, thermal guard, GPU settings, 35 s benchmarks, crash fix")
