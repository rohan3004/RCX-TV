package com.rcx.tv.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ZapControllerTest {

    private fun TestScope.controller(
        maxConcurrency: Int = 1,
        prefetch: suspend (String) -> Boolean,
    ) = ZapController(
        scope = this,
        prefetch = prefetch,
        maxConcurrency = maxConcurrency,
        settleMs = 1_000,
        baseBackoffMs = 2_000,
        maxBackoffMs = 8_000,
        nowMs = { testScheduler.currentTime },
        dispatcher = StandardTestDispatcher(testScheduler),
    )

    @Test
    fun resolvesNeighboursOnlyAfterSettling() = runTest {
        val seen = mutableListOf<String>()
        val c = controller { seen += it; true }
        c.onChannelChanged(listOf("a", "b", "c", "d"), 1)
        advanceTimeBy(999); runCurrent()
        assertTrue(seen.isEmpty())
        advanceUntilIdle()
        assertEquals(listOf("a", "c"), seen)   // previous first, then next; never the playing one
        c.close()
    }

    @Test
    fun newChannelCancelsPreviousBatch() = runTest {
        val seen = mutableListOf<String>()
        val c = controller { seen += it; true }
        c.onChannelChanged(listOf("a", "b", "c", "d"), 1)
        advanceTimeBy(500)
        c.onChannelChanged(listOf("a", "b", "c", "d"), 2)   // zapped again before settling
        advanceUntilIdle()
        assertEquals(listOf("b", "d"), seen)
        c.close()
    }

    @Test
    fun concurrencyIsLimited() = runTest {
        for (limit in 1..2) {
            var running = 0
            var peak = 0
            val c = controller(maxConcurrency = limit) {
                running++; peak = maxOf(peak, running)
                kotlinx.coroutines.delay(500)
                running--; true
            }
            c.onChannelChanged("x", listOf("a", "b", "c", "d"))
            advanceUntilIdle()
            assertEquals(limit, peak)
            c.close()
        }
    }

    @Test
    fun concurrencyAboveTwoIsClampedToTwo() = runTest {
        var running = 0
        var peak = 0
        val c = controller(maxConcurrency = 9) {
            running++; peak = maxOf(peak, running)
            kotlinx.coroutines.delay(500)
            running--; true
        }
        c.onChannelChanged("x", listOf("a", "b", "c", "d"))
        advanceUntilIdle()
        assertEquals(2, peak)
        c.close()
    }

    @Test
    fun failedIdBacksOffAndRetriesAfterWindow() = runTest {
        var calls = 0
        val c = controller { calls++; false }
        c.onChannelChanged("x", listOf("a"))
        advanceTimeBy(1_100); runCurrent()          // settled at 1000, failed, retryAt = 3000
        assertEquals(1, calls)
        // Zap again right away: the new batch settles at 2100, still inside the window: skipped.
        c.onChannelChanged("x", listOf("a"))
        advanceTimeBy(1_100); runCurrent()
        assertEquals(1, calls)
        // After the window (3000) the next batch may retry.
        advanceTimeBy(1_000)
        c.onChannelChanged("x", listOf("a"))
        advanceTimeBy(1_100); runCurrent()
        assertEquals(2, calls)
        c.close()
    }

    @Test
    fun throwingPrefetchCountsAsFailureNotCrash() = runTest {
        var calls = 0
        val c = controller { calls++; error("boom") }
        c.onChannelChanged("x", listOf("a", "b"))
        advanceUntilIdle()
        assertEquals(2, calls)
        c.close()
    }

    @Test
    fun successClearsBackoff() = runTest {
        var ok = false
        var calls = 0
        val c = controller { calls++; ok }
        c.onChannelChanged("x", listOf("a")); advanceUntilIdle()
        ok = true
        c.onNetworkChanged()
        c.onChannelChanged("x", listOf("a")); advanceUntilIdle()
        c.onChannelChanged("x", listOf("a")); advanceUntilIdle()
        assertEquals(3, calls)
        c.close()
    }

    @Test
    fun cancelStopsInFlightWork() = runTest {
        val gate = CompletableDeferred<Unit>()
        var finished = false
        val c = controller { gate.await(); finished = true; true }
        c.onChannelChanged("x", listOf("a"))
        advanceTimeBy(1_100); runCurrent()
        c.cancel()
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(!finished)
        c.close()
    }

    @Test
    fun closeCancelsEverythingAndParentStaysAlive() = runTest {
        var calls = 0
        val c = controller { calls++; true }
        c.onChannelChanged("x", listOf("a"))
        c.close()
        advanceUntilIdle()
        assertEquals(0, calls)
        assertTrue(coroutineContext[kotlinx.coroutines.Job]!!.isActive)
    }

    @Test
    fun backoffGrowsAndCaps() {
        assertEquals(0, ZapController.backoffFor(0, 2_000, 60_000))
        assertEquals(2_000, ZapController.backoffFor(1, 2_000, 60_000))
        assertEquals(4_000, ZapController.backoffFor(2, 2_000, 60_000))
        assertEquals(60_000, ZapController.backoffFor(10, 2_000, 60_000))
        assertEquals(60_000, ZapController.backoffFor(500, 2_000, 60_000))
    }
}
