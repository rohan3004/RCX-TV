package com.rcx.tv.player

import androidx.media3.common.PlaybackException as PE
import com.rcx.tv.player.PlaybackRecovery.Action
import com.rcx.tv.player.PlaybackRecovery.Category
import com.rcx.tv.player.PlaybackRecovery.ErrorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRecoveryTest {
    private var now = 1_000L
    private var rnd = 0.5 // 0.5 => zero jitter
    private fun newRecovery(config: PlaybackRecovery.Config = PlaybackRecovery.Config()) =
        PlaybackRecovery(config, clock = { now }, random = { rnd })

    private fun e(code: Int, http: Int? = null, expired: Boolean = false) = ErrorInfo(code, http, expired)

    // ── classification ──

    @Test fun classifiesEachFamily() {
        fun c(code: Int, http: Int? = null, expired: Boolean = false) = PlaybackRecovery.classify(e(code, http, expired))
        assertEquals(Category.NETWORK, c(PE.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals(Category.NETWORK, c(PE.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertEquals(Category.NETWORK, c(PE.ERROR_CODE_IO_BAD_HTTP_STATUS, 503))
        assertEquals(Category.TOKEN_EXPIRED, c(PE.ERROR_CODE_IO_BAD_HTTP_STATUS, 403))
        assertEquals(Category.TOKEN_EXPIRED, c(PE.ERROR_CODE_IO_BAD_HTTP_STATUS, 410))
        assertEquals(Category.TOKEN_EXPIRED, c(PE.ERROR_CODE_IO_UNSPECIFIED, expired = true))
        assertEquals(Category.DRM, c(PE.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED))
        assertEquals(Category.DRM, c(PE.ERROR_CODE_DRM_PROVISIONING_FAILED))
        assertEquals(Category.DECODER, c(PE.ERROR_CODE_DECODER_INIT_FAILED))
        assertEquals(Category.DECODER, c(PE.ERROR_CODE_DECODING_FAILED))
        assertEquals(Category.BEHIND_LIVE_WINDOW, c(PE.ERROR_CODE_BEHIND_LIVE_WINDOW))
        assertEquals(Category.SOURCE_PARSE, c(PE.ERROR_CODE_PARSING_MANIFEST_MALFORMED))
        assertEquals(Category.SOURCE_PARSE, c(PE.ERROR_CODE_PARSING_CONTAINER_MALFORMED))
        assertEquals(Category.UNKNOWN, c(PE.ERROR_CODE_UNSPECIFIED))
        assertEquals(Category.FATAL, c(PE.ERROR_CODE_DRM_DEVICE_REVOKED))
        assertEquals(Category.FATAL, c(PE.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED))
    }

    @Test fun liveWindowWinsOverHttpStatus() {
        assertEquals(Category.BEHIND_LIVE_WINDOW, PlaybackRecovery.classify(e(PE.ERROR_CODE_BEHIND_LIVE_WINDOW, 403)))
    }

    // ── per-category policy ──

    @Test fun networkRetriesSameItemTwiceThenReResolvesThenGivesUp() {
        val r = newRecovery()
        val net = e(PE.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        assertEquals(Action.RePrepare(800), r.onError(net))
        assertEquals(Action.RePrepare(1_600), r.onError(net))
        assertEquals(Action.ReResolveUrl(3_200), r.onError(net))
        assertEquals(Action.ReResolveUrl(6_400), r.onError(net))
        assertEquals(Action.ReResolveUrl(12_800), r.onError(net))
        assertEquals(Action.GiveUp(Category.NETWORK), r.onError(net))
    }

    @Test fun tokenRefreshIsOnlyOnceThenReResolve() {
        val r = newRecovery()
        val tok = e(PE.ERROR_CODE_IO_BAD_HTTP_STATUS, 403)
        assertTrue(r.onError(tok) is Action.RefreshToken)
        assertTrue(r.onError(tok) is Action.ReResolveUrl)
        assertTrue(r.onError(tok) is Action.ReResolveUrl)
        assertEquals(Action.GiveUp(Category.TOKEN_EXPIRED), r.onError(tok))
    }

    @Test fun refreshTokenDelayIsShort() {
        val first = newRecovery().onError(e(PE.ERROR_CODE_IO_BAD_HTTP_STATUS, 403))
        assertTrue(first.delayMs <= 400)
    }

    @Test fun drmErrorsResetTheSessionThenGiveUp() {
        val r = newRecovery()
        val drm = e(PE.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED)
        repeat(3) { assertTrue(r.onError(drm) is Action.ResetDrm) }
        assertEquals(Action.GiveUp(Category.DRM), r.onError(drm))
    }

    @Test fun decoderFailureRetriesOnceThenFallsBack() {
        val r = newRecovery()
        val dec = e(PE.ERROR_CODE_DECODER_INIT_FAILED)
        assertTrue(r.onError(dec) is Action.RePrepare)
        assertTrue(r.onError(dec) is Action.DecoderFallback)
        assertTrue(r.onError(dec) is Action.DecoderFallback)
        assertEquals(Action.GiveUp(Category.DECODER), r.onError(dec))
    }

    @Test fun behindLiveWindowResyncsImmediatelyThenReResolves() {
        val r = newRecovery()
        val lw = e(PE.ERROR_CODE_BEHIND_LIVE_WINDOW)
        repeat(4) { assertEquals(Action.ResyncLive(0), r.onError(lw)) }
        assertTrue(r.onError(lw) is Action.ReResolveUrl)
    }

    @Test fun sourceParseRePreparesThenReResolves() {
        val r = newRecovery()
        val p = e(PE.ERROR_CODE_PARSING_MANIFEST_MALFORMED)
        assertTrue(r.onError(p) is Action.RePrepare)
        assertTrue(r.onError(p) is Action.ReResolveUrl)
    }

    @Test fun fatalErrorsNeverRetry() {
        assertEquals(Action.GiveUp(Category.FATAL), newRecovery().onError(e(PE.ERROR_CODE_DRM_DEVICE_REVOKED)))
    }

    @Test fun totalCapAppliesAcrossCategories() {
        val r = newRecovery(PlaybackRecovery.Config(maxTotalAttempts = 3))
        assertTrue(r.onError(e(PE.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)) is Action.RePrepare)
        assertTrue(r.onError(e(PE.ERROR_CODE_DRM_SYSTEM_ERROR)) is Action.ResetDrm)
        assertTrue(r.onError(e(PE.ERROR_CODE_PARSING_MANIFEST_MALFORMED)) is Action.RePrepare)
        assertTrue(r.onError(e(PE.ERROR_CODE_DECODER_INIT_FAILED)) is Action.GiveUp)
    }

    // ── backoff and jitter ──

    @Test fun backoffDoublesAndIsCapped() {
        val r = newRecovery()
        assertEquals(listOf(800L, 1_600L, 3_200L, 6_400L, 12_800L, 15_000L, 15_000L), (1..7).map { r.backoffMs(it) })
    }

    @Test fun backoffSurvivesHugeAttemptNumbers() {
        assertEquals(15_000L, newRecovery().backoffMs(500))
    }

    @Test fun jitterSpreadsWithinConfiguredBounds() {
        val r = newRecovery()
        rnd = 0.0; assertEquals(640L, r.backoffMs(1))   // 800 * 0.8
        rnd = 1.0; assertEquals(960L, r.backoffMs(1))   // 800 * 1.2
        rnd = 0.5; assertEquals(800L, r.backoffMs(1))
    }

    // ── budget reset ──

    @Test fun stablePlaybackRestoresTheBudget() {
        val r = newRecovery()
        val net = e(PE.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        repeat(5) { r.onError(net) }
        assertTrue(r.onError(net) is Action.GiveUp)
        r.onPlaying()
        now += 60_000
        assertEquals(Action.RePrepare(800), r.onError(net))
    }

    @Test fun shortPlayThenFailureKeepsSpendingTheSameBudget() {
        val r = newRecovery()
        val net = e(PE.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        r.onError(net); r.onError(net)
        r.onPlaying()
        now += 59_000
        assertTrue("third attempt, not first", r.onError(net) is Action.ReResolveUrl)
    }

    @Test fun onPlayingKeepsTheFirstTimestamp() {
        val r = newRecovery()
        val net = e(PE.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        repeat(5) { r.onError(net) }
        r.onPlaying(); now += 40_000; r.onPlaying(); now += 20_000
        assertEquals("60 s since the first onPlaying", Action.RePrepare(800), r.onError(net))
    }

    @Test fun resetStartsFresh() {
        val r = newRecovery()
        val tok = e(PE.ERROR_CODE_IO_BAD_HTTP_STATUS, 403)
        r.onError(tok); r.onError(tok)
        r.reset()
        assertTrue(r.onError(tok) is Action.RefreshToken)
    }

    // ── stall watchdog ──

    @Test fun noStallWhenNotBuffering() {
        val r = newRecovery()
        assertNull(r.stallDeadlineMs())
        assertNull(r.checkStall())
    }

    @Test fun stallEscalatesRePrepareThenReResolveThenGiveUp() {
        val r = newRecovery()
        r.onBuffering()
        now += 9_999
        assertNull(r.checkStall())
        now += 1
        assertEquals(Action.RePrepare(0), r.checkStall())
        assertNull("timer re-armed", r.checkStall())
        now += 10_000
        assertEquals(Action.RePrepare(0), r.checkStall())
        now += 10_000
        assertEquals(Action.ReResolveUrl(0), r.checkStall())
        now += 10_000
        assertEquals(Action.GiveUp(Category.NETWORK), r.checkStall())
        assertNull("disarmed after give up", r.stallDeadlineMs())
    }

    @Test fun repeatedOnBufferingDoesNotRestartTheTimer() {
        val r = newRecovery()
        r.onBuffering()
        now += 6_000
        r.onBuffering()
        now += 4_000
        assertEquals(Action.RePrepare(0), r.checkStall())
    }

    @Test fun playingIdleAndErrorDisarmTheWatchdog() {
        val r = newRecovery()
        r.onBuffering(); r.onPlaying(); assertNull(r.stallDeadlineMs())
        r.onBuffering(); r.onIdle(); assertNull(r.stallDeadlineMs())
        r.onBuffering(); r.onError(e(PE.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)); assertNull(r.stallDeadlineMs())
    }

    @Test fun stallDeadlineIsStartPlusConfig() {
        val r = newRecovery(PlaybackRecovery.Config(stallMs = 4_000))
        r.onBuffering()
        assertEquals(5_000L, r.stallDeadlineMs())
    }
}
