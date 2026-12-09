package com.rcx.tv.player.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoLogicTest {
    private fun m(id: Int, hz: Float, w: Int = 1920, h: Int = 1080) = DisplayModeInfo(id, w, h, hz)

    @Test fun snapsToStandardRates() {
        assertEquals(25f, FrameRateLogic.snap(25.02f)!!, 0f)
        assertEquals(23.976f, FrameRateLogic.snap(23.97f)!!, 0f)
        assertEquals(29.97f, FrameRateLogic.snap(29.9f)!!, 0f)
        assertEquals(59.94f, FrameRateLogic.snap(59.9f)!!, 0f)
        assertNull(FrameRateLogic.snap(40f))
        assertNull(FrameRateLogic.snap(-1f))
        assertNull(FrameRateLogic.snap(Float.NaN))
    }

    @Test fun estimatesFromTimestampsWithJitterAndGap() {
        val ts = (0 until 60).map { it * 40_000L + (if (it % 7 == 0) 300 else 0) }.toMutableList()
        ts.removeAt(30) // one dropped frame
        assertEquals(25f, FrameRateLogic.estimateRate(ts)!!, 0f)
        assertNull(FrameRateLogic.estimateRate(ts.take(5)))
    }

    @Test fun estimatorFiresOnceAndIgnoresDuplicates() {
        val e = FrameRateEstimator(sampleFrames = 30)
        val results = ArrayList<Float>()
        for (i in 0 until 60) {
            repeat(2) { e.add(i * 20_000L)?.let { r -> results.add(r) } } // second add is a duplicate
        }
        assertEquals(listOf(50f), results)
        assertTrue(e.isDone())
    }

    @Test fun prefersExactThenDouble() {
        val modes = listOf(m(1, 60f), m(2, 50f), m(3, 25f), m(4, 24f))
        assertEquals(3, FrameRateLogic.chooseMode(modes, modes[0], 25f)!!.id)
        assertEquals(2, FrameRateLogic.chooseMode(modes.filter { it.id != 3 }, modes[0], 25f)!!.id)
    }

    @Test fun thirtyGoesToSixty() {
        val modes = listOf(m(1, 60f), m(2, 50f))
        assertEquals(1, FrameRateLogic.chooseMode(modes, modes[1], 30f)!!.id)
    }

    @Test fun ntscRatesMatchWithinTolerance() {
        val modes = listOf(m(1, 60f), m(2, 59.94f))
        assertEquals(2, FrameRateLogic.chooseMode(modes, modes[0], 29.97f)!!.id)
        assertEquals(1, FrameRateLogic.chooseMode(listOf(m(1, 60f)), m(1, 60f), 59.94f)!!.id)
        assertEquals(1, FrameRateLogic.chooseMode(listOf(m(1, 24f)), m(1, 24f), 23.976f)!!.id)
    }

    @Test fun noMatchOnSixtyHzOnlyPanelForTwentyFive() {
        val modes = listOf(m(1, 60f), m(2, 30f))
        assertNull(FrameRateLogic.chooseMode(modes, modes[0], 25f))
    }

    @Test fun neverChangesResolution() {
        val modes = listOf(m(1, 60f), m(2, 50f, 3840, 2160))
        assertNull(FrameRateLogic.chooseMode(modes, modes[0], 25f))
    }

    @Test fun modeParsing() {
        assertEquals(FrameRateMode.ALWAYS, FrameRateMode.parse(null))
        assertEquals(FrameRateMode.OFF, FrameRateMode.parse("OFF"))
        assertEquals(FrameRateMode.SEAMLESS_ONLY, FrameRateMode.parse("seamless"))
    }

    @Test fun droppedFrameWatchFiresAfterTenBadSecondsOnlyAtTopRung() {
        var now = 0L
        val w = DroppedFrameWatch(nowMs = { now })
        repeat(9) { assertFalse(w.onSample(5, 95, true)) } // 5%
        assertTrue(w.onSample(5, 95, true))
        // cooldown
        repeat(12) { now += 1000; assertFalse(w.onSample(5, 95, true)) }
        now += 40_000
        repeat(9) { assertFalse(w.onSample(5, 95, true)) }
        assertTrue(w.onSample(5, 95, true))
        // not at top rung: never fires
        now += 40_000
        repeat(20) { assertFalse(w.onSample(50, 50, false)) }
        // healthy: 1%
        repeat(20) { assertFalse(w.onSample(1, 99, true)) }
    }

    @Test fun softwareDecoderNames() {
        assertTrue(PlaybackStats.isSoftwareDecoder("OMX.google.h264.decoder"))
        assertTrue(PlaybackStats.isSoftwareDecoder("c2.android.avc.decoder"))
        assertFalse(PlaybackStats.isSoftwareDecoder("OMX.MTK.VIDEO.DECODER.AVC.secure"))
        assertFalse(PlaybackStats.isSoftwareDecoder("c2.amlogic.avc.decoder"))
    }

    @Test fun tunnelingPolicy() {
        val list = setOf("AFTKA")
        fun r(s: TunnelingSetting, model: String = "AFTKA", drm: Boolean = false, dec: Boolean = true, sdk: Int = 30) =
            TunnelingPolicy.resolve(s, model, sdk, drm, dec, list)
        assertFalse(r(TunnelingSetting.OFF))
        assertTrue(r(TunnelingSetting.ON, model = "other"))
        assertTrue(r(TunnelingSetting.AUTO))
        assertFalse(r(TunnelingSetting.AUTO, model = "other"))
        assertFalse(r(TunnelingSetting.ON, drm = true, dec = false))
        assertTrue(r(TunnelingSetting.AUTO, drm = true, dec = true))
        assertFalse(r(TunnelingSetting.ON, sdk = 22))
        assertTrue(TunnelingPolicy.knownGood.isEmpty())
    }

    // ---- TuneTracker (settle rules, fake clock) ----

    @Test fun tuneStartsUnsettledAndCapSettlesAfterFourSeconds() {
        val t = TuneTracker()
        assertTrue(t.settled)
        t.begin(1_000)
        assertFalse(t.settled)
        assertEquals(4_000L, t.capDelayMs(1_000))
        assertFalse(t.onCap(4_999, switchInFlight = false))
        assertFalse(t.settled)
        assertTrue(t.onCap(5_000, switchInFlight = false))
        assertTrue(t.settled)
    }

    @Test fun capDoesNotSettleWhileSwitchInFlight() {
        val t = TuneTracker()
        t.begin(0)
        assertFalse(t.onCap(4_000, switchInFlight = true))
        assertFalse(t.settled)
        assertTrue(t.settle()) // switch timeout / completion
        assertFalse(t.settle())
    }

    @Test fun firstTuneAppliesImmediatelyThenDebouncesLaterChanges() {
        val t = TuneTracker()
        t.begin(10_000)
        assertEquals(0L, t.applyDelayMs())
        t.onApplyScheduled()
        assertEquals(FrameRateMatcher.DEBOUNCE_MS, t.applyDelayMs())
    }

    @Test fun zapBurstWaitsForStableRate() {
        val t = TuneTracker()
        t.begin(10_000)
        t.begin(10_800) // within 1.5 s
        assertEquals(TuneTracker.BURST_STABLE_MS, t.applyDelayMs())
        t.begin(12_400) // 1.6 s later: calm again
        assertEquals(0L, t.applyDelayMs())
    }

    @Test fun beginAfterSettleReopensGate() {
        val t = TuneTracker()
        t.begin(0); t.settle()
        assertTrue(t.settled)
        t.begin(60_000)
        assertFalse(t.settled)
    }
}
