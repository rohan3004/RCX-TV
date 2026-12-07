package com.rcx.tv.ui.guide

import com.rcx.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import com.rcx.tv.ui.player.shownNumber
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.rcx.tv.data.Catchup
import com.rcx.tv.data.CatchupRequest
import com.rcx.tv.data.Channel
import com.rcx.tv.data.EpgProgram
import com.rcx.tv.data.SettingsManager
import com.rcx.tv.theme.Rcx
import com.rcx.tv.ui.components.closeOnOutsideTap
import com.rcx.tv.ui.components.keepTapsInside
import com.rcx.tv.ui.components.ChannelPlate
import com.rcx.tv.ui.components.JText
import com.rcx.tv.ui.components.RcxButton
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.RcxClock
import com.rcx.tv.ui.components.KeyHint
import com.rcx.tv.ui.components.formatDay
import com.rcx.tv.ui.components.formatTime
import com.rcx.tv.ui.components.numberStyle
import com.rcx.tv.ui.components.rememberMinuteClock
import com.rcx.tv.ui.components.textStyle
import com.rcx.tv.ui.main.MainViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.Calendar

private const val MIN = 60_000L
private const val HALF_HOUR = 30 * MIN
private const val DAY = 24 * 60 * MIN

/**
 * How far the guide may travel back from now: a day, or Jio's 7-day catch-up window when the list has
 * catch-up channels (their earlier days are fetched as the window reaches them).
 */
private const val MAX_BACK = DAY
private const val MAX_AHEAD = 7 * DAY

