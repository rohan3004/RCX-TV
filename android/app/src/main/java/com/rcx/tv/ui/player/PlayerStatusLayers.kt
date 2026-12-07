package com.rcx.tv.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import com.rcx.tv.data.Channel
import com.rcx.tv.data.EpgProgram

/** The "can't play" card, centred in [box] (the video's box on page players, else the whole screen). */
@Composable
internal fun PlayerErrorLayer(
    box: Modifier,
    error: PlayerError,
    channel: Channel?,
    firstFocus: FocusRequester,
    touch: Boolean,
    onAction: (ErrorAction) -> Unit,
) {
    Box(box, contentAlignment = Alignment.Center) {
        ErrorPanel(
            error = error, channel = channel, firstFocus = firstFocus, touch = touch,
            onAction = onAction, modifier = Modifier.padding(8.dp),
        )
    }
}

/** Catch-up: the replayed programme ended: "Watch next programme" / "Go live". */
@Composable
internal fun ReplayEndLayer(
    box: Modifier,
    finished: String,
    next: EpgProgram?,
    firstFocus: FocusRequester,
    touch: Boolean,
    onNext: () -> Unit,
    onLive: () -> Unit,
) {
    Box(box, contentAlignment = Alignment.Center) {
        ReplayEndPanel(
            finished = finished, next = next, firstFocus = firstFocus, touch = touch,
            onNext = onNext, onLive = onLive, modifier = Modifier.padding(24.dp),
        )
    }
}
