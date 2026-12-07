package com.rcx.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.rcx.tv.R
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.rcxGlass
import com.rcx.tv.ui.components.textStyle

/**
 * Glass surface for the on-video overlays: a warm dark translucent fill (readable over bright video, the
 * picture still shows through) plus the shared thin light rim from [rcxGlass]. No blur, no glow.
 */
internal fun Modifier.playerGlass(shape: Shape, strength: Float = 1f): Modifier = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(Color(0xBA1E1E22), Color(0xB0141416))), shape)
    .rcxGlass(shape, Color.White, 0.5f * strength)

/** Soft dark gradient behind the bottom info panel / controls so text never sits on raw picture. */
@Composable
internal fun PlayerBottomScrim(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(340.dp).background(
            Brush.verticalGradient(
                0f to Color.Transparent,
                0.55f to Color.Black.copy(alpha = 0.45f),
                1f to Color.Black.copy(alpha = 0.82f),
            ),
        ),
    )
}

/** Lighter gradient at the top edge, behind the clock / number entry. */
@Composable
internal fun PlayerTopScrim(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(150.dp).background(
            Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)),
        ),
    )
}

/** Small "● LIVE" chip: a red dot and spaced capitals on a faint glass pill. */
@Composable
internal fun LiveBadge(size: TextUnit, modifier: Modifier = Modifier) {
    val c = Rcx.colors
    Row(
        modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(c.live))
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(R.string.common_live).uppercase(),
            style = textStyle(size * 0.8f, FontWeight.Bold).copy(letterSpacing = 0.8.sp),
            color = c.tx, maxLines = 1,
        )
    }
}

/**
 * LIVE chip when at the live edge of a live channel, "Behind live −02:35" when rewound, nothing for
 * replays and recorded-schedule files. A leaf: the playback position is only read here (through
 * derived state), so the info panel around it does not recompose while the position ticks.
 */
@Composable
internal fun LiveStatus(ts: Timeshift, size: TextUnit, modifier: Modifier = Modifier) {
    val mode by remember(ts) {
        derivedStateOf {
            when {
                ts.replay || ts.vod || !ts.live -> 0
                ts.atLive -> 1
                else -> 2
            }
        }
    }
    when (mode) {
        1 -> LiveBadge(size, modifier)
        2 -> BehindLiveTag(ts, size, modifier)
    }
}
