package com.rcx.tv.ui.main

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.rcx.tv.R
import com.rcx.tv.data.Channel
import com.rcx.tv.data.EpgProgram
import com.rcx.tv.data.FavoriteOrder
import com.rcx.tv.data.SettingsManager
import com.rcx.tv.data.shownNo
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.RcxDimens
import com.rcx.tv.theme.RcxMotion
import com.rcx.tv.ui.components.ChannelPlate
import com.rcx.tv.ui.components.LocalNow
import com.rcx.tv.ui.components.RcxButton
import com.rcx.tv.ui.components.RcxCard
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.RcxProgress
import com.rcx.tv.ui.components.RcxSpinner
import com.rcx.tv.ui.components.formatTime
import com.rcx.tv.ui.components.nowNext
import com.rcx.tv.ui.components.progress
import com.rcx.tv.ui.components.rememberMinuteClock
import com.rcx.tv.ui.components.rememberRcxImageRequest
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce

/**
 * TV Home, Netflix style: a full-bleed billboard for the channel you were watching (or the one you rest on),
 * then rows of channel cards: Continue watching, Favourites and the categories. OK on a card plays it.
 * Home always opens at the top with Watch focused; Left on the first item of any row goes to the rail.
 */
@OptIn(FlowPreview::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onPlay: (index: Int, group: String?) -> Unit,
    onBrowse: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = viewModel(),
) {
    val context = LocalContext.current
    val settings = remember { SettingsManager(context) }
    val display by viewModel.displayChannels.collectAsStateWithLifecycle()
    val allChannels by viewModel.allChannels.collectAsStateWithLifecycle()
    val favOrder by viewModel.favoriteOrder.collectAsStateWithLifecycle()
    val recentIds by viewModel.recentIds.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val catPrefs by viewModel.categoryPrefs.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val epgData by viewModel.epgData.collectAsStateWithLifecycle()
    val lastId by settings.lastChannelIdFlow.collectAsStateWithLifecycle(initialValue = null)
    val epgMode by settings.epgModeFlow.collectAsStateWithLifecycle(initialValue = false)
    val now = rememberMinuteClock()

    LaunchedEffect(Unit) { viewModel.fetchChannels() }

    val favourites = remember(allChannels, display, favOrder) {
        FavoriteOrder.sortedFavorites(if (allChannels.isNotEmpty()) allChannels else display, favOrder) { it.id }
    }
    val pool = remember(display, favourites, recentIds, groups, catPrefs, lastId) {
        buildHomePool(display, favourites, recentIds, catPrefs.arrange(groups, MainViewModel.GROUP_ALL), lastId)
    }
    // Endless feed: grows by a page when focus nears the last rows (see LaunchedEffect below), capped at HomeMaxRows.
    var feedCount by remember { mutableIntStateOf(HomeInitialRows) }
    val shelves = remember(pool, feedCount) { homeFeed(pool, feedCount) }
    var focusedRow by remember { mutableIntStateOf(0) }
    LaunchedEffect(focusedRow, shelves.size, pool) {
        if (focusedRow >= shelves.size - 1 /* 1-based: the last two rows */ && homeCanGrow(pool, shelves.size)) feedCount = shelves.size + HomePageRows
    }
    // Warm the card art of the next two rows so they are ready when focus gets there.
    val ctx = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(focusedRow, shelves) {
        val loader = coil.Coil.imageLoader(ctx)
        val w = with(density) { RcxDimens.shelfCardW.roundToPx() }
        val h = with(density) { RcxDimens.shelfCardH.roundToPx() }
        for (r in focusedRow + 1..focusedRow + 2) {
            val shelf = shelves.getOrNull(r - 1) ?: continue
            for (ch in shelf.channels.take(6)) {
                val url = epgData[ch.id]?.firstOrNull { it.startMs <= now && now < it.stopMs }?.posterUrl ?: continue
                loader.enqueue(com.rcx.tv.ui.components.rcxImageRequest(ctx, url, w, h, opaque = true))
            }
        }
    }
    val restChannel = remember(lastId, favourites, display) { heroChannel(lastId, favourites, display) }

    // Hero follows focus only after it rests 400 ms; null = show the resting channel.
    var focusedId by remember { mutableStateOf<String?>(null) }
    val heroId = remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { snapshotFlow { focusedId }.debounce(RcxMotion.HeroDebounce).collect { heroId.value = it } }
    val byId = remember(display, favourites) { (display + favourites).associateBy { it.id } }
    val hero by remember(restChannel, byId) { derivedStateOf { heroId.value?.let { byId[it] } ?: restChannel } }
    // Pre-resolve what is on for the hero (one small guide request, even with the guide setting off).
    LaunchedEffect(Unit) { snapshotFlow { hero?.id }.collect { id -> if (id != null) viewModel.fetchNativeEpgIfMissing(id) } }

    fun play(ch: Channel, shelf: Shelf?, index: Int) {
        if (shelf != null) onPlay(index, shelf.playGroup)
        else {
            val i = display.indexOfFirst { it.id == ch.id }
            if (i >= 0) onPlay(i, null)
            else favourites.indexOfFirst { it.id == ch.id }.takeIf { it >= 0 }?.let { onPlay(it, MainViewModel.GROUP_FAVORITES) }
        }
    }

    // Watch is always the entry point: no focus memory. Rows only report which row has focus (plain holder, no recompose).
    val columnState = rememberLazyListState()
    val watchFocus = remember { FocusRequester() }
    val rowTracker = remember { RowTracker() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val windowH = LocalConfiguration.current.screenHeightDp.dp
    val rowTopPx = with(androidx.compose.ui.platform.LocalDensity.current) { (windowH * 0.4f).roundToPx() }

    var showLanguages by rememberSaveable { mutableStateOf(false) }
    // Sticky: a transient empty list during a refresh must not tear down the list and re-trigger entry focus.
    var everReady by remember { mutableStateOf(false) }
    LaunchedEffect(display.isNotEmpty()) { if (display.isNotEmpty()) everReady = true }
    val ready = display.isNotEmpty() || everReady
    val entryDone = remember { BooleanArray(1) }
    var billboardFocused by remember { mutableStateOf(false) }
    val defaultSpec = LocalBringIntoViewSpec.current
    // Every time Home shows (launch, rail, back from the player, closing Channel languages): top of the list, Watch focused.
    LaunchedEffect(ready, showLanguages) {
        if (showLanguages) { entryDone[0] = false; return@LaunchedEffect }
        if (!ready || entryDone[0]) return@LaunchedEffect
        entryDone[0] = true
        columnState.scrollToItem(0)
        rowTracker.row = 0
        withFrameNanos { }
        withFrameNanos { }
        runCatching { watchFocus.requestFocus() }
    }

    // While a billboard button has focus the list must sit at index 0, offset 0, whatever else happens.
    LaunchedEffect(columnState) {
        snapshotFlow { billboardFocused && (columnState.firstVisibleItemIndex != 0 || columnState.firstVisibleItemScrollOffset != 0) }
            .collect { off -> if (off) columnState.scrollToItem(0) }
    }

    fun toTopAndWatch() {
        scope.launch {
            columnState.animateScrollToItem(0)
            withFrameNanos { }
            runCatching { watchFocus.requestFocus() }
        }
    }

    androidx.activity.compose.BackHandler(enabled = showLanguages) { showLanguages = false }
    androidx.compose.runtime.CompositionLocalProvider(LocalNow provides now) {
      if (showLanguages) com.rcx.tv.ui.settings.ChannelLanguagesScreen(modifier, viewModel, onClose = { showLanguages = false })
      else {
        Box(modifier.fillMaxSize().background(Rcx.colors.bg)) {
            if (!ready) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (isLoading) RcxSpinner()
                    else Text(stringResource(R.string.home_hero_empty), style = Rcx.type.body, color = Rcx.colors.t2)
                    Spacer(Modifier.height(RcxDimens.s5))
                    RcxButton(stringResource(R.string.home_hero_browse), onClick = onBrowse, modifier = Modifier.focusRequester(watchFocus).rcxPrimaryFocus(), primary = true)
                }
            } else androidx.compose.runtime.CompositionLocalProvider(LocalBringIntoViewSpec provides NoBringIntoView) { LazyColumn(
                state = columnState,
                modifier = Modifier.fillMaxSize()
                    // Up from the first row goes back to the top and Watch. Elsewhere Up tries normally; a row scrolled out of
                    // the lazy list is not composed, so if nothing is found scroll one item up and retry.
                    .onKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionUp || rowTracker.row < 1) return@onKeyEvent false
                        if (rowTracker.row == 1) { toTopAndWatch(); return@onKeyEvent true }
                        if (focusManager.moveFocus(FocusDirection.Up)) return@onKeyEvent true
                        scope.launch {
                            columnState.scrollToItem((rowTracker.row - 1).coerceAtLeast(0))
                            withFrameNanos { }
                            withFrameNanos { }
                            focusManager.moveFocus(FocusDirection.Up)
                        }
                        true
                    },
                contentPadding = PaddingValues(bottom = RcxDimens.safeV + RcxDimens.s6),
                verticalArrangement = Arrangement.spacedBy(RcxDimens.shelfVerticalGap - RcxDimens.shelfBleed),
            ) {
                item(key = "hero", contentType = "hero") {
                    HomeHero(
                        hero = { hero },
                        program = { hero?.let { epgData[it.id] }?.let { p -> nowNext(p, now).now } },
                        now = now,
                        onWatch = { ch -> play(ch, null, 0) },
                        onBrowse = onBrowse,
                        onLanguages = { showLanguages = true },
                        watchFocus = watchFocus,
                        // Focus on the billboard buttons brings the whole billboard back into view.
                        onFocused = { f -> billboardFocused = f; if (f) { rowTracker.row = 0; rowTracker.key = null; focusedRow = 0 } },
                    )
                }
                itemsIndexed(shelves, key = { _, s -> s.key }, contentType = { _, _ -> "shelf" }) { i, shelf ->
                    val row = i + 1
                    ShelfRow(
                        shelf = shelf, now = now, epgData = { epgData }, fetchEpg = epgMode,
                        onFetch = viewModel::fetchNativeEpgIfMissing,
                        // First row tucks 48 dp under the billboard (Netflix style); layout shrinks, drawing overlaps.
                        defaultSpec = defaultSpec,
                        modifier = if (row == 1) Modifier.overlapUp(48.dp) else Modifier,
                        onRowFocused = {
                            // Only a real move into a different row scrolls (tracked by row key, not by recomposition).
                            if (rowTracker.key != shelf.key) {
                                rowTracker.key = shelf.key
                                rowTracker.row = row
                                focusedRow = row
                                // Focused row rests ~40% from the top.
                                scope.launch { columnState.animateScrollToItem(row, -rowTopPx) }
                            }
                        },
                        onFocused = { _, ch -> focusedId = ch.id },
                        onClick = { col, ch -> play(ch, shelf, shelf.indices[col]) },
                    )
                }
            } }
        }
      }
    }
}

