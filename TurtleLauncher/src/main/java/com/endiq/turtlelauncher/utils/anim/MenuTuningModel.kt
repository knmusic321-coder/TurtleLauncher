package com.endiq.turtlelauncher.utils.anim

import com.endiq.turtlelauncher.R
import com.endiq.turtlelauncher.setting.AllSettings
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.endiq.turtlelauncher.setting.unit.BooleanSettingUnit
import com.endiq.turtlelauncher.setting.unit.StringSettingUnit
import kotlin.math.roundToInt

/**
 * The data behind "Adjust in the game menu", rewritten as a direct-manipulation panel.
 *
 * The old panel listed six pieces next to four sliders per piece: the user had to translate
 * "horizontal offset -32 dp" into a position on a screen they could not see. This model is what
 * makes the replacement possible - the panel draws the menu, the user drags a piece inside that
 * drawing, and the numbers move because the finger did.
 *
 * Deliberately free of Android view types: everything here is a pure function over the persisted
 * settings, so it is testable on the JVM and `tests/check_menu_tuning.py` can pin the rules
 * without an emulator. Saved positions are fractions of the preview (0..1), never pixels or dp,
 * so the same numbers survive a density, orientation or preview-size change.
 */
object MenuTuningModel {

    /**
     * One draggable thing in the in-game menu.
     *
     * [spansRow] marks the pieces that own a whole bar in the preview (the island, the
     * keystroke/Mousestroke blocks), instead of sitting inline like a label.
     */
    data class Piece(
        val key: String,
        val labelRes: Int,
        val tab: Tab,
        val spansRow: Boolean = false,
    )

    /**
     * The panel's two tabs. They split the screen by what the user is trying to arrange, not by
     * what the code calls it: the HUD readouts are placed over the game, the menu island and its
     * group chips are placed inside the menu. Adding a third tab was considered and rejected -
     * every piece would then be two taps away from the preview it is being dragged in.
     */
    enum class Tab { HUD, MENU }

    /**
     * The in-game HUD, one entry per module the renderer actually supports. Keys are stable
     * strings because these pieces have no view id of their own - they are drawn by
     * `GameMenuViewWrapper` into a single window, not inflated from a layout.
     *
     * The order is the on-screen order, top to bottom, and doubles as the default position order
     * when nothing has been dragged yet.
     */
    val HUD_PIECES: List<Piece> = listOf(
        Piece("fps", R.string.setting_game_menu_show_fps_title, Tab.HUD),
        Piece("cps", R.string.setting_hud_cps_title, Tab.HUD),
        Piece("ping", R.string.setting_hud_ping_title, Tab.HUD),
        Piece("keystrokes", R.string.setting_hud_keystrokes_title, Tab.HUD, spansRow = true),
        Piece("mousestrokes", R.string.setting_hud_mousestrokes_title, Tab.HUD, spansRow = true),
        Piece("ram_graph", R.string.setting_hud_ram_graph_title, Tab.HUD),
        Piece("system_resources", R.string.setting_hud_system_resources_title, Tab.HUD),
        Piece("memory", R.string.setting_game_menu_show_memory_title, Tab.HUD),
        Piece("stopwatch", R.string.setting_hud_stopwatch_title, Tab.HUD),
        Piece("playtime", R.string.setting_hud_playtime_title, Tab.HUD),
        Piece("time", R.string.setting_hud_time_title, Tab.HUD),
        Piece("screenshot", R.string.setting_hud_screenshot_button_title, Tab.HUD),
        // Session Stats is the one new module here, and it only claims what this session can
        // prove: elapsed time and how many presses/clicks were counted. No block or death counts,
        // no coordinates, no speed - the launcher cannot see the world, only its own inputs.
        Piece("session_stats", R.string.setting_hud_session_stats_title, Tab.HUD),
    )

    /** The menu surface itself: the island, its group chips and the drag handle. */
    val MENU_PIECES: List<Piece> = listOf(
        Piece("menu_island", R.string.layout_editor_island, Tab.MENU, spansRow = true),
        Piece("tab_debug", R.string.option_category_debug, Tab.MENU),
        Piece("tab_recording", R.string.option_category_recording, Tab.MENU),
        Piece("tab_control", R.string.option_category_control, Tab.MENU),
        Piece("tab_hotbar", R.string.option_category_hotbar, Tab.MENU),
        Piece("tab_adb", R.string.option_category_adb, Tab.MENU),
    )

    val ALL: List<Piece> = HUD_PIECES + MENU_PIECES

    fun piecesOf(tab: Tab): List<Piece> =
        if (tab == Tab.HUD) HUD_PIECES else MENU_PIECES

