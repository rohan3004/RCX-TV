package com.rcx.tv.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.rcx.tv.theme.LocalReduceMotion
import kotlinx.coroutines.delay

/**
 * Black cover above the video surface. Closes over the old picture in ~120 ms when a channel is tuned
 * and fades out over ~250 ms at the first rendered frame. The alpha is read in the graphics layer, so
 * the animation causes no recomposition. Purely visual: playback never waits for it, and a safety
 * timeout opens it if no frame ever arrives (audio-only stream).
 */
@Composable
internal fun FirstFrameCurtain(ui: PlayerUi) {
    val reduce = LocalReduceMotion.current
    val closed = ui.curtainClosed
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(closed, reduce) {
        val ms = if (reduce) 0 else if (closed) 120 else 250
        alpha.animateTo(if (closed) 1f else 0f, tween(ms))
    }
    LaunchedEffect(closed) {
        if (closed) {
            delay(8_000)
            ui.curtainClosed = false
        }
    }
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }.background(Color.Black))
}
