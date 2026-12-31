package com.endiq.turtlelauncher.feature.download

import com.endiq.turtlelauncher.feature.download.item.InfoItem
import com.endiq.turtlelauncher.feature.download.item.VersionItem
import java.io.File
import java.util.Locale

/** Filename-based duplicate guard shared by the normal and multi-mod install flows. */
object ModInstallGuard {
    @JvmStatic
    fun findExistingJar(modsFolder: File, item: InfoItem, version: VersionItem? = null): File? {
        if (!modsFolder.isDirectory) return null
        val candidates = buildList {
            add(item.slug)
            add(item.projectId)
            add(item.title)
            version?.fileName?.let { add(File(it).nameWithoutExtension) }
        }.map(::normalize).filter { it.isNotBlank() }.distinct()
        val files = modsFolder.listFiles()?.filter { file ->
            file.isFile && (file.name.endsWith(".jar", true) || file.name.endsWith(".jar.disabled", true))
        }.orEmpty()
        return files.firstOrNull { file ->
            val rawStem = file.name.removeSuffixIgnoreCase(".disabled").removeSuffixIgnoreCase(".jar")
            val stem = normalize(rawStem.substringAfterLast(']'))
            candidates.any { candidate -> looksLikeSameMod(stem, candidate) }
        }
    }

    private fun looksLikeSameMod(stem: String, candidate: String): Boolean {
        if (stem == candidate) return true
        val compact = candidate.filter(Char::isLetterOrDigit)
        val prefixes = listOf(candidate, compact).filter { it.isNotBlank() }.distinct()
        val loaderOrPlatformTokens = setOf("fabric", "forge", "neoforge", "quilt", "mc", "client", "universal")
        return prefixes.any { prefix ->
            if (!stem.startsWith(prefix)) return@any false
            val remaining = stem.drop(prefix.length).trimStart('-', '_', '.', ' ')
            if (remaining.isEmpty()) return@any false
            val firstToken = remaining.takeWhile { it.isLetterOrDigit() }
            firstToken.firstOrNull()?.let { it.isDigit() || (it == 'v' && firstToken.drop(1).firstOrNull()?.isDigit() == true) } == true ||
                (firstToken in loaderOrPlatformTokens && Regex(".*(?:^|[-_.])v?\\d.*").matches(remaining))
        }
    }

    private fun normalize(value: String): String = value
        .trim()
        .lowercase(Locale.ROOT)
        .replace(Regex("\\s+"), "-")
        .replace(Regex("[^a-z0-9._-]"), "")
        .trim('-', '_', '.')

    private fun String.removeSuffixIgnoreCase(suffix: String): String =
        if (endsWith(suffix, ignoreCase = true)) dropLast(suffix.length) else this
}