    fun piece(key: String): Piece? = ALL.firstOrNull { it.key == key }

    /** How many pieces each tab actually has, for the "HUD Modules (12)" chip. */
    fun countOf(tab: Tab): Int = piecesOf(tab).size

    // ── The switches ─────────────────────────────────────────────────────────

    /**
     * The boolean setting that shows or hides each piece. Built lazily per key so the model file
     * has no direct dependency on AllSettings' eager initialisation order.
     */
    private val TOGGLES: Map<String, BooleanSettingUnit> by lazy {
        mapOf(
            "fps" to AllSettings.gameMenuShowFPS,
            "cps" to AllSettings.showCpsHud,
            "ping" to AllSettings.showPingHud,
            "keystrokes" to AllSettings.showKeystrokesHud,
            "mousestrokes" to AllSettings.showMousestrokesHud,
            "ram_graph" to AllSettings.showRamGraphHud,
            "system_resources" to AllSettings.showSystemResourcesHud,
            "memory" to AllSettings.gameMenuShowMemory,
            "stopwatch" to AllSettings.showStopwatchHud,
            "playtime" to AllSettings.showPlaytimeHud,
            "time" to AllSettings.showTimeHud,
            "screenshot" to AllSettings.showScreenshotButtonHud,
            "session_stats" to AllSettings.showSessionStatsHud,
            // The menu surface itself is always part of the menu; it has no switch.
        )
    }

    /**
     * Whether this piece is currently on screen. A piece with no switch is always visible, so
     * the menu surface can be arranged without being able to delete itself.
     */
    fun isVisible(key: String): Boolean = TOGGLES[key]?.getValue() ?: true

    fun hasSwitch(key: String): Boolean = TOGGLES.containsKey(key)

    /**
     * Turns one piece on or off. The renderer picks this up on its next refresh, which is why the
     * panel below writes the setting instead of hiding its own preview view.
     */
    fun setVisible(key: String, visible: Boolean) {
        TOGGLES[key]?.put(visible)?.save()
    }

    // ── Position, size and opacity ───────────────────────────────────────────

    /** A piece's placement as fractions of the preview, plus its scale and opacity. */
    data class Placement(
        val x: Float = 0f,
        val y: Float = 0f,
        val scale: Float = 1f,
        val alpha: Float = 1f
    )

    const val MIN_SCALE = 0.5f
    const val MAX_SCALE = 2.0f
    const val MIN_ALPHA = 0.2f
    const val MAX_ALPHA = 1.0f

    /** Keeps a stored value usable even when the file was hand-edited or written by a bug. */
    /**
     * Keeps a placement usable without moving it.
     *
     * [x] and [y] are deliberately **not** clamped to 0..1 any more. They still mean "fraction of
     * the screen", but a HUD module is no longer drawn inside the preview - it is placed by the
     * in-game editor at an absolute position and then stored as that fraction, and a module near
     * the right or bottom edge can round to slightly past 1. Clamping would snap it back a few
     * pixels on every reopen, which is exactly the "settings do not match the game" complaint.
     * The absolute range is bounded instead, and the editor clamps to the screen it actually has.
     */
    fun sanitize(placement: Placement): Placement = Placement(
        x = placement.x.finite().coerceIn(-MAX_FRACTION, MAX_FRACTION),
        y = placement.y.finite().coerceIn(-MAX_FRACTION, MAX_FRACTION),
        scale = placement.scale.finite().coerceIn(MIN_SCALE, MAX_SCALE),
        alpha = placement.alpha.finite().coerceIn(MIN_ALPHA, MAX_ALPHA)
    )

    /** Hard bound on a stored fraction: anything past this is a corrupt value, not a position. */
    private const val MAX_FRACTION = 4f

    private fun Float.finite(): Float = if (isNaN() || isInfinite()) 0f else this

    /** Percent for the "X 12.5% · Y 84.0%" readout under the preview. */
    fun percent(value: Float): String =
        String.format(java.util.Locale.US, "%.1f%%", value.coerceIn(0f, 1f) * 100f)

    /**
     * Defaults when a piece has never been dragged: stack the pieces down the left edge in the
     * order they are declared, so the untouched preview already looks like the real HUD.
     */
    fun defaultPlacement(index: Int, total: Int): Placement {
        if (total <= 1) return Placement()
        val step = 0.82f / (total - 1)
        return Placement(y = (0.04f + step * index).coerceIn(0f, 1f))
    }

    // ── Persistence ──────────────────────────────────────────────────────────

