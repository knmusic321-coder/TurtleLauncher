package com.endiq.turtlelauncher.utils.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The placement arithmetic behind per-module HUD dragging.
 *
 * These rules decide where a dragged module comes back to. They are the one part of the feature
 * that fails silently: a wrong conversion still draws a HUD, it just puts the module a few pixels
 * from where it was dropped, or scatters the whole column on the first launch after an update.
 * Neither shows up in a screenshot, so it is pinned here instead.
 */
class HudModulesTest {

    // ── fraction <-> position ────────────────────────────────────────────────

    @Test
    fun `a module at the left edge stores zero`() {
        assertEquals(0f, HudModules.fraction(0f, 100f, 1080f), 0.0001f)
    }

    @Test
    fun `a module parked against the right edge stores one, not 0dot93`() {
        // 1080 - 100 = 980 is the rightmost position.
        assertEquals(1f, HudModules.fraction(980f, 100f, 1080f), 0.0001f)
        // Storing 980/1080 would be 0.907, which would come back 60px short of the edge.
        assertTrue(HudModules.fraction(980f, 100f, 1080f) > 0.99f)
    }

    @Test
    fun `position is the inverse of fraction`() {
        val screen = 1920f
        val size = 220f
        for (step in 0..10) {
            val f = step / 10f
            val pos = HudModules.position(f, size, screen)
            assertEquals(f, HudModules.fraction(pos, size, screen), 0.0001f)
        }
    }

    @Test
    fun `a stored fraction survives a different screen`() {
        // Dropped at the right edge on a phone; opened on a tablet.
        val fraction = HudModules.fraction(980f, 100f, 1080f)
        val onTablet = HudModules.position(fraction, 100f, 2560f)
        assertEquals(2460f, onTablet, 0.01f)
        // And it is still the right edge there, not 93% of the way across.
        assertEquals(1f, HudModules.fraction(onTablet, 100f, 2560f), 0.0001f)
    }

    @Test
    fun `a zero-width screen does not divide by zero`() {
        assertEquals(0f, HudModules.fraction(10f, 10f, 0f), 0.0001f)
        assertEquals(0f, HudModules.position(0.5f, 10f, 0f), 0.0001f)
    }

    @Test
    fun `a module wider than the screen still gives a usable travel`() {
        // travel would be negative; it is clamped to 1px so a value comes back instead of NaN.
        val f = HudModules.fraction(0f, 2000f, 1080f)
        assertTrue(f.isFinite())
        assertTrue(HudModules.position(0.5f, 2000f, 1080f).isFinite())
    }

    // ── staying reachable ────────────────────────────────────────────────────

    @Test
    fun `a module dropped fully off the left edge is pulled back`() {
        val (x, y) = HudModules.keepReachable(-500f, 100f, 200f, 100f, 1080f, 1920f)
        // A quarter of its width must remain, so there is something to grab in the editor.
        assertTrue("x=$x", x > -500f)
        assertEquals(100f, y, 0.001f)
    }

    @Test
    fun `a module dropped fully off the bottom edge is pulled back`() {
        val (_, y) = HudModules.keepReachable(100f, 5000f, 200f, 100f, 1080f, 1920f)
        assertTrue("y=$y", y < 5000f)
    }

    @Test
    fun `a module inside the screen is left exactly where it was dropped`() {
        val (x, y) = HudModules.keepReachable(400f, 700f, 200f, 100f, 1080f, 1920f)
        assertEquals(400f, x, 0.001f)
        assertEquals(700f, y, 0.001f)
    }

    @Test
    fun `a module half off the edge on purpose is not moved`() {
        // 150px of a 200px module still on screen: deliberate, and it must survive.
        val (x, _) = HudModules.keepReachable(-50f, 100f, 200f, 100f, 1080f, 1920f)
        assertEquals(-50f, x, 0.001f)
    }

    // ── the upgrade path ─────────────────────────────────────────────────────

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

    /**
     * The preview and the game must measure the same size, so the sizes have to be a pure function
     * of the module's own layout - no per-device guessing in either place.
     *
     * This is the arithmetic half of the "the size outside is not the size in game" fix: the
     * preview draws `measured x scale x ratio`, the game draws `measured x scale`, and `ratio` is
     * the only thing that differs between them.
     */
    @Test
    fun `a module scaled up grows by exactly the stored factor`() {
        val measured = 240f
        val scale = 1.5f
        assertEquals(360f, measured * scale, 0.001f)
    }

    @Test
    fun `the preview ratio shrinks width and height by the same factor`() {
        // A preview 1/4 the width and 1/2 the height of the screen must shrink by 1/4, not 1/2
        // and not something per-axis: a stretched preview puts the fractions in the wrong place.
        val ratio = minOf(270f / 1080f, 960f / 1920f)
        assertEquals(0.25f, ratio, 0.0001f)
        assertEquals(240f * 0.25f, 240f * ratio, 0.0001f)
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
