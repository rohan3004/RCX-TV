package com.rcx.tv.ui.guide

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.withFrameNanos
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
import com.rcx.tv.ui.components.PageHeader
import com.rcx.tv.ui.components.RcxButton
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.RcxProgress
import com.rcx.tv.ui.components.formatTime
import com.rcx.tv.ui.components.numberStyle
import com.rcx.tv.ui.components.progress
import com.rcx.tv.ui.components.rememberMinuteClock
import com.rcx.tv.ui.components.textStyle
import com.rcx.tv.ui.main.LanguagesChip
import com.rcx.tv.ui.main.LocalPrimaryFocus
import com.rcx.tv.ui.main.MainViewModel
import com.rcx.tv.ui.main.rcxLeftEdgeToRail
import com.rcx.tv.ui.main.rcxPrimaryFocus
import com.rcx.tv.ui.main.rememberLanguageSummary
import com.rcx.tv.ui.player.shownNumber
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private const val MIN_MS = 60_000L
private const val HOUR_MS = 60 * MIN_MS

/** Grid scale: 30 minutes = 120 dp. */
private const val DP_PER_MIN = 4f
/** The grid spans [WINDOW_BACK_H] hours before the current hour to [WINDOW_FWD_H] hours after it. */
private const val WINDOW_BACK_H = 6
private const val WINDOW_FWD_H = 30

private val ROW_HEIGHT = 72.dp
private val CHANNEL_COL = 132.dp
private val HEADER_HEIGHT = 124.dp
private val RULER_HEIGHT = 28.dp
private val CELL_GAP = 6.dp

/** Guide-only pseudo category: channels with Jio catch-up. */
private const val GROUP_REPLAY = com.rcx.tv.ui.components.CATEGORY_REPLAY

/** What the info header and the dialog describe: a programme (null = channel without guide data) of a channel. */
private data class GuideFocus(val channel: Channel, val prog: EpgProgram?)

/**
 * The cell that takes focus when the grid is entered from the categories / the rail, or on "jump to now":
 * the programme on air on [channelId] ([startMs] null), or the one starting at [startMs].
 */
private data class EntryTarget(val channelId: String, val startMs: Long?)

