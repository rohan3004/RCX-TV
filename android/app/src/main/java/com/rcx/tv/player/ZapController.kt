package com.rcx.tv.player

import android.content.Context
import com.rcx.tv.data.JioApiClient
import com.rcx.tv.data.zapNeighbourIndices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Pre-resolves the stream URL of the channels a zap up/down would land on, so the zap skips the
 * geturl round trip. Network only: no second player, no decoder (see ARCHITECTURE_PLAN 3.4).
 *
 * - **Structured**: every batch is a child of a [SupervisorJob] hanging off the caller's [scope].
 *   [onChannelChanged] cancels the previous batch, [close] cancels everything, and cancelling [scope]
 *   cancels the controller. Nothing runs on `GlobalScope`.
 * - **Bounded**: at most [maxConcurrency] (1..2) resolves are in flight at once.
 * - **Backs off**: a failed id is not retried before `base * 2^(failures-1)` ms (capped at
 *   [maxBackoffMs]); the worker also waits that long before starting its next id, so a dead network
 *   isn't hammered. A success clears the id's failures. [onNetworkChanged] clears all backoff.
 * - **Settles first**: nothing starts until the channel has been playing for [settleMs], so rapid
 *   zapping (key held down) never fires requests for channels the user is skipping past. 300 ms: the
 *   request is one small HTTP call for the two nearest neighbours only.
 *
 * The actual resolve is injected as [prefetch] (returns true when a usable URL is cached), which keeps
 * this class free of Android types for unit tests. Use [forJio] in the app.
 */
class ZapController(
    scope: CoroutineScope,
    private val prefetch: suspend (channelId: String) -> Boolean,
    maxConcurrency: Int = 1,
    private val settleMs: Long = 300,
    private val baseBackoffMs: Long = 2_000,
    private val maxBackoffMs: Long = 60_000,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val scope = CoroutineScope(scope.coroutineContext + job)
    private val permits = Semaphore(maxConcurrency.coerceIn(1, 2))
    private val lock = Any()

    private var batch: Job? = null
    private val inFlight = HashSet<String>()
    private val failures = HashMap<String, Int>()
    private val retryAtMs = HashMap<String, Long>()

    /**
     * The playing channel changed (or finished loading). Cancels the previous batch and schedules a
     * pre-resolve of [neighbourIds] (nearest first), excluding [playingId]. Cheap; safe to call on
     * every recomposition-driven change from the main thread.
     */
    fun onChannelChanged(playingId: String, neighbourIds: List<String>) {
        val targets = neighbourIds.filter { it != playingId }.distinct()
        synchronized(lock) {
            batch?.cancel()
            batch = if (targets.isEmpty()) null else scope.launch { runBatch(targets) }
        }
    }

    private var focusJob: Job? = null

    /**
     * The user focused [channelId] in the channel list / browse panel: resolve it now (after the
     * caller's own debounce), without the settle delay. Replaces any earlier focus request; does not
     * touch the neighbour batch.
     */
    fun preResolve(channelId: String) {
        synchronized(lock) {
            focusJob?.cancel()
            focusJob = scope.launch { resolveAll(listOf(channelId)) }
        }
    }

    /** Convenience: neighbours are the zap up/down targets of [index] in [channelIds] (wrapping). */
    fun onChannelChanged(channelIds: List<String>, index: Int) {
        val playing = channelIds.getOrNull(index) ?: return cancel()
        onChannelChanged(playing, zapNeighbourIndices(index, channelIds.size).map { channelIds[it] })
    }

    /** Cancels pending/in-flight work (e.g. playback stopped or an error is being handled). */
    fun cancel() {
        synchronized(lock) { batch?.cancel(); batch = null; focusJob?.cancel(); focusJob = null }
    }

    /** Forget all failures, e.g. after the network or the login changed. */
    fun onNetworkChanged() {
        synchronized(lock) { failures.clear(); retryAtMs.clear() }
    }

    /** Cancels everything; the controller can't be used afterwards. */
    fun close() {
        job.cancel()
    }

    private suspend fun runBatch(ids: List<String>) {
        delay(settleMs)
        resolveAll(ids)
    }

    private suspend fun resolveAll(ids: List<String>) {
        coroutineScope {
            for (id in ids) {
                if (!claim(id)) continue
                launch {
                    try {
                        permits.withPermit {
                            val ok = try {
                                withContext(dispatcher) { prefetch(id) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                false
                            }
                            currentCoroutineContext().ensureActive()
                            if (ok) recordSuccess(id) else {
                                // Hold the permit while backing off so the next id waits too.
                                delay(recordFailure(id))
                            }
                        }
                    } finally {
                        synchronized(lock) { inFlight.remove(id) }
                    }
                }
            }
        }
    }

    /** True when [id] may start now: not already in flight and not inside its backoff window. */
    private fun claim(id: String): Boolean = synchronized(lock) {
        if (id in inFlight) return false
        if ((retryAtMs[id] ?: 0L) > nowMs()) return false
        inFlight += id
        true
    }

    private fun recordSuccess(id: String) = synchronized(lock) {
        failures.remove(id)
        retryAtMs.remove(id)
    }

    /** Returns the backoff applied, in ms. */
    private fun recordFailure(id: String): Long = synchronized(lock) {
        val n = (failures[id] ?: 0) + 1
        failures[id] = n
        val wait = backoffFor(n, baseBackoffMs, maxBackoffMs)
        retryAtMs[id] = nowMs() + wait
        wait
    }

    companion object {
        /** `base * 2^(failures-1)`, capped at [max]. Overflow-safe. */
        fun backoffFor(failures: Int, base: Long, max: Long): Long {
            if (failures <= 0) return 0
            val shift = (failures - 1).coerceAtMost(20)
            return (base shl shift).coerceIn(0, max)
        }

        /**
         * App wiring: resolves through [JioApiClient.prefetchStreamUrl] with the current login.
         * [authProvider] returns null when signed out (counts as a failure, so it backs off).
         */
        fun forJio(
            context: Context,
            scope: CoroutineScope,
            authProvider: suspend () -> JioApiClient.AuthData?,
        ): ZapController {
            val app = context.applicationContext
            val resolve: suspend (String) -> Boolean = { id ->
                val auth = authProvider()
                auth != null && JioApiClient.prefetchStreamUrl(app, id, auth)
            }
            return ZapController(scope, prefetch = resolve)
        }
    }
}