private class RowTracker { var row = 0; var key: String? = null }

/** Billboard and list never scroll to reveal a focused child; scrolling is done explicitly on row changes. */
@OptIn(ExperimentalFoundationApi::class)
private object NoBringIntoView : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** Reports a layout [by] shorter than it draws and draws it that much higher, so it overlaps the item above. */
private fun Modifier.overlapUp(by: androidx.compose.ui.unit.Dp): Modifier = layout { m, c ->
    val p = m.measure(c)
    val d = by.roundToPx()
    layout(p.width, (p.height - d).coerceAtLeast(0)) { p.place(0, -d) }
}

// ───────────────────────── Hero ─────────────────────────

@Composable
private fun HomeHero(
    hero: () -> Channel?,
    program: () -> EpgProgram?,
    now: Long,
    onWatch: (Channel) -> Unit,
    onBrowse: () -> Unit,
    onLanguages: () -> Unit,
    watchFocus: FocusRequester,
    onFocused: (Boolean) -> Unit,
) {
    val c = Rcx.colors
    val ch = hero()
    val prog = program()
    val windowH = LocalConfiguration.current.screenHeightDp.dp
    // Netflix billboard: art across the full content width at the top, 16:9 high but never above ~78% of the window.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val heroHeight = minOf(maxWidth * 9f / 16f, windowH * 0.78f).coerceAtLeast(260.dp)
        val textAreaH = (heroHeight * 0.5f).coerceAtLeast(120.dp)
        val textW = (maxWidth * 0.45f).coerceAtLeast(320.dp)
        val bottomFade = remember(c.bg) { Brush.verticalGradient(0f to Color.Transparent, 0.65f to Color.Transparent, 1f to c.bg) }
        val leftFade = remember(c.bg) { Brush.horizontalGradient(0f to c.bg.copy(alpha = 0.96f), 0.22f to c.bg.copy(alpha = 0.8f), 0.45f to Color.Transparent) }

        Box(Modifier.fillMaxWidth().height(heroHeight).background(c.bg)) {
            Crossfade(targetState = prog?.posterUrl, animationSpec = tween(RcxMotion.HeroCrossfade), label = "heroArt", modifier = Modifier.fillMaxSize()) { url ->
                if (url != null) {
                    var ratio by remember(url) { mutableStateOf(0f) }
                    val request = rememberRcxImageRequest(url, 1280.dp, 720.dp, opaque = false, crossfadeMs = 150)
                    val onLoaded: (coil.compose.AsyncImagePainter.State.Success) -> Unit = { st ->
                        val sz = st.painter.intrinsicSize
                        ratio = if (sz.height > 0f && sz.height.isFinite() && sz.width.isFinite()) sz.width / sz.height else 0f
                    }
                    val scale = heroContentScale(ratio)
                    Box(Modifier.fillMaxSize()) {
                        if (scale == ContentScale.Fit) {
                            // Cheap blurred-looking backdrop: the same art, cropped, very faint.
                            AsyncImage(request, null, contentScale = ContentScale.Crop, alpha = 0.25f, modifier = Modifier.fillMaxSize())
                        }
                        AsyncImage(
                            model = request, contentDescription = null, contentScale = scale,
                            alignment = if (scale == ContentScale.Fit) Alignment.CenterEnd else Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize().then(if (scale == ContentScale.Fit) Modifier.padding(end = RcxDimens.safeH) else Modifier),
                            onSuccess = onLoaded,
                        )
                    }
                } else if (ch != null) {
                    Box(Modifier.fillMaxSize().padding(end = RcxDimens.safeH * 2), contentAlignment = Alignment.CenterEnd) {
                        ChannelPlate(ch.logoUrl, 320.dp, 180.dp)
                    }
                }
            }
            Box(Modifier.fillMaxSize().drawBehind { drawRect(bottomFade); drawRect(leftFade) })

            Column(
                Modifier.align(Alignment.BottomStart).padding(start = RcxDimens.safeH, bottom = 72.dp).width(textW),
            ) {
                @Suppress("UnusedCrossfadeTargetStateParameter")
                // Fixed-size, clipped, bottom-anchored text area: content changes can never change the billboard layout.
                Box(Modifier.fillMaxWidth().height(textAreaH).clipToBounds(), contentAlignment = Alignment.BottomStart) {
                Crossfade(targetState = ch?.id to prog?.title, animationSpec = tween(RcxMotion.HeroCrossfade), label = "heroText") { _ ->
                    Column {
                        if (ch != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ChannelPlate(ch.logoUrl, 56.dp, 32.dp)
                                Spacer(Modifier.width(RcxDimens.s3))
                                Text(ch.name, style = Rcx.type.callout, color = c.t2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            }
                            Spacer(Modifier.height(RcxDimens.s2))
                            Text(prog?.title ?: ch.name, style = Rcx.type.display, color = c.tx, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(RcxDimens.s2))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.background(c.live, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                                    Text(stringResource(R.string.home_hero_live), style = Rcx.type.caption, color = Color.White, maxLines = 1)
                                }
                                if (ch.shownNo > 0) {
                                    Spacer(Modifier.width(RcxDimens.s3))
                                    Text(stringResource(R.string.home_hero_channel_no, ch.shownNo), style = Rcx.type.callout, color = c.t2, maxLines = 1)
                                }
                                if (prog != null) {
                                    Spacer(Modifier.width(RcxDimens.s3))
                                    Text("${formatTime(prog.startMs)} – ${formatTime(prog.stopMs)}", style = Rcx.type.callout, color = c.t2, maxLines = 1)
                                    RcxProgress(prog.progress(now), Modifier.padding(start = RcxDimens.s3).width(72.dp), height = 4.dp)
                                }
                            }
                            if (prog != null && prog.description.isNotBlank()) {
                                Spacer(Modifier.height(RcxDimens.s2))
                                Text(prog.description, style = Rcx.type.body, color = c.t2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                }
                Spacer(Modifier.height(RcxDimens.s4))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(RcxDimens.s3),
                    modifier = Modifier.onFocusChanged { onFocused(it.hasFocus) }.rcxLeftEdgeToRail(),
                ) {
                    HeroButton(
                        stringResource(R.string.home_watch), onClick = { ch?.let(onWatch) }, icon = Icons.Filled.PlayArrow, primary = true,
                        modifier = Modifier.focusRequester(watchFocus).rcxPrimaryFocus(),
                    )
                    HeroButton(stringResource(R.string.settings_channel_languages), onClick = onLanguages)
                    HeroButton(stringResource(R.string.home_hero_browse), onClick = onBrowse)
                }
            }
        }
    }
}

/** Billboard button: Watch is white with black text; the others are solid dark grey. Focus = pure white, a little larger. */
@Composable
private fun HeroButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, primary: Boolean = false) {
    RcxClickable(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(RcxDimens.radiusButton),
        container = if (primary) androidx.compose.ui.graphics.lerp(Rcx.colors.inv, Rcx.colors.s2, 0.12f) else androidx.compose.ui.graphics.lerp(Rcx.colors.s2, Rcx.colors.tx, 0.1f),
        focusedContainer = Color.White,
        focusedScale = 1.08f,
    ) { focused ->
        val fg = if (primary || focused) Color.Black else Color.White
        Row(
            Modifier.align(Alignment.Center).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) androidx.tv.material3.Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
            Text(text, style = Rcx.type.callout.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Crop only when the artwork is within ±6% of 16:9; otherwise (4:3, posters, unknown size) Fit, letterboxed. */
internal fun heroContentScale(ratio: Float): ContentScale {
    val wide = 16f / 9f
    return if (ratio > 0f && kotlin.math.abs(ratio - wide) / wide <= 0.06f) ContentScale.Crop else ContentScale.Fit
}

// ───────────────────────── Shelves ─────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfRow(
    shelf: Shelf,
    now: Long,
    epgData: () -> Map<String, List<EpgProgram>>,
    fetchEpg: Boolean,
    onFetch: (String) -> Unit,
    onRowFocused: () -> Unit,
    onFocused: (Int, Channel) -> Unit,
    onClick: (Int, Channel) -> Unit,
    @Suppress("OPT_IN_USAGE") defaultSpec: BringIntoViewSpec,
    modifier: Modifier = Modifier,
) {
    val state = rememberLazyListState()
    val size = shelf.channels.size
    val cardStep = RcxDimens.shelfCardW + RcxDimens.shelfGap
    val fits = ((LocalConfiguration.current.screenWidthDp.dp - RcxDimens.safeH * 2) / cardStep).toInt()
    val loops = rowLoops(size, fits + 1) // +1: a partly visible card still counts as on screen
    // Infinite carousel by append-on-demand: real items first (Left at index 0 still leaves to the rail), then repeat copies.
    var copies by remember(shelf.key) { mutableIntStateOf(1) }
    Column(modifier) {
        Text(
            shelfTitle(shelf), style = Rcx.type.title2.copy(fontWeight = FontWeight.SemiBold), color = Rcx.colors.tx, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = RcxDimens.safeH, bottom = RcxDimens.s1),
        )
        androidx.compose.runtime.CompositionLocalProvider(LocalBringIntoViewSpec provides defaultSpec) { LazyRow(
            state = state,
            modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) onRowFocused() }.focusRestorer().rcxLeftEdgeToRail(),
            // Bleed room above and below: the focused card lifts and scales, the row clips.
            contentPadding = PaddingValues(horizontal = RcxDimens.safeH, vertical = RcxDimens.shelfBleed),
            horizontalArrangement = Arrangement.spacedBy(RcxDimens.shelfGap),
        ) {
            items(if (loops) size * copies else size, key = { "${shelf.key}-$it" }, contentType = { "channelCard" }) { i ->
                val col = i % size
                val ch = shelf.channels[col]
                if (fetchEpg) LaunchedEffect(ch.id) { if (epgData()[ch.id].isNullOrEmpty()) onFetch(ch.id) }
                val prog = epgData()[ch.id]?.firstOrNull { it.startMs <= now && now < it.stopMs }
                ChannelShelfCard(
                    channel = ch, program = prog, now = now,
                    modifier = Modifier.onFocusChanged {
                        if (it.hasFocus) {
                            onFocused(col, ch)
                            if (loops) copies = nextCopies(copies, size, i)
                        }
                    },
                    onClick = { onClick(col, ch) },
                )
            }
        } }
    }
}

