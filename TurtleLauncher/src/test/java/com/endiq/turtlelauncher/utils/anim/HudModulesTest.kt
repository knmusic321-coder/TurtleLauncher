package com.endiq.turtlelauncher.utils.anim

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The arithmetic behind the HUD module column.
 *
 * A wrong conversion still draws a HUD, it just puts a module a few pixels from where it belongs,
 * which no screenshot would catch. It is pinned here instead.
 */
class HudModulesTest {

    // ── the column ───────────────────────────────────────────────────────────

    @Test
    fun `the default column stacks downward in order`() {
        val heights = floatArrayOf(40f, 40f, 40f, 40f)
        val ys = (0 until 4).map { HudModules.defaultStack(it, heights, 2f, 1920f, false) }
        assertEquals(ys.sorted(), ys)
        assertEquals(0f, ys.first(), 0.001f)
        assertEquals(42f, ys[1], 0.001f)
        assertEquals(84f, ys[2], 0.001f)
    }

    @Test
    fun `a bottom-aligned column ends at the bottom of the screen`() {
        val heights = floatArrayOf(40f, 40f)
        val total = 40f + 40f + 2f
        // The last module starts one height above the bottom's total.
        val last = HudModules.defaultStack(1, heights, 2f, 1920f, true)
        assertEquals(1920f - total + 42f, last, 0.001f)
    }

    @Test
    fun `the first module of a bottom column starts at the top of the column`() {
        val heights = floatArrayOf(40f, 40f)
        val first = HudModules.defaultStack(0, heights, 2f, 1920f, true)
        assertEquals(1920f - 82f, first, 0.001f)
    }

    @Test
    fun `an empty column has no start to give`() {
        assertEquals(0f, HudModules.defaultStack(0, FloatArray(0), 2f, 1920f, false), 0.001f)
    }

    @Test
    fun `an index past the end is clamped instead of reading out of bounds`() {
        // One module of height 40 with no gap: past the end is one step down, not a crash.
        assertEquals(40f, HudModules.defaultStack(10, floatArrayOf(40f), 0f, 1920f, false), 0.001f)
    }

    @Test
    fun `the module order covers exactly the modules the renderer draws`() {
        // A key missing here is a module with no window; an extra one is a window with no module.
        val expected = setOf(
            "fps", "cps", "ping", "keystrokes", "mousestrokes", "ram_graph",
            "system_resources", "memory", "stopwatch", "playtime", "time", "screenshot",
            "session_stats"
        )
        assertEquals(expected, HudModules.ORDER.toSet())
        assertEquals(expected.size, HudModules.ORDER.size)
    }
}
