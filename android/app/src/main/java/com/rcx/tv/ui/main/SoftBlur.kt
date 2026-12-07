package com.rcx.tv.ui.main

import android.graphics.Bitmap

/**
 * CPU blur for devices where Modifier.blur is a no-op (API < 31, i.e. most Fire TVs).
 * [soft] is scaled to ~1/8 size and blurred with three box-blur passes; call it off the main thread.
 * Returns null on any failure so the caller can fall back to the plain dim scrim.
 */
internal fun softBlurBitmap(source: Bitmap, radius: Int = 6, divisor: Int = 8): Bitmap? = try {
    val soft = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
    val w = (soft.width / divisor).coerceAtLeast(2)
    val h = (soft.height / divisor).coerceAtLeast(2)
    val small = Bitmap.createScaledBitmap(soft, w, h, true)
    if (soft !== source) soft.recycle()
    val a = IntArray(w * h)
    val b = IntArray(w * h)
    small.getPixels(a, 0, w, 0, 0, w, h)
    if (small !== source) small.recycle()
    var from = a
    var to = b
    repeat(3) {
        boxPass(from, to, w, h, radius, horizontal = true)
        boxPass(to, from, w, h, radius, horizontal = false)
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(from, 0, w, 0, 0, w, h)
    out
} catch (_: Throwable) {
    null
}

private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val len = if (horizontal) w else h
    val lines = if (horizontal) h else w
    val step = if (horizontal) 1 else w
    val d = 2 * r + 1
    for (line in 0 until lines) {
        val base = if (horizontal) line * w else line
        var sr = 0
        var sg = 0
        var sb = 0
        for (i in -r..r) {
            val p = src[base + i.coerceIn(0, len - 1) * step]
            sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255
        }
        for (i in 0 until len) {
            dst[base + i * step] = (0xFF shl 24) or ((sr / d) shl 16) or ((sg / d) shl 8) or (sb / d)
            val add = src[base + minOf(i + r + 1, len - 1) * step]
            val sub = src[base + maxOf(i - r, 0) * step]
            sr += ((add shr 16) and 255) - ((sub shr 16) and 255)
            sg += ((add shr 8) and 255) - ((sub shr 8) and 255)
            sb += (add and 255) - (sub and 255)
        }
    }
}
