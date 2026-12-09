package com.rcx.tv.player

import android.app.ActivityManager
import android.content.Context

/**
 * Buffer limits for ExoPlayer's load control, chosen by how much RAM the device has (plan 3.4).
 * Pure so it can be unit-tested; [forDevice] reads the RAM class from the system.
 *
 * Low-RAM boxes (1 GB Fire TV Stick Lite and similar): cap the buffer at 30 s of media and 24 MB of data,
 * and let the byte cap win over the time target. Other devices keep the user's setting (15-180 s), with a
 * 48 MB ceiling that only matters for unusually high bitrates.
 */
data class LoadTuning(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val targetBufferBytes: Int,
    val prioritizeTimeOverSize: Boolean,
    val backBufferMs: Int,
) {
    companion object {
        const val LOW_RAM_MAX_BUFFER_SEC = 30
        const val LOW_RAM_TARGET_BYTES = 24 * 1024 * 1024
        const val DEFAULT_TARGET_BYTES = 48 * 1024 * 1024
        /** A device whose per-app heap class is this small (MB) or less counts as low-RAM. */
        const val LOW_RAM_MEMORY_CLASS_MB = 128
        /** Total device RAM (MB) below which a box counts as low-RAM (1 GB sticks report ~0.9-1.4 GB). */
        const val LOW_RAM_TOTAL_MB = 1_600

        fun isLowRam(isLowRamDevice: Boolean, memoryClassMb: Int, totalMemMb: Long = 0L): Boolean =
            isLowRamDevice || memoryClassMb in 1..LOW_RAM_MEMORY_CLASS_MB || totalMemMb in 1 until LOW_RAM_TOTAL_MB

        fun of(userMaxBufferSec: Int, lowRam: Boolean): LoadTuning {
            val sec = userMaxBufferSec.coerceIn(15, 180).let { if (lowRam) minOf(it, LOW_RAM_MAX_BUFFER_SEC) else it }
            val maxMs = sec * 1000
            return LoadTuning(
                minBufferMs = (maxMs / 2).coerceAtLeast(15_000).coerceAtMost(maxMs),
                maxBufferMs = maxMs,
                targetBufferBytes = if (lowRam) LOW_RAM_TARGET_BYTES else DEFAULT_TARGET_BYTES,
                // Time wins on normal devices (smooth live playback). On low RAM the byte cap must be honoured.
                prioritizeTimeOverSize = !lowRam,
                backBufferMs = if (lowRam) 4_000 else 8_000,
            )
        }

        /** Coil memory cache: 16 MB on low-RAM devices, 40 MB otherwise (plan 3.3). */
        fun imageMemoryCacheBytes(lowRam: Boolean): Int = (if (lowRam) 16 else 40) * 1024 * 1024
        /** Coil disk cache: 48 MB on low-RAM devices, 64 MB otherwise. */
        fun imageDiskCacheBytes(lowRam: Boolean): Long = (if (lowRam) 48L else 64L) * 1024 * 1024

        fun isLowRam(context: Context): Boolean {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val total = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }.totalMem / (1024 * 1024)
            return isLowRam(am?.isLowRamDevice == true, am?.memoryClass ?: 0, total)
        }

        fun forDevice(context: Context, userMaxBufferSec: Int): LoadTuning {
            return of(userMaxBufferSec, isLowRam(context))
        }
    }
}
