package com.endiq.turtlelauncher.utils.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules behind "Adjust in the game menu".
 *
 * This panel replaces a sliders-only editor with direct manipulation on a preview, so the things
 * worth pinning are the ones that would silently corrupt a user's layout: the stored format, the
 * clamping that keeps a piece on screen, and the piece table the preview and the renderer both
 * have to agree on.
 *
 * Only the pure functions are exercised. Reading a toggle goes through AllSettings, which needs
 * a Context, so the switch table is pinned by tests/check_menu_tuning.py instead - touching it
 * here made the JVM test fail with ExceptionInInitializerError, which is how that boundary was
 * found.
 */
class MenuTuningModelTest {

    // ── The piece table ──────────────────────────────────────────────────────

    @Test
    fun `every piece key is unique`() {
        val keys = MenuTuningModel.ALL.map { it.key }
        assertEquals(keys.size, keys.distinct().size)
    }

    @Test
    fun `each tab reports the pieces it actually owns`() {
        for (tab in MenuTuningModel.Tab.entries) {
            val pieces = MenuTuningModel.piecesOf(tab)
            assertTrue("$tab must not be empty", pieces.isNotEmpty())
            assertTrue("$tab pieces must all be tagged $tab", pieces.all { it.tab == tab })
            assertEquals(pieces.size, MenuTuningModel.countOf(tab))
        }
        // The two tabs together are the whole table: a piece the user cannot reach is a bug.
        assertEquals(
            MenuTuningModel.ALL.size,
            MenuTuningModel.countOf(MenuTuningModel.Tab.HUD) +
                MenuTuningModel.countOf(MenuTuningModel.Tab.MENU)
        )
    }

    @Test
    fun `the hud tab carries the modules the renderer draws`() {
        // These keys are read by GameMenuViewWrapper; renaming one here without renaming it there
        // would leave an orphaned setting and a piece that cannot be moved.
        val expected = setOf(
            "fps", "cps", "ping", "keystrokes", "mousestrokes", "ram_graph",
            "system_resources", "memory", "stopwatch", "playtime", "time", "screenshot",
            "session_stats"
        )
        assertEquals(expected, MenuTuningModel.HUD_PIECES.map { it.key }.toSet())
    }

    @Test
    fun `the menu tab carries the island and its group chips`() {
        val expected = setOf(
            "menu_island", "tab_debug", "tab_recording", "tab_control", "tab_hotbar", "tab_adb"
        )
        assertEquals(expected, MenuTuningModel.MENU_PIECES.map { it.key }.toSet())
    }

    @Test
    fun `only the hud modules are listed as switchable`() {
        // The switch table itself lives next to AllSettings, which needs a Context and cannot be
        // instantiated here, so this pins the shape it has to match: every HUD module has one,
        // and the menu surface - which is always on screen - has none. tests/check_menu_tuning.py
        // reads the source to keep the table and this list in step.
        val switchable = setOf(
            "fps", "cps", "ping", "keystrokes", "mousestrokes", "ram_graph",
            "system_resources", "memory", "stopwatch", "playtime", "time", "screenshot",
            "session_stats"
        )
        assertEquals(switchable, MenuTuningModel.HUD_PIECES.map { it.key }.toSet())
        assertTrue(
            "no piece on the menu tab may be switchable",
            MenuTuningModel.MENU_PIECES.none { it.key in switchable }
        )
    }

    @Test
    fun `unknown pieces resolve to null instead of throwing`() {
        assertNull(MenuTuningModel.piece("nope"))
        assertNotNull(MenuTuningModel.piece("fps"))
    }

    // ── Clamping ─────────────────────────────────────────────────────────────

    @Test
    fun `sanitize keeps scale and alpha in range`() {
        val wild = MenuTuningModel.sanitize(
            MenuTuningModel.Placement(x = 0.5f, y = 0.5f, scale = 99f, alpha = 0f)
        )
        assertEquals(MenuTuningModel.MAX_SCALE, wild.scale, 0.0001f)
        assertEquals(MenuTuningModel.MIN_ALPHA, wild.alpha, 0.0001f)
    }

    @Test
    fun `sanitize leaves a position that rounds past the edge alone`() {
        // A module dragged against the right edge is stored as a fraction of the screen minus its
        // own width, and the arithmetic can land a hair over 1. Clamping it back to 1 snapped the
        // module a few pixels inward on every reopen - the drift this feature exists to remove.
        val edge = MenuTuningModel.Placement(x = 1.02f, y = -0.01f, scale = 1f, alpha = 1f)
        val clean = MenuTuningModel.sanitize(edge)
        assertEquals(1.02f, clean.x, 0.0001f)
        assertEquals(-0.01f, clean.y, 0.0001f)
    }

    @Test
    fun `sanitize still rejects a position that is not a position`() {
        // The bound is generous, not absent: a corrupt file cannot place a module light-years out.
        val wild = MenuTuningModel.sanitize(
            MenuTuningModel.Placement(x = 500f, y = -500f, scale = 1f, alpha = 1f)
        )
        assertTrue("x=${wild.x}", wild.x <= 4f)
        assertTrue("y=${wild.y}", wild.y >= -4f)
    }

