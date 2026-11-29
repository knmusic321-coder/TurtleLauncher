package com.endiq.turtlelauncher.launch

import com.endiq.turtlelauncher.feature.log.Logging
import com.endiq.turtlelauncher.setting.AllSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Learns the real heap and pause cost of a version from the GC log of the session that just
 * ended, and hands the figure to [MemoryTuner] so the next launch starts from a measurement
 * instead of a guess.
 *
 * There is no separate benchmark process on purpose: an Android app cannot start a second JVM,
 * so the honest measurement is the session the player already ran. The version editor shows the
 * collected numbers, and a session launched with -XX:+UseZGC lands in its own bucket, which is
 * what makes a G1-vs-ZGC comparison possible on the phone the game actually runs on.
 */
object GcLearning {
    private const val TAG = "GcLearning"
    private const val MAX_ENTRIES = 24

    /** GC(7) Pause Young (Normal) (G1 Evacuation Pause) 87M->23M(256M) 12.345ms
     *  Newer JDKs print 87M(256M)->23M(256M), hence the optional middle group. */
    private val pauseLine = Regex("""Pause .*?(\d+)M(?:\(\d+M\))?->(\d+)M\((\d+)M\) ([\d.]+)ms""")

    data class Summary(
        val version: String,
        val collector: String,
        val sessions: Int,
        val pauses: Int,
        val avgPauseMs: Double,
        val worstPauseMs: Double,
        /** Highest heap in use right before a collection: the heap this version really needed. */
        val peakUsedMb: Int,
        /** Highest heap still live right after a collection. */
        val liveHeapMb: Int
    )

    /** Latest measurement for [version]; with [collector] set, only that collector's figures. */
    @JvmStatic
    fun summaryFor(version: String, collector: String? = null): Summary? =
        load().lastOrNull { it.version == version && (collector == null || it.collector == collector) }

    /**
     * Reads [gcLog], files the result under version+collector and deletes the log, so the next
     * launch starts a fresh file and one session is never averaged with an old one.
     */
    @Synchronized
    @JvmStatic
    fun record(version: String, gcLog: File?, collector: String) {
        if (version.isBlank() || gcLog == null || !gcLog.isFile) return
        val session = parse(gcLog, version, collector)
        gcLog.delete()
        if (session == null) return

        val all = load().toMutableList()
        val previous = all.lastOrNull { it.version == version && it.collector == collector }
        all.removeAll { it.version == version && it.collector == collector }
        all += if (previous == null) session else merge(previous, session)
        while (all.size > MAX_ENTRIES) all.removeAt(0)
        save(all)
        Logging.i(
            TAG,
            "Learned $collector for $version: ${session.avgPauseMs} ms average pause, " +
                "${session.peakUsedMb}MB peak heap over ${session.pauses} collections"
        )
    }

    internal fun parse(file: File, version: String, collector: String): Summary? {
        var pauses = 0
        var total = 0.0
        var worst = 0.0
        var used = 0
        var live = 0
        runCatching {
            file.useLines { lines ->
                for (line in lines) {
                    val match = pauseLine.find(line) ?: continue
                    val ms = match.groupValues[4].toDoubleOrNull() ?: continue
                    pauses++
                    total += ms
                    worst = maxOf(worst, ms)
                    used = maxOf(used, match.groupValues[1].toIntOrNull() ?: 0)
                    live = maxOf(live, match.groupValues[2].toIntOrNull() ?: 0)
                }
            }
        }.onFailure { Logging.w(TAG, "Could not read ${file.name}: ${it.message}") }
        if (pauses == 0) return null
        return Summary(version, collector, 1, pauses, total / pauses, worst, used, live)
    }

    private fun merge(previous: Summary, session: Summary): Summary {
        val pauses = previous.pauses + session.pauses
        val average = if (pauses == 0) 0.0
        else (previous.avgPauseMs * previous.pauses + session.avgPauseMs * session.pauses) / pauses
        return previous.copy(
            sessions = previous.sessions + 1,
            pauses = pauses,
            avgPauseMs = average,
            worstPauseMs = maxOf(previous.worstPauseMs, session.worstPauseMs),
            peakUsedMb = maxOf(previous.peakUsedMb, session.peakUsedMb),
            liveHeapMb = maxOf(previous.liveHeapMb, session.liveHeapMb)
        )
    }

    private fun load(): List<Summary> = runCatching {
        val raw = AllSettings.gcLearning.getValue()
        if (raw.isBlank()) emptyList() else {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                Summary(
                    version = item.optString("version"),
                    collector = item.optString("collector"),
                    sessions = item.optInt("sessions"),
                    pauses = item.optInt("pauses"),
                    avgPauseMs = item.optDouble("avg"),
                    worstPauseMs = item.optDouble("worst"),
                    peakUsedMb = item.optInt("used"),
                    liveHeapMb = item.optInt("live")
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun save(all: List<Summary>) {
        val array = JSONArray()
        all.forEach { summary ->
            array.put(JSONObject().apply {
                put("version", summary.version)
                put("collector", summary.collector)
                put("sessions", summary.sessions)
                put("pauses", summary.pauses)
                put("avg", summary.avgPauseMs)
                put("worst", summary.worstPauseMs)
                put("used", summary.peakUsedMb)
                put("live", summary.liveHeapMb)
            })
        }
        AllSettings.gcLearning.put(array.toString()).save()
    }
}
