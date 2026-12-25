package com.endiq.turtlelauncher.launch

import java.io.File
import java.util.Properties

/**
 * "Lighter graphics preset": fast graphics, fewer particles, no entity shadows and lower
 * render/simulation distance, written to the vanilla options.txt before the game reads it.
 * Same rollback contract as [GameFpsOptions]: the original values are kept in a backup file
 * and restored only while they still equal what we wrote, so later in-game edits always win.
 */
object LighterGraphicsPreset {
    private const val ABSENT = "__turtle_absent__"
    private const val APPLIED_SUFFIX = ".applied"

    private fun preset(mcVersionId: String) = linkedMapOf(
        "graphicsMode" to "fast",
        "particles" to MinecraftOptionsSanitizer.lowParticlesValue(mcVersionId),
        "entityShadows" to "false",
        "renderDistance" to "6",
        "simulationDistance" to "6"
    )

    fun apply(gameDir: File, enabled: Boolean, mcVersionId: String = "") {
        val options = File(gameDir, "options.txt")
        if (!options.isFile) return
        val backup = File(gameDir, ".turtle-lite-preset.properties")
        val preset = preset(mcVersionId)
        val state = Properties()
        if (backup.isFile) backup.inputStream().use { state.load(it) }
        val original = options.readLines()
        val values = original.mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon < 0) null else line.substring(0, colon) to line.substring(colon + 1)
        }.toMap()
        val edits = linkedMapOf<String, String?>()
        if (enabled) {
            preset.forEach { (key, value) ->
                if (!state.containsKey(key)) {
                    state.setProperty(key, values[key] ?: ABSENT)
                }
                state.setProperty(key + APPLIED_SUFFIX, value)
                edits[key] = value
            }
            backup.writer().use { state.store(it, "TurtleLauncher lighter graphics rollback values") }
        } else {
            preset.keys.forEach { key ->
                val saved = state.getProperty(key) ?: return@forEach
                val applied = state.getProperty(key + APPLIED_SUFFIX) ?: preset.getValue(key)
                val current = values[key]
                val matchesAppliedParticles = key == "particles" &&
                    current in setOf("minimal", "2") && applied in setOf("minimal", "2")
                if (current == applied || matchesAppliedParticles) {
                    edits[key] = saved.takeUnless { it == ABSENT }
                }
            }
        }
        val seen = mutableSetOf<String>()
        val updated = original.mapNotNull { line ->
            val key = line.substringBefore(':')
            if (key !in edits) line else {
                seen += key
                edits[key]?.let { "$key:$it" }
            }
        }.toMutableList()
        edits.forEach { (key, value) -> if (key !in seen && value != null) updated += "$key:$value" }
        if (updated != original) options.writeText(updated.joinToString("\n", postfix = "\n"))
        if (!enabled && state.isNotEmpty()) {
            state.clear()
            backup.writer().use {
                state.store(it, "Lighter graphics preset inactive; original options restored or user edits preserved")
            }
        }
    }
}
