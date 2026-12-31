package com.endiq.turtlelauncher.feature

import android.content.Context
import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.feature.log.Logging
import com.endiq.turtlelauncher.setting.AllSettings
import com.endiq.turtlelauncher.setting.unit.BooleanSettingUnit
import net.endiq.launcher.Tools
import java.io.File
import java.util.Properties

/**
 * The in-game tweaks the launcher can really apply: a vanilla `options.txt` value or a bundled
 * resource pack. Nothing here reads the game world, so nothing here pretends to.
 *
 * Split in two groups on purpose:
 *
 *  - [OPTIONS]: keys Minecraft already understands. Written before the game reads options.txt,
 *    with the original value kept in `.turtle-tweaks.properties` so turning a tweak off puts the
 *    user's own value back - and a value they changed in game afterwards always wins.
 *  - [PACKS]: one small resource pack per effect, installed into `resourcepacks/` and added to
 *    the `resourcePacks` list next to "vanilla" so it overrides the vanilla texture.
 *
 * A tweak the game does not support on some version (e.g. `toggleCrouch` before 1.20.5) only
 * means that key is ignored: nothing else is touched.
 */
object GameTweaks {
    private const val TAG = "GameTweaks"
    private const val ROLLBACK = ".turtle-tweaks.properties"
    private const val ABSENT = "__turtle_absent__"
    private const val APPLIED = ".applied"

    /** One vanilla option and the value that turns the tweak on. */
    data class Option(
        val unit: BooleanSettingUnit,
        val option: String,
        val on: String,
        val titleRes: Int,
        val descRes: Int
    )

    /** One bundled resource pack. The asset name is also the file name in `resourcepacks/`. */
    data class PackTweak(
        val unit: BooleanSettingUnit,
        val asset: String,
        val titleRes: Int,
        val descRes: Int
    )

    val OPTIONS: List<Option> = listOf(
        Option(AllSettings.tweakFullbright, "gamma", "1.0",
            R.string.setting_tweak_fullbright_title, R.string.setting_tweak_fullbright_desc),
        Option(AllSettings.tweakNoClouds, "renderClouds", "false",
            R.string.setting_tweak_no_clouds_title, R.string.setting_tweak_no_clouds_desc),
        Option(AllSettings.tweakNoViewBobbing, "bobView", "false",
            R.string.setting_tweak_no_view_bobbing_title, R.string.setting_tweak_no_view_bobbing_desc),
        Option(AllSettings.tweakLowParticles, "particles", "minimal",
            R.string.setting_tweak_low_particles_title, R.string.setting_tweak_low_particles_desc),
        Option(AllSettings.tweakToggleSneak, "toggleCrouch", "true",
            R.string.setting_tweak_toggle_sneak_title, R.string.setting_tweak_toggle_sneak_desc),
    )

    val PACKS: List<PackTweak> = listOf(
        PackTweak(AllSettings.tweakLowFire, "turtle_low_fire.zip",
            R.string.setting_tweak_low_fire_title, R.string.setting_tweak_low_fire_desc),
        PackTweak(AllSettings.tweakNoPumpkinBlur, "turtle_no_pumpkin_blur.zip",
            R.string.setting_tweak_no_pumpkin_blur_title, R.string.setting_tweak_no_pumpkin_blur_desc),
        PackTweak(AllSettings.tweakNoVignette, "turtle_no_vignette.zip",
            R.string.setting_tweak_no_vignette_title, R.string.setting_tweak_no_vignette_desc),
    )

    /** Call once before the game reads options.txt - next to Dark Mode. */
    @JvmStatic
    fun applyOnLaunch(context: Context, mcVersionId: String = "") {
        runCatching { applyOptions(mcVersionId) }.onFailure { Logging.e(TAG, "Could not apply game options", it) }
        for (pack in PACKS) {
            runCatching { applyPack(context, pack) }
                .onFailure { Logging.e(TAG, "Could not apply ${pack.asset}", it) }
        }
    }

    // ── options.txt ──────────────────────────────────────────────────────────

    private fun applyOptions(mcVersionId: String) {
        val gameDir = MCOptions.getGameDir()
        val options = File(gameDir, "options.txt")
        if (!options.isFile) return
        val backup = File(gameDir, ROLLBACK)
        val state = Properties()
        if (backup.isFile) backup.inputStream().use { state.load(it) }

        val original = options.readLines()
        val values = original.mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon < 0) null else line.substring(0, colon) to line.substring(colon + 1)
        }.toMap()

        val edits = linkedMapOf<String, String?>()
        for (tweak in OPTIONS) {
            val applied = state.getProperty(tweak.option + APPLIED)
            val currentApplied = if (tweak.option == "particles") {
                com.endiq.turtlelauncher.launch.MinecraftOptionsSanitizer.lowParticlesValue(mcVersionId)
            } else tweak.on
            if (tweak.unit.getValue()) {
                // Remember the user's own value once, before the first write.
                if (!state.containsKey(tweak.option)) {
                    state.setProperty(tweak.option, values[tweak.option] ?: ABSENT)
                }
                state.setProperty(tweak.option + APPLIED, currentApplied)
                edits[tweak.option] = currentApplied
            } else if (applied != null && (
                    values[tweak.option] == applied ||
                        (tweak.option == "particles" && values[tweak.option] in setOf("minimal", "2") &&
                            applied in setOf("minimal", "2"))
                    )) {
                // Restore only a value we wrote: a change made in game is kept.
                edits[tweak.option] = state.getProperty(tweak.option)?.takeUnless { it == ABSENT }
                state.remove(tweak.option + APPLIED)
            }
        }
        if (edits.isEmpty()) return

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
        backup.writer().use { state.store(it, "TurtleLauncher game tweak rollback values") }
    }

    // ── resource packs ───────────────────────────────────────────────────────

    private fun applyPack(context: Context, tweak: PackTweak) {
        val enabled = tweak.unit.getValue()
        if (!enabled) {
            setPackInOptions(tweak.asset, false)
            return
        }
        val dir = File(MCOptions.getGameDir(), "resourcepacks")
        dir.mkdirs()
        Tools.copyAssetFile(context, tweak.asset, dir.absolutePath, tweak.asset, true)
        setPackInOptions(tweak.asset, true)
    }

    /**
     * Adds or removes one pack id. `resourcePacks` is ordered low to high priority, so the pack is
     * inserted right after "vanilla" - before it, vanilla would win and the toggle would do
     * nothing.
     */
    private fun setPackInOptions(asset: String, enabled: Boolean) {
        val id = "file/$asset"
        val list = (MCOptions.get("resourcePacks") ?: "[]").trim()
            .removePrefix("[").removeSuffix("]")
            .split(',')
            .map { it.trim().trim('"') }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (enabled) {
            if (id in list) return
            val vanilla = list.indexOf("vanilla")
            if (vanilla >= 0) list.add(vanilla + 1, id) else list.add(id)
        } else {
            if (id !in list) return
            list.removeAll { it == id }
        }
        MCOptions.set("resourcePacks", list.joinToString(",", "[", "]") { "\"$it\"" })
        MCOptions.save()
    }
}
