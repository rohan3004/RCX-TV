package com.rcx.tv.ui.main

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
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
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.RcxDimens
import com.rcx.tv.theme.RcxMotion
import com.rcx.tv.ui.components.ChannelPlate
import com.rcx.tv.ui.components.LocalNow
import com.rcx.tv.ui.components.RcxButton
import com.rcx.tv.ui.components.RcxCard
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
 * TV Home: a hero for the channel you were watching (or the one you rest on), then shelves of channel
 * cards: Continue watching, Favourites and the categories. OK on a card plays it, hold OK is not used here
 * (channel options live in Live TV). Returning from the player puts focus back on the same card.
 */
@OptIn(FlowPreview::class)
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
    val shelves = remember(display, favourites, recentIds, groups, catPrefs) {
        buildShelves(display, favourites, recentIds, catPrefs.arrange(groups, MainViewModel.GROUP_ALL))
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
        if (shelf != null) onPlay(index, shelf.group)
        else {
            val i = display.indexOfFirst { it.id == ch.id }
            if (i >= 0) onPlay(i, null)
            else favourites.indexOfFirst { it.id == ch.id }.takeIf { it >= 0 }?.let { onPlay(it, MainViewModel.GROUP_FAVORITES) }
        }
    }

    // Focus memory survives leaving to the player and coming back (saved with the nav entry).
    // A plain holder, not State: focus moves write it constantly and nothing may recompose because of that.
    val box = rememberSaveable(saver = androidx.compose.runtime.saveable.Saver<FocusBox, List<Int>>(
        save = { it.v.toList() }, restore = { FocusBox(HomeFocus.fromList(it)) },
    )) { FocusBox(HomeFocus()) }
    var restore by remember { mutableStateOf(box.v.row > 0) }
    val columnState = rememberLazyListState()
    val watchFocus = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    val ready = display.isNotEmpty()
    // Entering Home (launch, tab switch, back from the player) always starts at item 0, offset 0 unless a deeper
    // shelf is being restored below.
    LaunchedEffect(ready) { if (ready && box.v.row <= 1) columnState.scrollToItem(0) }
    LaunchedEffect(ready) {
        if (!ready || restore) return@LaunchedEffect
        withFrameNanos { }
        runCatching { watchFocus.requestFocus() }
    }
    // Restore: scroll the column to the remembered shelf; the shelf then focuses its card (below).
    LaunchedEffect(ready, shelves.size) {
        if (!ready || !restore) return@LaunchedEffect
        val target = box.v.clamped(shelves.size + 1) { r -> if (r == 0) 1 else shelves[r - 1].channels.size }
        if (target.row == 0) { restore = false; withFrameNanos { }; runCatching { watchFocus.requestFocus() }; return@LaunchedEffect }
        box.v = target
        // Row 1 (first shelf) fits under the hero: stay at the top so the hero is not chopped.
        columnState.scrollToItem(if (target.row <= 1) 0 else target.row)
    }

    var showLanguages by rememberSaveable { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = showLanguages) { showLanguages = false; restore = box.v.row > 0 }
    androidx.compose.runtime.CompositionLocalProvider(LocalNow provides now) {
      if (showLanguages) com.rcx.tv.ui.settings.ChannelLanguagesScreen(modifier, viewModel, onClose = { showLanguages = false; restore = box.v.row > 0 })
      else {
        Box(modifier.fillMaxSize().background(Rcx.colors.bg)) {
            if (!ready) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (isLoading) RcxSpinner()
                    else Text(stringResource(R.string.home_hero_empty), style = Rcx.type.body, color = Rcx.colors.t2)
                    Spacer(Modifier.height(RcxDimens.s5))
                    RcxButton(stringResource(R.string.home_hero_browse), onClick = onBrowse, modifier = Modifier.focusRequester(watchFocus), primary = true)
                }
            } else LazyColumn(
                state = columnState,
                modifier = Modifier.fillMaxSize()
                    // Up always finds something: a row scrolled out of the lazy list is not composed, so a plain
                    // Up would dead-end. Try normally; if nothing is there, scroll one row up and try again.
                    .onKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionUp || box.v.row < 1) return@onKeyEvent false
                        if (focusManager.moveFocus(FocusDirection.Up)) return@onKeyEvent true
                        scope.launch {
                            columnState.scrollToItem((box.v.row - 1).coerceAtLeast(0))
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
                        onWatch = { hero?.let { play(it, null, 0) } },
                        onBrowse = onBrowse,
                        onLanguages = { showLanguages = true },
                        watchFocus = watchFocus,
                        // Focus on the hero brings the whole hero back into view.
                        onFocused = { scope.launch { columnState.animateScrollToItem(0) } },
                    )
                }
                itemsIndexed(shelves, key = { _, s -> s.key }, contentType = { _, _ -> "shelf" }) { i, shelf ->
                    val row = i + 1
                    ShelfRow(
                        shelf = shelf, now = now, epgData = { epgData }, fetchEpg = epgMode,
                        onFetch = viewModel::fetchNativeEpgIfMissing,
                        restoreCol = if (restore && box.v.row == row) box.v.col else -1,
                        onRestored = { restore = false },
                        onFocused = { col, ch -> box.v = HomeFocus(row, col); focusedId = ch.id },
                        onClick = { col, ch -> play(ch, shelf, shelf.indices[col]) },
                    )
                }
            }
        }
      }
    }
}

