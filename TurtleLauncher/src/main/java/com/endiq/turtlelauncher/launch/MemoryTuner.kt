package com.endiq.turtlelauncher.launch

/**
 * The JVM numbers a launch will use, decided once instead of left to the player: heap, collector
 * flags and the resolution the version starts at.
 *
 * Automatic is the default (`autoRamCalculator` ships on). A per-version `-Xmx`/`-Xms` or a
 * collector typed into the version's Java arguments always wins, and the version editor shows the
 * resolved plan so nothing here is a hidden decision.
 */
object MemoryTuner {
    private const val MIN_HEAP_MB = 512

    data class Plan(
        val xmsMb: Int,
        val xmxMb: Int,
        val collector: String,
        val collectorArgs: String,
        val auto: Boolean,
        val learned: GcLearning.Summary?,
        /** The user asked for ZGC on a runtime that does not have it; drop that flag. */
        val stripUnsupportedCollector: Boolean
    ) {
        /** The JVM argument line this plan adds. `java` itself is not part of it. */
        val jvmArgs: String
            get() = buildList {
                add("-Xms${xmsMb}M")
                add("-Xmx${xmxMb}M")
                collectorArgs.split(' ').filter { it.isNotBlank() }.forEach { add(it) }
            }.joinToString(" ")
    }

    /** The collector this launch will actually use; the key the learned figures live under. */
    @JvmStatic
    fun collectorFor(userArgs: String, javaMajor: Int): String {
        val requested = JvmArguments.collector(userArgs) ?: return "G1"
        return if (requested == "ZGC" && javaMajor in 1..16) "G1" else requested
    }

    /** Pure on purpose: the caller supplies the learned [GcLearning.Summary], so this stays
     *  testable without Android settings and the plan cannot read storage mid-launch. */
    @JvmStatic
    fun plan(
        baseMb: Int,
        totalRamMb: Long,
        auto: Boolean,
        equalHeap: Boolean,
        learned: GcLearning.Summary?,
        userArgs: String,
        javaMajor: Int
    ): Plan {
        val collector = collectorFor(userArgs, javaMajor)
        val unsupported = JvmArguments.collector(userArgs) == "ZGC" && javaMajor in 1..16
        val xmx = heapMb(baseMb, learned?.peakUsedMb, totalRamMb, auto)
        return Plan(
            xmsMb = if (equalHeap) xmx else (xmx / 2).coerceAtLeast(256),
            xmxMb = xmx,
            collector = if (unsupported) "G1" else collector,
            // A ZGC request that this runtime cannot honour falls back to tuned G1 instead of
            // leaving the launch on the runtime default collector.
            collectorArgs = if (unsupported) "-XX:+UseG1GC " + gcArgs("G1", xmx, javaMajor)
            else gcArgs(collector, xmx, javaMajor),
            auto = auto,
            learned = if (auto) learned else null,
            stripUnsupportedCollector = unsupported
        )
    }

    internal fun gcArgs(collector: String, xmxMb: Int, javaMajor: Int): String = when {
        // Generational ZGC is the phone-relevant one: short pauses without compacting the whole
        // heap. It needs Java 21, and from Java 23 -XX:+UseZGC already means it.
        collector == "ZGC" && javaMajor in 21..22 ->
            "-XX:+UnlockExperimentalVMOptions -XX:+ZGenerational"
        collector == "ZGC" -> ""
        // G1 spreads 2048 regions over the heap and puts anything larger than half a region on
        // the slow humongous path. Minecraft allocates multi-megabyte arrays constantly, so
        // bigger regions for bigger heaps keep those allocations ordinary.
        collector == "G1" -> "-XX:G1HeapRegionSize=${regionMb(xmxMb)}M"
        else -> ""
    }

    internal fun regionMb(xmxMb: Int): Int = when {
        xmxMb < 2048 -> 1
        xmxMb < 4096 -> 2
        xmxMb < 8192 -> 4
        else -> 8
    }

    internal fun heapMb(baseMb: Int, learnedPeakMb: Int?, totalRamMb: Long, auto: Boolean): Int {
        if (!auto || learnedPeakMb == null || learnedPeakMb <= 0) return baseMb
        // Only a clearly different measurement moves the heap: one menu-only session must not
        // shrink every later launch, and a session that filled the heap gets more room.
        val target = when {
            learnedPeakMb * 100L >= baseMb * 85L -> baseMb + baseMb / 4
            learnedPeakMb * 2L <= baseMb -> maxOf(learnedPeakMb * 2, baseMb * 6 / 10)
            else -> baseMb
        }
        val ceiling = if (totalRamMb > 0) (totalRamMb * 45 / 100).toInt() else baseMb + baseMb / 4
        return target.coerceIn(minOf(MIN_HEAP_MB, baseMb), maxOf(baseMb, ceiling))
    }
}
