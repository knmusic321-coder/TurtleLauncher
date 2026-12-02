package com.endiq.turtlelauncher.launch

import java.io.File
import java.util.Properties

/**
 * Owns only maxFps/enableVsync while explicit Uncapped FPS or Frame Pacing is active. Before
 * the first edit, persist their original values. On disable, restore ONLY values still equal to
 * what we wrote: a player's subsequent in-game changes always win. No game files or backups are
 * deleted.
 */
object GameFpsOptions {
    private val UNCAPPED = linkedMapOf("maxFps" to "260", "enableVsync" to "false")
    private const val ABSENT = "__turtle_absent__"

    /** Applied value per key; lets a later disable tell our write apart from a user edit. */
    private const val APPLIED_SUFFIX = ".applied"

    /** Frame pacing: vsync on, cap on the panel refresh - the swap interval holds the rhythm. */
    private fun pacing(pacingFps: Int) =
        linkedMapOf("maxFps" to pacingFps.toString(), "enableVsync" to "true")

    fun apply(gameDir: File, uncapped: Boolean, pacingFps: Int = 0) {
        val options = File(gameDir, "options.txt")
        if (!options.isFile) return
        val backup = File(gameDir, ".turtle-fps-options.properties")
        val state = Properties()
        if (backup.isFile) backup.inputStream().use { state.load(it) }
        val original = options.readLines()
        val values = original.mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon < 0) null else line.substring(0, colon) to line.substring(colon + 1)
        }.toMap()
        val wanted = when {
            uncapped -> UNCAPPED
            pacingFps > 0 -> pacing(pacingFps)
            else -> null
        }
        val edits = linkedMapOf<String, String?>()
        if (wanted != null) {
            wanted.forEach { (key, value) ->
                if (!state.containsKey(key)) state.setProperty(key, values[key] ?: ABSENT)
                state.setProperty(key + APPLIED_SUFFIX, value)
                edits[key] = value
            }
            // Write rollback data first; a failed backup must never modify Minecraft's file.
            backup.writer().use { state.store(it, "TurtleLauncher FPS rollback values") }
        } else {
            UNCAPPED.keys.forEach { key ->
                val saved = state.getProperty(key) ?: return@forEach
                val applied = state.getProperty(key + APPLIED_SUFFIX) ?: UNCAPPED.getValue(key)
                if (values[key] == applied) edits[key] = saved.takeUnless { it == ABSENT }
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
        if (wanted == null && state.isNotEmpty()) {
            // Keep the backup file, but mark ownership released for the next explicit enable.
            state.clear()
            backup.writer().use { state.store(it, "FPS overrides inactive; original options restored or user edits preserved") }
        }
    }
}
