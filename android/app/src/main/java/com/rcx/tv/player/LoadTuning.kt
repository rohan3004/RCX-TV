package com.rcx.tv.player

import android.app.ActivityManager
import android.content.Context

/**
 * Buffer limits for ExoPlayer's load control, chosen by how much RAM the device has (plan 3.4).
 * Pure so it can be unit-tested; [forDevice] reads the RAM class from the system.
 *
 * Low-RAM boxes (1 GB Fire TV Stick Lite and similar): cap the buffer at 30 s of media and 24 MB of data,
 * and let the byte cap win over the time target. Other devices buffer deeper so a short Wi-Fi dip is absorbed
 * by the buffer instead of forcing a quality drop: max buffer is the user's setting but at least
 * [NORMAL_MIN_MAX_BUFFER_SEC] (60 s, up to 180 s), min buffer two thirds of that capped at 40 s, byte ceiling
 * 48 MB (80 MB on [highRam] devices). Both only matter for unusually high bitrates; Jio's ~3 Mbps top rung
 * needs ~25 MB per minute.
 *
 * Live edge: these are upper bounds. A live source can only be buffered up to the live edge, so a deeper
 * maxBuffer fills what the live window offers and never moves playback behind the target live offset (that is
 * set by the live speed control / media item, unchanged).
 *
 * Start and resume thresholds stay small ([BUFFER_FOR_PLAYBACK_MS], [BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS])
 * so zapping is fast; they are independent of the buffer depth.
 */
data class LoadTuning(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val targetBufferBytes: Int,
    val prioritizeTimeOverSize: Boolean,
    val backBufferMs: Int,
    val bufferForPlaybackMs: Int = BUFFER_FOR_PLAYBACK_MS,
    val bufferForPlaybackAfterRebufferMs: Int = BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
) {
    companion object {
        const val LOW_RAM_MAX_BUFFER_SEC = 30
        const val LOW_RAM_TARGET_BYTES = 24 * 1024 * 1024
        const val DEFAULT_TARGET_BYTES = 48 * 1024 * 1024
        const val HIGH_RAM_TARGET_BYTES = 80 * 1024 * 1024
        /** Normal (not low-RAM) devices buffer at least this much, whatever the user setting. */
        const val NORMAL_MIN_MAX_BUFFER_SEC = 60
        const val NORMAL_MIN_BUFFER_CAP_MS = 40_000
        /** Buffer needed to start playback: low so a zap is fast. */
        const val BUFFER_FOR_PLAYBACK_MS = 1_000
        /** Buffer needed to resume after a rebuffer. */
        const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 3_000
        /** Heap class (MB) and total RAM (MB) at or above which a device counts as high-RAM. */
        const val HIGH_RAM_MEMORY_CLASS_MB = 256
        const val HIGH_RAM_TOTAL_MB = 3_000
        /** A device whose per-app heap class is this small (MB) or less counts as low-RAM. */
        const val LOW_RAM_MEMORY_CLASS_MB = 128
        /** Total device RAM (MB) below which a box counts as low-RAM (1 GB sticks report ~0.9-1.4 GB). */
        const val LOW_RAM_TOTAL_MB = 1_600

        fun isLowRam(isLowRamDevice: Boolean, memoryClassMb: Int, totalMemMb: Long = 0L): Boolean =
            isLowRamDevice || memoryClassMb in 1..LOW_RAM_MEMORY_CLASS_MB || totalMemMb in 1 until LOW_RAM_TOTAL_MB

        fun isHighRam(memoryClassMb: Int, totalMemMb: Long): Boolean =
            memoryClassMb >= HIGH_RAM_MEMORY_CLASS_MB && totalMemMb >= HIGH_RAM_TOTAL_MB

        fun of(userMaxBufferSec: Int, lowRam: Boolean, highRam: Boolean = false): LoadTuning {
            val sec = userMaxBufferSec.coerceIn(15, 180).let {
                if (lowRam) minOf(it, LOW_RAM_MAX_BUFFER_SEC) else maxOf(it, NORMAL_MIN_MAX_BUFFER_SEC)
            }
            val maxMs = sec * 1000
            val minMs = if (lowRam) (maxMs / 2).coerceAtLeast(15_000)
            else (maxMs * 2 / 3).coerceIn(15_000, NORMAL_MIN_BUFFER_CAP_MS)
            return LoadTuning(
                minBufferMs = minMs.coerceAtMost(maxMs),
                maxBufferMs = maxMs,
                targetBufferBytes = when {
                    lowRam -> LOW_RAM_TARGET_BYTES
                    highRam -> HIGH_RAM_TARGET_BYTES
                    else -> DEFAULT_TARGET_BYTES
                },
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
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val total = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }.totalMem / (1024 * 1024)
            val low = isLowRam(am?.isLowRamDevice == true, am?.memoryClass ?: 0, total)
            return of(userMaxBufferSec, low, highRam = !low && isHighRam(am?.largeMemoryClass ?: am?.memoryClass ?: 0, total))
        }
    }
}
