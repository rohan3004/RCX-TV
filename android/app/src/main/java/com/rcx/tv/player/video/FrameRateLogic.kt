package com.rcx.tv.player.video

import kotlin.math.abs
import kotlin.math.roundToInt

/** User setting for refresh-rate matching. Default on TV is [ALWAYS]. */
enum class FrameRateMode {
    OFF, SEAMLESS_ONLY, ALWAYS;

    companion object {
        fun parse(key: String?): FrameRateMode = when (key?.trim()?.lowercase()) {
            "off" -> OFF
            "seamless", "seamless_only", "seamless only" -> SEAMLESS_ONLY
            else -> ALWAYS
        }
    }
}

/** Platform-free copy of android.view.Display.Mode so the choice logic can be unit-tested. */
data class DisplayModeInfo(val id: Int, val width: Int, val height: Int, val refreshRate: Float)

/** Pure logic for frame-rate matching: no Android dependencies. */
object FrameRateLogic {
    val STANDARD_RATES = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)

    private const val SNAP_TOLERANCE = 0.02f      // 2% of the standard rate
    private const val MATCH_TOLERANCE = 0.0015f   // 0.15%: 24 <-> 23.976 and 60 <-> 59.94 count as matching
    const val MAX_MULTIPLE = 5                    // 24 -> 120 Hz

    /** Snaps a measured or declared rate to the nearest standard rate, or null when none is within 2%. */
    fun snap(rate: Float): Float? {
        if (!rate.isFinite() || rate <= 0f) return null
        var best: Float? = null
        var bestErr = Float.MAX_VALUE
        for (s in STANDARD_RATES) {
            val err = abs(rate - s) / s
            if (err <= SNAP_TOLERANCE && err < bestErr) { best = s; bestErr = err }
        }
        return best
    }

    /**
     * Estimates fps from presentation timestamps (microseconds) in render order. Uses the median
     * inter-frame delta so a single gap or duplicate does not skew it. Needs at least [minFrames].
     */
    fun estimateRate(timestampsUs: List<Long>, minFrames: Int = 24): Float? {
        if (timestampsUs.size < minFrames) return null
        val deltas = timestampsUs.zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted()
        if (deltas.size < minFrames / 2) return null
        val median = deltas[deltas.size / 2]
        return snap(1_000_000f / median)
    }

    /**
     * Picks the display mode to request. Only modes with the same resolution as [current] are
     * considered. A mode qualifies when its refresh rate is an integer multiple (1..[MAX_MULTIPLE])
     * of [rate] within 0.15%. Preference: lowest multiple first (exact before 2x), then smallest error.
     * Returns null when nothing qualifies (e.g. 25 fps on a 60 Hz-only panel).
     */
    fun chooseMode(modes: List<DisplayModeInfo>, current: DisplayModeInfo, rate: Float): DisplayModeInfo? {
        if (rate <= 0f) return null
        return modes
            .filter { it.width == current.width && it.height == current.height }
            .mapNotNull { m ->
                val k = (m.refreshRate / rate).roundToInt()
                if (k < 1 || k > MAX_MULTIPLE) return@mapNotNull null
                val err = abs(m.refreshRate - k * rate) / (k * rate)
                if (err > MATCH_TOLERANCE) null else Triple(m, k, err)
            }
            .minWithOrNull(compareBy<Triple<DisplayModeInfo, Int, Float>> { it.second }.thenBy { it.third }.thenBy { it.first.id })
            ?.first
    }
}

/** Collects frame timestamps until enough are available to estimate the rate. Thread-safe. */
class FrameRateEstimator(private val sampleFrames: Int = 24) {
    private val ts = ArrayList<Long>(sampleFrames)
    private var done = false

    @Synchronized fun reset() { ts.clear(); done = false }

    /** @return the snapped rate once, when the sample is complete (or null). */
    @Synchronized fun add(timestampUs: Long): Float? {
        if (done) return null
        if (ts.isNotEmpty() && timestampUs <= ts.last()) return null // drop duplicates / re-renders
        ts.add(timestampUs)
        if (ts.size < sampleFrames) return null
        done = true
        return FrameRateLogic.estimateRate(ts.toList())
    }

    @Synchronized fun isDone() = done
}

/**
 * Pure bookkeeping for "settled" (the loader gate) and apply timing. No Android dependencies; time is
 * passed in so tests can use a fake clock. Main-thread only.
 */
class TuneTracker {
    var settled = true
        private set
    private var lastBeginAt = Long.MIN_VALUE
    private var capAt = 0L
    private var burst = false
    private var appliedThisTune = false

    /** Starts a tune. A begin within [BURST_WINDOW_MS] of the previous one counts as a zap burst. */
    fun begin(now: Long) {
        burst = lastBeginAt != Long.MIN_VALUE && now - lastBeginAt < BURST_WINDOW_MS
        lastBeginAt = now
        capAt = now + CAP_MS
        appliedThisTune = false
        settled = false
    }

    /** Ms to wait before applying a newly known rate: 0 for the first rate of a calm tune. */
    fun applyDelayMs(): Long = when {
        burst -> BURST_STABLE_MS
        appliedThisTune -> FrameRateMatcher.DEBOUNCE_MS // later change within the same tune (ABR, new period)
        else -> 0L
    }

    fun onApplyScheduled() { appliedThisTune = true }

    fun capDelayMs(now: Long): Long = (capAt - now).coerceAtLeast(0L)

    /** Returns true when the state changed to settled. */
    fun settle(): Boolean { val changed = !settled; settled = true; return changed }

    /** Cap reached: settled unless a display switch is in flight (its own timeout settles then). */
    fun onCap(now: Long, switchInFlight: Boolean): Boolean =
        if (!settled && !switchInFlight && now >= capAt) settle() else false

    companion object {
        const val CAP_MS = 4_000L
        const val BURST_WINDOW_MS = 1_500L
        const val BURST_STABLE_MS = 600L
    }
}