    @Test
    fun `sanitize replaces NaN and infinity, so a corrupt value cannot blank the screen`() {
        val broken = MenuTuningModel.sanitize(
            MenuTuningModel.Placement(
                x = Float.NaN,
                y = Float.POSITIVE_INFINITY,
                scale = Float.NaN,
                alpha = Float.NEGATIVE_INFINITY
            )
        )
        assertFalse(broken.x.isNaN())
        assertFalse(broken.y.isInfinite())
        assertTrue(broken.scale in MenuTuningModel.MIN_SCALE..MenuTuningModel.MAX_SCALE)
        assertTrue(broken.alpha in MenuTuningModel.MIN_ALPHA..MenuTuningModel.MAX_ALPHA)
    }

    @Test
    fun `a value exactly on a boundary is kept`() {
        val edge = MenuTuningModel.Placement(
            x = 0f, y = 1f, scale = MenuTuningModel.MIN_SCALE, alpha = MenuTuningModel.MAX_ALPHA
        )
        assertEquals(edge, MenuTuningModel.sanitize(edge))
    }

    // ── Defaults ─────────────────────────────────────────────────────────────

    @Test
    fun `default slots stack pieces without overlapping`() {
        val total = 6
        val ys = (0 until total).map { MenuTuningModel.defaultPlacement(it, total).y }
        assertEquals(ys.sorted(), ys)
        assertEquals(ys.size, ys.distinct().size)
        assertTrue(ys.all { it in 0f..1f })
    }

    @Test
    fun `a single piece gets the default corner`() {
        assertEquals(MenuTuningModel.Placement(), MenuTuningModel.defaultPlacement(0, 1))
    }

    @Test
    fun `a stored placement wins over the default slot`() {
        val stored = mapOf("fps" to MenuTuningModel.Placement(x = 0.7f, y = 0.3f))
        val placement = MenuTuningModel.placementOf("fps", stored, index = 0, total = 12)
        assertEquals(0.7f, placement.x, 0.0001f)
        assertEquals(0.3f, placement.y, 0.0001f)
    }

    @Test
    fun `an untouched piece falls back to its slot`() {
        val placement = MenuTuningModel.placementOf("ping", emptyMap(), index = 2, total = 4)
        assertEquals(MenuTuningModel.defaultPlacement(2, 4), placement)
    }

    // ── The stored format ────────────────────────────────────────────────────

    @Test
    fun `encode then decode round-trips a layout`() {
        val original = mapOf(
            "fps" to MenuTuningModel.Placement(0.25f, 0.5f, 1.5f, 0.8f),
            "ping" to MenuTuningModel.Placement(0f, 1f, 1f, 1f)
        )
        val decoded = MenuTuningModel.decode(MenuTuningModel.encode(original))
        assertEquals(original.keys, decoded.keys)
        for ((key, expected) in original) {
            val actual = decoded.getValue(key)
            assertEquals(expected.x, actual.x, 0.001f)
            assertEquals(expected.y, actual.y, 0.001f)
            assertEquals(expected.scale, actual.scale, 0.001f)
            assertEquals(expected.alpha, actual.alpha, 0.001f)
        }
    }

    @Test
    fun `a malformed or empty blob decodes to nothing instead of throwing`() {
        // The launcher settings screen must still open after a half-written file.
        assertEquals(emptyMap<String, MenuTuningModel.Placement>(), MenuTuningModel.decode(""))
        assertEquals(emptyMap<String, MenuTuningModel.Placement>(), MenuTuningModel.decode("not json"))
        assertEquals(emptyMap<String, MenuTuningModel.Placement>(), MenuTuningModel.decode("{}"))
    }

    @Test
    fun `decoded values are clamped, so a hand-edited file cannot push a piece off screen`() {
        val decoded = MenuTuningModel.decode("""{"fps":{"x":9,"y":-9,"s":50,"a":0}}""")
        val fps = decoded.getValue("fps")
        // 9 is past the hard bound on a stored fraction (4), so it is pulled back to it.
        assertEquals(4f, fps.x, 0.0001f)
        assertEquals(-4f, fps.y, 0.0001f)
        assertEquals(MenuTuningModel.MAX_SCALE, fps.scale, 0.0001f)
        assertEquals(MenuTuningModel.MIN_ALPHA, fps.alpha, 0.0001f)
    }

    @Test
    fun `encoding an empty layout is an empty object`() {
        assertEquals("{}", MenuTuningModel.encode(emptyMap()))
    }

    @Test
    fun `changed count only counts pieces that were actually touched`() {
        val stored = mapOf("fps" to MenuTuningModel.Placement(x = 0.1f))
        assertEquals(1, MenuTuningModel.changedCount(stored))
        assertTrue(MenuTuningModel.isChanged("fps", stored))
        assertFalse(MenuTuningModel.isChanged("ping", stored))
    }

    // ── The readout ──────────────────────────────────────────────────────────

    @Test
    fun `percent formats to one decimal and clamps`() {
        assertEquals("12.5%", MenuTuningModel.percent(0.125f))
        assertEquals("100.0%", MenuTuningModel.percent(2f))
        assertEquals("0.0%", MenuTuningModel.percent(-1f))
    }
}
