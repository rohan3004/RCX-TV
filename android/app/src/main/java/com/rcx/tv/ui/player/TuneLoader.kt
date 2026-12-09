package com.rcx.tv.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.rcx.tv.R
import com.rcx.tv.data.Channel
import com.rcx.tv.theme.LocalReduceMotion
import com.rcx.tv.theme.Rcx
import com.rcx.tv.ui.components.ChannelPlate
import com.rcx.tv.ui.components.EndsSoonPill
import com.rcx.tv.ui.components.JText
import com.rcx.tv.ui.components.LocalNow
import com.rcx.tv.ui.components.RcxSpinner
import com.rcx.tv.ui.components.formatTime
import com.rcx.tv.ui.components.minutesLeft
import com.rcx.tv.ui.components.NowNext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

private const val TuneCapMs = 10_000L
private const val NoFrameCapMs = 8_000L
private const val FadeOutMs = 250

/**
 * The tune loader: full-screen above the video surface from [PlayerUi.beginTune] until the first frame
 * is drawn AND the display has settled on its mode ([settled]; null = matcher off, first frame only).
 * Shows the programme picture, a spinner and, top-left, the channel and programme. Appears at once,
 * fades out over 250 ms, and is capped at 10 s so it can never stick. Playback never waits for it.
 *
 * The fade and the spinner run in the graphics / draw phase: no per-frame recomposition.
 */
@Composable
internal fun TuneLoader(ui: PlayerUi, channel: Channel?, epg: EpgSource, settled: StateFlow<Boolean>?) {
    val reduce = LocalReduceMotion.current
    val tuneSeq = ui.tuneSeq
    val frameDrawn = !ui.curtainClosed
    val isSettled = settled?.collectAsState()?.value ?: true

    // Release: first frame + settled, or a cap. A stream with no picture (radio) frees the banner at 8 s.
    LaunchedEffect(tuneSeq) {
        delay(NoFrameCapMs)
        ui.curtainClosed = false
        delay(TuneCapMs - NoFrameCapMs)
        ui.tuneHold = false
    }
    LaunchedEffect(frameDrawn, isSettled) {
        if (frameDrawn && isSettled) ui.tuneHold = false
    }

    val hold = ui.tuneHold
    val alpha = remember { Animatable(1f) }
    var present by remember { mutableStateOf(true) }
    LaunchedEffect(hold, reduce) {
        if (hold) {
            present = true
            alpha.snapTo(1f)
        } else {
            alpha.animateTo(0f, tween(if (reduce) 0 else FadeOutMs))
            present = false
        }
    }
    if (!present && !hold) return

    val c = Rcx.colors
    val desc = stringResource(R.string.player_tuning_description, channel?.name ?: stringResource(R.string.player_loading))
    Box(
        Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }.background(c.bg)
            .semantics { contentDescription = desc },
    ) {
        if (channel != null) {
            val nn = rememberNowNext(epg, channel.id, always = true)
            // Programme art only: current thumbnail -> current poster -> next programme's art -> plain background.
            // Never the channel logo (it stays in the header). The guide may arrive after the tune starts;
            // the picture then fades in (Coil crossfade) when the url appears.
            val art = nn?.now?.artUrl ?: nn?.next?.artUrl
            if (art != null) {
                val ctx = LocalContext.current
                val request = remember(art) {
                    ImageRequest.Builder(ctx).data(art).size(1280, 720).allowRgb565(true).crossfade(150)
                        .memoryCachePolicy(CachePolicy.ENABLED).diskCachePolicy(CachePolicy.ENABLED).build()
                }
                AsyncImage(
                    model = request, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(Modifier.fillMaxSize().background(scrim))
            ChannelHeader(
                channel, nn, Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 27.dp, end = 48.dp),
                onScrim = true,
            )
        } else {
            Box(Modifier.fillMaxSize().background(scrim))
        }
        RcxSpinner(Modifier.align(Alignment.Center), color = c.acc, size = 56.dp, strokeWidth = 3.dp)
    }
}

private val scrim = Brush.verticalGradient(
    0f to Color(0xCC000000), 0.45f to Color(0x99000000), 1f to Color(0xCC000000),
)

/** The centre loading sign for a stall, hidden while the tune loader is up (it has its own spinner). */
@Composable
internal fun BoxScope.BufferingUnlessTuning(ui: PlayerUi, name: String?, modifier: Modifier) {
    if (!ui.tuneHold) BufferingIndicator(name, modifier)
}

/**
 * Channel and programme header shared by the tune loader, the Controls overlay and the zap card:
 * logo · number + channel name, then the programme title and its time range.
 * [onScrim]: white text for a picture background; otherwise the theme's text colours.
 * [detailed]: adds minutes left and "Up next" (Controls only). [nameTrailing]: chips after the name.
 */
@Composable
internal fun ChannelHeader(
    ch: Channel,
    nn: NowNext?,
    modifier: Modifier = Modifier,
    onScrim: Boolean = false,
    detailed: Boolean = false,
    nameTrailing: @Composable RowScope.() -> Unit = {},
) {
    val c = Rcx.colors
    val main = if (onScrim) Color.White else c.tx
    val muted = if (onScrim) Color.White.copy(alpha = 0.72f) else c.t2
    val faint = if (onScrim) Color.White.copy(alpha = 0.6f) else c.t3
    val cur = nn?.now
    val now = LocalNow.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        ChannelPlate(ch.logoUrl, 56.dp, 40.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.widthIn(max = 620.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val num = shownNumber(ch)
                if (num > 0) {
                    JText("$num", 20.sp, color = c.acc, weight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                }
                JText(ch.name, 20.sp, color = main, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                nameTrailing()
            }
            JText(
                cur?.title ?: channelSubtitle(ch), 16.sp, color = muted, modifier = Modifier.padding(top = 2.dp),
            )
            if (cur != null) {
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (isReplaying(cur)) {
                        JText(replayStatus(cur), 14.sp, color = faint)
                    } else {
                        JText("${formatTime(cur.startMs)} – ${formatTime(cur.stopMs)}", 14.sp, color = faint)
                        if (detailed) {
                            val left = cur.minutesLeft(now)
                            Spacer(Modifier.width(10.dp))
                            if (left <= 10) EndsSoonPill(cur.stopMs, fontSize = 14.sp)
                            else JText(pluralStringResource(R.plurals.player_min_left, left, left), 14.sp, color = faint)
                        }
                    }
                }
                if (detailed) nn?.later?.firstOrNull()?.let { p ->
                    JText(
                        stringResource(R.string.player_up_next, formatTime(p.startMs), p.title), 14.sp,
                        color = muted, modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}
