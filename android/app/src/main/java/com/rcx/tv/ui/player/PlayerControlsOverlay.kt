package com.rcx.tv.ui.player

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import com.rcx.tv.R
import com.rcx.tv.data.Channel
import com.rcx.tv.data.EpgProgram
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.RcxIcons
import com.rcx.tv.ui.components.ChannelPlate
import com.rcx.tv.ui.components.JText
import com.rcx.tv.ui.components.LocalNow
import com.rcx.tv.ui.components.NowNext
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.RcxClock
import com.rcx.tv.ui.components.formatTime
import com.rcx.tv.ui.components.minutesLeft
import com.rcx.tv.ui.components.progress

/**
 * Counts how often the Controls overlay showed its one-line key hint: it is shown the first
 * [MAX] times only. Plain SharedPreferences, kept inside the player package.
 */
internal object PlayerHintPrefs {
    private const val FILE = "rcx_player_ui"
    private const val KEY = "controls_hint_shown_v2" // v2: the hint text describes the tab-strip key model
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
 * The Controls overlay (OK on the picture), Apple TV style: no panel, only the bottom gradient scrim
 * (drawn by TvOverlays) with the programme title, one secondary line (logo, "number name · times",
 * LIVE / behind-live chip, real quality badge) and ONE bar with times at both ends.
 *
 * Keys (see TvPlayerScreen): focus starts on the bar. OK = play / pause. Left / Right scrub when the
 * stream is seekable, else Left = channel list and Right = options. Down closes. Up shows the tab strip
 * at the top: Info · Channels · (Guide) · Audio · Picture · More. Left / Right walk the tabs, OK / Down
 * opens the tab's compact panel under the strip. Back: panel -> tab strip -> bar -> close.
 *
 * Playback position is only read by leaf composables (the bar, the edge times), never by this one.
 */
@Composable
internal fun TvControls(ui: PlayerUi, d: OverlayData) {
    val context = LocalContext.current
    val act by rememberUpdatedState(d.actions)
    val ts = d.timeshift
    val ch = d.playing

    // The key hint: first three openings only.
    val showHint = rememberSaveable { PlayerHintPrefs.consume(context) }

    val barFr = remember { FocusRequester() }
    val tabFr = remember { ControlTab.entries.associateWith { FocusRequester() } }
    val token = ui.controlsFocusToken
    LaunchedEffect(token) {
        withFrameNanos { }
        runCatching {
            when (ui.controlsFocusTarget) {
                ControlFocus.Tabs -> tabFr.getValue(ui.tab).requestFocus()
                else -> barFr.requestFocus()
            }
        }.onFailure { runCatching { barFr.requestFocus() } }
    }
    // The bar swaps between the seek bar and the programme bar when the stream becomes (un)seekable:
    // focus would be lost with the old one.
    val seekable = ts.seekable
    LaunchedEffect(seekable) {
        withFrameNanos { }
        if (ui.overlay == PlayerOverlay.Controls && ui.focusedControl == ControlFocus.None) runCatching { barFr.requestFocus() }
    }
    val bump = remember(ui) { { ui.bannerToken++; Unit } }

    // "Start over": the show on now, from its start (Jio catch-up). Live only, when Jio can.
    val replay = LocalReplay.current
    val nn = if (ch != null) rememberNowNext(d.epg, ch.id, always = true) else null
    val startOver = nn?.now?.takeIf {
        ch != null && replay == null && com.rcx.tv.data.Catchup.startOver(ch, it, com.rcx.tv.data.JioClock.nowMs()) != null
    }
    val cur = nn?.now

    Box(Modifier.fillMaxSize()) {
        // Top corners: Back for mouse users, the clock. Kept quiet: no plates.
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 48.dp, vertical = 27.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (ui.pointerChrome) {
                OverVideoButton(stringResource(R.string.common_back), { act.leave() }, icon = RcxIcons.Back)
            }
            Spacer(Modifier.weight(1f))
            RcxClock(LocalNow.current, size = 20.sp)
        }

        // Top centre: the tab strip, then the compact panel of the tab that was opened.
        TabsAndPanel(ui, d, nn, startOver, tabFr, Modifier.align(Alignment.TopCenter).padding(top = 30.dp))

        // Bottom: title, secondary line, bar, hint. All on the scrim.
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .padding(start = 64.dp, end = 64.dp, bottom = 40.dp),
        ) {
            if (ch != null) TitleBlock(ch, nn, ts, ui)
            Spacer(Modifier.height(18.dp))
            ControlsBar(ui, d, cur, barFr, bump)
            if (showHint) {
                JText(
                    stringResource(if (seekable) R.string.player_controls_hint else R.string.player_controls_hint_plain),
                    14.sp, color = Rcx.colors.t3, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        }
    }
}

/**
 * Programme title (large, one line) over the secondary line: small channel logo, "number name · times",
 * the LIVE / behind-live chip and the real quality badge. Used by the Controls and the tune banner.
 */
@Composable
internal fun TitleBlock(ch: Channel, nn: NowNext?, ts: Timeshift, ui: PlayerUi, modifier: Modifier = Modifier) {
    val c = Rcx.colors
    val cur = nn?.now
    val replaying = isReplaying(cur)
    val num = shownNumber(ch)
    val numName = if (num > 0) "$num  ${ch.name}" else ch.name
    val second = when {
        cur == null -> listOf(if (num > 0) "$num" else "", channelSubtitle(ch))
        replaying -> listOf(numName, replayStatus(cur))
        else -> listOf(numName, "${formatTime(cur.startMs)} – ${formatTime(cur.stopMs)}")
    }.filter { it.isNotBlank() }.joinToString(" · ")
    Column(modifier) {
        JText(cur?.title ?: ch.name, 34.sp, color = c.tx, weight = FontWeight.Bold)
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelPlate(ch.logoUrl, 42.dp, 28.dp)
            Spacer(Modifier.width(12.dp))
            JText(second, 18.sp, color = c.t2, modifier = Modifier.weight(1f, fill = false))
            LiveStatus(ts, 16.sp, Modifier.padding(start = 14.dp))
            QualityBadge(ui.videoHeight, ui.videoFps, ui.videoBitrate, 15.sp, Modifier.padding(start = 14.dp))
        }
    }
}

