package com.rcx.tv.player.audio

import kotlin.math.abs

/**
 * Zero-latency peak limiter with a soft-clip safety stage. Pure Kotlin, in-place on interleaved
 * float samples, no allocation.
 *
 * 1. **Gain stage.** The loudest channel of each frame sets a required gain `THRESHOLD / peak`. The
 *    applied gain follows it with a 0.5 ms attack and a 120 ms release, linked across channels so the
 *    stereo image does not shift.
 * 2. **Soft clip.** A 0.5 ms attack without look-ahead cannot catch the first samples of a sharp
 *    transient. Anything still above the knee (-1 dBFS) is rounded off smoothly toward [CEILING]
 *    (-0.04 dBFS), which it never reaches. The curve has a continuous first derivative at the knee.
 *
 * Below the knee, with gain at 1.0, the output equals the input exactly. No look-ahead means no
 * added delay, so A/V sync is untouched (see docs/research/AUDIO_QUALITY.md).
 */
class SoftLimiter {
    private var attack = 0.04f
    private var release = 0.0002f
    private var channels = 2
    private var gain = 1f

    /** Current gain reduction as a linear factor (1.0 = none). */
    val currentGain: Float get() = gain

    fun configure(sampleRate: Int, channelCount: Int = 2) {
        channels = channelCount.coerceAtLeast(1)
        attack = coef(0.5, sampleRate)
        release = coef(120.0, sampleRate)
        gain = 1f
    }

    fun reset() { gain = 1f }

    /** Processes [frames] interleaved frames of [buf] in place. */
    fun process(buf: FloatArray, frames: Int) {
        val ch = channels
        var g = gain
        var base = 0
        for (f in 0 until frames) {
            var peak = 0f
            for (c in 0 until ch) {
                val a = abs(buf[base + c])
                if (a > peak) peak = a
            }
            val target = if (peak > THRESHOLD) THRESHOLD / peak else 1f
            if (target < g) {
                g += (target - g) * attack
            } else {
                g += (1f - g) * release
                if (g > target) g = target
            }
            for (c in 0 until ch) {
                buf[base + c] = softClip(buf[base + c] * g)
            }
            base += ch
        }
        gain = g
    }

    companion object {
        const val THRESHOLD = 0.891f   // -1 dBFS
        const val CEILING = 0.995f

        /** Identity up to [THRESHOLD], then rounds off towards [CEILING] without ever reaching it. */
        fun softClip(x: Float): Float {
            val a = abs(x)
            if (a <= THRESHOLD) return x
            val over = (a - THRESHOLD) / (CEILING - THRESHOLD)
            val y = THRESHOLD + (CEILING - THRESHOLD) * (over / (1f + over))
            return if (x < 0f) -y else y
        }

        /** One-pole coefficient for time constant [tauMs]: 1 - exp(-1 / (tau * fs)). */
        fun coef(tauMs: Double, sampleRate: Int): Float =
            (1.0 - Math.exp(-1.0 / (tauMs * 0.001 * sampleRate))).toFloat()
    }
}
