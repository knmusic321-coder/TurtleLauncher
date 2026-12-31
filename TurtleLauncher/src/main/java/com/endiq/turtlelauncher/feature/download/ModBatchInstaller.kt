package com.endiq.turtlelauncher.feature.download

import android.content.Context
import android.widget.Toast
import com.endiq.mcgui.ProgressLayout
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.feature.download.enums.DependencyType
import com.endiq.turtlelauncher.feature.download.enums.ModLoader
import com.endiq.turtlelauncher.feature.download.item.InfoItem
import com.endiq.turtlelauncher.feature.download.item.ModLikeVersionItem
import com.endiq.turtlelauncher.feature.download.item.ModVersionItem
import com.endiq.turtlelauncher.feature.download.item.VersionItem
import com.endiq.turtlelauncher.feature.download.platform.AbstractPlatformHelper
import com.endiq.turtlelauncher.feature.download.utils.ModLoaderUtils
import com.endiq.turtlelauncher.feature.log.Logging
import com.endiq.turtlelauncher.feature.version.VersionsManager
import com.endiq.turtlelauncher.task.Task
import com.endiq.turtlelauncher.task.TaskExecutors
import net.endiq.launcher.progresskeeper.ProgressKeeper
import org.jackhuang.hmcl.util.versioning.VersionNumber
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Resolves compatible project versions and required dependencies before queuing any downloads. */
object ModBatchInstaller {
    private const val PREPARING_PROGRESS_KEY = "mod-batch-version-resolution"
    private val isPreparing = AtomicBoolean(false)

    data class Request(val item: InfoItem, val selectedVersion: VersionItem? = null)

    private data class DownloadEntry(
        val item: InfoItem,
        val version: VersionItem,
        val helper: AbstractPlatformHelper,
        val target: File
    )

    private data class PlanSummary(
        val modsFolder: File? = null,
        val entries: List<DownloadEntry> = emptyList(),
        val skipped: Int = 0,
        val failedRoots: Int = 0,
        val errors: List<String> = emptyList(),
        val noProfile: Boolean = false
    )

    @JvmStatic
    fun enqueue(context: Context, requests: List<Request>) {
        if (requests.isEmpty()) return
        if (!isPreparing.compareAndSet(false, true)) {
            Toast.makeText(context, R.string.tasks_ongoing, Toast.LENGTH_SHORT).show()
            return
        }
        ProgressLayout.setProgress(PREPARING_PROGRESS_KEY, 0, R.string.generic_waiting)
        Toast.makeText(context, R.string.download_mod_batch_preparing, Toast.LENGTH_SHORT).show()
        Task.runTask {
            buildPlan(requests)
        }.ended(TaskExecutors.getAndroidUI()) { plan ->
            ProgressLayout.clearProgress(PREPARING_PROGRESS_KEY)
            isPreparing.set(false)
            val summary = plan ?: PlanSummary(failedRoots = requests.size)
            if (summary.noProfile) {
                Toast.makeText(context, R.string.download_mod_batch_no_profile, Toast.LENGTH_LONG).show()
                return@ended
            }

            var queued = 0
            var skipped = summary.skipped
            var queueFailures = 0
            val folder = summary.modsFolder
            if (folder != null) {
                folder.mkdirs()
                summary.entries.forEach { entry ->
                    val progressKey = entry.target.absolutePath
                    when {
                        ModInstallGuard.findExistingJar(folder, entry.item, entry.version) != null -> skipped++
                        entry.target.exists() || ProgressKeeper.containsProgress(progressKey) -> skipped++
                        else -> runCatching {
                            ProgressLayout.setProgress(progressKey, 0, R.string.generic_waiting)
                            entry.helper.installMod(entry.item, entry.version, entry.target, progressKey)
                            queued++
                        }.onFailure { error ->
                            ProgressLayout.clearProgress(progressKey)
                            queueFailures++
                            Logging.e("ModBatchInstaller", "Could not queue ${entry.item.title}", error)
                        }
                    }
                }
            }

            val failed = summary.failedRoots + queueFailures
            Toast.makeText(
                context,
                context.getString(R.string.download_mod_batch_summary, queued, skipped, failed),
                Toast.LENGTH_LONG
            ).show()
            if (summary.errors.isNotEmpty()) {
                Logging.w("ModBatchInstaller", "Some selected mods could not be planned: ${summary.errors.joinToString()}")
            }
        }.onThrowable { error ->
            Logging.e("ModBatchInstaller", "Failed to prepare selected mods", error)
            TaskExecutors.runInUIThread {
                ProgressLayout.clearProgress(PREPARING_PROGRESS_KEY)
                isPreparing.set(false)
                Toast.makeText(context, R.string.download_mod_batch_failed, Toast.LENGTH_LONG).show()
            }
        }.execute()
    }

