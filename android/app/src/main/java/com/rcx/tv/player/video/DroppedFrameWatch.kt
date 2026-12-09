package com.rcx.tv.player.video

/**
 * Sliding window over per-second samples. Fires once when dropped/(rendered+dropped) exceeds
 * [threshold] over [windowSec] consecutive samples while at the top quality rung, then stays quiet
 * for [cooldownMs]. Pure logic, clock injected.
 */
class DroppedFrameWatch(
    private val threshold: Double = 0.02,
    private val windowSec: Int = 10,
    private val cooldownMs: Long = 30_000,
    private val nowMs: () -> Long,
) {
    private val dropped = ArrayDeque<Int>()
    private val total = ArrayDeque<Int>()
    private var quietUntil = 0L

    fun reset() { dropped.clear(); total.clear() }

    /** @param droppedDelta/renderedDelta frames since the previous sample. @return true when a stall should be reported. */
    fun onSample(droppedDelta: Int, renderedDelta: Int, atTopRung: Boolean): Boolean {
        if (!atTopRung) { reset(); return false }
        dropped.addLast(droppedDelta.coerceAtLeast(0))
        total.addLast(droppedDelta.coerceAtLeast(0) + renderedDelta.coerceAtLeast(0))
        while (dropped.size > windowSec) { dropped.removeFirst(); total.removeFirst() }
        if (dropped.size < windowSec) return false
        val t = total.sum()
        if (t <= 0 || dropped.sum().toDouble() / t <= threshold) return false
        val now = nowMs()
        if (now < quietUntil) return false
        quietUntil = now + cooldownMs
        reset()
        return true
    }
}