/**
 * TV Guide. LEFT: categories (plain text, amber = selected). RIGHT: info header for the focused programme,
 * a single time ruler, and a channel x time grid (sticky channel column, all rows scroll together).
 *
 * Keys: Up/Down channels, Left/Right along time. Left at a row's earliest programme goes to the categories,
 * Left on the categories to the rail (`rcxLeftEdgeToRail`). OK: airing plays the channel, past with catch-up
 * replays from the start, otherwise a small details dialog. Back: grid -> categories -> rail (the shell).
 * Guide / Play key: jump to now.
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
    val density = LocalDensity.current

    val epgMode by settings.epgModeFlow.collectAsState(initial = null)
    val remoteMap by settings.remoteKeyMapFlow.collectAsState(initial = com.rcx.tv.data.RemoteKeys.Default)
    // Already language-filtered (see MainViewModel / ChannelLanguage.filterHidden).
    val allChannels by viewModel.displayChannels.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val favoriteOrder by viewModel.favoriteOrder.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val epgData by viewModel.epgData.collectAsState()
    val now = rememberMinuteClock()
    val lastRaw by remember { settings.lastChannelIdFlow.map { it ?: "" } }.collectAsState(initial = null)
    val lastId = lastRaw?.takeIf { it.isNotEmpty() }

    LaunchedEffect(Unit) { viewModel.fetchChannels() }
    var showLanguages by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showLanguages) { showLanguages = false }

    // ── Categories ──
    var category by rememberSaveable { mutableStateOf(MainViewModel.GROUP_ALL) }
    val catPrefs by viewModel.categoryPrefs.collectAsState()
    val rcxRes = androidx.compose.ui.platform.LocalResources.current
    // The same list as Live Channels (see buildCategoryItems), over the Jio channels the guide covers
    // (own-playlist categories have nothing to show here).
    val categoryItems = remember(groups, allChannels, favoriteOrder, catPrefs, rcxRes) {
        val jio = allChannels.filter { it.source.isEmpty() }.distinctBy { it.id }
        val favIds = favoriteOrder.toHashSet()
        com.rcx.tv.ui.components.buildCategoryItems(
            res = rcxRes,
            groups = groups.filterNot { com.rcx.tv.data.CustomPlaylist.isPlaylistGroup(it) },
            counts = allChannels.filter { it.source.isEmpty() }.groupingBy { it.group }.eachCount(),
            allCount = jio.size, favouriteCount = jio.count { it.id in favIds }, recentCount = 0,
            replayCount = jio.count { it.isCatchup }, prefs = catPrefs,
        )
    }
    val categories = remember(categoryItems) { categoryItems.map { it.key } }
    LaunchedEffect(categories) { if (category !in categories) category = MainViewModel.GROUP_ALL }
    val channels = remember(category, allChannels, favoriteOrder) {
        if (category == GROUP_REPLAY) viewModel.getChannelsByGroup(MainViewModel.GROUP_ALL).filter { it.isCatchup }.distinctBy { it.id }
        else viewModel.getChannelsByGroup(category).filter { it.source.isEmpty() }.distinctBy { it.id }
    }
    val playGroup = category.takeIf { it != MainViewModel.GROUP_ALL && it != GROUP_REPLAY }
    val indexOf = { id: String -> com.rcx.tv.ui.main.playIndex(id, playGroup, channels, allChannels) }
    // In Favourites the numbers are positions 1, 2, 3, as on Home and in the player.
    val favNumbers = remember(category, channels) {
        if (category == MainViewModel.GROUP_FAVORITES) com.rcx.tv.ui.player.positions(channels) else emptyMap()
    }

    // ── Time geometry ──
    // The window is fixed when the screen opens (not moved by the minute clock).
    val windowStart = remember {
        val t = System.currentTimeMillis()
        val off = java.util.TimeZone.getDefault().getOffset(t)
        Math.floorDiv(t + off, HOUR_MS) * HOUR_MS - off - WINDOW_BACK_H * HOUR_MS
    }
    val totalMin = (WINDOW_BACK_H + WINDOW_FWD_H) * 60
    val pxPerMin = with(density) { DP_PER_MIN.dp.toPx() }
    val totalPx = totalMin * pxPerMin
    var viewportPx by remember { mutableStateOf(0f) }
    fun nowScrollPx(): Float {
        // Half an hour before the current half hour, so the airing programme starts near the left edge.
        val t = System.currentTimeMillis()
        val half = t - Math.floorMod(t, 30 * MIN_MS) - 30 * MIN_MS
        return ((half - windowStart) / 60_000f * pxPerMin).coerceAtLeast(0f)
    }
    val scroll = remember { Animatable(nowScrollPx()) }
    fun maxScroll() = (totalPx - viewportPx).coerceAtLeast(0f)
    fun scrollTo(px: Float) { scope.launch { scroll.animateTo(px.coerceIn(0f, maxScroll()), tween(180)) } }
    /** Keeps the cell [leftPx]..[rightPx] (px from the window start) inside the viewport. */
    fun ensureVisible(leftPx: Float, rightPx: Float) {
        if (viewportPx <= 0f) return
        val pad = with(density) { 12.dp.toPx() }
        val s = scroll.targetValue
        val target = when {
            leftPx < s + pad -> leftPx - pad
            rightPx > s + viewportPx - pad -> minOf(rightPx - viewportPx + pad, leftPx - pad)
            else -> return
        }
        scrollTo(target)
    }
    // Cells and ruler ticks are composed only for this span (minutes from the window start): the viewport
    // plus an hour each side. Changes once per hour of scrolling, never per frame.
    val hourBucket by remember { derivedStateOf { floor(scroll.value / pxPerMin / 60f).toInt() } }
    val viewMin = (viewportPx / pxPerMin).toInt()
    val visFrom = (hourBucket * 60 - 60).coerceAtLeast(0)
    val visTo = (hourBucket * 60 + viewMin + 120).coerceAtMost(totalMin)

    // ── Focus ──
    val catFocus = remember { FocusRequester() }   // on the selected category
    val entryFocus = remember { FocusRequester() } // on the entry cell (see EntryTarget)
    val gridGroup = remember { FocusRequester() } // fallback for Right: first focusable cell on screen
    var entry by remember { mutableStateOf<EntryTarget?>(null) }
    val focusState = remember { mutableStateOf<GuideFocus?>(null) }
    var gridFocused by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<GuideFocus?>(null) }

    // Primary target: the airing programme of the last-played channel if it is in this list, else the selected category.
    val primaryChannelId = lastId?.takeIf { id ->
        epgMode == true && channels.any { it.id == id } &&
            epgData[id].orEmpty().any { it.startMs <= now && now < it.stopMs }
    }
    val effectiveEntry = entry ?: primaryChannelId?.let { EntryTarget(it, null) }
    val primaryHolder = LocalPrimaryFocus.current
    if (primaryChannelId != null) DisposableEffect(primaryHolder, entryFocus) {
        primaryHolder?.register(entryFocus)
        onDispose { primaryHolder?.unregister(entryFocus) }
    }

    fun requestEntry() {
        scope.launch {
            repeat(12) {
                withFrameNanos { }
                if (runCatching { entryFocus.requestFocus() }.getOrDefault(false)) return@launch
            }
        }
    }

    val listState = rememberLazyListState()
    // Open on the last-played channel's row (once, when both are known).
    var openedOnLast by remember { mutableStateOf(false) }
    LaunchedEffect(lastRaw, channels) {
        if (openedOnLast || lastRaw == null || channels.isEmpty()) return@LaunchedEffect
        openedOnLast = true
        val row = channels.indexOfFirst { it.id == lastId }
        if (row >= 0) {
            listState.scrollToItem(row)
            viewModel.fetchNativeEpgIfMissing(channels[row].id)
        }
    }
    var firstCategory by remember { mutableStateOf(true) }
    LaunchedEffect(category) {
        if (firstCategory) { firstCategory = false; return@LaunchedEffect }
        entry = null
        listState.scrollToItem(0)
    }

    // Fetch the native guide only for rows on screen (the view model caps parallel requests); catch-up channels
    // also get yesterday when the window reaches back past midnight.
    LaunchedEffect(listState, channels, epgMode) {
        if (epgMode != true) return@LaunchedEffect
        val dayOffset = Catchup.dayOffset(windowStart, System.currentTimeMillis())
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.key } }
            .distinctUntilChanged()
            .collectLatest { keys ->
                delay(120)
                keys.forEach { k ->
                    val id = k as? String ?: return@forEach
                    viewModel.fetchNativeEpgIfMissing(id)
                    if (dayOffset < 0 && channels.firstOrNull { it.id == id }?.isCatchup == true) viewModel.fetchPastEpgIfMissing(id, dayOffset)
                }
            }
    }

    // "Replay earlier shows": all channels, that channel's row, its latest finished programme focused.
    val replayChannel by viewModel.guideFocusChannel.collectAsState()
    LaunchedEffect(replayChannel, channels) {
        val id = replayChannel ?: return@LaunchedEffect
        if (allChannels.isEmpty()) return@LaunchedEffect
        if (channels.none { it.id == id } && category != MainViewModel.GROUP_ALL) {
            category = MainViewModel.GROUP_ALL
            return@LaunchedEffect // runs again with the full list
        }
        val row = channels.indexOfFirst { it.id == id }
        viewModel.consumeGuideFocus()
        if (row < 0) return@LaunchedEffect
        viewModel.fetchNativeEpgIfMissing(id)
        listState.scrollToItem(row)
        val t = System.currentTimeMillis()
        val last = epgData[id].orEmpty().lastOrNull { it.stopMs <= t }
        entry = EntryTarget(id, last?.startMs)
        if (last != null) scroll.snapTo(((last.startMs - windowStart) / 60_000f * pxPerMin - with(density) { 12.dp.toPx() }).coerceIn(0f, maxScroll()))
        requestEntry()
    }

    // Back from the grid returns to the categories; from the categories the shell takes it to the rail.
    BackHandler(enabled = gridFocused && details == null) { runCatching { catFocus.requestFocus() } }

    fun play(ch: Channel) { indexOf(ch.id)?.let { onPlay(it, playGroup) } }
    fun activate(f: GuideFocus) {
        val p = f.prog
        val t = System.currentTimeMillis()
        when {
            p == null -> play(f.channel)
            p.startMs <= t && t < p.stopMs -> play(f.channel)
            p.stopMs <= t -> {
                val cu = Catchup.request(f.channel, p, t)
                val idx = indexOf(f.channel.id)
                if (cu != null && idx != null) onReplay(idx, playGroup, cu) else details = f
            }
            else -> details = f
        }
    }
    fun isEarliest(f: GuideFocus): Boolean {
        val p = f.prog ?: return true
        val first = epgData[f.channel.id].orEmpty().firstOrNull { it.stopMs > windowStart }
        return first == null || first.startMs == p.startMs
    }

    if (showLanguages) {
        com.rcx.tv.ui.settings.ChannelLanguagesScreen(modifier, viewModel, onClose = { showLanguages = false })
        return
    }
    androidx.compose.runtime.CompositionLocalProvider(com.rcx.tv.ui.player.LocalFavNumbers provides favNumbers) {
        Box(
            modifier
                .fillMaxSize()
                .background(c.bg)
                .onPreviewKeyEvent { e ->
                    // Guide / Play: jump to now.
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                        val n = e.nativeKeyEvent
                        val a = remoteMap.actionFor(n.keyCode, n.scanCode, hold = false)
                        if (a == com.rcx.tv.data.RemoteAction.Guide || e.key == Key.MediaPlay || e.key == Key.MediaPlayPause) {
                            scrollTo(nowScrollPx())
                            if (gridFocused) requestEntry()
                            return@onPreviewKeyEvent true
                        }
                    }
                    false
                },
        ) {
            when (epgMode) {
                null -> Unit // setting still loading; draw nothing rather than flash
                false -> GuideOff(
                    onTurnOn = { scope.launch { settings.setEpgMode(true) } },
                    onOpenSettings = onOpenSettings,
                )
                true -> Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
                    // Same header and spacing as Live Channels, so the categories line up on both pages.
                    PageHeader(
                        title = stringResource(R.string.nav_guide),
                        subtitle = stringResource(
                            R.string.home_header_line,
                            categoryItems.firstOrNull { it.key == category }?.label ?: stringResource(R.string.home_cat_all_channels),
                            pluralStringResource(R.plurals.common_channel_count, channels.size, channels.size),
                        ),
                    ) {
                        LanguagesChip({ showLanguages = true }, Modifier.padding(end = 12.dp, top = 2.dp), rememberLanguageSummary(viewModel))
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                    // ── Categories: the shared column (same as Live Channels). Left goes to the rail. ──
                    com.rcx.tv.ui.components.CategoryColumn(
                        items = categoryItems, selected = category, onSelect = { category = it },
                        selectedFocus = catFocus,
                        primaryFocus = primaryChannelId == null,
                        contentAvailable = channels.isNotEmpty(),
                        enterContent = {
                            runCatching { entryFocus.requestFocus() }.getOrDefault(false) ||
                                runCatching { gridGroup.requestFocus() }.getOrDefault(false)
                        },
                    )

                    // ── Main area ──
                    Column(Modifier.weight(1f).fillMaxHeight().padding(start = 20.dp)) {
                        InfoHeader(focusState, channels.firstOrNull(), now)
                        if (channels.isEmpty()) {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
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
                            // Time ruler (its grid part defines the viewport width).
                            Row(Modifier.fillMaxWidth().height(RULER_HEIGHT)) {
                                Spacer(Modifier.width(CHANNEL_COL))
                                TimeRuler(
                                    windowStart = windowStart, pxPerMin = pxPerMin, scroll = scroll, now = now,
                                    visFrom = visFrom, visTo = visTo,
                                    modifier = Modifier.weight(1f).fillMaxHeight().onSizeChanged { viewportPx = it.width.toFloat() },
                                )
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize()
                                        .focusRequester(gridGroup)
                                        .focusGroup()
                                        .onFocusChanged { gridFocused = it.hasFocus }
                                        .onPreviewKeyEvent { e ->
                                            val f = focusState.value
                                            if (e.key == Key.DirectionLeft && f != null && isEarliest(f)) {
                                                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                                                    runCatching { catFocus.requestFocus() }
                                                }
                                                true
                                            } else false
                                        },
                                ) {
                                    items(channels, key = { it.id }, contentType = { "guide-row" }) { ch ->
                                        GuideRow(
                                            channel = ch,
                                            programs = epgData[ch.id],
                                            now = now,
                                            windowStart = windowStart, pxPerMin = pxPerMin, scroll = scroll,
                                            visFrom = visFrom, visTo = visTo,
                                            entry = effectiveEntry?.takeIf { it.channelId == ch.id },
                                            entryFocus = entryFocus,
                                            onFocused = { prog, leftPx, rightPx ->
                                                focusState.value = GuideFocus(ch, prog)
                                                entry = EntryTarget(ch.id, null)
                                                if (prog != null) ensureVisible(leftPx, rightPx)
                                            },
                                            onClick = { prog -> activate(GuideFocus(ch, prog)) },
                                        )
                                    }
                                }
                                // The now-line: one thin amber line across the grid, redrawn (not recomposed) on scroll.
                                Box(
                                    Modifier.matchParentSizeWithStart(CHANNEL_COL).clipToBounds().drawBehind {
                                        val x = (now - windowStart) / 60_000f * pxPerMin - scroll.value
                                        if (x in 0f..size.width) drawLine(c.acc, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
                                    },
                                )
                            }
                        }
                    }
                    }
                }
            }
        }
    }

    details?.let { f ->
        GuideDetails(
            focus = f, now = now,
            onWatch = { details = null; play(f.channel) },
            onClose = { details = null },
        )
    }
}

