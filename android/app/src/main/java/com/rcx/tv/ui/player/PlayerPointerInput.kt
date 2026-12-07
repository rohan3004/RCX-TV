package com.rcx.tv.ui.player

import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Mouse / air-mouse: move shows the banner + top bar, wheel zaps, right-click opens the quick menu.
 * Touch: any touch while controls show restarts their hide timer.
 */
internal fun Modifier.playerPointerInput(ui: PlayerUi, isTv: Boolean, actionsState: State<PlayerActions>): Modifier =
    pointerInput(ui) {

    // Mouse / air-mouse: move shows the banner + top bar, wheel zaps, right-click opens the
    // quick menu. Touch: any touch while controls show restarts their hide timer.
    awaitPointerEventScope {
        var lastWheel = 0L
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            val ch = e.changes.firstOrNull() ?: continue
            val mouse = ch.type == PointerType.Mouse
            when (e.type) {
                PointerEventType.Move -> if (mouse) {
                    if (!ui.pointerChrome) ui.pointerChrome = true
                    val ov = ui.overlay
                    if (isTv && (ov == PlayerOverlay.None || ov == PlayerOverlay.Banner)) ui.openControls()
                    else if (ov == PlayerOverlay.None) ui.showBanner() else ui.bumpThrottled()
                } else if (ui.overlay == PlayerOverlay.Banner) ui.bumpThrottled()
                PointerEventType.Scroll -> {
                    val ov = ui.overlay
                    if (ov == PlayerOverlay.None || ov == PlayerOverlay.Banner) {
                        val t = android.os.SystemClock.uptimeMillis()
                        val dy = ch.scrollDelta.y
                        if (dy != 0f && t - lastWheel > 250) {
                            lastWheel = t
                            actionsState.value.zap(if (dy > 0) 1 else -1)
                        }
                        e.changes.forEach { it.consume() }
                    }
                }
                PointerEventType.Press -> if (mouse && e.buttons.isSecondaryPressed) {
                    ui.overlay = PlayerOverlay.Menu
                    e.changes.forEach { it.consume() }
                } else if (!mouse && ui.overlay == PlayerOverlay.Banner) ui.bumpThrottled()
                else -> {}
            }
        }
    }
    }
