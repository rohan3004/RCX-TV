package com.rcx.tv.ui.search

import com.rcx.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.rcx.tv.theme.LocalReduceMotion
import com.rcx.tv.theme.rcxEnter
import com.rcx.tv.theme.rcxPanel
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import com.rcx.tv.ui.main.rcxPrimaryFocus
import com.rcx.tv.ui.main.rcxLeftEdgeToRail
import com.rcx.tv.ui.main.LocalRailEntry
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.rcx.tv.data.Channel
import com.rcx.tv.theme.Rcx
import com.rcx.tv.ui.components.ChannelPlate
import com.rcx.tv.ui.components.JText
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.RcxButton
import com.rcx.tv.ui.components.RcxClock
import com.rcx.tv.ui.components.formatTime
import com.rcx.tv.ui.components.KeyHint
import com.rcx.tv.ui.components.numberStyle
import com.rcx.tv.ui.components.rememberMinuteClock
import com.rcx.tv.ui.components.textStyle
import com.rcx.tv.ui.main.MainViewModel

/**
 * Simple, D-pad-friendly channel search over the (collapsed) channel list. Focus lands on the input
 * so the leanback IME opens immediately; results filter live by name so the user rarely types a full
 * word. Selecting a result opens it in the player against the full channel list.
 */
