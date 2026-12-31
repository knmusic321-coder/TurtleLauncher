package com.endiq.turtlelauncher.launch

import com.endiq.turtlelauncher.feature.log.Logging
import java.io.File

/**
 * Repairs a small set of persisted options whose legal representation/range changed in modern
 * Minecraft. This runs before the client parses options.txt, so stale values cannot repeatedly
 * fail while the game tries to save its options.
 */
object MinecraftOptionsSanitizer {
    private const val TAG = "MinecraftOptionsSanitizer"

    @JvmStatic
    fun usesNumericParticles(mcVersionId: String): Boolean =
        LaunchArgs.isMinecraftVersionAtLeast(mcVersionId, 26, 2, 0)

    @JvmStatic
    fun lowParticlesValue(mcVersionId: String): String =
        if (usesNumericParticles(mcVersionId)) "2" else "minimal"

    /** Converts an old localized particle enum to the numeric enum used by 26.2+. */
    @JvmStatic
    fun sanitize(gameDir: File, mcVersionId: String) {
        val file = File(gameDir, "options.txt")
        if (!file.isFile) return

        val modernOptionEncoding = usesNumericParticles(mcVersionId)
        val original = file.readLines()
        val changes = linkedMapOf<String, Pair<String, String>>()
        val updated = original.map { line ->
            val separator = line.indexOf(':')
            if (separator < 1) return@map line
            val key = line.substring(0, separator)
            val oldValue = line.substring(separator + 1)
            val newValue = when (key) {
                "gamma" -> if (modernOptionEncoding) sanitizeGamma(oldValue) else null
                "simulationDistance" -> sanitizeSimulationDistance(oldValue, modernOptionEncoding)
                "particles" -> if (modernOptionEncoding) sanitizeParticles(oldValue) else null
                else -> null
            } ?: return@map line

            if (newValue == oldValue) return@map line
            changes.putIfAbsent(key, oldValue to newValue)
            "$key:$newValue"
        }

        if (updated != original) {
            file.writeText(updated.joinToString("\n", postfix = "\n"))
            changes.forEach { (key, values) ->
                Logging.i(TAG, "Corrected invalid options.txt value $key=${values.first} -> ${values.second}")
            }
        }
    }

    private fun sanitizeGamma(value: String): String? {
        val parsed = value.toDoubleOrNull() ?: return "1.0"
        if (!parsed.isFinite() || parsed < 0.0 || parsed > 1.0) return parsed.coerceIn(0.0, 1.0)
            .takeIf { it.isFinite() }?.toString() ?: "1.0"
        return null
    }

    private fun sanitizeSimulationDistance(value: String, modern: Boolean): String? {
        val parsed = value.toIntOrNull() ?: return if (modern) "5" else null
        val minimum = if (modern) 5 else 2
        return parsed.coerceIn(minimum, 32).takeIf { it != parsed }?.toString()
    }

    private fun sanitizeParticles(value: String): String? = when (value.lowercase()) {
        "all" -> "0"
        "decreased", "decreased_particles" -> "1"
        "minimal", "minimal_particles" -> "2"
        else -> {
            val numeric = value.toIntOrNull()
            if (numeric != null && numeric in 0..2) null else "1"
        }
    }
}