// ───────────────────────── The one bar ─────────────────────────

/**
 * [state icon / buffering ring] [left time] [bar] [right time]. The bar is the seek / timeshift bar when
 * the stream is seekable, else the programme progress; either way it holds focus (OK = play / pause).
 */
@Composable
private fun ControlsBar(ui: PlayerUi, d: OverlayData, cur: EpgProgram?, barFr: FocusRequester, bump: () -> Unit) {
    val c = Rcx.colors
    val ts = d.timeshift
    val act by rememberUpdatedState(d.actions)
    val replaying = isReplaying(cur)
    val onBarFocus = remember(ui) { { f: Boolean ->
        if (f) ui.focusedControl = ControlFocus.Bar
        else if (ui.focusedControl == ControlFocus.Bar) ui.focusedControl = ControlFocus.None
    } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // Play state: the action glyph while paused, a ring while buffering (the centre indicator steps aside).
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (d.buffering) {
                CircularProgressIndicator(color = c.acc, strokeWidth = 3.dp, modifier = Modifier.size(24.dp))
            } else if (d.model.paused) {
                Icon(RcxIcons.Play, contentDescription = stringResource(R.string.player_play), tint = c.tx, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.width(92.dp), contentAlignment = Alignment.CenterStart) { EdgeTime(ts, cur, replaying, end = false) }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.weight(1f)) {
            if (ts.seekable) {
                LiveSeekBar(
                    ts, onCommit = { act.seekTo(it) }, onInteract = bump,
                    focus = barFr, onFocus = onBarFocus,
                    programStartMs = cur?.takeIf { !ts.vod && !ts.replay }?.startMs ?: 0L,
                )
            } else {
                ProgramBar(cur, replaying, barFr, onBarFocus)
            }
        }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.width(110.dp), contentAlignment = Alignment.CenterEnd) { EdgeTime(ts, cur, replaying, end = true) }
    }
}

