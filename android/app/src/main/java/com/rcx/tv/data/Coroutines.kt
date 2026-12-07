package com.rcx.tv.data

import kotlin.coroutines.cancellation.CancellationException

/**
 * Like [runCatching], but never captures a [CancellationException]: a cancelled coroutine must keep
 * unwinding, not turn into a `Result.failure` that the caller then logs and ignores.
 * Use it in suspend code; plain [runCatching] is fine around blocking, non-suspending calls.
 */
inline fun <T> suspendRunCatching(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }
