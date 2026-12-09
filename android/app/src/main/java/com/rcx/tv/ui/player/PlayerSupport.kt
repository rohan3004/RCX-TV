package com.rcx.tv.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

internal fun android.content.Context.findActivity(): ComponentActivity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is ComponentActivity) return c
        c = c.baseContext
    }
    return null
}

/** AES-128 key URIs of Jio's non-DRM "Fallback" HLS (same rule the companion server uses). */
private val JIO_KEY_HOST = Regex("(^|//)tv\\.media\\.jio\\.com/", RegexOption.IGNORE_CASE)

internal fun isHlsKeyUri(uri: String): Boolean =
    uri.contains(".pkey", ignoreCase = true) || uri.contains("aes128.key", ignoreCase = true) ||
        JIO_KEY_HOST.containsMatchIn(uri)

/** TV: "Paused / Press OK to continue" once the controls layer has been closed while paused. */
@Composable
internal fun TvPausedBadge(ui: PlayerUi, modifier: Modifier) {
    val ov = ui.overlay
    if (ov == PlayerOverlay.None || ov == PlayerOverlay.Banner) PausedBadge(modifier = modifier)
}

/** Jio's recorded-schedule channels hand out a SonyLIV programme file instead of a live stream. */
internal fun isScheduleFileUrl(url: String): Boolean =
    url.contains("slivcdn.com", ignoreCase = true) || url.contains("partner=jiotvvod", ignoreCase = true)

/** A held or bursting zap loads the stream once no further zap came for this long. */
internal const val ZapHoldSettleMs = 500L

/** Zap presses closer together than this belong to one burst (the stream waits, the card follows). */
internal const val ZapBurstMs = 500L