/** Left / right end label of the bar: elapsed and remaining, or window start and LIVE. A leaf. */
@Composable
private fun EdgeTime(ts: Timeshift, cur: EpgProgram?, replaying: Boolean, end: Boolean) {
    val c = Rcx.colors
    if (ts.seekable) {
        if (!ts.vod && !ts.replay) {
            // Live timeshift window: its start (minutes behind live) on the left, the live edge on the right.
            if (end) {
                val atLive by remember(ts) { derivedStateOf { ts.atLive } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(if (atLive) c.live else c.t3, CircleShape))
                    Spacer(Modifier.width(7.dp))
                    JText(
                        stringResource(R.string.common_live).uppercase(), 16.sp,
                        color = if (atLive) c.tx else c.t2, weight = FontWeight.SemiBold,
                    )
                }
            } else {
                val t by remember(ts) { derivedStateOf { formatBehind((ts.spanMs / 60_000L) * 60_000L) } }
                JText(t, 16.sp, color = c.t2, weight = FontWeight.SemiBold)
            }
        } else {
            // A recorded file or a replay: elapsed on the left, remaining on the right.
            val t by remember(ts, end) {
                derivedStateOf { if (end) formatBehind(ts.spanMs - ts.positionMs) else formatClock(ts.positionMs) }
            }
            JText(t, 16.sp, color = c.tx, weight = FontWeight.SemiBold)
        }
    } else if (cur != null && !replaying) {
        if (end) {
            val left = cur.minutesLeft(LocalNow.current)
            JText(pluralStringResource(R.plurals.player_min_left, left, left), 16.sp, color = c.t2, weight = FontWeight.SemiBold)
        } else {
            JText(formatTime(cur.startMs), 16.sp, color = c.t2, weight = FontWeight.SemiBold)
        }
    }
}

/**
 * The bar when the stream can't be sought: the programme's progress. Focusable like the seek bar so OK
 * (play / pause) and the arrow keys work the same way from it. Reads the minute clock only.
 */
@Composable
private fun ProgramBar(cur: EpgProgram?, replaying: Boolean, focus: FocusRequester, onFocus: (Boolean) -> Unit) {
    val c = Rcx.colors
    val now = LocalNow.current
    val frac = if (cur != null && !replaying) cur.progress(now).coerceIn(0f, 1f) else 0f
    var focused by remember { mutableStateOf(false) }
    val accent = c.acc
    val ring = c.inv
    val desc = stringResource(R.string.player_progress_bar_description)
    Box(
        Modifier
            .fillMaxWidth().height(32.dp)
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .focusable()
            .semantics { contentDescription = desc; role = Role.Button }
            .drawBehind {
                val w = size.width
                val cy = size.height / 2f
                val th = (if (focused) 6.dp else 4.dp).toPx()
                val r = CornerRadius(th / 2f, th / 2f)
                drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(0f, cy - th / 2f), Size(w, th), r)
                if (frac > 0f) drawRoundRect(accent, Offset(0f, cy - th / 2f), Size(w * frac, th), r)
                if (focused) {
                    val tr = 10.dp.toPx()
                    val x = (w * frac).coerceIn(tr, w - tr)
                    drawCircle(ring, tr + 3.dp.toPx(), Offset(x, cy))
                    drawCircle(accent, tr, Offset(x, cy))
                }
            },
    )
}

// ───────────────────────── Tab strip + compact panel ─────────────────────────