    /**
     * Reads [AllSettings.hudModulePositions]. The setting existed but nothing ever read it, so
     * the format is defined here for the first time: a flat object keyed by piece key.
     *
     * Malformed JSON is treated as "nothing stored yet" rather than an error - a launcher must
     * still open its settings screen after a bad write.
     */
    fun decode(raw: String): Map<String, Placement> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val root = JsonParser.parseString(raw).asJsonObject
            buildMap {
                for (key in root.keySet()) {
                    val entry = root.get(key) as? JsonObject ?: continue
                    put(
                        key,
                        sanitize(
                            Placement(
                                x = entry.floatOr("x", 0f),
                                y = entry.floatOr("y", 0f),
                                scale = entry.floatOr("s", 1f),
                                alpha = entry.floatOr("a", 1f)
                            )
                        )
                    )
                }
            }
        }.getOrDefault(emptyMap())
    }

    /**
     * Gson rather than `org.json`: the model is exercised by a JVM unit test, where `org.json` is
     * a stubbed Android class that throws "not mocked". Gson is an ordinary JVM library, so the
     * stored format is testable on CI without a device.
     */
    fun encode(placements: Map<String, Placement>): String {
        val root = JsonObject()
        for ((key, placement) in placements) {
            val clean = sanitize(placement)
            root.add(
                key,
                JsonObject().apply {
                    addProperty("x", round3(clean.x))
                    addProperty("y", round3(clean.y))
                    addProperty("s", round3(clean.scale))
                    addProperty("a", round3(clean.alpha))
                }
            )
        }
        return root.toString()
    }

    /** Missing or null fields fall back instead of throwing, so a partial entry still loads. */
    private fun JsonObject.floatOr(name: String, fallback: Float): Float =
        get(name)?.takeIf { !it.isJsonNull }?.let { runCatching { it.asFloat }.getOrNull() } ?: fallback

    /** Three decimals is ~0.1% of a 1080p preview: finer than a finger can aim. */
    private fun round3(value: Float): Double = (value * 1000f).roundToInt() / 1000.0

    /**
     * The placement the panel should draw: what was stored, or this piece's default slot.
     *
     * [index] and [total] come from the piece's position in its list, so a piece that has never
     * been moved still lands somewhere sensible instead of piling up in the top-left corner.
     */
    fun placementOf(
        key: String,
        stored: Map<String, Placement>,
        index: Int,
        total: Int
    ): Placement = sanitize(stored[key] ?: defaultPlacement(index, total))

    /** True when this piece differs from its untouched state, for the panel's summary line. */
    fun isChanged(key: String, stored: Map<String, Placement>): Boolean = stored.containsKey(key)

    /** How many pieces have been changed, for the settings row. */
    fun changedCount(stored: Map<String, Placement>): Int = ALL.count { stored.containsKey(it.key) }

    // ── Reading and writing the stored layout ────────────────────────────────

    /** The layout currently saved in [AllSettings.hudModulePositions]. */
    fun load(): Map<String, Placement> =
        runCatching { decode(AllSettings.hudModulePositions.getValue()) }.getOrDefault(emptyMap())

    /**
     * Saves one piece. Written through the settings unit (not a private preferences file) so the
     * layout travels with a settings backup, and so the in-game renderer can read the same values
     * without knowing this panel exists.
     */
    fun store(key: String, placement: Placement, unit: StringSettingUnit = AllSettings.hudModulePositions) {
        val next = load().toMutableMap()
        next[key] = sanitize(placement)
        unit.put(encode(next)).save()
    }

    /**
     * Saves several pieces at once.
     *
     * The in-game editor moves every module in one gesture, and writing each one separately would
     * rewrite the whole settings file once per piece - and, worse, a failure halfway through
     * would leave half an arrangement on disk. One encode, one write.
     */
    fun storeMany(
        placements: Map<String, Placement>,
        unit: StringSettingUnit = AllSettings.hudModulePositions
    ) {
        if (placements.isEmpty()) return
        val next = load().toMutableMap()
        placements.forEach { (key, placement) -> next[key] = sanitize(placement) }
        unit.put(encode(next)).save()
    }

    /** Forgets one piece, putting it back to its default slot. */
    fun forget(key: String, unit: StringSettingUnit = AllSettings.hudModulePositions) {
        val next = load().toMutableMap()
        next.remove(key)
        unit.put(encode(next)).save()
    }

    /** Forgets every piece on the screen; the next refresh draws the menu as shipped. */
    fun resetAll(unit: StringSettingUnit = AllSettings.hudModulePositions) {
        unit.put("{}").save()
    }
}
