#!/usr/bin/env python3
"""Guard the v60 launch-speed mechanisms.

Pressing Play used to repeat work before the game JVM started:
  * every existing library/asset was queued as a download task;
  * the mod conflict detector scanned every mod jar;
  * the six-request Microsoft sign-in chain ran again right after the last one;
  * runtime/renderer setup and the blocking launch ran on the UI thread path;
  * the same version JSON was read and parsed about five times.

v61 also guards against passing JVM Class Data Sharing flags at launch: the
Android game JVMs quit right after the black screen when given
-XX:ArchiveClassesAtExit/-XX:+AutoCreateSharedArchive/-XX:SharedArchiveFile.
"""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
main = root / "TurtleLauncher/src/main/java"
errors = []


def read(path: Path) -> str:
    return path.read_text()


def need(body: str, needle: str, what: str) -> None:
    if needle not in body:
        errors.append(f"missing {what}: `{needle}`")


downloader = read(main / "net/endiq/launcher/tasks/MinecraftDownloader.java")
need(downloader, "mFastBootSkippedFiles", "Fast Boot existing-file counter")
need(downloader, "AllSettings.getFastBoot().getValue() && sha1 == null && targetFile.isFile()",
     "Fast Boot existing-file fast path in scheduleDownload")
sched = downloader.split("private void scheduleDownload", 1)[1].split("private void scheduleNativeLibraryDownload", 1)[0]
if sched.index("targetFile.isFile()") > sched.index("FileUtils.ensureParentDirectory(targetFile)"):
    errors.append("existing-file fast path must run before mkdir work")

maint = read(main / "com/endiq/turtlelauncher/feature/mod/ModAutoMaintenance.kt")
need(maint, "val conflictCheckEnabled = runCatching { AllSettings.modConflictDetection.getValue() }.getOrDefault(true) &&\n                !fastBoot",
     "Fast Boot gating of the pre-launch mod conflict scan")

launch = read(main / "com/endiq/turtlelauncher/launch/LaunchGame.kt")
need(launch, "MICROSOFT_SESSION_REUSE_MS = 10 * 60 * 1000L", "10-minute Microsoft session reuse window")
need(launch, "AccountUtils.isMicrosoftAccount(currentAccount)", "Microsoft session reuse account check")
need(launch, "lastMicrosoftProfileRefreshMs", "Microsoft session freshness check")
run = launch.split("fun runGame(", 1)[1].split("private fun getRuntime", 1)[0]
dispatch = run.index("TaskExecutors.getDefault().execute")
for token in ("AutoSettingsOptimizer.apply", "Renderers.setCurrentRenderer", "getRuntime(activity"):
    at = run.index(token)
    if at < dispatch:
        errors.append(f"{token} still runs before the background launch task")

tools = read(main / "net/endiq/launcher/Tools.java")
need(tools, "VERSION_INFO_CACHE_TTL_MS = 15000L", "short-lived version JSON cache")
need(tools, "CachedVersionInfo", "cached parsed version info holder")

settings = read(main / "com/endiq/turtlelauncher/setting/AllSettings.kt")
if "cdsClassSharing" in settings:
    errors.append("CDS setting must stay removed: Android game JVMs crash with CDS flags")

launch_args = read(main / "com/endiq/turtlelauncher/launch/LaunchArgs.kt")
for token in ("getCdsArgs", "CdsArchiveManager", "SharedArchiveFile", "ArchiveClassesAtExit"):
    if token in launch_args:
        errors.append(f"LaunchArgs must not pass CDS JVM args (found `{token}`)")

if errors:
    print("Launch speed checks failed:")
    for error in errors:
        print("  - " + error)
    raise SystemExit(1)

print("Launch speed OK: fast Boot skips, cached JSON, background setup, no CDS crash flags")