@Composable
private fun shelfTitle(shelf: Shelf): String = when (shelf.kind) {
    ShelfKind.Recent -> stringResource(R.string.home_continue_watching)
    ShelfKind.Favourites -> stringResource(R.string.home_cat_favourites)
    ShelfKind.Category -> groupLabel(shelf.group)
    ShelfKind.Popular -> stringResource(R.string.home_row_popular)
    ShelfKind.Language -> stringResource(R.string.home_row_language, languageLabel(shelf.label))
    ShelfKind.Because -> stringResource(R.string.home_row_because, groupLabel(shelf.label))
}

/** A 16:9 channel card: the show's picture (or the logo on a plate), name and what is on over a bottom scrim. */
@Composable
private fun ChannelShelfCard(
    channel: Channel,
    program: EpgProgram?,
    now: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Rcx.colors
    val scrim = remember { Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))) }
    RcxCard(
        onClick = onClick,
        modifier = modifier.size(RcxDimens.shelfCardW, RcxDimens.shelfCardH),
        container = c.plate,
    ) { _ ->
        val poster = program?.posterUrl
        if (poster != null) {
            AsyncImage(
                model = rememberRcxImageRequest(poster, 480.dp, 270.dp, opaque = true),
                contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        } else {
            ChannelPlate(channel.logoUrl, 120.dp, 68.dp, Modifier.align(Alignment.Center).padding(bottom = 24.dp))
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().drawBehind { drawRect(scrim) }
                .padding(start = RcxDimens.s3, end = RcxDimens.s3, top = RcxDimens.s5, bottom = RcxDimens.s3),
        ) {
            Text(channel.name, style = Rcx.type.callout.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                program?.title ?: groupLabel(channel.group), style = Rcx.type.caption, color = Color.White.copy(alpha = 0.72f),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (program != null) {
            RcxProgress(program.progress(now), Modifier.align(Alignment.BottomStart), color = Color.White, track = Color.White.copy(alpha = 0.25f), height = 3.dp)
        }
    }
}
