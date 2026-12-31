#!/usr/bin/env python3
"""Guard v18: the automatic JVM plan, GC-log learning, and the iOS app-open zoom.

Before this release the launcher asked the player to guess -Xmx/-Xms and left the collector at
the JVM default, nothing remembered what a session actually cost, and the version editor had no
way to show or copy what a launch would use. Settings rows also replaced the screen with a hard
slide, which is not what tapping an app icon looks like.

This check keeps the replacement honest:

  * automatic memory is the default and MemoryTuner owns heap, collector and G1 region size;
  * a per-version -Xmx/-Xms is never purged, and the plan is what JREUtils adds;
  * the GC log is written every automatic launch, read on exit and stored per version+collector;
  * the version editor renders the plan and copies the command line;
  * every settings hub row opens with the icon lift and zoom-in, and the zoom animation exists.
"""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
main = root / "TurtleLauncher/src/main/java"
res = root / "TurtleLauncher/src/main/res"


def read(path: Path) -> str:
    return path.read_text()


def durations(xml: str) -> list:
    return [int(chunk.split('"')[0]) for chunk in xml.split('android:duration="')[1:]]


settings = read(main / "com/endiq/turtlelauncher/setting/AllSettings.kt")
assert 'BooleanSettingUnit("autoRamCalculator", true)' in settings, \
    "automatic memory mode must stay the default"
assert 'StringSettingUnit("gcLearning", "")' in settings, \
    "the learned GC figures need somewhere to live"

tuner = read(main / "com/endiq/turtlelauncher/launch/MemoryTuner.kt")
for token in ("fun plan(", "fun collectorFor(", "heapMb(", "regionMb(", "G1HeapRegionSize=",
              "ZGenerational", "javaMajor in 21..22", "javaMajor in 1..16",
              "learned: GcLearning.Summary?"):
    assert token in tuner, f"MemoryTuner is missing {token}"
assert "MIN_HEAP_MB = 512" in tuner, "the automatic heap needs a floor"

learner = read(main / "com/endiq/turtlelauncher/launch/GcLearning.kt")
for token in ("pauseLine", "fun record(", "gcLog.delete()", "AllSettings.gcLearning",
              "fun summaryFor(", "MAX_ENTRIES"):
    assert token in learner, f"GcLearning is missing {token}"

jre = read(main / "net/endiq/launcher/utils/JREUtils.java")
assert "boolean userSetHeap" in jre and "if (!userSetHeap)" in jre, \
    "a per-version -Xmx/-Xms must survive the purge"
assert 'purgeArg(userArgs,"-Xmx");' in jre
assert jre.index('purgeArg(userArgs,"-Xmx");') > jre.index("if (!userSetHeap)"), \
    "the heap purge is not behind the user override"
assert "MemoryTuner.plan(" in jre and "GcLearning.record(" in jre
assert "GcLearning.summaryFor(" in jre and "MemoryTuner.collectorFor(" in jre
assert "-Xlog:gc:file=" in jre, "no GC log means nothing to learn from"
assert jre.index("GcLearning.record(") > jre.index("VMLauncher.launchJVM("), \
    "learning has to happen after the session, not before it"

# ── App-open zoom ───────────────────────────────────────────────────────────────
zoom = main / "com/endiq/turtlelauncher/utils/anim/ZoomOpen.kt"
assert zoom.exists(), "missing the icon-lift zoom helper"
zoom_body = read(zoom)
assert "MotionSpec.ms(MotionSpec.PRESS_MS)" in zoom_body
assert "ZHTools.swapFragmentWithZoom(" in zoom_body
assert "TurtleTransitions.isPageTransitionEnabled()" in zoom_body, "motion must honour the global page-transition gate"

zhtools = read(main / "com/endiq/turtlelauncher/utils/ZHTools.java")
assert "swapFragmentWithZoom" in zhtools
assert "R.anim.nav_zoom_in, R.anim.nav_zoom_out" in zhtools
assert "R.anim.nav_push_in, R.anim.nav_push_out" in zhtools, \
    "the plain push must stay for every non-hub navigation"

for name in ("nav_zoom_in", "nav_zoom_out"):
    body = read(res / f"anim/{name}.xml")
    assert "@interpolator/nav_motion" in body, f"{name} is not on the shared curve"
    assert durations(body) and max(durations(body)) <= 340, f"{name} is over the motion budget"
assert 'android:fromXScale="0.86"' in read(res / "anim/nav_zoom_in.xml"), \
    "the page must grow in, not slide"

hub = read(main / "com/endiq/turtlelauncher/ui/fragment/settings/SettingsFragment.kt")
assert hub.count("ZoomOpen.open(") >= 14, "not every settings row opens with the zoom"
assert "discordSettingsRow" not in hub, "the Discord card is still in the settings hub"
assert "swapFragmentWithAnim(this" not in hub, "a hub row still uses the plain push"

# ── The plan is on screen and copyable ──────────────────────────────────────────
config = read(main / "com/endiq/turtlelauncher/ui/fragment/VersionConfigFragment.kt")
for token in ("MemoryTuner.plan(", "launchPlanText", "launchPlanCopy",
              "ClipData.newPlainText", "refreshLaunchPlan()"):
    assert token in config, f"the version editor is missing {token}"

layout = read(res / "layout/fragment_version_config.xml")
for view_id in ("launch_plan_title", "launch_plan_desc", "launch_plan_text", "launch_plan_copy"):
    assert f"@+id/{view_id}" in layout, f"layout lost {view_id}"

for language, path in (("en", res / "values/strings.xml"), ("vi", res / "values-vi/strings.xml")):
    body = read(path)
    for key in ("launch_plan_title", "launch_plan_java", "launch_plan_memory", "launch_plan_gc",
                "launch_plan_gc_learned", "launch_plan_resolution", "launch_plan_copy",
                "launch_plan_copied"):
        assert f'name="{key}"' in body, f"{language} is missing {key}"
    assert 'name="whats_new_version">' in body, f"{language} is missing the notice version"

# The notice must name the version being built, but hard-coding it here meant every release
# broke this check, so the property file is the source of truth.
import re as _re

props = read(root / "TurtleLauncher/gradle.properties")
code = _re.search(r"launcher_version_code=(\d+)", props)
name = _re.search(r"launcher_version_name=(v\d+)", props)
assert code and name, "gradle.properties has no launcher_version_code / launcher_version_name"
assert int(code.group(1)) == int(name.group(1)[1:]) * 100000, \
    f"versionCode {code.group(1)} does not match versionName {name.group(1)}"
for language, path in (("en", res / "values/strings.xml"), ("vi", res / "values-vi/strings.xml")):
    body = read(path)
    assert f'name="whats_new_version">{name.group(1)}<' in body, \
        f"{language} notice still names an older version than {name.group(1)}"

test = read(root / "TurtleLauncher/src/test/java/com/endiq/turtlelauncher/launch/MemoryTunerTest.kt")
assert "MemoryTuner.plan(" in test and "GcLearning.parse(" in test, \
    "the planner has no behavioural test"
# java.io.File.createTempFile rejects prefixes shorter than three characters.
assert 'createTempFile("gclog"' in test, "the GC-log test would throw before its first assertion"

print("Auto memory plan OK: learned heap, tuned G1/ZGC, visible plan, zoom app-open")
