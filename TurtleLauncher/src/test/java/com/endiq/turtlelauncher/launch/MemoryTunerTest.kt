package com.endiq.turtlelauncher.launch

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class MemoryTunerTest {
    @Test
    fun learnedHeapOnlyMovesWhenTheSessionClearlyDisagrees() {
        // Nothing learned yet, or automatic mode off: the device figure stands.
        assertEquals(2048, MemoryTuner.heapMb(2048, null, 8192, true))
        assertEquals(2048, MemoryTuner.heapMb(2048, 700, 8192, false))
        // A session that used 73% of the heap is normal play: leave the heap alone.
        assertEquals(2048, MemoryTuner.heapMb(2048, 1500, 8192, true))
        // Never more than twice the peak that was actually used.
        assertEquals(1400, MemoryTuner.heapMb(2048, 700, 8192, true))
        // A session that filled the heap gets a quarter more room.
        assertEquals(2560, MemoryTuner.heapMb(2048, 2000, 8192, true))
        // The 45% ceiling never shrinks the configured base heap either.
        assertEquals(4096, MemoryTuner.heapMb(4096, 4096, 8192, true))
        assertEquals(3686, MemoryTuner.heapMb(3072, 3000, 8192, true))
    }

    @Test
    fun regionSizeFollowsTheHeap() {
        assertEquals(1, MemoryTuner.regionMb(1024))
        assertEquals(2, MemoryTuner.regionMb(2058))
        assertEquals(4, MemoryTuner.regionMb(4096))
        assertEquals(8, MemoryTuner.regionMb(8192))
    }

    @Test
    fun g1IsTunedAndGenerationalZgcIsSelectedOnlyWhereItExists() {
        assertEquals("-XX:G1HeapRegionSize=4M", MemoryTuner.gcArgs("G1", 4096, 21))
        assertEquals(
            "-XX:+UnlockExperimentalVMOptions -XX:+ZGenerational",
            MemoryTuner.gcArgs("ZGC", 4096, 21)
        )
        // From Java 23 generational is what plain ZGC means.
        assertEquals("", MemoryTuner.gcArgs("ZGC", 4096, 23))
    }

    @Test
    fun planHonoursAPerVersionCollectorAndHeapOverride() {
        val plan = MemoryTuner.plan(2048, 8192, true, true, null, "-Xmx3G -XX:+UseSerialGC", 21)
        assertEquals("Serial", plan.collector)
        assertEquals("", plan.collectorArgs)
        assertEquals("-Xms2048M -Xmx2048M", plan.jvmArgs)
    }

    @Test
    fun zgcOnAnOldRuntimeIsReplacedInsteadOfBreakingTheLaunch() {
        val plan = MemoryTuner.plan(2048, 8192, true, true, null, "-XX:+UseZGC", 8)
        assertEquals("G1", plan.collector)
        assertEquals(true, plan.stripUnsupportedCollector)
    }

    @Test
    fun gcLogGivesPeakHeapAndPauses() {
        // createTempFile needs a prefix of at least three characters.
        val log = File.createTempFile("gclog", ".log")
        log.writeText(
            """
            [0.512s][info][gc] GC(1) Pause Young (Normal) (G1 Evacuation Pause) 87M->23M(256M) 12.345ms
            [9.480s][info][gc] GC(2) Pause Young (Normal) (G1 Evacuation Pause) 700M->180M(2048M) 30.000ms
            """.trimIndent()
        )
        val summary = GcLearning.parse(log, "1.21", "G1")!!
        assertEquals(2, summary.pauses)
        assertEquals(700, summary.peakUsedMb)
        assertEquals(180, summary.liveHeapMb)
        assertEquals(21.1725, summary.avgPauseMs, 0.001)
        assertEquals(30.0, summary.worstPauseMs, 0.001)
        log.delete()
    }
}
