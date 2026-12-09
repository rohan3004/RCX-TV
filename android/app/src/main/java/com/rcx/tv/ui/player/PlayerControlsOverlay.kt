package com.rcx.tv.ui.player

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import com.rcx.tv.R
import com.rcx.tv.data.Channel
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.RcxIcons
import com.rcx.tv.ui.components.ChannelPlate
import com.rcx.tv.ui.components.EndsSoonPill
import com.rcx.tv.ui.components.JText
import com.rcx.tv.ui.components.LocalNow
import com.rcx.tv.ui.components.NowNext
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.RcxClock
import com.rcx.tv.ui.components.RcxProgress
import com.rcx.tv.ui.components.formatTime
import com.rcx.tv.ui.components.minutesLeft
import com.rcx.tv.ui.components.progress

/** The buttons of the Controls row, in order. Also names the one that gets focus when the Controls open. */
enum class ControlAction { PlayPause, StartOver, Channels, Guide, Audio, Picture, Favourite, More }

/**
 * Counts how often the Controls overlay showed its one-line key hint: it is shown the first
 * [MAX] times only. Plain SharedPreferences, kept inside the player package.
 */
internal object PlayerHintPrefs {
    private const val FILE = "rcx_player_ui"
    private const val KEY = "controls_hint_shown"
    private const val MAX = 3

    /** True while the hint is still due; counts this showing. */
    fun consume(context: Context): Boolean {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val n = p.getInt(KEY, 0)
        if (n >= MAX) return false
        p.edit().putInt(KEY, n + 1).apply()
        return true
    }
}

/**
 * The Controls overlay (OK on the picture): one solid panel at the bottom with the channel and show
 * (logo, number, name, real-quality badge, LIVE / behind-live chip, title, times, progress, up next),
 * the seek / timeshift bar when the stream is seekable, and ONE row of large action buttons.
 *
 * Focus starts on Play/Pause. Left/Right walk the row, Up goes to the seek bar, Down or Back closes
 * (the key handler in TvPlayerScreen). Audio, Picture and More open a right-side sheet; Back there
 * returns here with focus on the button that opened it.
 *
 * Playback position is only read by leaf composables (bar, behind-live text), never by this one.
 */