/** Fills the parent except [start] on the left (the channel column), without taking input. */
private fun Modifier.matchParentSizeWithStart(start: androidx.compose.ui.unit.Dp): Modifier =
    this.fillMaxSize().padding(start = start)

// ───────────────────────── Helpers ─────────────────────────

private fun EpgProgram.isAiring(now: Long) = startMs <= now && now < stopMs

@Composable
private fun statusLabel(ch: Channel, p: EpgProgram, now: Long): String = when {
    p.isAiring(now) -> stringResource(R.string.guide_live)
    p.startMs > now -> {
        val mins = ceil((p.startMs - now) / 60_000.0).toInt().coerceAtLeast(1)
        if (mins < 60) stringResource(R.string.guide_in_min, mins) else stringResource(R.string.guide_in_hour_min, mins / 60, mins % 60)
    }
    Catchup.isReplayable(ch, p, now) -> stringResource(R.string.guide_replay_available)
    else -> stringResource(R.string.guide_ended)
}

// ───────────────────────── Header ─────────────────────────

/** Fixed-height details of the focused programme. Reads [focus] itself so a focus move recomposes only this. */
@Composable
private fun InfoHeader(focus: State<GuideFocus?>, fallback: Channel?, now: Long) {
    val c = Rcx.colors
    val f = focus.value
    Column(Modifier.fillMaxWidth().height(HEADER_HEIGHT).padding(end = 8.dp, top = 4.dp)) {
        val ch = f?.channel ?: fallback ?: return@Column
        val p = f?.prog
        Text(
            p?.title ?: ch.name,
            style = Rcx.type.title2, color = c.tx, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        if (p != null) {
            val status = statusLabel(ch, p, now)
            val line = stringResource(R.string.guide_header_line, ch.name, stringResource(R.string.guide_time_range, formatTime(p.startMs), formatTime(p.stopMs)), status)
            val at = line.lastIndexOf(status)
            val live = p.isAiring(now)
            Text(
                buildAnnotatedString {
                    if (at >= 0) {
                        append(line.substring(0, at))
                        withStyle(SpanStyle(color = if (live) c.acc else c.t2, fontWeight = if (live) FontWeight.Bold else null)) { append(status) }
                        append(line.substring(at + status.length))
                    } else append(line)
                },
                style = textStyle(Rcx.type.callout.fontSize, FontWeight.Medium), color = c.t2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (live) RcxProgress(p.progress(now), Modifier.padding(top = 10.dp).width(360.dp))
            val desc = p.description.ifBlank { p.episodeDesc.orEmpty() }
            if (desc.isNotBlank()) Text(
                desc, style = textStyle(Rcx.type.caption.fontSize), color = c.t2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp),
            )
        } else {
            Text(
                stringResource(R.string.guide_no_guide_for_channel),
                style = textStyle(Rcx.type.callout.fontSize, FontWeight.Medium), color = c.t2, maxLines = 1,
            )
        }
    }
}

// ───────────────────────── Ruler ─────────────────────────

/** Half-hour ticks with times only; the current one is marked. Positions follow [scroll] in the layout phase. */
@Composable
private fun TimeRuler(
    windowStart: Long, pxPerMin: Float, scroll: Animatable<Float, *>, now: Long,
    visFrom: Int, visTo: Int, modifier: Modifier = Modifier,
) {
    val c = Rcx.colors
    Box(modifier.clipToBounds()) {
        var t = (visFrom + 29) / 30 * 30
        while (t <= visTo) {
            val min = t
            val hourMark = min % 60 == 0 // the window starts on a local hour
            Row(
                Modifier.align(Alignment.CenterStart).offset { IntOffset((min * pxPerMin - scroll.value).roundToInt(), 0) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(1.dp).height(10.dp).background(c.line))
                Text(
                    formatTime(windowStart + min * MIN_MS),
                    style = textStyle(Rcx.type.caption.fontSize, FontWeight.Medium),
                    color = if (hourMark) c.t2 else c.t3, maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            t += 30
        }
    }
}

// ───────────────────────── Rows ─────────────────────────

/** One channel: fixed channel column + its programmes positioned by time. */
@Composable
private fun GuideRow(
    channel: Channel,
    programs: List<EpgProgram>?,
    now: Long,
    windowStart: Long,
    pxPerMin: Float,
    scroll: Animatable<Float, *>,
    visFrom: Int,
    visTo: Int,
    entry: EntryTarget?,
    entryFocus: FocusRequester,
    onFocused: (prog: EpgProgram?, leftPx: Float, rightPx: Float) -> Unit,
    onClick: (EpgProgram?) -> Unit,
) {
    val c = Rcx.colors
    val density = LocalDensity.current
    val gapPx = with(density) { CELL_GAP.toPx() }
    val fromMs = windowStart + visFrom * MIN_MS
    val toMs = windowStart + visTo * MIN_MS
    val windowEnd = windowStart + (WINDOW_BACK_H + WINDOW_FWD_H) * HOUR_MS
    val visible = remember(programs, visFrom, visTo, windowStart) {
        programs.orEmpty().filter { it.stopMs > fromMs && it.startMs < toMs && it.stopMs > windowStart && it.startMs < windowEnd }
    }
    Row(Modifier.fillMaxWidth().height(ROW_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(CHANNEL_COL).padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                shownNumber(channel).let { if (it > 0) it.toString() else "" },
                modifier = Modifier.width(40.dp).padding(end = 8.dp),
                style = numberStyle(Rcx.type.caption.fontSize), softWrap = false,
                color = c.t3, textAlign = TextAlign.End, maxLines = 1,
            )
            ChannelPlate(channel.logoUrl, 64.dp, 36.dp)
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            if (programs.isNullOrEmpty()) {
                GuideCell(
                    title = stringResource(R.string.guide_no_guide_for_channel), airing = false, past = false,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).padding(end = CELL_GAP)
                        .then(if (entry != null) Modifier.focusRequester(entryFocus) else Modifier),
                    titleShift = null,
                    onFocused = { onFocused(null, 0f, 0f) },
                    onClick = { onClick(null) },
                )
            } else for (p in visible) key(p.startMs) {
                val startMs = maxOf(p.startMs, windowStart)
                val stopMs = minOf(p.stopMs, windowEnd)
                val leftPx = (startMs - windowStart) / 60_000f * pxPerMin
                val rightPx = (stopMs - windowStart) / 60_000f * pxPerMin
                val wPx = (rightPx - leftPx - gapPx).coerceAtLeast(with(density) { 24.dp.toPx() })
                val airing = p.isAiring(now)
                val isEntry = entry != null && (if (entry.startMs == null) airing else entry.startMs == p.startMs)
                GuideCell(
                    title = p.title, airing = airing, past = p.stopMs <= now,
                    modifier = Modifier
                        .offset { IntOffset((leftPx - scroll.value).roundToInt(), 0) }
                        .padding(vertical = 3.dp)
                        .width(with(density) { wPx.toDp() })
                        .fillMaxHeight()
                        .then(if (isEntry) Modifier.focusRequester(entryFocus) else Modifier),
                    // Title stays readable while the start of a long programme has scrolled off the left edge.
                    titleShift = { (scroll.value - leftPx).coerceIn(0f, (wPx - with(density) { 96.dp.toPx() }).coerceAtLeast(0f)).roundToInt() },
                    onFocused = { onFocused(p, leftPx, rightPx) },
                    onClick = { onClick(p) },
                )
            }
        }
    }
}

/** Rounded solid block with a one-line title; focused = white fill, dark text, slight scale. */
@Composable
private fun GuideCell(
    title: String,
    airing: Boolean,
    past: Boolean,
    modifier: Modifier,
    titleShift: (() -> Int)?,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val c = Rcx.colors
    RcxClickable(
        onClick = onClick,
        modifier = modifier.onFocusChanged { if (it.hasFocus) onFocused() },
        shape = RoundedCornerShape(8.dp),
        container = if (airing) c.s2 else c.s1,
        focusedScale = 1.03f,
    ) { focused ->
        Text(
            title,
            style = textStyle(Rcx.type.caption.fontSize, if (airing) FontWeight.SemiBold else FontWeight.Medium),
            color = when {
                focused -> c.invTx
                airing -> c.tx
                past -> c.t3
                else -> c.t2
            },
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .then(if (titleShift != null) Modifier.offset { IntOffset(titleShift(), 0) } else Modifier)
                .padding(horizontal = 12.dp),
        )
    }
}

// ───────────────────────── Off / details ─────────────────────────

@Composable
private fun GuideOff(onTurnOn: () -> Unit, onOpenSettings: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().rcxLeftEdgeToRail(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 560.dp)) {
            Text(
                stringResource(R.string.guide_off_message),
                style = textStyle(Rcx.type.headline.fontSize, FontWeight.SemiBold),
                color = Rcx.colors.tx,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RcxButton(stringResource(R.string.guide_turn_on), onTurnOn, Modifier.focusRequester(first).rcxPrimaryFocus(), primary = true, fontSize = Rcx.type.callout.fontSize)
                RcxButton(stringResource(R.string.guide_open_settings), onOpenSettings, fontSize = Rcx.type.callout.fontSize)
            }
        }
    }
}

