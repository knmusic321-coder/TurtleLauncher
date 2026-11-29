#!/usr/bin/env python3
"""Guard the v17 download path: ranged lanes and resume for game files, mirror fallback both ways.

The launcher already split mod downloads into four ranged lanes. This pins the same treatment for
the files that actually take the minutes - the game jar, loader installers and their libraries -
plus the three things that make it safe to run on a phone:

  * anything unsplittable, small, or failing falls back to the untouched single stream,
  * a rejected SHA-1 throws the stale .part prefix away instead of resuming from corrupt bytes,
  * the official source has BMCLAPI behind it now, where before it had no second source at all.
"""
from pathlib import Path

repo = Path(__file__).resolve().parents[1]
main = repo / "TurtleLauncher/src/main"
java = main / "java"
resumable_path = java / "com/endiq/turtlelauncher/feature/download/ResumableDownload.kt"
mirror_path = java / "net/endiq/launcher/mirrors/DownloadMirror.java"
utils_path = java / "net/endiq/launcher/utils/DownloadUtils.java"

errors = []


def read(path: Path) -> str:
    if not path.is_file():
        errors.append(f"{path.name}: missing")
        return ""
    return path.read_text()


resumable = read(resumable_path)
mirror = read(mirror_path)
utils = read(utils_path)

# ── Resumable: one probe, resume, low-RAM cap, non-throwing entry ─────────────
for needle, what in (
    ("fun tryDownload(", "a non-throwing entry point for callers with their own fallback"),
    ("isLowRamDevice", "asking the platform whether this is a low-RAM device"),
    ("if (lowRam) 2 else DEFAULT_LANES", "an explicit two-lane cap on low-RAM devices"),
    ("if (lowRam) 64 * 1024 else 128 * 1024", "64 KB lane buffers on low-RAM devices"),
    ('header("Range", "bytes=$offset-")', "resuming a single stream from its offset"),
    ('header("Range", "bytes=$start-$end")', "one explicit range per lane"),
    ("out.setLength(0)", "truncating when a server ignores Range"),
    ("resume instead of starting over", "documenting that a kept .part is the resume point"),
):
    if needle not in resumable:
        errors.append(f"ResumableDownload.kt: missing {what} (`{needle}`)")

if "contentLength(url)" in resumable or "supportsRanges(url)" in resumable:
    errors.append("ResumableDownload.kt: size and range support must come from one probe, not two")
if resumable.count("fun probe(") != 1:
    errors.append("ResumableDownload.kt: probe() must exist exactly once")
if "Content-Range" not in resumable:
    errors.append("ResumableDownload.kt: the probe must survive CDNs that refuse HEAD")

# ── DownloadMirror: gate, order, second source ────────────────────────────────
for needle, what in (
    ("if (downloadClass == DOWNLOAD_CLASS_LIBRARIES", "gating the ranged path to game files"),
    ("ResumableDownload.tryDownload(", "actually using the ranged downloader"),
    ("AllSettings.getParallelModDownloads().getValue()", "reusing the existing lane setting"),
    ("getBmclapiMapping(", "a BMCLAPI address for the fallback"),
    ("? getBmclapiMapping(downloadClass, urlInput)", "trying BMCLAPI after an official failure"),
    (": urlInput;", "still falling back to the official host when the mirror is primary"),
):
    if needle not in mirror:
        errors.append(f"DownloadMirror.java: missing {what} (`{needle}`)")

if mirror.index("DualChannelNetwork.accelerate(") > mirror.index("ResumableDownload.tryDownload("):
    errors.append("DownloadMirror.java: two live links must be tried before one link with lanes")
if mirror.index("ResumableDownload.tryDownload(") > mirror.index(
        "DownloadUtils.downloadFileMonitored"):
    errors.append("DownloadMirror.java: the ranged attempt must come before the single stream")
if mirror.count("downloadOne(") < 3:
    errors.append("DownloadMirror.java: both sources must go through one download helper")
if "DownloadUtils.downloadFileMonitored(url, outputFile, buffer, monitor)" not in mirror:
    errors.append("DownloadMirror.java: the plain path must stay as the fallback")
if "getParallelModDownloads" in mirror and "IntSettingUnit" in mirror:
    errors.append("DownloadMirror.java: no new setting may be added for this")

# ── A rejected hash must not leave a prefix behind ────────────────────────────
if 'outputFile.getName() + ".part"' not in utils:
    errors.append("DownloadUtils: a failed SHA-1 must delete the stale .part prefix")

# ── Release ───────────────────────────────────────────────────────────────────
props = read(repo / "TurtleLauncher/gradle.properties")
for needle in ("launcher_version_code=1700000", "launcher_version_name=v17"):
    if needle not in props:
        errors.append(f"gradle.properties: missing {needle}")
for lang in ("values", "values-vi"):
    strings = read(main / f"res/{lang}/strings.xml")
    if '<string name="whats_new_version">v17</string>' not in strings:
        errors.append(f"{lang}/strings.xml: the release notice is not v17")

if errors:
    print("Ranged download checks failed:")
    for error in errors:
        print("  - " + error)
    raise SystemExit(1)

print("Ranged download checks passed: game files split and resume, official source falls back "
      "to BMCLAPI, low-RAM devices keep two lanes")
