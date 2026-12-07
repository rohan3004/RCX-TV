package com.rcx.tv.ui.guide

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.rcx.tv.R
import com.rcx.tv.data.Catchup
import com.rcx.tv.data.CatchupRequest
import com.rcx.tv.data.Channel
import com.rcx.tv.data.EpgProgram
import com.rcx.tv.data.SettingsManager
import com.rcx.tv.theme.Rcx
import com.rcx.tv.ui.components.ChannelPlate
import com.rcx.tv.ui.components.JText
import com.rcx.tv.ui.components.KeyHint
import com.rcx.tv.ui.components.RcxButton
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.formatDay
import com.rcx.tv.ui.components.formatTime
import com.rcx.tv.ui.components.numberStyle
import com.rcx.tv.ui.components.rememberMinuteClock
import com.rcx.tv.ui.components.textStyle
import com.rcx.tv.ui.main.MainViewModel
import com.rcx.tv.ui.main.rememberLanguageSummary
import com.rcx.tv.ui.player.shownNumber
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.Calendar

private const val MIN = 60_000L
private const val UPCOMING_COUNT = 5

/** Guide-only pseudo category: channels with Jio catch-up. */
private const val GROUP_REPLAY = "__REPLAY__"

private data class DetailsRequest(val row: Int, val prog: EpgProgram?)

/**
 * TV Guide: two panes. LEFT = categories (All, Replay, Favourites, channel categories). RIGHT = the
 * category's channels with what is on now and next, plus a details area for the focused channel.
 *
 * Keys: Right (categories) enters the channel list; Left (channel list) returns to the categories;
 * Left at the categories is NOT handled here so it reaches the app's left rail. OK plays the channel,
 * hold OK / Menu opens the full programme dialog (watch from start = catch-up). Back: channel list ->
 * categories, categories -> propagates.
 *
 * @param onPlay called with the channel's index (see [com.rcx.tv.ui.main.playIndex]) and the category
 *   (null for all channels) so the player zaps inside the same list.
 */
