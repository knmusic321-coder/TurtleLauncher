#!/usr/bin/env python3
"""Guard the JNA native-archive fix: version suffix, real extension, missing-file retry.

Minecraft 26.4-pre-3 lists net.java.dev.jna:jna:5.19.1-mojang, whose version JSON only
offers a JAR on libraries.minecraft.net. The downloader forced
jna-5.19.1-mojang.aar from Maven Central (404, error swallowed) and NativesExtractor then
crashed opening the missing file. These checks pin the three parts of the fix: strip the
-mojang suffix for the AAR, check the real extension before opening, and retry the
recorded URL instead of crashing.
"""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
tasks = root / "TurtleLauncher/src/main/java/net/endiq/launcher/tasks"
downloader = (tasks / "MinecraftDownloader.java").read_text()
extractor = (tasks / "NativesExtractor.java").read_text()

errors = []


def need(body, needle, what):
    if needle not in body:
        errors.append(f"missing {what}: `{needle}`")


# ── Version normalization + real extension in the scheduler ───────────────────
sched = downloader.split("private void scheduleNativeLibraryDownload", 1)[1]
sched = sched.split("private void scheduleLibraryDownloads", 1)[0]
need(sched, 'artifact.path.endsWith(".aar")', "using a metadata .aar as-is")
need(sched, "version.indexOf('-')", "finding the version suffix")
need(sched, "version.substring(0, dash)", "stripping the -mojang suffix")
need(sched, '".aar"', "resolving the Android AAR")
need(sched, "baseRepository + path", "building the Maven Central URL")
if "FileUtils.removeExtension(libArtifactPath)" in sched:
    errors.append("scheduler still hardcodes .aar on the metadata artifact path")


def resolve_aar(name):
    group, artifact, version = name.split(":")
    version = version.split("-", 1)[0]
    return f"{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.aar"


assert resolve_aar("net.java.dev.jna:jna:5.19.1-mojang") == \
    "net/java/dev/jna/jna/5.19.1/jna-5.19.1.aar"
assert resolve_aar("net.java.dev.jna:jna:5.13.0") == \
    "net/java/dev/jna/jna/5.13.0/jna-5.13.0.aar"

# ── Missing file: retry from the recorded URL, never crash ────────────────────
need(downloader, "class DeclaredNative", "a native entry that keeps its URL")
need(downloader, "mDeclaredNatives.add(new DeclaredNative(targetPath, downloadUrl))",
     "recording the download URL")
extract = downloader.split("private void extractNatives", 1)[1]
extract = extract.split("private String buildNativesSignature", 1)[0]
need(extract, "if (!source.isFile())", "checking the file before extracting")
need(extract, "declared.url", "retrying from the recorded URL")
need(extract, "if (source.isFile()) nativesExtractor.extractFromAar(source)",
     "skipping a file that is still missing")
if "extractFromAar(source);" in extract.replace(
        "if (source.isFile()) nativesExtractor.extractFromAar(source);", ""):
    errors.append("extractNatives still opens the native archive unconditionally")

# ── NativesExtractor: extension check before opening ──────────────────────────
extract_body = extractor.split("public void extractFromAar", 1)[1]
need(extract_body, "!source.isFile()", "missing-file guard in extractFromAar")
need(extract_body, '!lowerName.endsWith(".aar") && !lowerName.endsWith(".jar")',
     "real .jar/.aar extension check before opening")

if errors:
    print("JNA natives checks failed:")
    for error in errors:
        print("  - " + error)
    raise SystemExit(1)

print("JNA natives OK: -mojang suffix stripped for the AAR, extension checked, missing file retried")