/**
 * Programme guide ("Guide" in the v2 Everyday design, mockup D-tv-guide).
 *
 * Layout: title + day/category + clock, the focused programme line, a time ruler with an amber "now"
 * pill, then a grid: frozen channel column on the left, programmes laid out proportional to their
 * duration inside a sliding time window.
 *
 * Focus on TV is *virtual*: the whole grid is one focusable and a (row, anchor time) pair says which
 * cell is focused. That keeps the grid cheap on weak boxes (no focus node per cell) and makes Up/Down
 * keep the same point in time, like every broadcaster guide. Touch/mouse: drag the timeline sideways,
 * tap a programme for its details, tap a channel to watch it.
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
    val isTv = true

    val epgMode by settings.epgModeFlow.collectAsState(initial = null)
    val allChannels by viewModel.displayChannels.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val favoriteOrder by viewModel.favoriteOrder.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val now = rememberMinuteClock()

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
    val maxBack = remember(channels) { if (channels.any { it.isCatchup }) Catchup.WINDOW_MS else MAX_BACK }
    // "Replay earlier shows" from a channel's options: open on that channel (see below).
    val focusChannelId by viewModel.guideFocusChannel.collectAsState()

    // ── Time window + virtual focus ──
    var viewStart by rememberSaveable { mutableLongStateOf(initialWindowStart(System.currentTimeMillis())) }
    var anchor by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var focusRow by rememberSaveable { mutableIntStateOf(0) }
    var gridFocused by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<DetailsRequest?>(null) }
    LaunchedEffect(channels.size) { if (focusRow >= channels.size) focusRow = (channels.size - 1).coerceAtLeast(0) }

    val epgData by viewModel.epgData.collectAsState()
    val listState = rememberLazyListState()
    val gridFocus = remember { FocusRequester() }
    val chipFocus = remember { FocusRequester() }

    val gutter = 48.dp
    val topPad = 27.dp
    // Set by the grid below (it owns the time window); the chips row above calls it: -1 / +1 day, 0 = now.
    val timeNav = remember { arrayOf<(Int) -> Unit>({}) }

    // In Favourites the numbers are positions 1, 2, 3, as on Home and in the player (issue #7).
    val favNumbers = remember(category, channels) {
        if (category == MainViewModel.GROUP_FAVORITES) com.rcx.tv.ui.player.positions(channels) else emptyMap()
    }
    CompositionLocalProvider(com.rcx.tv.ui.player.LocalFavNumbers provides favNumbers) {
    Column(
        modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(horizontal = gutter, vertical = topPad),
    ) {
        // ── Header: title · day · category · clock ──
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                JText(stringResource(R.string.guide_title), Rcx.type.title2.fontSize, weight = FontWeight.Bold)
                JText(
                    stringResource(R.string.guide_header_line, dayLabel(viewStart + HALF_HOUR, now), categoryLabel(category)),
                    Rcx.type.caption.fontSize, color = c.t2,
                )
            }
        }

        if (epgMode == null) return@Column // setting still loading; draw nothing rather than flash
        if (epgMode == false) {
            GuideOff(
                onTurnOn = { scope.launch { settings.setEpgMode(true) } },
                onOpenSettings = onOpenSettings,
            )
            return@Column
        }

        Spacer(Modifier.height(6.dp))
        CategoryChips(
            categories = categories,
            selected = category,
            onSelect = {
                if (it != category) {
                    category = it
                    focusRow = 0
                    scope.launch { listState.scrollToItem(0) }
                }
            },
            selectedFocus = chipFocus,
            downTarget = gridFocus,
            onTime = { timeNav[0](it) },
        )

        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val frozen = 128.dp
            val timelineDp = (maxWidth - frozen).coerceAtLeast(120.dp)
            val span = remember(timelineDp, isTv) { windowSpan(timelineDp, isTv) }
            val density = LocalDensity.current
            val timelinePx = with(density) { timelineDp.toPx() }
            val pxPerMs = timelinePx / span
            val rowH = 64.dp

            fun clampStart(t: Long): Long = t.coerceIn(now - maxBack, now + MAX_AHEAD - span)

            // Day paging (-1 / +1) and jump to now (0), shared by the chips above and the remote keys.
            val pageTime: (Int) -> Unit = { dir ->
                if (dir == 0) {
                    viewStart = clampStart(initialWindowStart(System.currentTimeMillis()))
                    anchor = System.currentTimeMillis()
                } else {
                    val shift = dir * DAY
                    viewStart = clampStart(viewStart + shift)
                    anchor = (anchor + shift).coerceIn(viewStart, viewStart + span - 1)
                }
            }
            SideEffect { timeNav[0] = pageTime }

            // Keep the anchor inside the window when the window is dragged (touch) or paged.
            fun showTime(t: Long) {
                var vs = viewStart
                val margin = span / 6
                while (t >= vs + span - margin) vs += HALF_HOUR
                while (t < vs + margin / 2 && t < vs) vs -= HALF_HOUR
                viewStart = clampStart(vs)
            }

            val rowPrograms: (Int) -> List<EpgProgram> = { r -> channels.getOrNull(r)?.let { epgData[it.id] } ?: emptyList() }
            val focusedChannel = channels.getOrNull(focusRow)
            val focusedProg = focusedChannel?.let { programAt(rowPrograms(focusRow), anchor) }

            fun activate(row: Int, prog: EpgProgram?) {
                val ch = channels.getOrNull(row) ?: return
                val t = System.currentTimeMillis()
                when {
                    // Future shows can't be watched yet: their details (with a "watch channel" button).
                    prog != null && prog.startMs > t -> details = DetailsRequest(row, prog)
                    // A finished show: replay it from Jio's catch-up, or explain that it can't be.
                    prog != null && prog.stopMs <= t -> {
                        val req = Catchup.request(ch, prog, t)
                        if (req != null) onReplay(indexOf(ch.id) ?: return, playGroup, req)
                        else details = DetailsRequest(row, prog)
                    }
                    // On now (or the channel itself): live. "Watch from start" is in the details.
                    else -> onPlay(indexOf(ch.id) ?: return, playGroup)
                }
            }

            // "Replay earlier shows": all channels, that channel's row, the window ending a little after now.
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
                focusRow = row
                val t = System.currentTimeMillis()
                viewStart = clampStart(t - span + span / 4)
                // Focus the show before the one on now (the most recent finished one), else now.
                val progs = epgData[id].orEmpty()
                val prev = progs.lastOrNull { it.stopMs <= t && it.stopMs > viewStart }
                anchor = prev?.startMs?.coerceAtLeast(viewStart) ?: t
                listState.scrollToItem((row - 1).coerceAtLeast(0))
                if (isTv) runCatching { gridFocus.requestFocus() }
            }

            Column(Modifier.fillMaxSize()) {
                // ── Time ruler ──
                TimeRuler(viewStart, span, now, frozen, timelineDp)

                if (channels.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        JText(
                            when {
                                isLoading -> stringResource(R.string.guide_loading_channels)
                                allChannels.isEmpty() -> stringResource(R.string.home_no_channels_found) // load ended empty: not "loading" forever
                                else -> stringResource(R.string.guide_no_channels_in_category)
                            },
                            Rcx.type.body.fontSize, color = c.t2,
                        )
                    }
                    return@Column
                }

                // Fetch the native guide only for rows on screen (the view model caps parallel requests).
                LaunchedEffect(listState, channels) {
                    snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.key } }
                        .distinctUntilChanged()
                        .collectLatest { keys ->
                            kotlinx.coroutines.delay(120)
                            keys.forEach { (it as? String)?.let(viewModel::fetchNativeEpgIfMissing) }
                        }
                }
                // Catch-up channels on screen: fetch the earlier guide days the window has reached
                // (Jio's getepg offset -1 … -6), once each.
                LaunchedEffect(listState, channels) {
                    val byId = channels.associateBy { it.id }
                    snapshotFlow {
                        listState.layoutInfo.visibleItemsInfo.map { it.key } to Catchup.dayOffset(viewStart, System.currentTimeMillis())
                    }
                        .distinctUntilChanged()
                        .collectLatest { (keys, oldest) ->
                            if (oldest >= 0) return@collectLatest
                            kotlinx.coroutines.delay(250)
                            keys.forEach { k ->
                                val ch = (k as? String)?.let(byId::get) ?: return@forEach
                                if (ch.isCatchup) for (off in -1 downTo oldest) viewModel.fetchPastEpgIfMissing(ch.id, off)
                            }
                        }
                }

                // Keep the focused row on screen with one row of context (TV / keyboard).
                LaunchedEffect(focusRow, channels) {
                    val info = listState.layoutInfo
                    val vis = info.visibleItemsInfo
                    if (vis.isEmpty()) return@LaunchedEffect
                    val first = vis.first().index
                    val lastFull = vis.lastOrNull { it.offset + it.size <= info.viewportEndOffset }?.index ?: first
                    val count = (lastFull - first + 1).coerceAtLeast(1)
                    val target = when {
                        focusRow < first + 1 -> (focusRow - 1).coerceAtLeast(0)
                        focusRow > lastFull - 1 -> (focusRow - count + 2).coerceAtLeast(0)
                        else -> -1
                    }
                    if (target >= 0 && target != first) listState.scrollToItem(target)
                }

                var okLongFired by remember { mutableStateOf(false) }
                val nowLineColor = c.acc.copy(alpha = 0.55f)
                val nowX = (now - viewStart) * pxPerMs
                val frozenPx = with(density) { frozen.toPx() }
                val dragState = rememberDraggableState { delta ->
                    viewStart = clampStart(viewStart - (delta / pxPerMs).toLong())
                }

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        // Now-line drawn OVER the cells (owner's choice), kept at low opacity so names stay readable.
                        .drawWithContent {
                            drawContent()
                            if (nowX in 0f..timelinePx) {
                                val w = 2.dp.toPx()
                                drawRect(nowLineColor, Offset(frozenPx + nowX - w / 2, 0f), Size(w, size.height))
                            }
                        }
                        .draggable(dragState, Orientation.Horizontal)
                        .focusRequester(gridFocus)
                        .onFocusChanged { gridFocused = it.hasFocus }
                        .onPreviewKeyEvent { e ->
                            val down = e.type == KeyEventType.KeyDown
                            val repeat = e.nativeKeyEvent.repeatCount
                            when (e.key) {
                                Key.DirectionRight -> {
                                    if (!down) return@onPreviewKeyEvent true
                                    val progs = rowPrograms(focusRow)
                                    val cur = programAt(progs, anchor)
                                    val next = progs.firstOrNull { it.startMs >= (cur?.stopMs ?: (anchor + 1)) && it.stopMs > anchor }
                                    val t = next?.startMs?.coerceAtLeast(viewStart) ?: (anchor + HALF_HOUR)
                                    if (t <= now + MAX_AHEAD - MIN) { anchor = t; showTime(t) }
                                    true
                                }
                                Key.DirectionLeft -> {
                                    if (!down) return@onPreviewKeyEvent true
                                    val progs = rowPrograms(focusRow)
                                    val cur = programAt(progs, anchor)
                                    val edge = cur?.startMs ?: anchor
                                    val prev = progs.lastOrNull { it.stopMs <= edge }
                                    if (prev != null) {
                                        // Page the window back until the previous show is comfortably visible.
                                        var vs = viewStart
                                        while (prev.stopMs <= vs + span / 6 && vs > prev.startMs) vs -= HALF_HOUR
                                        viewStart = clampStart(vs)
                                        anchor = prev.startMs.coerceAtLeast(viewStart)
                                    } else if (anchor - HALF_HOUR >= now - maxBack) {
                                        anchor -= HALF_HOUR
                                        if (anchor < viewStart) viewStart = clampStart(viewStart - HALF_HOUR)
                                    }
                                    true
                                }
                                Key.DirectionDown -> {
                                    if (down && focusRow < channels.size - 1) focusRow++
                                    true
                                }
                                Key.DirectionUp -> {
                                    if (down) {
                                        if (focusRow > 0) focusRow--
                                        else runCatching { chipFocus.requestFocus() }
                                    }
                                    true
                                }
                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                    // Tap = watch; hold = details.
                                    if (down) {
                                        if (repeat == 0) okLongFired = false
                                        else if (!okLongFired) {
                                            okLongFired = true
                                            details = DetailsRequest(focusRow, programAt(rowPrograms(focusRow), anchor))
                                        }
                                    } else {
                                        if (!okLongFired) activate(focusRow, programAt(rowPrograms(focusRow), anchor))
                                        okLongFired = false
                                    }
                                    true
                                }
                                Key.MediaFastForward, Key.PageDown -> { if (down) pageTime(1); true }
                                Key.MediaRewind, Key.PageUp -> { if (down) pageTime(-1); true }
                                Key.Guide, Key.MediaPlayPause -> { if (down) pageTime(0); true }
                                Key.Menu -> {
                                    if (down) details = DetailsRequest(focusRow, programAt(rowPrograms(focusRow), anchor))
                                    true
                                }
                                else -> false
                            }
                        }
                        .focusable(),
                ) {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(channels, key = { _, ch -> ch.id }, contentType = { _, _ -> "guide-row" }) { row, ch ->
                            val progs = epgData[ch.id]
                            val isRowFocused = row == focusRow
                            GuideRow(
                                channel = ch,
                                programs = progs,
                                viewStart = viewStart,
                                span = span,
                                now = now,
                                pxPerMs = pxPerMs,
                                focusedStart = if (isRowFocused && (gridFocused || !isTv)) (programAt(progs ?: emptyList(), anchor)?.startMs ?: NO_PROG) else null,
                                rowFocused = isRowFocused,
                                frozen = frozen,
                                rowHeight = rowH,
                                alternate = row % 2 == 1,
                                                                onTapChannel = {
                                    focusRow = row
                                    activate(row, null)
                                },
                                onTapTime = { t, long ->
                                    focusRow = row
                                    val p = programAt(progs ?: emptyList(), t)
                                    anchor = p?.startMs?.coerceAtLeast(viewStart) ?: t
                                    // Tap on a finished show that Jio can replay: replay it. Otherwise
                                    // (and on long-press) its details.
                                    val req = if (!long && p != null && p.stopMs <= System.currentTimeMillis()) Catchup.request(ch, p) else null
                                    val idx = indexOf(ch.id)
                                    if (req != null && idx != null) onReplay(idx, playGroup, req)
                                    else details = DetailsRequest(row, p)
                                },
                            )
                        }
                    }
                }

                DetailStrip(channel = focusedChannel, prog = focusedProg, now = now)

                LaunchedEffect(Unit) { if (isTv) runCatching { gridFocus.requestFocus() } }
            }
        }
    }

    // Back on the grid after the details dialog closes (TV): focus doesn't always return by itself.
    var detailsWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(details == null) {
        if (details != null) detailsWasOpen = true
        else if (detailsWasOpen && isTv) runCatching { gridFocus.requestFocus() }
    }

    details?.let { req ->
        val ch = channels.getOrNull(req.row)
        if (ch == null) { details = null; return@let }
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
            onClose = { details = null },
        )
    }
    }
}

private const val NO_PROG = Long.MIN_VALUE

private data class DetailsRequest(val row: Int, val prog: EpgProgram?)

/** Programme covering [t], or null for a gap / no guide data. */
private fun programAt(programs: List<EpgProgram>, t: Long): EpgProgram? =
    programs.firstOrNull { it.startMs <= t && t < it.stopMs }

