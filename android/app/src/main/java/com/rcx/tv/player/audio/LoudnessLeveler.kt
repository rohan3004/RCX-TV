package com.rcx.tv.player.audio

import kotlin.math.log10
import kotlin.math.pow

/**
 * "Even loudness": a gentle feed-forward AGC that moves the programme toward [TARGET_LUFS]. Pure
 * Kotlin, in-place on interleaved float samples, no allocation. Follow it with [SoftLimiter].
 *
 * - **Detector.** Each channel is K-weighted (BS.1770: 38 Hz high-pass plus +4 dB shelf at 1.68 kHz).
 *   Every 5 ms block the summed mean square gives a LUFS-style value `-0.691 + 10 log10(ms)`. That
 *   value feeds a dB-domain follower with a 20 ms rise and a 400 ms fall. Rising fast makes the gain
 *   cut react to a sudden loud scene; falling slowly stops the gain from pumping up in every pause.
 *   This is a "momentary" measurement (about 0.4 s), not the 3 s short-term window of BS.1770: a 3 s
 *   window cannot satisfy a 10 ms attack. It has no look-ahead, so it adds no latency.
 * - **Gain computer.** `gain = STRENGTH * (TARGET - level)`, clamped to [MIN_GAIN_DB, MAX_GAIN_DB].
 *   STRENGTH 0.7 corrects 70 % of the distance (about 1.4:1 around the target) which is gentle.
 * - **Smoothing.** Per-sample one-pole on the linear gain: 10 ms when the gain falls (attack), 300 ms
 *   when it rises (release).
 * - **Gate.** Blocks quieter than [GATE_LUFS] freeze the detector so noise between programmes is not
 *   pumped up.
 *
 * The log10 and pow run once per 5 ms block, never per sample.
 */
class LoudnessLeveler {
    private var channels = 2
    private var block = 240
    private var fs = 48_000

    private val hp = arrayOf(Biquad(), Biquad())
    private val shelf = arrayOf(Biquad(), Biquad())

    private var upCoef = 0f
    private var downCoef = 0f
    private var attackCoef = 0f
    private var releaseCoef = 0f

    private var sumSq = 0f
    private var n = 0
    private var envDb = 0f
    private var envValid = false
    private var targetGain = 1f
    private var gain = 1f

    /** Current applied gain in dB (for tests and diagnostics). */
    val gainDb: Float get() = 20f * log10(gain)

    /** Detector level in LUFS-style dB, or [Float.NEGATIVE_INFINITY] before the first valid block. */
    val levelLufs: Float get() = if (envValid) envDb else Float.NEGATIVE_INFINITY

    /** @param channelCount 1 or 2 (stereo is what the pipeline provides). */
    fun configure(sampleRate: Int, channelCount: Int = 2) {
        fs = sampleRate
        channels = channelCount.coerceIn(1, 2)
        block = (sampleRate / 200).coerceAtLeast(1)
        for (i in 0 until 2) {
            hp[i].setHighPass(38f, 0.5f, fs)
            shelf[i].setHighShelf(1680f, 1.0, 4f, fs)
        }
        upCoef = blockCoef(20.0)
        downCoef = blockCoef(400.0)
        attackCoef = SoftLimiter.coef(ATTACK_MS, sampleRate)
        releaseCoef = SoftLimiter.coef(RELEASE_MS, sampleRate)
        reset()
    }

    fun reset() {
        for (b in hp) b.reset()
        for (b in shelf) b.reset()
        sumSq = 0f; n = 0
        envDb = 0f; envValid = false
        targetGain = 1f; gain = 1f
    }

    /** Processes [frames] interleaved frames of [buf] in place. */
    fun process(buf: FloatArray, frames: Int) {
        val ch = channels
        var idx = 0
        var g = gain
        for (f in 0 until frames) {
            for (c in 0 until ch) {
                val x = buf[idx + c]
                val k = shelf[c].process(hp[c].process(x))
                sumSq += k * k
                buf[idx + c] = x * g
            }
            idx += ch
            g += (if (targetGain < g) attackCoef else releaseCoef) * (targetGain - g)
            if (++n >= block) endBlock()
        }
        gain = g
    }

    private fun endBlock() {
        val ms = sumSq / n
        sumSq = 0f; n = 0
        val lufs = -0.691f + 10f * log10(ms + 1e-12f)
        if (lufs < GATE_LUFS) return // freeze: keep the last level and gain target
        if (!envValid) {
            envDb = lufs; envValid = true
        } else {
            envDb += (if (lufs > envDb) upCoef else downCoef) * (lufs - envDb)
        }
        val db = (STRENGTH * (TARGET_LUFS - envDb)).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        targetGain = 10f.pow(db / 20f)
    }

    /** Per 5 ms block: 1 - exp(-5 ms / tau). */
    private fun blockCoef(tauMs: Double): Float = (1.0 - Math.exp(-5.0 / tauMs)).toFloat()

    companion object {
        const val TARGET_LUFS = -16f
        const val MAX_GAIN_DB = 9f
        const val MIN_GAIN_DB = -12f
        const val STRENGTH = 0.7f
        const val GATE_LUFS = -55f
        const val ATTACK_MS = 10.0
        const val RELEASE_MS = 300.0
    }
}
