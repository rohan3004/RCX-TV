package com.rcx.tv.player

import android.os.Build
import android.os.SystemClock
import android.os.Trace

/**
 * In-memory zap timing: key press -> first rendered frame, kept in a small ring buffer for a stats
 * overlay (nothing is persisted or sent). Also wraps the zap phases in system-trace sections so a
 * Perfetto / Macrobenchmark `TraceSectionMetric("rcx.zap")` can measure them in release builds,
 * where `Log.d` is stripped.
 *
 * Main-thread use for [keyPressed]/[begin]/[firstFrame]; [snapshot]/[percentile] are safe from anywhere.
 */
object ZapStats {
    /** One finished zap. Times are ms since the key press (or since load start when no key press was seen). */
    data class Sample(
        val channel: String,
        val via: String,
        val urlMs: Long,
        val prepareMs: Long,
        val readyMs: Long,
        val firstFrameMs: Long,
        val atMs: Long,
    )

    const val CAPACITY = 50
    private const val KEY_TO_LOAD_MAX_MS = 10_000L
    const val SECTION_ZAP = "rcx.zap"
    private const val ASYNC_COOKIE = 7301

    private val ring = arrayOfNulls<Sample>(CAPACITY)
    private var next = 0
    private var count = 0
    private val lock = Any()

    @Volatile private var keyAtMs = 0L
    private var asyncOpen = false

    /** A zap key (or a tune) was pressed. Call as early as possible. */
    fun keyPressed() { keyAtMs = SystemClock.elapsedRealtime() }

    /** The load for a new channel starts; returns the reference time for this zap's samples. */
    fun begin(nowMs: Long = SystemClock.elapsedRealtime()): Long {
        endAsync()
        val key = keyAtMs
        keyAtMs = 0L
        if (Build.VERSION.SDK_INT >= 29) { Trace.beginAsyncSection(SECTION_ZAP, ASYNC_COOKIE); asyncOpen = true }
        return if (key != 0L && nowMs - key in 0..KEY_TO_LOAD_MAX_MS) key else nowMs
    }

    /** Synchronous trace section around a non-suspending phase. */
    inline fun <T> section(name: String, block: () -> T): T {
        Trace.beginSection(name)
        try { return block() } finally { Trace.endSection() }
    }

    fun record(sample: Sample) {
        synchronized(lock) {
            ring[next] = sample
            next = (next + 1) % CAPACITY
            if (count < CAPACITY) count++
        }
        endAsync()
    }

    /** The zap was superseded or failed: close the open trace section without a sample. */
    fun abandon() = endAsync()

    private fun endAsync() {
        if (asyncOpen && Build.VERSION.SDK_INT >= 29) { Trace.endAsyncSection(SECTION_ZAP, ASYNC_COOKIE) }
        asyncOpen = false
    }

    /** Samples, oldest first. */
    fun snapshot(): List<Sample> = synchronized(lock) {
        val start = if (count < CAPACITY) 0 else next
        List(count) { ring[(start + it) % CAPACITY]!! }
    }

    /** Nearest-rank percentile (0..100) of first-frame time over the stored samples, or null when empty. */
    fun percentile(p: Int): Long? = percentileOf(snapshot().map { it.firstFrameMs }, p)

    fun clear() = synchronized(lock) { ring.fill(null); next = 0; count = 0 }

    /** One-line summary for a stats overlay: "zaps 12  p50 840 ms  p90 1900 ms". */
    fun summary(): String {
        val n = snapshot().size
        if (n == 0) return "zaps 0"
        return "zaps $n  p50 ${percentile(50)} ms  p90 ${percentile(90)} ms"
    }

    internal fun percentileOf(values: List<Long>, p: Int): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val rank = Math.ceil(p.coerceIn(0, 100) / 100.0 * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }
}
