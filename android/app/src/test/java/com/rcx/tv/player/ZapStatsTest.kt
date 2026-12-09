package com.rcx.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZapStatsTest {
    @Test fun percentileOfEmptyIsNull() = assertNull(ZapStats.percentileOf(emptyList(), 50))

    @Test fun nearestRankPercentiles() {
        val v = listOf(900L, 100L, 500L, 300L, 700L, 200L, 800L, 400L, 600L, 1000L)
        assertEquals(500L, ZapStats.percentileOf(v, 50))
        assertEquals(900L, ZapStats.percentileOf(v, 90))
        assertEquals(1000L, ZapStats.percentileOf(v, 100))
        assertEquals(100L, ZapStats.percentileOf(v, 0))
    }

    @Test fun lowRamByTotalMemory() {
        assertEquals(true, LoadTuning.isLowRam(false, 192, 1_000L))
        assertEquals(false, LoadTuning.isLowRam(false, 192, 2_048L))
        assertEquals(false, LoadTuning.isLowRam(false, 192, 0L)) // unknown total: don't guess
    }
}
