package com.rcx.tv.player

import android.content.ComponentCallbacks2
import android.os.SystemClock

/**
 * Process-wide "memory is tight" signal, set from `Application.onTrimMemory`. The player's load control
 * reads it to drop its back buffer; it expires by itself because Android sends no "pressure is over" callback.
 */
object MemoryTrim {
    /** How long after a critical trim the back buffer stays at zero. */
    const val HOLD_MS = 60_000L

    @Volatile private var trimUntilMs = 0L

    /** True for levels where the app should give back everything cheap: RUNNING_CRITICAL, UI_HIDDEN and up. */
    fun isCritical(level: Int): Boolean =
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL

    fun onTrim(level: Int, nowMs: Long = SystemClock.elapsedRealtime()) {
        if (isCritical(level)) trimUntilMs = nowMs + HOLD_MS
    }

    fun backBufferTrimmed(nowMs: Long = SystemClock.elapsedRealtime()): Boolean = nowMs < trimUntilMs
}