/** Small dialog for a programme that cannot be played from the grid: title, time, description. */
@Composable
private fun GuideDetails(focus: GuideFocus, now: Long, onWatch: () -> Unit, onClose: () -> Unit) {
    val c = Rcx.colors
    val ch = focus.channel
    val p = focus.prog
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { closeFocus.requestFocus() } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(c.bg.copy(alpha = 0.8f)).padding(16.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.width(560.dp).background(c.s1, RoundedCornerShape(12.dp)).padding(24.dp)) {
                Text(p?.title ?: ch.name, style = Rcx.type.title3, color = c.tx, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                if (p != null) {
                    val status = statusLabel(ch, p, now)
                    JText(
                        stringResource(R.string.guide_header_line, ch.name, stringResource(R.string.guide_time_range, formatTime(p.startMs), formatTime(p.stopMs)), status),
                        Rcx.type.callout.fontSize, color = c.t2,
                    )
                    if (p.stopMs <= now && !Catchup.isReplayable(ch, p, now)) {
                        JText(stringResource(R.string.guide_not_replayable), Rcx.type.caption.fontSize, color = c.t3, modifier = Modifier.padding(top = 4.dp))
                    }
                    val desc = p.description.ifBlank { p.episodeDesc.orEmpty() }
                    if (desc.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Text(desc, style = textStyle(Rcx.type.callout.fontSize), color = c.t2, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    JText(stringResource(R.string.guide_no_programme_info), Rcx.type.callout.fontSize, color = c.t2)
                }
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RcxButton(stringResource(R.string.guide_close), onClose, Modifier.focusRequester(closeFocus), primary = true, fontSize = Rcx.type.callout.fontSize)
                    RcxButton(stringResource(R.string.guide_watch_live), onWatch, fontSize = Rcx.type.callout.fontSize)
                }
            }
        }
    }
}