@Composable
private fun TabsAndPanel(
    ui: PlayerUi, d: OverlayData, nn: NowNext?, startOver: EpgProgram?,
    tabFr: Map<ControlTab, FocusRequester>, modifier: Modifier,
) {
    val act by rememberUpdatedState(d.actions)
    val page = ui.panelPage
    // Keep the last page while the panel fades out.
    var shown by remember { mutableStateOf(OptionsPage.Info) }
    if (page != null) shown = page
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedVisibility(visible = ui.tabsOpen, enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                ControlTab.entries.forEach { t ->
                    if (t == ControlTab.Guide && !d.guideEnabled) return@forEach
                    TabItem(ui, t, tabFr.getValue(t)) { ui.activateTab(t, act) }
                }
            }
        }
        AnimatedVisibility(
            visible = ui.tabsOpen && page != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(120)),
        ) {
            Box(
                Modifier.padding(top = 14.dp).width(600.dp)
                    .playerPanel(RoundedCornerShape(24.dp))
                    .onFocusChanged {
                        if (it.hasFocus) ui.focusedControl = ControlFocus.Panel
                        else if (ui.focusedControl == ControlFocus.Panel) ui.focusedControl = ControlFocus.None
                    }
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            ) {
                if (shown == OptionsPage.Info) {
                    InfoPanel(d, nn, startOver, onStartOver = {
                        act.watchFromStart(it)
                        ui.overlay = PlayerOverlay.None
                        ui.showBanner()
                    }, Modifier.heightIn(max = 420.dp))
                } else {
                    ControlsSheet(
                        page = shown, model = d.model, actions = act, guideEnabled = d.guideEnabled,
                        onPage = { ui.panelPage = it }, modifier = Modifier.heightIn(max = 420.dp),
                    )
                }
            }
        }
    }
}

/** One tab: small text, the app's inverted pill on focus, an underline while its panel is open. */
@Composable
private fun TabItem(ui: PlayerUi, t: ControlTab, fr: FocusRequester, onClick: () -> Unit) {
    val c = Rcx.colors
    val label = stringResource(when (t) {
        ControlTab.Info -> R.string.player_tab_info
        ControlTab.Channels -> R.string.player_channels
        ControlTab.Guide -> R.string.player_ctl_guide
        ControlTab.Audio -> R.string.player_ctl_audio
        ControlTab.Picture -> R.string.player_ctl_picture
        ControlTab.More -> R.string.player_more
    })
    val active = ui.tab == t && ui.panelPage != null
    RcxClickable(
        onClick = onClick,
        modifier = Modifier.focusRequester(fr).onFocusChanged {
            if (it.isFocused) {
                ui.focusedControl = ControlFocus.Tabs
                ui.tab = t
                // Moving to another tab closes the panel of the previous one.
                if (ui.panelPage != null && ui.panelPage != t.page) ui.panelPage = null
            } else if (ui.focusedControl == ControlFocus.Tabs && ui.tab == t) {
                ui.focusedControl = ControlFocus.None
            }
        },
        shape = CircleShape,
    ) { focused ->
        Column(Modifier.padding(horizontal = 16.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            JText(
                label, 18.sp,
                color = if (focused) c.invTx else if (active) c.tx else c.t2,
                weight = if (focused || active) FontWeight.SemiBold else FontWeight.Normal,
            )
            Box(
                Modifier.padding(top = 2.dp).width(18.dp).height(2.dp)
                    .drawBehind { if (active && !focused) drawRect(c.acc) },
            )
        }
    }
}

/** Zap feedback: the same channel header as the tune loader, small, top-left. */
@Composable
internal fun ZapCard(ch: Channel?, epg: EpgSource, modifier: Modifier = Modifier) {
    if (ch == null) return
    val nn = rememberNowNext(epg, ch.id, always = true)
    ChannelHeader(
        ch, nn,
        modifier.playerPanel(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
    )
}
