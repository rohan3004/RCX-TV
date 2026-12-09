package com.rcx.tv.player

import com.rcx.tv.player.QualityPolicy.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityPolicyTest {
    private var now = 0L
    private fun policy() = QualityPolicy(QualityPolicy.Config(stableAfterMs = 1_000)) { now }

    @Test fun defaultAndUnknownKeysMeanHighest() {
        for (k in listOf(null, "", "auto", "AUTO", "highest", "garbage")) assertEquals(k, Mode.HIGHEST, QualityPolicy.parse(k))
    }

    @Test fun manualKeysAreKept() {
        assertEquals(Mode.HIGH, QualityPolicy.parse("high"))
        assertEquals(Mode.MEDIUM, QualityPolicy.parse(" Medium "))
        assertEquals(Mode.LOW, QualityPolicy.parse("low"))
    }

    @Test fun highestHasNoCapsAndForcesHighestBitrate() {
        val p = policy().paramsFor(Mode.HIGHEST)
        assertTrue(p.forceHighest)
        assertEquals(Int.MAX_VALUE, p.maxHeight)
        assertEquals(Int.MAX_VALUE, p.maxWidth)
        assertEquals(0, p.minHeight)
    }

    @Test fun manualOverridesKeepTheirBounds() {
        val q = policy()
        val high = q.paramsFor(Mode.HIGH)
        assertEquals(1080 to 1080, high.minHeight to high.maxHeight)
        val med = q.paramsFor(Mode.MEDIUM)
        assertEquals(720 to 720, med.minHeight to med.maxHeight)
        val low = q.paramsFor(Mode.LOW)
        assertEquals(0 to 480, low.minHeight to low.maxHeight)
        assertFalse(high.forceHighest || med.forceHighest || low.forceHighest)
    }

    @Test fun stallStepsDownWithForceHighestStillOn() {
        val q = policy()
        assertTrue(q.onStall())
        val p = q.paramsFor(Mode.HIGHEST)
        assertTrue(p.forceHighest)
        assertEquals(1080, p.maxHeight)
        assertEquals(1920, p.maxWidth)
        q.onStall()
        assertEquals(720, q.paramsFor(Mode.HIGHEST).maxHeight)
        assertTrue(q.paramsFor(Mode.HIGHEST).forceHighest)
    }

    @Test fun stallStopsAtTheBottomRung() {
        val q = policy()
        repeat(QualityPolicy.LADDER_HEIGHTS.size - 1) { assertTrue(q.onStall()) }
        assertFalse(q.onStall())
        assertEquals(360, q.paramsFor(Mode.HIGHEST).maxHeight)
    }

    @Test fun manualOverrideIsNotLoweredByRecovery() {
        val q = policy()
        q.onStall(); q.onStall()
        assertEquals(1080, q.paramsFor(Mode.HIGH).maxHeight)
    }

    @Test fun stablePlayingStepsBackUpOneRungAtATime() {
        val q = policy()
        q.onStall(); q.onStall() // 720
        assertFalse(q.onPlaying()) // starts the timer
        now += 999
        assertFalse(q.onPlaying())
        now += 1
        assertTrue(q.onPlaying())
        assertEquals(1080, q.paramsFor(Mode.HIGHEST).maxHeight)
        now += 1_000
        assertTrue(q.onPlaying())
        assertEquals(0, q.recoveryStep)
        assertEquals(Int.MAX_VALUE, q.paramsFor(Mode.HIGHEST).maxHeight)
        assertTrue(q.paramsFor(Mode.HIGHEST).forceHighest)
        now += 5_000
        assertFalse(q.onPlaying()) // nothing left to restore
    }

    @Test fun bufferingRestartsTheStableTimer() {
        val q = policy()
        q.onStall()
        q.onPlaying()
        now += 900
        q.onNotPlaying()
        q.onPlaying()
        now += 900
        assertFalse(q.onPlaying())
        assertEquals(1, q.recoveryStep)
    }

    @Test fun resetRestoresFullQuality() {
        val q = policy()
        q.onStall()
        q.reset()
        assertEquals(0, q.recoveryStep)
    }

    @Test fun labelThresholds() {
        assertEquals("SD", QualityPolicy.label(0))
        assertEquals("SD", QualityPolicy.label(576))
        assertEquals("SD", QualityPolicy.label(719))
        assertEquals("HD", QualityPolicy.label(720))
        assertEquals("HD", QualityPolicy.label(1079))
        assertEquals("Full HD", QualityPolicy.label(1080))
        assertEquals("Full HD", QualityPolicy.label(2159))
        assertEquals("4K", QualityPolicy.label(2160))
        assertEquals("4K", QualityPolicy.label(4320))
    }
}
