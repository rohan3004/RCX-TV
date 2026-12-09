package com.rcx.tv.player.audio

import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Transposed-direct-form-II biquad (RBJ cookbook coefficients). Pure Kotlin, no allocation in
 * [process]. Coefficients are computed in double precision and stored as float.
 *
 * Denormals: a decaying IIR tail in silence ends up in the subnormal float range, which is slow on
 * some ARM cores. [process] adds a constant of 1e-18 (-360 dBFS) to every input so the state settles
 * on a small normal number instead. That is far below one 16-bit LSB (3e-5).
 */
internal class Biquad {
    private var b0 = 1f; private var b1 = 0f; private var b2 = 0f
    private var a1 = 0f; private var a2 = 0f
    private var z1 = 0f; private var z2 = 0f

    fun reset() { z1 = 0f; z2 = 0f }

    fun setHighPass(f0: Float, q: Float, fs: Int) {
        val c = cosW(f0, fs); val alpha = alpha(f0, q.toDouble(), fs)
        val a0 = 1 + alpha
        set((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
    }

    fun setLowPass(f0: Float, q: Float, fs: Int) {
        val c = cosW(f0, fs); val alpha = alpha(f0, q.toDouble(), fs)
        val a0 = 1 + alpha
        set((1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
    }

    /** 0 dB peak gain. */
    fun setBandPass(f0: Float, q: Float, fs: Int) {
        val c = cosW(f0, fs); val alpha = alpha(f0, q.toDouble(), fs)
        val a0 = 1 + alpha
        set(alpha / a0, 0.0, -alpha / a0, -2 * c / a0, (1 - alpha) / a0)
    }

    fun setPeaking(f0: Float, q: Float, gainDb: Float, fs: Int) {
        val a = 10.0.pow(gainDb / 40.0)
        val c = cosW(f0, fs); val alpha = alpha(f0, q.toDouble(), fs)
        val a0 = 1 + alpha / a
        set((1 + alpha * a) / a0, -2 * c / a0, (1 - alpha * a) / a0, -2 * c / a0, (1 - alpha / a) / a0)
    }

    /** Shelf slope [s] (1 = steepest without overshoot). */
    fun setHighShelf(f0: Float, s: Double, gainDb: Float, fs: Int) {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * Math.PI * f0 / fs
        val c = cos(w0)
        val k = 2 * sqrt(a) * sin(w0) / 2 * sqrt((a + 1 / a) * (1 / s - 1) + 2)
        val a0 = (a + 1) - (a - 1) * c + k
        set(
            a * ((a + 1) + (a - 1) * c + k) / a0,
            -2 * a * ((a - 1) + (a + 1) * c) / a0,
            a * ((a + 1) + (a - 1) * c - k) / a0,
            2 * ((a - 1) - (a + 1) * c) / a0,
            ((a + 1) - (a - 1) * c - k) / a0,
        )
    }

    private fun cosW(f0: Float, fs: Int): Double = cos(2.0 * Math.PI * f0 / fs)
    private fun alpha(f0: Float, q: Double, fs: Int): Double = sin(2.0 * Math.PI * f0 / fs) / (2 * q)

    private fun set(nb0: Double, nb1: Double, nb2: Double, na1: Double, na2: Double) {
        b0 = nb0.toFloat(); b1 = nb1.toFloat(); b2 = nb2.toFloat(); a1 = na1.toFloat(); a2 = na2.toFloat()
    }

    fun process(input: Float): Float {
        val x = input + ANTI_DENORMAL
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    private companion object {
        const val ANTI_DENORMAL = 1e-18f
    }
}