    private fun buildPlan(requests: List<Request>): PlanSummary {
        val current = VersionsManager.getCurrentVersion() ?: return PlanSummary(noProfile = true)
        val versionInfo = current.getVersionInfo() ?: return PlanSummary(noProfile = true)
        val mcVersion = versionInfo.minecraftVersion.takeIf { it.isNotBlank() }
            ?: return PlanSummary(noProfile = true)
        val loader = versionInfo.loaderInfo?.firstNotNullOfOrNull { ModLoaderUtils.getModLoader(it.name) }
        val modsFolder = File(current.getGameDir(), "mods")
        val allEntries = linkedMapOf<String, DownloadEntry>()
        val queuedProjects = mutableSetOf<String>()
        val errors = mutableListOf<String>()
        var skipped = 0
        var failedRoots = 0

        requests.distinctBy { projectKey(it.item) }.forEach { request ->
            val staged = linkedMapOf<String, DownloadEntry>()
            val stagedProjects = mutableSetOf<String>()
            var stagedSkipped = 0
            val rootError = runCatching {
                resolveTree(
                    request.item,
                    request.selectedVersion,
                    mcVersion,
                    loader,
                    modsFolder,
                    staged,
                    stagedProjects,
                    queuedProjects + allEntries.keys,
                    mutableSetOf()
                ) { stagedSkipped++ }
            }.getOrElse { error ->
                Logging.e("ModBatchInstaller", "Version resolution failed for ${request.item.title}", error)
                errors.add("${request.item.title}: ${error.message ?: "resolution error"}")
                false
            }

            if (rootError) {
                val collision = staged.values.firstOrNull { entry ->
                    allEntries.values.any { existing ->
                        existing.target.name.equals(entry.target.name, ignoreCase = true) &&
                            existing.version.fileUrl != entry.version.fileUrl
                    }
                }
                if (collision != null) {
                    failedRoots++
                    errors.add("${request.item.title}: a selected mod has a conflicting file name")
                } else {
                    staged.forEach { (key, entry) ->
                        val alreadyPlannedFile = allEntries.values.any { existing ->
                            existing.target.name.equals(entry.target.name, ignoreCase = true) &&
                                existing.version.fileUrl == entry.version.fileUrl
                        }
                        if (!alreadyPlannedFile) allEntries.putIfAbsent(key, entry)
                        queuedProjects.add(projectKey(entry.item))
                    }
                    skipped += stagedSkipped
                }
            } else {
                failedRoots++
                if (errors.none { it.startsWith("${request.item.title}:") }) {
                    errors.add("${request.item.title}: no compatible version or a required dependency is unavailable")
                }
            }
        }

        return PlanSummary(modsFolder, allEntries.values.toList(), skipped, failedRoots, errors)
    }

    /** Returns false for an unresolvable required edge, making that root's plan all-or-nothing. */
    private fun resolveTree(
        item: InfoItem,
        preferredVersion: VersionItem?,
        mcVersion: String,
        loader: ModLoader?,
        modsFolder: File,
        staged: MutableMap<String, DownloadEntry>,
        stagedProjects: MutableSet<String>,
        previouslyQueued: Set<String>,
        visiting: MutableSet<String>,
        onSkipped: () -> Unit
    ): Boolean {
        val key = projectKey(item)
        if (key in previouslyQueued || key in stagedProjects) return true
        if (!visiting.add(key)) return true // circular requirement; the project is already on this branch

        val helper = item.platform.helper.copy()
        val versions = if (preferredVersion != null) {
            listOf(preferredVersion)
        } else {
            helper.getVersions(item, true).orEmpty()
                .filter { isCompatible(it, mcVersion, loader) }
                .sortedByDescending { it.uploadDate.time }
        }
        val selected = versions.firstOrNull { preferredVersion != null || isCompatible(it, mcVersion, loader) }
        if (selected == null) {
            visiting.remove(key)
            return false
        }

        if (ModInstallGuard.findExistingJar(modsFolder, item, selected) != null) {
            onSkipped()
            stagedProjects.add(key)
            visiting.remove(key)
            return true
        }

        val modVersion = selected as? ModVersionItem
        if (modVersion != null) {
            for (dependency in modVersion.dependencies) {
                if (dependency.dependencyType != DependencyType.REQUIRED) continue
                if (!resolveTree(
                        dependency,
                        null,
                        mcVersion,
                        loader,
                        modsFolder,
                        staged,
                        stagedProjects,
                        previouslyQueued,
                        visiting,
                        onSkipped
                    )
                ) {
                    visiting.remove(key)
                    return false
                }
            }
        }

        val safeName = File(selected.fileName).name
        if (!safeName.endsWith(".jar", ignoreCase = true) || safeName.isBlank()) {
            visiting.remove(key)
            return false
        }
        val target = File(modsFolder, safeName)
        val normalizedTarget = target.name.lowercase(Locale.ROOT)
        val collision = staged.values.firstOrNull { it.target.name.lowercase(Locale.ROOT) == normalizedTarget }
        if (collision != null && collision.version.fileUrl != selected.fileUrl) {
            visiting.remove(key)
            return false
        }
        if (collision == null) {
            staged[key] = DownloadEntry(item, selected, helper, target)
        }
        stagedProjects.add(key)
        visiting.remove(key)
        return true
    }

    private fun isCompatible(version: VersionItem, mcVersion: String, loader: ModLoader?): Boolean {
        val gameVersionMatches = version.mcVersions.any { candidate ->
            runCatching { VersionNumber.compare(candidate, mcVersion) == 0 }.getOrDefault(candidate == mcVersion)
        }
        if (!gameVersionMatches) return false
        val supportedLoaders = (version as? ModLikeVersionItem)?.modloaders.orEmpty()
        return supportedLoaders.isEmpty() || (loader != null && supportedLoaders.contains(loader))
    }

    private fun projectKey(item: InfoItem): String = "${item.platform.name}:${item.projectId}"
}