/** Window opens 30 min before now (rounded to 5 min), like the mockup: you see what just started. */
private fun initialWindowStart(now: Long): Long {
    val t = now - HALF_HOUR
    return t - t % (5 * MIN)
}

/** 2.5 h on a TV; narrower screens show less time so cells stay readable (≥ ~3 dp per minute). */
private fun windowSpan(timeline: Dp, isTv: Boolean): Long {
    val dpPerMin = 4.4f
    val minutes = (timeline.value / dpPerMin).toInt().coerceIn(60, 150)
    return (minutes - minutes % 15) * MIN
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

/** Guide-only pseudo category: channels with Jio catch-up. */
private const val GROUP_REPLAY = "__REPLAY__"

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

@Composable
private fun CategoryChips(
    categories: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    selectedFocus: FocusRequester,
    downTarget: FocusRequester,
    /** -1 / +1 = a day earlier / later, 0 = jump to now. */
    onTime: (Int) -> Unit,
) {
    val c = Rcx.colors
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        categories.forEach { cat ->
            val isSel = cat == selected
            RcxClickable(
                onClick = { onSelect(cat) },
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .then(if (isSel) Modifier.focusRequester(selectedFocus) else Modifier)
                    .focusProperties { down = downTarget },
                container = if (isSel) c.s2 else androidx.compose.ui.graphics.Color.Transparent,
                focusedScale = 1.03f,
            ) { focused ->
                Text(
                    categoryLabel(cat),
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 14.dp, vertical = 6.dp),
                    style = textStyle(Rcx.type.caption.fontSize, if (isSel) FontWeight.SemiBold else FontWeight.Normal),
                    color = when {
                        focused -> c.invTx
                        isSel -> c.tx
                        else -> c.t2
                    },
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        // Time: a day back, jump to now, a day forward.
        listOf(-1 to R.string.guide_prev_day, 0 to R.string.guide_now, 1 to R.string.guide_next_day).forEach { (dir, label) ->
            RcxClickable(
                onClick = { onTime(dir) },
                modifier = Modifier.heightIn(min = 40.dp).focusProperties { down = downTarget },
                container = c.s1,
                focusedScale = 1.03f,
            ) { focused ->
                Text(
                    stringResource(label),
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 14.dp, vertical = 6.dp),
                    style = textStyle(Rcx.type.caption.fontSize, FontWeight.SemiBold),
                    color = if (focused) c.invTx else if (dir == 0) c.acc else c.t2,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The focused programme in full, under the grid: title, time and channel, then the description. The
 * cells themselves only carry the title, so nothing in the grid competes with the focused show.
 */
@Composable
private fun DetailStrip(channel: Channel?, prog: EpgProgram?, now: Long) {
    val c = Rcx.colors
    val okToReplay = stringResource(R.string.guide_ok_to_replay)
    val notReplayable = stringResource(R.string.guide_not_replayable)
    val noGuide = stringResource(R.string.guide_no_guide_for_channel)
    val onNowLabel = stringResource(R.string.guide_on_now)
    val meta = buildString {
        if (prog != null) {
            append("${formatTime(prog.startMs)} – ${formatTime(prog.stopMs)}")
            val state = when {
                channel != null && prog.stopMs <= now -> if (Catchup.isReplayable(channel, prog, now)) okToReplay else notReplayable
                prog.startMs <= now -> onNowLabel
                else -> null
            }
            if (state != null) append(" · $state")
        }
        if (channel != null) {
            if (isNotEmpty()) append(" · ")
            shownNumber(channel).let { if (it > 0) append("$it ") }
            append(channel.name)
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 84.dp)
            .background(c.s1.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Text(
            prog?.title ?: if (channel != null) noGuide else "",
            style = textStyle(Rcx.type.headline.fontSize, FontWeight.Bold), color = c.tx, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Text(meta, style = textStyle(Rcx.type.caption.fontSize), color = c.t2, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        val desc = prog?.description?.takeIf { it.isNotBlank() }
        if (desc != null) Text(
            desc, style = textStyle(Rcx.type.caption.fontSize), color = c.t3, maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun TimeRuler(viewStart: Long, span: Long, now: Long, frozen: Dp, timeline: Dp) {
    val c = Rcx.colors
    val dpPerMs = timeline.value / span
    Row(Modifier.fillMaxWidth().height(30.dp)) {
        Spacer(Modifier.width(frozen))
        Box(Modifier.width(timeline).fillMaxHeight().clipToBounds()) {
            val nowX = (now - viewStart) * dpPerMs
            val showPill = now in viewStart until viewStart + span
            var k = viewStart - viewStart % HALF_HOUR
            if (k < viewStart) k += HALF_HOUR
            while (k < viewStart + span) {
                val x = (k - viewStart) * dpPerMs
                // Skip a tick label that would sit under the now pill.
                // The pill is ~90 dp wide and a tick label ~70 dp; both grow with the system font scale.
                val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
                val clearsPill = x + 70f * fs < nowX - 26f || x > nowX - 26f + 92f * fs
                if (!showPill || clearsPill) {
                    Text(
                        formatTime(k),
                        modifier = Modifier.offset(x = x.dp - 2.dp).align(Alignment.CenterStart),
                        style = textStyle(Rcx.type.caption.fontSize),
                        color = c.t2,
                        maxLines = 1,
                    )
                }
                k += HALF_HOUR
            }
            if (showPill) {
                Box(
                    Modifier
                        .offset(x = (nowX - 26f).coerceAtLeast(0f).dp)
                        .align(Alignment.CenterStart)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(c.acc)
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Text(formatTime(now), style = numberStyle(Rcx.type.caption.fontSize), color = c.accTx, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun GuideRow(
    channel: Channel,
    programs: List<EpgProgram>?,
    viewStart: Long,
    span: Long,
    now: Long,
    pxPerMs: Float,
    /** Start of the focused programme in this row, [NO_PROG] for a focused gap/empty row, null = not focused. */
    focusedStart: Long?,
    rowFocused: Boolean,
    frozen: Dp,
    rowHeight: Dp,
    alternate: Boolean,
    onTapChannel: () -> Unit,
    onTapTime: (t: Long, long: Boolean) -> Unit,
) {
    val c = Rcx.colors
    val density = LocalDensity.current
    val viewEnd = viewStart + span
    val tapTime by rememberUpdatedState(onTapTime)
    val tapChannel by rememberUpdatedState(onTapChannel)
    val toTime by rememberUpdatedState { x: Float -> viewStart + (x / pxPerMs).toLong() }

    // Alternate rows get a faint fill instead of dividers; a focused row is slightly lighter.
    val rowBg = when {
        rowFocused -> c.s1.copy(alpha = 0.55f)
        alternate -> c.s1.copy(alpha = 0.28f)
        else -> androidx.compose.ui.graphics.Color.Transparent
    }
    Row(Modifier.fillMaxWidth().height(rowHeight).background(rowBg, RoundedCornerShape(10.dp)), verticalAlignment = Alignment.CenterVertically) {
        // ── Frozen channel column: number and logo only ──
        Row(
            Modifier
                .width(frozen)
                .fillMaxHeight()
                .padding(start = 8.dp)
                .pointerInput(Unit) { detectTapGestures(onTap = { tapChannel() }) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                shownNumber(channel).let { if (it > 0) it.toString() else "" },
                modifier = Modifier.widthIn(min = 44.dp),
                style = numberStyle(Rcx.type.callout.fontSize), softWrap = false,
                color = if (rowFocused) c.tx else c.t2,
                textAlign = TextAlign.End,
                maxLines = 1,
            )
            ChannelPlate(channel.logoUrl, 56.dp, 32.dp)
        }

        // ── Programme cells (absolute offsets, only inside the window) ──
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .clipToBounds()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { tapTime(toTime(it.x), false) },
                        onLongPress = { tapTime(toTime(it.x), true) },
                    )
                },
        ) {
            val visible = programs?.filter { it.stopMs > viewStart && it.startMs < viewEnd }.orEmpty()
            if (visible.isEmpty()) {
                val focused = focusedStart != null
                Cell(
                    title = if (programs.isNullOrEmpty()) stringResource(R.string.guide_no_guide_for_channel) else stringResource(R.string.guide_nothing_scheduled),
                    time = null,
                    xDp = 0.dp,
                    widthDp = with(density) { (span * pxPerMs).toDp() },
                    focused = focused,
                    onNow = false,
                    past = false,
                    muted = true,
                )
            } else {
                visible.forEach { p ->
                    val s = maxOf(p.startMs, viewStart)
                    val e = minOf(p.stopMs, viewEnd)
                    val x = with(density) { ((s - viewStart) * pxPerMs).toDp() }
                    val w = with(density) { ((e - s) * pxPerMs).toDp() }
                    val past = p.stopMs <= now
                    val replayable = past && Catchup.isReplayable(channel, p, now)
                    val isFocused = focusedStart != null && focusedStart == p.startMs
                    Cell(
                        title = p.title,
                        // The focused finished show that can't be replayed says so (dimmed cells don't).
                        time = if (isFocused) formatTime(p.startMs) else null,
                        xDp = x,
                        widthDp = w,
                        focused = isFocused,
                        onNow = p.startMs <= now && now < p.stopMs,
                        // Finished shows Jio can replay stay at full strength, with a small replay mark.
                        past = past && !replayable,
                        muted = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun Cell(
    title: String,
    /** Shown only while the cell is focused (the detail strip below has the rest). */
    time: String?,
    xDp: Dp,
    widthDp: Dp,
    focused: Boolean,
    onNow: Boolean,
    past: Boolean,
    muted: Boolean,
) {
    val c = Rcx.colors
    val w = (widthDp - 4.dp).coerceAtLeast(2.dp)
    val bg = when {
        focused -> c.inv
        onNow -> c.s2
        else -> c.s1
    }
    val fg = if (focused) c.invTx else if (muted) c.t2 else c.tx
    // Focus lift: the cell grows a little (transform only) and its fill turns solid.
    val reduce = com.rcx.tv.theme.LocalReduceMotion.current
    val lift by androidx.compose.animation.core.animateFloatAsState(
        if (focused) 1.03f else 1f, com.rcx.tv.theme.RcxMotion.focusSpec(focused, reduce), label = "guideLift",
    )
    Box(
        Modifier
            .offset(x = xDp)
            .width(w)
            .fillMaxHeight()
            .padding(vertical = 6.dp)
            .then(if (past && !focused) Modifier.alpha(0.5f) else Modifier)
            .graphicsLayer { scaleX = lift; scaleY = lift }
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (w > 36.dp) {
            Column(verticalArrangement = Arrangement.Center) {
                Text(
                    title, style = textStyle(Rcx.type.caption.fontSize, if (muted) FontWeight.Normal else FontWeight.SemiBold),
                    color = fg, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (time != null) Text(time, style = textStyle(Rcx.type.caption.fontSize), color = c.invTx.copy(alpha = 0.7f), maxLines = 1)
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
