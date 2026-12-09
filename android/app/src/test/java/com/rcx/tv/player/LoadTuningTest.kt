package com.rcx.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadTuningTest {
    @Test fun lowRamDetection() {
        assertTrue(LoadTuning.isLowRam(true, 512))
        assertTrue(LoadTuning.isLowRam(false, 128))
        assertTrue(LoadTuning.isLowRam(false, 96))
        assertFalse(LoadTuning.isLowRam(false, 256))
        assertFalse(LoadTuning.isLowRam(false, 0)) // unknown class is not treated as low
    }

    @Test fun normalDeviceKeepsUserBuffer() {
        val t = LoadTuning.of(60, lowRam = false)
        assertEquals(60_000, t.maxBufferMs)
        assertEquals(40_000, t.minBufferMs)
        assertTrue(t.prioritizeTimeOverSize)
        assertEquals(LoadTuning.DEFAULT_TARGET_BYTES, t.targetBufferBytes)
        assertEquals(1_000, t.bufferForPlaybackMs)
        assertEquals(3_000, t.bufferForPlaybackAfterRebufferMs)
        assertEquals(40_000, LoadTuning.of(180, false).minBufferMs) // min capped at 40 s
        assertEquals(180_000, LoadTuning.of(180, false).maxBufferMs)
    }

    @Test fun highRamGetsLargerByteCapOnly() {
        assertEquals(LoadTuning.HIGH_RAM_TARGET_BYTES, LoadTuning.of(60, false, highRam = true).targetBufferBytes)
        assertEquals(LoadTuning.LOW_RAM_TARGET_BYTES, LoadTuning.of(60, true, highRam = true).targetBufferBytes)
        assertTrue(LoadTuning.isHighRam(256, 4_000))
        assertFalse(LoadTuning.isHighRam(256, 2_000))
        assertFalse(LoadTuning.isHighRam(192, 4_000))
    }

    @Test fun lowRamCapsBufferAndHonoursByteCap() {
        val t = LoadTuning.of(180, lowRam = true)
        assertEquals(30_000, t.maxBufferMs)
        assertEquals(15_000, t.minBufferMs)
        assertFalse(t.prioritizeTimeOverSize)
        assertEquals(24 * 1024 * 1024, t.targetBufferBytes)
        assertTrue(t.backBufferMs < LoadTuning.of(180, false).backBufferMs)
    }

    @Test fun shortUserBufferIsClamped_minNeverAboveMax() {
        val low = LoadTuning.of(5, lowRam = true)
        assertEquals(15_000, low.maxBufferMs)
        assertTrue(low.minBufferMs <= low.maxBufferMs)
        val t = LoadTuning.of(5, lowRam = false)
        assertEquals(60_000, t.maxBufferMs) // normal devices never buffer less than 60 s
        assertTrue(t.minBufferMs <= t.maxBufferMs)
        assertEquals(180_000, LoadTuning.of(999, false).maxBufferMs)
    }

    @Test fun imageCachesShrinkOnLowRam() {
        assertEquals(16 * 1024 * 1024, LoadTuning.imageMemoryCacheBytes(true))
        assertEquals(40 * 1024 * 1024, LoadTuning.imageMemoryCacheBytes(false))
        assertTrue(LoadTuning.imageDiskCacheBytes(true) < LoadTuning.imageDiskCacheBytes(false))
    }
}
