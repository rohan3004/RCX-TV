package com.rcx.tv.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

class AudioDspTest {
    private fun sine(freq: Double, amp: Double, seconds: Double, fs: Int = 48_000): FloatArray {
        val n = (fs * seconds).toInt()
        val a = FloatArray(n * 2)
        for (i in 0 until n) { val v = (amp * sin(2 * PI * freq * i / fs)).toFloat(); a[2 * i] = v; a[2 * i + 1] = v }
        return a
    }

    private fun peak(a: FloatArray, from: Int = 0): Float { var p = 0f; for (i in from until a.size) p = maxOf(p, abs(a[i])); return p }
    private fun db(x: Double) = 20 * log10(x)

    // ── SoftLimiter ──

    @Test fun limiter_transparentBelowThreshold() {
        val x = sine(1000.0, 0.5, 0.2); val y = x.copyOf()
        SoftLimiter().apply { configure(48_000) }.process(y, y.size / 2)
        assertArrayEquals(x, y, 0f)
    }

    @Test fun limiter_neverExceedsCeiling_evenOnFourTimesFullScale() {
        val x = sine(300.0, 4.0, 0.5); SoftLimiter().apply { configure(48_000) }.process(x, x.size / 2)
        assertTrue("peak ${peak(x)}", peak(x) < SoftLimiter.CEILING)
        // After the 0.5 ms attack the gain stage holds the peak near the threshold.
        assertTrue("settled peak ${peak(x, 4_800)}", peak(x, 4_800) <= SoftLimiter.THRESHOLD + 0.01f)
    }

    @Test fun softClip_isMonotonicAndSymmetric() {
        var last = -2f
        var x = -3f
        while (x <= 3f) { val y = SoftLimiter.softClip(x); assertTrue(y >= last); assertEquals(-y, SoftLimiter.softClip(-x), 1e-6f); last = y; x += 0.01f }
    }

    @Test fun limiter_recoversToUnityGain() {
        val l = SoftLimiter().apply { configure(48_000) }
        val loud = sine(300.0, 3.0, 0.1); l.process(loud, loud.size / 2)
        assertTrue(l.currentGain < 0.5f)
        val quiet = sine(300.0, 0.1, 1.0); l.process(quiet, quiet.size / 2)
        assertTrue(l.currentGain > 0.99f)
    }

    // ── LoudnessLeveler ──

    private fun run(l: LoudnessLeveler, amp: Double, seconds: Double): FloatArray {
        val x = sine(1000.0, amp, seconds); l.process(x, x.size / 2); return x
    }

    @Test fun leveler_boostsQuietTowardTarget_cappedAt9dB() {
        val l = LoudnessLeveler().apply { configure(48_000) }
        run(l, 0.05, 4.0)   // about -26 LUFS: wants +7 dB
        assertTrue("gain ${l.gainDb}", l.gainDb in 6f..8f)
        val l2 = LoudnessLeveler().apply { configure(48_000) }
        run(l2, 0.004, 4.0) // about -48 LUFS: wants far more, capped
        assertTrue("gain ${l2.gainDb}", l2.gainDb in 8.5f..9.01f)
    }

    @Test fun leveler_cutsLoud_butNotBelowMinimum() {
        val l = LoudnessLeveler().apply { configure(48_000) }
        run(l, 0.6, 3.0)
        assertTrue("gain ${l.gainDb}", l.gainDb < -2f && l.gainDb >= LoudnessLeveler.MIN_GAIN_DB - 0.01f)
    }

    @Test fun leveler_attackIsFast_releaseIsSlow() {
        val l = LoudnessLeveler().apply { configure(48_000) }
        run(l, 0.05, 3.0)
        val before = l.gainDb
        run(l, 0.6, 0.1)           // sudden loud scene: 100 ms is enough to reach clearly lower gain
        assertTrue("attack ${before} -> ${l.gainDb}", l.gainDb < before - 4f)
        val low = l.gainDb
        run(l, 0.05, 0.1)          // back to quiet: 100 ms release moves only part of the way
        assertTrue("release ${low} -> ${l.gainDb}", l.gainDb > low && l.gainDb < before - 1f)
    }

    @Test fun leveler_silenceIsNotPumpedUp() {
        val l = LoudnessLeveler().apply { configure(48_000) }
        val z = FloatArray(48_000 * 2 * 3); l.process(z, z.size / 2)
        assertEquals(0f, l.gainDb, 0.01f)
        assertTrue(z.all { it == 0f || abs(it) < 1e-12f })
    }

    @Test fun leveler_worksAt44100() {
        val l = LoudnessLeveler().apply { configure(44_100) }
        val x = sine(1000.0, 0.05, 4.0, 44_100); l.process(x, x.size / 2)
        assertTrue("gain ${l.gainDb}", l.gainDb in 6f..8f)
    }

    // ── Downmix ──

    private fun pcm16(vararg v: Short): ByteBuffer {
        val b = ByteBuffer.allocateDirect(v.size * 2).order(ByteOrder.nativeOrder())
        for (s in v) b.putShort(s); b.flip(); return b
    }

    @Test fun downmix_inactiveWhenSinkTakesMultichannel() {
        val p = DownmixAudioProcessor { 6 }
        p.configure(AudioProcessor.AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT))
        assertFalse(p.isActive)
    }

    @Test fun downmix_inactiveForStereoAndEncoded() {
        val p = DownmixAudioProcessor { 2 }
        p.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)); assertFalse(p.isActive)
        p.configure(AudioProcessor.AudioFormat(48_000, 6, C.ENCODING_AC3)); assertFalse(p.isActive)
    }

    @Test fun downmix_51_centreGoesToBothAtMinus3dB_lfeDropped() {
        val p = DownmixAudioProcessor { 2 }
        val out = p.configure(AudioProcessor.AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT))
        assertEquals(2, out.channelCount)
        assertTrue(p.isActive)
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        // FL FR FC LFE BL BR: centre only, then LFE only.
        p.queueInput(pcm16(0, 0, 10_000, 0, 0, 0, 0, 0, 0, 10_000, 0, 0))
        val o = p.output.order(ByteOrder.nativeOrder())
        assertEquals(2 * 2 * 2, o.remaining())
        val l0 = o.getShort(0); val r0 = o.getShort(2); val l1 = o.getShort(4); val r1 = o.getShort(6)
        assertEquals(7071.0, l0.toDouble(), 3.0); assertEquals(7071.0, r0.toDouble(), 3.0)
        assertEquals(0, l1.toInt()); assertEquals(0, r1.toInt())
    }

    @Test fun downmix_loudSurroundDoesNotWrap() {
        val p = DownmixAudioProcessor { 2 }
        p.configure(AudioProcessor.AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT))
        p.flush(AudioProcessor.StreamMetadata.DEFAULT)
        val s = Short.MAX_VALUE
        p.queueInput(pcm16(s, s, s, s, s, s))
        val o = p.output.order(ByteOrder.nativeOrder())
        assertTrue(o.getShort(0) > 0 && o.getShort(0) < 32700)
    }
}
