#!/usr/bin/env python3
"""Guard mod dependency, multi-select, and already-installed download behavior."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "TurtleLauncher/src/main"
errors: list[str] = []


def source(path: str) -> str:
    return (MAIN / path).read_text()


def require(body: str, needle: str, description: str) -> None:
    if needle not in body:
        errors.append(f"missing {description}: {needle}")


adapter = source("java/com/endiq/turtlelauncher/feature/download/InfoAdapter.kt")
resource_fragment = source("java/com/endiq/turtlelauncher/ui/fragment/download/resource/AbstractResourceDownloadFragment.kt")
version_adapter = source("java/com/endiq/turtlelauncher/feature/download/VersionAdapter.kt")
dialog = source("java/com/endiq/turtlelauncher/ui/dialog/ModDependenciesDialog.kt")
installer = source("java/com/endiq/turtlelauncher/feature/download/ModBatchInstaller.kt")
guard = source("java/com/endiq/turtlelauncher/feature/download/ModInstallGuard.kt")
platform = source("java/com/endiq/turtlelauncher/feature/download/platform/AbstractPlatformHelper.kt")
dialog_layout = (MAIN / "res/layout/dialog_mod_dependencies.xml").read_text()
resource_layout = (MAIN / "res/layout/fragment_download_resource.xml").read_text()

require(adapter, "avatarHandler.postDelayed(runnable, 2_000L)", "two-second avatar long-press")
require(adapter, "toggleSelection(touchedItem)", "avatar and row multi-select")
require(resource_layout, "@+id/bulk_download_button", "bulk download action button")
require(resource_fragment, "selected.map { ModBatchInstaller.Request(it) }", "selected projects sent to batch installer")
require(dialog_layout, "@+id/download_required_button", "third required-dependencies button")
require(dialog, "installWithRequiredDependencies?.invoke()", "required-dependencies button callback")
require(version_adapter, "ModBatchInstaller.Request(infoItem, versionItem)", "selected version and required-dependency batch")
require(installer, "dependency.dependencyType != DependencyType.REQUIRED", "only mandatory dependencies included")
require(installer, "helper.getVersions(item, true)", "compatible dependency version resolution")
require(installer, "ModInstallGuard.findExistingJar", "skip duplicates in bulk plan and before queuing")
require(guard, "file.name.endsWith(\".jar\", true)", "check existing JARs in the mods directory")
require(platform, "ModInstallGuard.findExistingJar(getModsPath(), infoItem, version)", "skip already-installed single mod downloads")

if errors:
    print("Mod bulk-download checks failed:")
    for error in errors:
        print("  - " + error)
    raise SystemExit(1)

print("Mod bulk-download checks OK: 2s selection, required dependency planning, duplicate guard")