// ───────────────────────── Hero ─────────────────────────

@Composable
private fun HomeHero(
    hero: () -> Channel?,
    program: () -> EpgProgram?,
    now: Long,
    onWatch: () -> Unit,
    onBrowse: () -> Unit,
    onLanguages: () -> Unit,
    watchFocus: FocusRequester,
    onFocused: () -> Unit,
) {
    val c = Rcx.colors
    val ch = hero()
    val prog = program()
    val windowH = LocalConfiguration.current.screenHeightDp.dp
    // Sized from the window: a 16:9 art area on the right (~58% of the content width), the hero never above
    // 62% of the window height; the text column takes what is left of the width.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val vPad = RcxDimens.s3
        val contentW = (maxWidth - RcxDimens.safeH * 2).coerceAtLeast(320.dp)
        val maxHeroH = (windowH * 0.62f).coerceAtLeast(240.dp)
        var artW = contentW * 0.58f
        var artH = artW * 9f / 16f
        if (artH + vPad * 2 > maxHeroH) { artH = (maxHeroH - vPad * 2).coerceAtLeast(120.dp); artW = artH * 16f / 9f }
        val heroHeight = artH + vPad * 2
        val textW = (contentW - artW - RcxDimens.s6).coerceAtLeast(260.dp)
        val edgeScrim = remember(c.bg) { Brush.horizontalGradient(0f to c.bg, 0.35f to c.bg.copy(alpha = 0.45f), 1f to Color.Transparent) }

        Box(Modifier.fillMaxWidth().height(heroHeight).background(c.bg)) {
            // Artwork: natural aspect inside a 16:9 slot, never stretched.
            Box(
                Modifier.align(Alignment.CenterEnd).padding(end = RcxDimens.safeH).size(artW, artH)
                    .clip(RoundedCornerShape(16.dp)).background(c.s1),
            ) {
                Crossfade(targetState = prog?.posterUrl, animationSpec = tween(RcxMotion.HeroCrossfade), label = "heroArt", modifier = Modifier.fillMaxSize()) { url ->
                    if (url != null) {
                        var ratio by remember(url) { mutableStateOf(0f) }
                        AsyncImage(
                            model = rememberRcxImageRequest(url, 960.dp, 540.dp, opaque = false, crossfadeMs = 150),
                            contentDescription = null,
                            contentScale = heroContentScale(ratio),
                            modifier = Modifier.fillMaxSize(),
                            onSuccess = { st ->
                                val sz = st.painter.intrinsicSize
                                ratio = if (sz.height > 0f && sz.height.isFinite() && sz.width.isFinite()) sz.width / sz.height else 0f
                            },
                        )
                    } else if (ch != null) {
                        ChannelPlate(ch.logoUrl, 200.dp, 112.dp, Modifier.align(Alignment.Center))
                    }
                }
                // Soft blend from the page background into the art's left edge.
                Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(artW * 0.3f).drawBehind { drawRect(edgeScrim) })
            }
            Column(
                Modifier.align(Alignment.CenterStart).fillMaxHeight()
                    .padding(start = RcxDimens.safeH, top = RcxDimens.s2, bottom = RcxDimens.s2).width(textW),
                verticalArrangement = Arrangement.Center,
            ) {
                @Suppress("UnusedCrossfadeTargetStateParameter")
                Crossfade(targetState = ch?.id to prog?.title, animationSpec = tween(RcxMotion.HeroCrossfade), label = "heroText") { _ ->
                    Column {
                        if (ch != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.background(c.live, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                                    Text(stringResource(R.string.home_hero_live), style = Rcx.type.caption, color = Color.White, maxLines = 1)
                                }
                                Spacer(Modifier.width(RcxDimens.s3))
                                ChannelPlate(ch.logoUrl, 64.dp, 36.dp)
                                Spacer(Modifier.width(RcxDimens.s3))
                                Text(ch.name, style = Rcx.type.callout, color = c.t2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            }
                            Spacer(Modifier.height(RcxDimens.s3))
                            Text(prog?.title ?: ch.name, style = Rcx.type.title1, color = c.tx, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (prog != null) {
                                Spacer(Modifier.height(RcxDimens.s1))
                                Text("${formatTime(prog.startMs)} – ${formatTime(prog.stopMs)}", style = Rcx.type.callout, color = c.t2, maxLines = 1)
                                RcxProgress(prog.progress(now), Modifier.padding(top = RcxDimens.s3).fillMaxWidth(0.8f), height = 4.dp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(RcxDimens.s4))
                Row(horizontalArrangement = Arrangement.spacedBy(RcxDimens.s3), modifier = Modifier.onFocusChanged { if (it.hasFocus) onFocused() }.focusGroup()) {
                    RcxButton(
                        stringResource(R.string.home_watch), onClick = onWatch, icon = Icons.Filled.PlayArrow, primary = true,
                        modifier = Modifier.focusRequester(watchFocus).rcxPrimaryFocus(), minHeight = 48.dp, fontSize = 18.sp,
                    )
                    RcxButton(stringResource(R.string.home_hero_browse), onClick = onBrowse, minHeight = 48.dp, fontSize = 18.sp)
                    RcxButton(stringResource(R.string.settings_channel_languages), onClick = onLanguages, minHeight = 48.dp, fontSize = 18.sp)
                }
            }
        }
    }
}

/** Crop only when the artwork is within ±6% of 16:9; otherwise (4:3, posters, unknown size) Fit, letterboxed. */
internal fun heroContentScale(ratio: Float): ContentScale {
    val wide = 16f / 9f
    return if (ratio > 0f && kotlin.math.abs(ratio - wide) / wide <= 0.06f) ContentScale.Crop else ContentScale.Fit
}

// ───────────────────────── Shelves ─────────────────────────

@Composable
private fun ShelfRow(
    shelf: Shelf,
    now: Long,
    epgData: () -> Map<String, List<EpgProgram>>,
    fetchEpg: Boolean,
    onFetch: (String) -> Unit,
    restoreCol: Int,
    onRestored: () -> Unit,
    onFocused: (Int, Channel) -> Unit,
    onClick: (Int, Channel) -> Unit,
) {
    val state = rememberLazyListState()
    val target = remember { FocusRequester() }
    if (restoreCol >= 0) {
        LaunchedEffect(restoreCol) {
            state.scrollToItem(restoreCol)
            withFrameNanos { }
            runCatching { target.requestFocus() }
            onRestored()
        }
    }
    Column {
        Text(
            shelfTitle(shelf), style = Rcx.type.title2, color = Rcx.colors.tx, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = RcxDimens.safeH, bottom = RcxDimens.s1),
        )
        LazyRow(
            state = state,
            modifier = Modifier.fillMaxWidth().focusRestorer().focusGroup(),
            // Bleed room above and below: the focused card lifts, scales and casts a shadow, the row clips.
            contentPadding = PaddingValues(horizontal = RcxDimens.safeH, vertical = RcxDimens.shelfBleed),
            horizontalArrangement = Arrangement.spacedBy(RcxDimens.shelfGap),
        ) {
            itemsIndexed(shelf.channels, key = { _, ch -> ch.id }, contentType = { _, _ -> "channelCard" }) { col, ch ->
                if (fetchEpg) LaunchedEffect(ch.id) { if (epgData()[ch.id].isNullOrEmpty()) onFetch(ch.id) }
                val prog = epgData()[ch.id]?.firstOrNull { it.startMs <= now && now < it.stopMs }
                ChannelShelfCard(
                    channel = ch, program = prog, now = now,
                    modifier = Modifier
                        .then(if (col == restoreCol) Modifier.focusRequester(target) else Modifier)
                        .onFocusChanged { if (it.hasFocus) onFocused(col, ch) },
                    onClick = { onClick(col, ch) },
                )
            }
        }
    }
}

@Composable
private fun shelfTitle(shelf: Shelf): String = when (shelf.kind) {
    ShelfKind.Recent -> stringResource(R.string.home_continue_watching)
    ShelfKind.Favourites -> stringResource(R.string.home_cat_favourites)
    ShelfKind.Category -> groupLabel(shelf.group)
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

private class FocusBox(var v: HomeFocus)