@Composable
internal fun TvControls(ui: PlayerUi, d: OverlayData) {
    val c = Rcx.colors
    val context = LocalContext.current
    val act by rememberUpdatedState(d.actions)
    val ts = d.timeshift
    val model = d.model
    val ch = d.playing

    // The key hint: first three openings only (not when coming back from a side sheet).
    val showHint = rememberSaveable {
        val back = ui.returnedFromSheet
        ui.returnedFromSheet = false
        !back && PlayerHintPrefs.consume(context)
    }

    val playFr = remember { FocusRequester() }
    val barFr = remember { FocusRequester() }
    val liveFr = remember { FocusRequester() }
    val actionFr = remember { ControlAction.entries.associateWith { if (it == ControlAction.PlayPause) playFr else FocusRequester() } }
    val token = ui.controlsFocusToken
    LaunchedEffect(token) {
        withFrameNanos { }
        runCatching {
            if (ui.controlsFocusTarget == ControlFocus.Bar && ts.seekable) barFr.requestFocus()
            else actionFr.getValue(ui.controlsFocusAction).requestFocus()
        }.onFailure { runCatching { playFr.requestFocus() } } // e.g. Start over is gone
    }
    val bump = remember(ui) { { ui.bannerToken++; Unit } }

    // "Start over": the show on now, from its start (Jio catch-up). Live only, when Jio can.
    val replay = LocalReplay.current
    val nn = if (ch != null) rememberNowNext(d.epg, ch.id, always = true) else null
    val startOver = nn?.now?.takeIf {
        ch != null && replay == null && com.rcx.tv.data.Catchup.startOver(ch, it, com.rcx.tv.data.JioClock.nowMs()) != null
    }

    fun focusCb(which: ControlFocus): (Boolean) -> Unit = { f ->
        if (f) ui.focusedControl = which
        else if (ui.focusedControl == which) ui.focusedControl = ControlFocus.None
    }
    val upToBar = Modifier.focusProperties { if (ts.seekable) up = barFr }

    Box(Modifier.fillMaxSize()) {
        // Top: Back for mouse users, and the clock.
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 48.dp, vertical = 27.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (ui.pointerChrome) {
                OverVideoButton(
                    stringResource(R.string.common_back), { act.leave() }, icon = RcxIcons.Back,
                    modifier = Modifier.focusProperties { down = playFr },
                )
            }
            Spacer(Modifier.weight(1f))
            Plaque { RcxClock(LocalNow.current) }
        }

        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .padding(start = 48.dp, end = 48.dp, bottom = 32.dp)
                .playerPanel(RoundedCornerShape(22.dp))
                .padding(horizontal = 28.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (ch != null) {
                ControlsInfo(ch, nn, ts, ui.videoHeight, ui.videoFps, ui.videoBitrate)
            }

            if (ts.seekable || ts.replay) {
                SeekRow(
                    ts, act, onInteract = bump,
                    barFocus = barFr, liveFocus = liveFr, downFocus = playFr, alwaysShow = true,
                    onBarFocus = focusCb(ControlFocus.Bar),
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                fun mod(a: ControlAction) = Modifier.weight(1f).then(upToBar)
                    .focusRequester(actionFr.getValue(a))
                val playCb = focusCb(ControlFocus.Play)
                val actCb = focusCb(ControlFocus.Actions)

                ControlButton(
                    icon = if (model.paused) RcxIcons.Play else RcxIcons.Pause,
                    label = stringResource(if (model.paused) R.string.player_play else R.string.player_pause),
                    buffering = d.buffering,
                    modifier = mod(ControlAction.PlayPause), onFocus = playCb,
                ) { act.togglePause() }
                if (startOver != null) {
                    ControlButton(RcxIcons.StartOver, stringResource(R.string.player_ctl_start_over), modifier = mod(ControlAction.StartOver), onFocus = actCb) {
                        act.watchFromStart(startOver)
                        ui.overlay = PlayerOverlay.None
                        ui.showBanner()
                    }
                }
                ControlButton(RcxIcons.List, stringResource(R.string.player_channels), modifier = mod(ControlAction.Channels), onFocus = actCb) { act.openChannelList() }
                ControlButton(RcxIcons.Guide, stringResource(R.string.player_ctl_guide), modifier = mod(ControlAction.Guide), onFocus = actCb) { act.openGuide() }
                ControlButton(RcxIcons.Audio, stringResource(R.string.player_ctl_audio), modifier = mod(ControlAction.Audio), onFocus = actCb) {
                    ui.openSheet(OptionsPage.Audio, ControlAction.Audio)
                }
                ControlButton(RcxIcons.Picture, stringResource(R.string.player_ctl_picture), modifier = mod(ControlAction.Picture), onFocus = actCb) {
                    ui.openSheet(OptionsPage.Picture, ControlAction.Picture)
                }
                ControlButton(
                    icon = if (model.favourite) RcxIcons.FavoriteFilled else RcxIcons.Favorite,
                    label = stringResource(if (model.favourite) R.string.player_favourite_saved else R.string.player_favourite),
                    tint = if (model.favourite) c.acc else null,
                    modifier = mod(ControlAction.Favourite), onFocus = actCb,
                ) { act.toggleFavourite() }
                ControlButton(RcxIcons.More, stringResource(R.string.player_more), modifier = mod(ControlAction.More), onFocus = actCb) {
                    ui.openSheet(OptionsPage.More, ControlAction.More)
                }
            }

            if (showHint) {
                JText(
                    stringResource(R.string.player_controls_hint), 14.sp, color = c.t3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** One large action button: icon over a short label. Focus = the app's inverted fill. */
@Composable
private fun ControlButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    buffering: Boolean = false,
    onFocus: (Boolean) -> Unit = {},
    onClick: () -> Unit,
) {
    val c = Rcx.colors
    RcxClickable(
        onClick = onClick,
        modifier = modifier.heightIn(min = 84.dp).onFocusChanged { onFocus(it.isFocused) },
        shape = RoundedCornerShape(16.dp),
        container = c.s2,
        focusedScale = 1.04f,
    ) { focused ->
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (buffering) {
                // The one loading sign while the Controls are up (the centre indicator steps aside).
                CircularProgressIndicator(
                    color = if (focused) c.invTx else c.acc, strokeWidth = 3.dp, modifier = Modifier.size(32.dp),
                )
            } else {
                Icon(
                    icon, contentDescription = null,
                    tint = if (focused) c.invTx else (tint ?: c.tx), modifier = Modifier.size(32.dp),
                )
            }
            Spacer(Modifier.size(6.dp))
            JText(label, 15.sp, color = if (focused) c.invTx else c.tx, weight = FontWeight.SemiBold)
        }
    }
}

/**
 * Channel and show: logo · number · name · LIVE chip · quality badge, the programme title, "Up next",
 * times and progress. The programme progress moves once a minute (LocalNow), so it can live here.
 */
@Composable
private fun ControlsInfo(
    ch: Channel, nn: NowNext?, ts: Timeshift,
    videoHeight: Int, videoFps: Float, videoBitrate: Int,
) {
    val c = Rcx.colors
    val now = LocalNow.current
    val cur = nn?.now
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChannelPlate(ch.logoUrl, 84.dp, 56.dp)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val num = shownNumber(ch)
                    if (num > 0) {
                        JText("$num", 18.sp, color = c.acc, weight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                    }
                    JText(ch.name, 18.sp, color = c.t2, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                    LiveStatus(ts, 15.sp, Modifier.padding(start = 14.dp))
                    QualityBadge(videoHeight, videoFps, videoBitrate, 15.sp, Modifier.padding(start = 14.dp))
                }
                JText(
                    cur?.title ?: channelSubtitle(ch), if (cur != null) 24.sp else 16.sp,
                    weight = if (cur != null) FontWeight.Bold else FontWeight.Normal,
                    color = if (cur != null) c.tx else c.t2, modifier = Modifier.padding(top = 2.dp),
                )
                nn?.later?.firstOrNull()?.let { p ->
                    JText(
                        stringResource(R.string.player_up_next, formatTime(p.startMs), p.title), 15.sp,
                        color = c.t2, modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (cur != null) {
                Spacer(Modifier.width(24.dp))
                Column(Modifier.widthIn(max = 300.dp), horizontalAlignment = Alignment.End) {
                    if (isReplaying(cur)) {
                        JText(replayStatus(cur), 15.sp, color = c.tx, weight = FontWeight.SemiBold)
                    } else {
                        JText("${formatTime(cur.startMs)} – ${formatTime(cur.stopMs)}", 15.sp, color = c.t2)
                        val left = cur.minutesLeft(now)
                        if (left <= 10) EndsSoonPill(cur.stopMs, fontSize = 15.sp)
                        else JText(pluralStringResource(R.plurals.player_min_left, left, left), 15.sp, color = c.t2)
                    }
                }
            }
        }
        if (cur != null && !isReplaying(cur)) {
            RcxProgress(
                cur.progress(now), Modifier.padding(top = 12.dp),
                track = Color.White.copy(alpha = 0.18f), height = 4.dp,
            )
        }
    }
}

/** Zap feedback: number, logo, name and the show on now, small, top-left. */
@Composable
internal fun ZapCard(ch: Channel?, epg: EpgSource, modifier: Modifier = Modifier) {
    if (ch == null) return
    val c = Rcx.colors
    val nn = rememberNowNext(epg, ch.id, always = true)
    Row(
        modifier.playerPanel(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelPlate(ch.logoUrl, 72.dp, 48.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.widthIn(max = 340.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val num = shownNumber(ch)
                if (num > 0) {
                    JText("$num", 22.sp, color = c.acc, weight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                }
                JText(ch.name, 18.sp, weight = FontWeight.SemiBold)
            }
            JText(nn?.now?.title ?: channelSubtitle(ch), 15.sp, color = c.t2, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
