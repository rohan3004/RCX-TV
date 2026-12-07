package com.rcx.tv.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoroutinesTest {
    @Test fun returnsValue() { assertEquals(3, suspendRunCatching { 3 }.getOrNull()) }

    @Test fun capturesOrdinaryFailure() {
        assertTrue(suspendRunCatching { error("boom") }.exceptionOrNull() is IllegalStateException)
    }

    @Test(expected = CancellationException::class)
    fun rethrowsCancellation() { suspendRunCatching { throw CancellationException("c") } }

    @Test fun cancelledCoroutineIsNotSwallowed() = runTest {
        var reachedAfter = false
        val job = async(start = CoroutineStart.UNDISPATCHED) {
            suspendRunCatching { awaitCancellation() }
            reachedAfter = true
        }
        job.cancel()
        try { job.await() } catch (_: CancellationException) {}
        assertTrue("body after the cancelled call must not run", !reachedAfter)
    }
}