@Composable
fun SearchScreen(
    viewModel: MainViewModel,
    onOpenGuide: (() -> Unit)? = null,
    onChannelClick: (Int, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Rcx.colors
    val reduceMotion = LocalReduceMotion.current
    val displayChannels by viewModel.displayChannels.collectAsState()
    val rawAllChannels by viewModel.allChannels.collectAsState()

    var globalSearch by rememberSaveable { mutableStateOf(true) }

    val activeChannels = remember(globalSearch, rawAllChannels, displayChannels) {
        if (globalSearch && rawAllChannels.isNotEmpty()) rawAllChannels.sortedBy { it.channelNumber } else displayChannels
    }
    val indexMap = remember(activeChannels) { activeChannels.withIndex().associate { (i, c) -> c.id to i } }

    val allSorted = remember(rawAllChannels, displayChannels) {
        (if (rawAllChannels.isNotEmpty()) rawAllChannels else displayChannels).sortedBy { it.channelNumber }
    }
    val globalIndexMap = remember(allSorted) { allSorted.withIndex().associate { (i, c) -> c.id to i } }

    val context = androidx.compose.ui.platform.LocalContext.current
    val rcxRes = androidx.compose.ui.platform.LocalResources.current
    val settings = remember { com.rcx.tv.data.SettingsManager(context) }
    val recentIds by settings.recentChannelsFlow.collectAsState(initial = emptyList())
    val favoriteOrder by viewModel.favoriteOrder.collectAsState()

    // Persistent favorites & recents: resolve against all channels so channels in other languages are preserved
    val globalPool = remember(rawAllChannels, displayChannels) {
        if (rawAllChannels.isNotEmpty()) rawAllChannels else displayChannels
    }
    val byId = remember(globalPool) { globalPool.associateBy { it.id } }
    val recents = remember(recentIds, byId) { recentIds.mapNotNull { byId[it] } }
    val favourites = remember(favoriteOrder, byId) { favoriteOrder.mapNotNull { byId[it] } }

    fun playChannel(ch: Channel) {
        if (globalSearch) {
            val idx = indexMap[ch.id] ?: globalIndexMap[ch.id] ?: 0
            onChannelClick(idx, MainViewModel.GROUP_ALL_GLOBAL)
        } else {
            val idx = indexMap[ch.id]
            if (idx != null) {
                onChannelClick(idx, null)
            } else {
                val gIdx = globalIndexMap[ch.id] ?: 0
                onChannelClick(gIdx, MainViewModel.GROUP_ALL_GLOBAL)
            }
        }
    }

    var fieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    val query = fieldValue.text
    val toRail = LocalRailEntry.current
    val results = remember(query, activeChannels) {
        val q = query.trim()
        if (q.isEmpty()) emptyList()
        else activeChannels.filter { ch ->
            // Match the representative's name, or any collapsed language variant's name, so a hidden
            // feed like "Colors Kannada" is still findable via its "Colors" tile.
            ch.name.contains(q, ignoreCase = true) ||
                viewModel.variantsFor(ch.id).any { it.channel.name.contains(q, ignoreCase = true) }
        }.distinctBy { it.id }.take(150)
    }

    // "Shows": current/next programme titles from the guide already loaded (EPG mode only), debounced
    // and matched off the main thread so typing stays smooth on weak boxes.
    val epgMode by settings.epgModeFlow.collectAsState(initial = false)
    val epgData by viewModel.epgData.collectAsState()
    val scopeById = remember(activeChannels) { activeChannels.associateBy { it.id } }
    var shows by remember { mutableStateOf(emptyList<ShowHit>()) }
    val now = rememberMinuteClock()
    LaunchedEffect(query, epgMode, epgData, scopeById, now) {
        if (!epgMode || query.isBlank()) { shows = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(250)
        shows = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            matchShows(query, scopeById, epgData, System.currentTimeMillis())
        }
    }

    // Voice search: the system speech recogniser, Indian English with Hindi (primary when the app is in Hindi).
    val speakPrompt = stringResource(R.string.search_speak_prompt)
    val voiceIntent = remember(speakPrompt) {
        val hi = java.util.Locale.getDefault().language == "hi"
        android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, if (hi) "hi-IN" else "en-IN")
            // RecognizerIntent.EXTRA_EXTRA_ADDITIONAL_LANGUAGES (API 33); older recognisers ignore it.
            .putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", arrayOf(if (hi) "en-IN" else "hi-IN"))
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, speakPrompt)
            .putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }
    val canSpeak = remember(voiceIntent) {
        runCatching { context.packageManager.queryIntentActivities(voiceIntent, 0).isNotEmpty() }.getOrDefault(false)
    }
    val voiceLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            ?.takeIf { it.isNotBlank() }?.let { fieldValue = TextFieldValue(it, TextRange(it.length)) }
    }
    fun speak() { runCatching { voiceLauncher.launch(voiceIntent) } }

    var fieldFocused by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // Opened by the remote's Search / mic key (from Home or the player): listen instead of typing. Keyed on
    // the request, so it also fires when the Search tab is already on screen (phone), and only once.
    val voiceReq = viewModel.voiceRequestAt.longValue
    fun voiceJustAsked() = canSpeak && System.currentTimeMillis() - viewModel.voiceRequestAt.longValue < 3_000
    LaunchedEffect(voiceReq) { if (voiceReq != 0L && voiceJustAsked()) speak() }
    LaunchedEffect(Unit) {
        runCatching { fieldFocus.requestFocus() }
        if (voiceJustAsked()) return@LaunchedEffect
        kotlinx.coroutines.delay(50)
        keyboard?.show() // TV: focus alone doesn't open the on-screen keyboard
    }

    // Hold OK / long-press on a result: Watch, and "Replay earlier shows" for catch-up channels.
    var menuChannel by remember { mutableStateOf<Channel?>(null) }
    menuChannel?.let { ch ->
        val actions = buildList {
            add(com.rcx.tv.ui.main.ChannelAction(rcxRes.getString(R.string.home_watch)) { playChannel(ch) })
            if (ch.isCatchup && onOpenGuide != null) add(com.rcx.tv.ui.main.ChannelAction(rcxRes.getString(R.string.home_action_replay_earlier), rcxRes.getString(R.string.home_action_replay_earlier_note)) {
                viewModel.requestGuideFocus(ch.id)
                onOpenGuide()
            })
        }
        com.rcx.tv.ui.main.ChannelActionsDialog(ch, actions) { menuChannel = null }
    }

    val tileW = 176.dp
    Column(
        modifier = modifier
            .fillMaxSize()
            // The remote's Search / mic key while on this screen: start voice search (or go to the field).
            .onPreviewKeyEvent { e ->
                val code = e.nativeKeyEvent.keyCode
                if (code != android.view.KeyEvent.KEYCODE_SEARCH && code != android.view.KeyEvent.KEYCODE_VOICE_ASSIST) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                    if (canSpeak) speak() else runCatching { fieldFocus.requestFocus() }
                }
                true
            }
            .background(c.bg)
            .padding(
                horizontal = 48.dp,
                vertical = 27.dp
            )
    ) {
        Text(stringResource(R.string.search_title), style = Rcx.type.title2, color = c.tx, maxLines = 1)
        Spacer(Modifier.height(16.dp))

        // ─── Search field: one large solid pill, amber ring while it has focus ───
        val fieldShape = RoundedCornerShape(percent = 50)
        val ring by animateColorAsState(if (fieldFocused) c.acc else Color.Transparent, tween(if (reduceMotion) 0 else 160), label = "searchRing")
        Row(modifier = Modifier.rcxLeftEdgeToRail(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .widthIn(max = 880.dp)
                    .fillMaxWidth()
                    .heightIn(min = 72.dp)
                    .rcxPanel(fieldShape, c.s2)
                    .border(2.dp, ring, fieldShape)
                    .padding(horizontal = 28.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = if (fieldFocused) c.acc else c.t2, modifier = Modifier.size(32.dp))
                Spacer(modifier = Modifier.width(16.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(stringResource(R.string.search_placeholder), style = Rcx.type.title3, color = c.t3, maxLines = 1)
                    }
                    BasicTextField(
                        value = fieldValue,
                        onValueChange = { fieldValue = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            // Left moves the cursor; at position 0 (or an empty field) it opens the rail.
                            .onPreviewKeyEvent { e ->
                                if (e.key == Key.DirectionLeft && fieldValue.selection.collapsed && fieldValue.selection.start == 0) {
                                    if (e.type == KeyEventType.KeyDown) toRail()
                                    true
                                } else false
                            }
                            .onFocusChanged { fieldFocused = it.hasFocus }
                            .focusRequester(fieldFocus)
                            .rcxPrimaryFocus()
                            .focusable(),
                        textStyle = (Rcx.type.title3).copy(color = c.tx),
                        cursorBrush = SolidColor(c.acc),
                        singleLine = true,
                        // "Search" on the keyboard closes it and moves to the first result.
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            keyboard?.hide()
                            if (results.isNotEmpty() || shows.isNotEmpty()) runCatching { firstResultFocus.requestFocus() }
                        })
                    )
                }
            }
            if (canSpeak) {
                Spacer(Modifier.width(12.dp))
                RcxButton(
                    text = stringResource(R.string.search_speak),
                    onClick = { speak() },
                    icon = ImageVector.vectorResource(R.drawable.ic_mic),
                    fontSize = Rcx.type.callout.fontSize,
                    minHeight = 72.dp,
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // ─── Scope: all channels, or only the active languages ───
        Row(modifier = Modifier.rcxLeftEdgeToRail(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ScopeChip(stringResource(R.string.search_scope_global), globalSearch) { globalSearch = true }
            ScopeChip(stringResource(R.string.search_scope_filtered), !globalSearch) { globalSearch = false }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Shelves, in the owner's order: results, shows, Recently watched, Favourites.
        val q = query.trim()
        if (q.isNotEmpty() && results.isEmpty() && shows.isEmpty() && recents.isEmpty() && favourites.isEmpty()) {
            CenterNote(stringResource(R.string.search_no_match, q), Modifier.weight(1f))
        } else if (q.isEmpty() && recents.isEmpty() && favourites.isEmpty()) {
            CenterNote(stringResource(R.string.search_type_hint), Modifier.weight(1f))
        } else {
            // The tile the keyboard's "Search" key jumps to: the first tile of the first shelf shown.
            val firstKey = when {
                q.isNotEmpty() && results.isNotEmpty() -> "r:${results[0].id}"
                q.isNotEmpty() && shows.isNotEmpty() -> showKey(shows[0])
                recents.isNotEmpty() -> "w:${recents[0].id}"
                else -> favourites.firstOrNull()?.let { "f:${it.id}" }
            }
            // Start every new query (and the empty state) at the top so shelf titles are visible.
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(q, recents.size, favourites.size) { listState.scrollToItem(0) }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().rcxEnter(q.isEmpty()).focusRestorer(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                fun shelf(tag: String, title: String, list: List<Channel>) {
                    if (list.isEmpty()) return
                    item(key = "shelf:$tag", contentType = "shelf") {
                        Column {
                            ShelfTitle(title)
                            LazyRow(
                                modifier = Modifier.rcxLeftEdgeToRail().focusRestorer(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                            ) {
                                items(items = list, key = { "$tag:${it.id}" }, contentType = { "tile" }) { channel ->
                                    ChannelTile(
                                        channel = channel,
                                        width = tileW,
                                        modifier = if ("$tag:${channel.id}" == firstKey) Modifier.focusRequester(firstResultFocus) else Modifier,
                                        onClick = { playChannel(channel) },
                                        onLongClick = { menuChannel = channel },
                                    )
                                }
                            }
                        }
                    }
                }
                if (q.isNotEmpty()) {
                    if (results.isEmpty() && shows.isEmpty()) item(key = "none", contentType = "note") {
                        Text(stringResource(R.string.search_no_match, q), style = Rcx.type.body, color = c.t2, modifier = Modifier.padding(12.dp))
                    }
                    shelf("r", context.resources.getQuantityString(R.plurals.search_results, results.size, results.size), results)
                    if (shows.isNotEmpty()) item(key = "shelf:s", contentType = "shelf") {
                        Column {
                            ShelfTitle(stringResource(R.string.search_shows))
                            LazyRow(
                                modifier = Modifier.rcxLeftEdgeToRail().focusRestorer(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                            ) {
                                items(items = shows, key = { showKey(it) }, contentType = { "show" }) { hit ->
                                    ShowTile(
                                        hit = hit,
                                        width = 340.dp,
                                        modifier = if (showKey(hit) == firstKey) Modifier.focusRequester(firstResultFocus) else Modifier,
                                        onClick = { playChannel(hit.channel) },
                                        onLongClick = { menuChannel = hit.channel },
                                    )
                                }
                            }
                        }
                    }
                }
                shelf("w", rcxRes.getString(R.string.search_recently_watched), recents)
                shelf("f", rcxRes.getString(R.string.search_favourites), favourites)
            }
        }

                    Spacer(Modifier.height(6.dp))
            KeyHint(listOfNotNull(
                stringResource(R.string.nav_key_ok) to stringResource(R.string.nav_hint_watch),
                stringResource(R.string.nav_key_hold_ok) to stringResource(R.string.nav_hint_options),
                stringResource(R.string.nav_key_down) to stringResource(R.string.nav_hint_results),
                if (canSpeak) stringResource(R.string.search_key_search) to stringResource(R.string.search_hint_speak) else null,
                stringResource(R.string.nav_key_back) to stringResource(R.string.nav_hint_close_search),
            ))
        
    }
}

@Composable
private fun ShelfTitle(title: String) {
    Text(title, style = Rcx.type.callout.copy(fontWeight = FontWeight.SemiBold), color = Rcx.colors.t2,
        modifier = Modifier.padding(start = 6.dp, top = 4.dp), maxLines = 1)
}

@Composable
private fun CenterNote(text: String, modifier: Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(text, style = Rcx.type.body, color = Rcx.colors.t2, textAlign = TextAlign.Center)
    }
}

/** Pill chip: filled amber when selected, quiet fill otherwise; focus turns it solid like every other control. */
@Composable
private fun ScopeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = Rcx.colors
    RcxClickable(
        onClick = onClick,
        shape = RoundedCornerShape(percent = 50),
        container = if (selected) c.acc else c.s1,
        focusedContainer = c.inv,
        focusedScale = 1.05f,
    ) { focused ->
        Text(
            label,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 7.dp),
            style = Rcx.type.caption.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = if (focused) c.invTx else if (selected) c.accTx else c.t2,
            maxLines = 1,
        )
    }
}

/** A shelf tile: the logo plate, then number and name, then the category. Focus lifts and turns it solid. */
@Composable
private fun ChannelTile(channel: Channel, width: Dp, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = Rcx.colors
    val inner = width - 16.dp
    RcxClickable(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.width(width),
        shape = RoundedCornerShape(14.dp),
        focusedScale = 1.06f,
    ) { focused ->
        Column(Modifier.padding(8.dp)) {
            ChannelPlate(channel.logoUrl, inner, inner * 9 / 16)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (channel.channelNumber > 0) {
                    Text(
                        channel.channelNumber.toString(),
                        style = Rcx.type.caption.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Bold),
                        color = if (focused) c.invTx else c.acc, maxLines = 1,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    channel.name, style = Rcx.type.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = if (focused) c.invTx else c.tx, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                com.rcx.tv.ui.main.groupLabel(channel.group), style = Rcx.type.caption.copy(fontWeight = FontWeight.Normal),
                color = if (focused) c.invTx.copy(alpha = 0.75f) else c.t2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun showKey(h: ShowHit) = "s:${h.channel.id}:${h.program.startMs}"

/** A "Shows" tile: logo plate, show title, then "Channel, on till 9:00 PM" / "Channel, starts 9:00 PM". */
@Composable
private fun ShowTile(hit: ShowHit, width: Dp, modifier: Modifier, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = Rcx.colors
    RcxClickable(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.width(width),
        shape = RoundedCornerShape(14.dp),
        focusedScale = 1.04f,
    ) { focused ->
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChannelPlate(hit.channel.logoUrl, 80.dp, 45.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    hit.program.title, style = Rcx.type.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = if (focused) c.invTx else c.tx, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (hit.live) stringResource(R.string.search_show_now, hit.channel.name, formatTime(hit.program.stopMs))
                    else stringResource(R.string.search_show_next, hit.channel.name, formatTime(hit.program.startMs)),
                    style = Rcx.type.caption.copy(fontWeight = FontWeight.Normal),
                    color = if (focused) c.invTx.copy(alpha = 0.75f) else c.t2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