@Composable
fun GuideScreen(
    viewModel: MainViewModel,
    onPlay: (displayIndex: Int, group: String?) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    /** Replay a past (or the airing) programme from its start: Jio catch-up. */
    onReplay: (displayIndex: Int, group: String?, request: CatchupRequest) -> Unit = { _, _, _ -> },
) {
    val context = LocalContext.current
    val settings = remember { SettingsManager(context) }
    val scope = rememberCoroutineScope()
    val c = Rcx.colors

    val epgMode by settings.epgModeFlow.collectAsState(initial = null)
    // Already language-filtered (see MainViewModel / ChannelLanguage.filterHidden).
    val allChannels by viewModel.displayChannels.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val favoriteOrder by viewModel.favoriteOrder.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val epgData by viewModel.epgData.collectAsState()
    val now = rememberMinuteClock()
    val languageSummary = rememberLanguageSummary(viewModel)

    LaunchedEffect(Unit) { viewModel.fetchChannels() }

    // ── Categories ──
    var category by rememberSaveable { mutableStateOf(MainViewModel.GROUP_ALL) }
    val catPrefs by viewModel.categoryPrefs.collectAsState()
    val categories = remember(groups, favoriteOrder.isEmpty(), catPrefs) {
        buildList {
            add(MainViewModel.GROUP_ALL)
            // Only the channels Jio lets you replay (about 6 in 10), so they're easy to find.
            add(GROUP_REPLAY)
            if (favoriteOrder.isNotEmpty()) add(MainViewModel.GROUP_FAVORITES)
            // The guide is Jio's: own-playlist categories have nothing to show here.
            addAll(groups.filterNot { com.rcx.tv.data.CustomPlaylist.isPlaylistGroup(it) })
        }.let { catPrefs.arrange(it, MainViewModel.GROUP_ALL) }
    }
    LaunchedEffect(categories) { if (category !in categories) category = MainViewModel.GROUP_ALL }
    val channels = remember(category, allChannels, favoriteOrder) {
        if (category == GROUP_REPLAY) viewModel.getChannelsByGroup(MainViewModel.GROUP_ALL).filter { it.isCatchup }.distinctBy { it.id }
        else viewModel.getChannelsByGroup(category).filter { it.source.isEmpty() }.distinctBy { it.id }
    }
    val playGroup = category.takeIf { it != MainViewModel.GROUP_ALL && it != GROUP_REPLAY }
    val indexOf = { id: String -> com.rcx.tv.ui.main.playIndex(id, playGroup, channels, allChannels) }
    // "Replay earlier shows" from a channel's options: open on that channel.
    val focusChannelId by viewModel.guideFocusChannel.collectAsState()

    // In Favourites the numbers are positions 1, 2, 3, as on Home and in the player.
    val favNumbers = remember(category, channels) {
        if (category == MainViewModel.GROUP_FAVORITES) com.rcx.tv.ui.player.positions(channels) else emptyMap()
    }

    var focusedId by remember { mutableStateOf<String?>(null) }
    val focusedChannel = channels.firstOrNull { it.id == focusedId } ?: channels.firstOrNull()
    var details by remember { mutableStateOf<DetailsRequest?>(null) }
    var listFocused by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val catState = rememberLazyListState()
    val listFocus = remember { FocusRequester() }
    val catFocus = remember { FocusRequester() } // on the selected category row

    // Back from the channel list returns to the categories; from the categories it propagates.
    BackHandler(enabled = listFocused && details == null) { runCatching { catFocus.requestFocus() } }

    // Fetch the native guide only for rows on screen (the view model caps parallel requests).
    LaunchedEffect(listState, channels, epgMode) {
        if (epgMode != true) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.key } }
            .distinctUntilChanged()
            .collectLatest { keys ->
                kotlinx.coroutines.delay(120)
                keys.forEach { (it as? String)?.let(viewModel::fetchNativeEpgIfMissing) }
            }
    }
    // The focused channel's guide is fetched at once so the details pane fills in.
    LaunchedEffect(focusedChannel?.id, epgMode) {
        val id = focusedChannel?.id ?: return@LaunchedEffect
        if (epgMode == true) { kotlinx.coroutines.delay(150); viewModel.fetchNativeEpgIfMissing(id) }
    }

    // Open on the first category row once the guide is on.
    var startedFocus by remember { mutableStateOf(false) }
    LaunchedEffect(epgMode, categories) {
        if (epgMode == true && !startedFocus && categories.isNotEmpty()) {
            startedFocus = true
            val sel = categories.indexOf(category).coerceAtLeast(0)
            catState.scrollToItem(sel)
            kotlinx.coroutines.yield()
            runCatching { catFocus.requestFocus() }
        }
    }

    // "Replay earlier shows": all channels, that channel focused, its latest finished show open.
    LaunchedEffect(focusChannelId, channels) {
        val id = focusChannelId ?: return@LaunchedEffect
        if (allChannels.isEmpty()) return@LaunchedEffect
        if (channels.none { it.id == id } && category != MainViewModel.GROUP_ALL) {
            category = MainViewModel.GROUP_ALL
            return@LaunchedEffect // runs again with the full list
        }
        val row = channels.indexOfFirst { it.id == id }
        viewModel.consumeGuideFocus()
        if (row < 0) return@LaunchedEffect
        focusedId = id
        listState.scrollToItem(row)
        val t = System.currentTimeMillis()
        details = DetailsRequest(row, epgData[id].orEmpty().lastOrNull { it.stopMs <= t })
    }

    androidx.compose.runtime.CompositionLocalProvider(com.rcx.tv.ui.player.LocalFavNumbers provides favNumbers) {
    Column(
        modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(horizontal = 48.dp, vertical = 27.dp),
    ) {
        // ── Header ──
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                JText(stringResource(R.string.tv_guide_title), Rcx.type.title2.fontSize, weight = FontWeight.Bold)
                JText(
                    stringResource(R.string.guide_header_line, dayLabel(now, now), categoryLabel(category)),
                    Rcx.type.caption.fontSize, color = c.t2,
                )
            }
            // Active channel-language filter ("Hindi, English +1"); nothing when every language is shown.
            if (languageSummary != null) JText(languageSummary, Rcx.type.caption.fontSize, color = c.acc, modifier = Modifier.padding(top = 6.dp))
        }

        if (epgMode == null) return@Column // setting still loading; draw nothing rather than flash
        if (epgMode == false) {
            GuideOff(
                onTurnOn = { scope.launch { settings.setEpgMode(true) } },
                onOpenSettings = onOpenSettings,
            )
            return@Column
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // ── LEFT: categories. Left is not intercepted here, so it reaches the app's left rail. ──
            LazyColumn(
                state = catState,
                modifier = Modifier
                    .width(190.dp)
                    .fillMaxHeight()
                    .focusGroup()
                    .onPreviewKeyEvent { e ->
                        if (e.key == Key.DirectionRight) {
                            if (e.type == KeyEventType.KeyDown && channels.isNotEmpty()) runCatching { listFocus.requestFocus() }
                            // Swallow Right either way: the focus search would otherwise wander off to the side.
                            true
                        } else false
                    },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(categories, key = { _, k -> k }) { _, key ->
                    val selected = key == category
                    RcxClickable(
                        onClick = { runCatching { listFocus.requestFocus() } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .then(if (selected) Modifier.focusRequester(catFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused && key != category) category = key },
                        container = if (selected) c.s1 else androidx.compose.ui.graphics.Color.Transparent,
                    ) { focused ->
                        Text(
                            categoryLabel(key),
                            style = textStyle(Rcx.type.callout.fontSize, if (selected) FontWeight.Bold else FontWeight.Medium),
                            color = if (focused) c.invTx else if (selected) c.acc else c.t2,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            // ── RIGHT: channel list + details ──
            if (channels.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    JText(
                        when {
                            isLoading -> stringResource(R.string.guide_loading_channels)
                            allChannels.isEmpty() -> stringResource(R.string.home_no_channels_found)
                            else -> stringResource(R.string.guide_no_channels_in_category)
                        },
                        Rcx.type.body.fontSize, color = c.t2,
                    )
                }
            } else {
                Column(Modifier.weight(1.15f).fillMaxHeight()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .focusRequester(listFocus)
                            .focusRestorer()
                            .focusGroup()
                            .onFocusChanged { listFocused = it.hasFocus }
                            .onPreviewKeyEvent { e ->
                                when (e.key) {
                                    Key.DirectionLeft -> { // channel list -> categories
                                        if (e.type == KeyEventType.KeyDown) runCatching { catFocus.requestFocus() }
                                        true
                                    }
                                    Key.Menu -> {
                                        if (e.type == KeyEventType.KeyDown) {
                                            val row = channels.indexOfFirst { it.id == focusedChannel?.id }
                                            if (row >= 0) details = DetailsRequest(row, currentProgram(epgData[channels[row].id], now))
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(channels, key = { _, ch -> ch.id }, contentType = { _, _ -> "guide-row" }) { row, ch ->
                            val nn = nowNext(epgData[ch.id], now)
                            ChannelRow(
                                channel = ch, nn = nn, now = now,
                                onClick = { indexOf(ch.id)?.let { onPlay(it, playGroup) } },
                                onLongClick = { details = DetailsRequest(row, nn.first) },
                                onFocused = { focusedId = ch.id },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    KeyHint(listOf(
                        stringResource(R.string.settings_hint_ok_key) to stringResource(R.string.guide_watch),
                        stringResource(R.string.guide_hint_hold_ok) to stringResource(R.string.guide_details),
                    ))
                }
                DetailsPane(
                    channel = focusedChannel,
                    programs = focusedChannel?.let { epgData[it.id] },
                    now = now,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }

    details?.let { req ->
        val ch = channels.getOrNull(req.row)
        if (ch == null) { details = null; return@let }
        val back = {
            details = null
            runCatching { listFocus.requestFocus() }
            Unit
        }
        GuideDetails(
            channel = ch,
            prog = req.prog,
            now = now,
            onWatch = {
                details = null
                indexOf(ch.id)?.let { onPlay(it, playGroup) }
            },
            // On now: from its start up to a minute ago (Jio has no recording of the future yet).
            onWatchFromStart = req.prog?.let { p ->
                val t = com.rcx.tv.data.JioClock.nowMs()
                if (t < p.stopMs) Catchup.startOver(ch, p, t) else Catchup.request(ch, p, now)
            }?.let { cu ->
                {
                    details = null
                    indexOf(ch.id)?.let { onReplay(it, playGroup, cu) }
                }
            },
            onClose = { back() },
        )
    }
    }
}

/** Programme on air at [now] (null: gap / no guide data). */
private fun currentProgram(programs: List<EpgProgram>?, now: Long): EpgProgram? =
    programs?.firstOrNull { it.startMs <= now && now < it.stopMs }

/** (on now, next) for one channel. */
private fun nowNext(programs: List<EpgProgram>?, now: Long): Pair<EpgProgram?, EpgProgram?> {
    if (programs.isNullOrEmpty()) return null to null
    val cur = currentProgram(programs, now)
    val next = programs.filter { it.startMs >= (cur?.stopMs ?: (now + 1)) }.minByOrNull { it.startMs }
    return cur to next
}

@Composable
private fun dayLabel(t: Long, now: Long): String {
    fun dayNo(ms: Long) = Calendar.getInstance().run { timeInMillis = ms; get(Calendar.YEAR) * 400 + get(Calendar.DAY_OF_YEAR) }
    return when (dayNo(t) - dayNo(now)) {
        0 -> stringResource(R.string.time_today)
        1 -> stringResource(R.string.time_tomorrow)
        -1 -> stringResource(R.string.time_yesterday)
        else -> formatDay(t)
    }
}

@Composable
private fun categoryLabel(group: String): String = when (group) {
    GROUP_REPLAY -> stringResource(R.string.guide_cat_replay)
    else -> com.rcx.tv.ui.main.groupLabel(group)
}

// ───────────────────────── Pieces ─────────────────────────

@Composable
private fun GuideOff(onTurnOn: () -> Unit, onOpenSettings: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 560.dp)) {
            Text(
                stringResource(R.string.guide_off_message),
                style = textStyle(Rcx.type.headline.fontSize, FontWeight.SemiBold),
                color = Rcx.colors.tx,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RcxButton(stringResource(R.string.guide_turn_on), onTurnOn, Modifier.focusRequester(first), primary = true, fontSize = Rcx.type.callout.fontSize)
                RcxButton(stringResource(R.string.guide_open_settings), onOpenSettings, fontSize = Rcx.type.callout.fontSize)
            }
        }
    }
}

/** One channel: number, logo, name, what is on now (with progress) and what is next. */
@Composable
private fun ChannelRow(
    channel: Channel,
    nn: Pair<EpgProgram?, EpgProgram?>,
    now: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocused: () -> Unit,
) {
    val c = Rcx.colors
    val (cur, next) = nn
    RcxClickable(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .onFocusChanged { if (it.isFocused) onFocused() },
        container = c.s1.copy(alpha = 0.35f),
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                shownNumber(channel).let { if (it > 0) it.toString() else "" },
                modifier = Modifier.widthIn(min = 40.dp),
                style = numberStyle(Rcx.type.callout.fontSize), softWrap = false,
                color = if (focused) c.invTx else c.t2, textAlign = TextAlign.End, maxLines = 1,
            )
            ChannelPlate(channel.logoUrl, 56.dp, 32.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    channel.name, style = textStyle(Rcx.type.callout.fontSize, FontWeight.SemiBold),
                    color = if (focused) c.invTx else c.tx, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    cur?.title ?: stringResource(R.string.guide_no_guide_for_channel),
                    style = textStyle(Rcx.type.caption.fontSize), color = if (focused) c.invTx else c.t2,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (cur != null) ProgressBar(cur, now, Modifier.padding(vertical = 2.dp))
                if (next != null) Text(
                    stringResource(R.string.guide_next_line, formatTime(next.startMs), next.title),
                    style = textStyle(Rcx.type.caption.fontSize), color = if (focused) c.invTx else c.t3,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ProgressBar(p: EpgProgram, now: Long, modifier: Modifier = Modifier) {
    val c = Rcx.colors
    val frac = ((now - p.startMs).toFloat() / (p.stopMs - p.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
    Box(modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(c.line)) {
        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(c.acc))
    }
}

/** Details of the focused channel: current programme (title, time range, date, progress, description) and what follows. */
@Composable
private fun DetailsPane(channel: Channel?, programs: List<EpgProgram>?, now: Long, modifier: Modifier = Modifier) {
    val c = Rcx.colors
    val cur = currentProgram(programs, now)
    val upcoming = remember(programs, now, cur) {
        programs.orEmpty().filter { it.startMs >= (cur?.stopMs ?: (now + 1)) }.sortedBy { it.startMs }.take(UPCOMING_COUNT)
    }
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(c.s1.copy(alpha = 0.6f)).padding(18.dp).verticalScroll(rememberScrollState()),
    ) {
        if (channel == null) return@Column
        Text(
            cur?.title ?: channel.name, style = textStyle(Rcx.type.headline.fontSize, FontWeight.Bold), color = c.tx,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (cur != null) {
            // Time range, with its date on the line below.
            Text("${formatTime(cur.startMs)} – ${formatTime(cur.stopMs)}", style = textStyle(Rcx.type.callout.fontSize, FontWeight.SemiBold), color = c.t2)
            val lbl = dayLabel(cur.startMs, now)
            val date = formatDay(cur.startMs)
            Text(if (lbl == date) date else "$lbl · $date", style = textStyle(Rcx.type.caption.fontSize), color = c.t3)
            ProgressBar(cur, now, Modifier.padding(vertical = 8.dp))
            if (cur.description.isNotBlank()) Text(
                cur.description, style = textStyle(Rcx.type.caption.fontSize), color = c.t2, maxLines = 6, overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(stringResource(R.string.guide_no_programme_info), style = textStyle(Rcx.type.caption.fontSize), color = c.t2)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            (shownNumber(channel).let { if (it > 0) "$it " else "" }) + channel.name,
            style = textStyle(Rcx.type.caption.fontSize), color = c.t3, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (upcoming.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.guide_coming_up), style = textStyle(Rcx.type.caption.fontSize, FontWeight.Bold), color = c.acc)
            upcoming.forEach { p ->
                val today = dayLabel(p.startMs, now) == stringResource(R.string.time_today)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (today) formatTime(p.startMs) else "${formatDay(p.startMs)} ${formatTime(p.startMs)}",
                        style = numberStyle(Rcx.type.caption.fontSize), color = c.t2, maxLines = 1, softWrap = false,
                    )
                    Text(p.title, style = textStyle(Rcx.type.caption.fontSize), color = c.tx, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun GuideDetails(
    channel: Channel,
    prog: EpgProgram?,
    now: Long,
    onWatch: () -> Unit,
    /** Non-null when Jio can replay [prog] from its start (catch-up). */
    onWatchFromStart: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val c = Rcx.colors
    val watchFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { watchFocus.requestFocus() } }
    // Opened by holding OK: the release of that same press must not "click" Watch. Swallow OK events
    // until a fresh OK press starts inside the dialog.
    var armed by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { e ->
                    if (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter) {
                        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) armed = true
                        !armed
                    } else false
                }
                .background(c.bg.copy(alpha = 0.8f))
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .width(600.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.s1)
                    .padding(24.dp),
            ) {
                Text(
                    prog?.title ?: channel.name,
                    style = textStyle(Rcx.type.title3.fontSize, FontWeight.Bold), color = c.tx, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                val chLine = shownNumber(channel).let { if (it > 0) "$it " else "" } + channel.name
                JText(chLine, Rcx.type.callout.fontSize, color = c.t2)
                if (prog != null) {
                    val state = when {
                        prog.stopMs <= now && onWatchFromStart == null -> stringResource(R.string.guide_not_replayable)
                        prog.stopMs <= now -> stringResource(R.string.guide_already_shown)
                        prog.startMs <= now -> stringResource(R.string.guide_on_now)
                        else -> stringResource(R.string.time_starts_at, formatTime(prog.startMs))
                    }
                    JText(
                        stringResource(R.string.guide_detail_line, dayLabel(prog.startMs, now), formatTime(prog.startMs), formatTime(prog.stopMs), state),
                        Rcx.type.callout.fontSize, color = c.t2,
                    )
                    if (prog.description.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                            Text(prog.description, style = textStyle(Rcx.type.callout.fontSize), color = c.t2)
                        }
                    }
                } else {
                    JText(stringResource(R.string.guide_no_programme_info), Rcx.type.callout.fontSize, color = c.t2)
                }
                Spacer(Modifier.height(22.dp))
                val onNow = prog != null && prog.startMs <= now && now < prog.stopMs
                val past = prog != null && prog.stopMs <= now
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val live = if (onNow || prog == null) stringResource(R.string.guide_watch) else stringResource(R.string.guide_watch_live)
                    if (past && onWatchFromStart != null) {
                        // A finished show: replaying it is the point of opening it.
                        RcxButton(stringResource(R.string.guide_watch_from_start), onWatchFromStart, Modifier.focusRequester(watchFocus), primary = true, fontSize = Rcx.type.callout.fontSize)
                        RcxButton(live, onWatch, fontSize = Rcx.type.callout.fontSize)
                    } else {
                        RcxButton(live, onWatch, Modifier.focusRequester(watchFocus), primary = true, fontSize = Rcx.type.callout.fontSize)
                        // The show on now, from its beginning (when Jio offers catch-up for it).
                        if (onWatchFromStart != null) RcxButton(stringResource(R.string.guide_watch_from_start), onWatchFromStart, fontSize = Rcx.type.callout.fontSize)
                    }
                    RcxButton(stringResource(R.string.guide_close), onClose, fontSize = Rcx.type.callout.fontSize)
                }
            }
        }
    }
}
