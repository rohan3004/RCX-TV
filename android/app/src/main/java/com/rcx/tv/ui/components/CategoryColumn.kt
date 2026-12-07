package com.rcx.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.rcx.tv.R
import com.rcx.tv.data.CategoryPrefs
import com.rcx.tv.theme.Rcx
import com.rcx.tv.ui.main.Labels
import com.rcx.tv.ui.main.MainViewModel
import com.rcx.tv.ui.main.rcxLeftEdgeToRail
import com.rcx.tv.ui.main.rcxPrimaryFocus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Pseudo category of the guide: channels with Jio catch-up. */
const val CATEGORY_REPLAY = "__REPLAY__"

/** A category in the shared column. */
data class CategoryItem(val key: String, val label: String, val count: Int)

/** The name shown for a category key (a channel group or a pseudo category). */
fun categoryLabel(res: android.content.res.Resources, key: String): String =
    if (key == CATEGORY_REPLAY) res.getString(R.string.guide_cat_replay)
    else Labels.groupRes(key)?.let(res::getString) ?: com.rcx.tv.data.CustomPlaylist.displayGroup(key)

/**
 * The one category list of Live Channels and the TV Guide: All channels, Favourites, Recent, Replay (guide only,
 * pass [replayCount] = null elsewhere), then the channel groups, in the user's order from Settings (hidden ones
 * dropped). Counts come from the caller's already language-filtered channels.
 */
fun buildCategoryItems(
    res: android.content.res.Resources,
    groups: List<String>,
    counts: Map<String, Int>,
    allCount: Int,
    favouriteCount: Int,
    recentCount: Int,
    replayCount: Int?,
    prefs: CategoryPrefs,
): List<CategoryItem> {
    val list = buildList {
        add(CategoryItem(MainViewModel.GROUP_ALL, categoryLabel(res, MainViewModel.GROUP_ALL), allCount))
        if (favouriteCount > 0) add(CategoryItem(MainViewModel.GROUP_FAVORITES, categoryLabel(res, MainViewModel.GROUP_FAVORITES), favouriteCount))
        if (recentCount > 0) add(CategoryItem(MainViewModel.GROUP_RECENT, categoryLabel(res, MainViewModel.GROUP_RECENT), recentCount))
        if (replayCount != null && replayCount > 0) add(CategoryItem(CATEGORY_REPLAY, categoryLabel(res, CATEGORY_REPLAY), replayCount))
        groups.forEach { add(CategoryItem(it, categoryLabel(res, it), counts[it] ?: 0)) }
    }
    val byKey = list.associateBy { it.key }
    return prefs.arrange(list.map { it.key }, MainViewModel.GROUP_ALL).mapNotNull { byKey[it] }
}

private val ColumnWidth = 240.dp
private const val SELECT_DEBOUNCE_MS = 250L

/**
 * The left categories column of Live Channels and the TV Guide.
 *
 * Selection: focusing a row selects it after [SELECT_DEBOUNCE_MS] (scrolling the list does not thrash the
 * content). OK, or Right, selects at once and moves focus into the content through [enterContent]
 * (which returns true once focus moved; it is retried for a few frames while the new list composes).
 * Left goes to the rail.
 *
 * @param selectedFocus on the selected row, so Back from the content can return here.
 * @param primaryFocus marks the selected row as the page's primary target (where focus lands from the rail).
 * @param sources optional source rows (id, name) above the categories; OK picks one (never selects on focus).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun CategoryColumn(
    items: List<CategoryItem>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    selectedFocus: FocusRequester = remember { FocusRequester() },
    primaryFocus: Boolean = true,
    selectOnFocus: Boolean = true,
    contentAvailable: Boolean = true,
    enterContent: (() -> Boolean)? = null,
    sources: List<Pair<String, String>> = emptyList(),
    source: String = "",
    sourceCounts: Map<String, Int> = emptyMap(),
    onSource: (String) -> Unit = {},
) {
    val c = Rcx.colors
    val scope = rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val state = rememberLazyListState()
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentEnter by rememberUpdatedState(enterContent)
    var pending by remember { mutableStateOf<String?>(null) }

    // Focus settles on a row for a moment before it counts.
    LaunchedEffect(pending) {
        val p = pending ?: return@LaunchedEffect
        if (p == currentSelected) { pending = null; return@LaunchedEffect }
        delay(SELECT_DEBOUNCE_MS)
        currentOnSelect(p)
        pending = null
    }

    fun select(key: String): Boolean {
        pending = null
        if (key == currentSelected) return false
        currentOnSelect(key)
        return true
    }

    fun enter(changed: Boolean) {
        val enter = currentEnter ?: return
        scope.launch {
            if (changed) { androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { } }
            // The target may be one item that is not composed (e.g. the last channel far down All channels, or no
            // guide entry cell on screen): then fall back to a plain focus move right so Right never dead-ends.
            repeat(if (changed) 12 else 1) {
                androidx.compose.runtime.withFrameNanos { }
                if (runCatching { enter() }.getOrDefault(false)) return@launch
            }
            runCatching { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right) }
        }
    }

    // Late arrivals (Favourites after the channel list) shift keys; keep the selected row on screen.
    val selIndex = items.indexOfFirst { it.key == selected }
    LaunchedEffect(items.size, selIndex) {
        val vis = state.layoutInfo.visibleItemsInfo
        if (selIndex >= 0 && (vis.isEmpty() || selIndex <= vis.first().index || selIndex >= vis.last().index)) {
            state.scrollToItem((selIndex - 2).coerceAtLeast(0))
        }
    }

    Column(
        modifier
            .width(ColumnWidth)
            .fillMaxHeight()
            .rcxLeftEdgeToRail()
            .focusRestorer(selectedFocus)
            .onPreviewKeyEvent { e ->
                if (e.key == Key.DirectionRight && contentAvailable && currentEnter != null) {
                    if (e.type == KeyEventType.KeyDown) {
                        val focusedKey = pending
                        val changed = focusedKey != null && select(focusedKey)
                        enter(changed)
                    }
                    true
                } else false
            },
    ) {
        Text(
            stringResource(R.string.settings_categories),
            style = Rcx.type.caption, color = c.t3, maxLines = 1,
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
        )
        LazyColumn(state = state, modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (sources.size > 1) {
                items(sources, key = { "src:" + it.first }, contentType = { "source" }) { (id, label) ->
                    CategoryColumnRow(label, sourceCounts[id] ?: 0, id == source, onClick = { onSource(id) })
                }
                item(key = "src:divider", contentType = "divider") {
                    Box(Modifier.padding(vertical = 6.dp, horizontal = 8.dp).fillMaxWidth().height(1.dp).background(c.line))
                }
            }
            items(items, key = { it.key }, contentType = { "category" }) { cat ->
                val isSelected = cat.key == selected
                CategoryColumnRow(
                    cat.label, cat.count, isSelected,
                    onClick = {
                        val changed = select(cat.key)
                        if (contentAvailable) enter(changed)
                    },
                    modifier = Modifier
                        .then(if (isSelected) Modifier.focusRequester(selectedFocus) else Modifier)
                        .then(if (isSelected && primaryFocus) Modifier.rcxPrimaryFocus() else Modifier)
                        .onFocusChanged {
                            if (selectOnFocus && it.isFocused && cat.key != currentSelected) pending = cat.key
                            else if (it.isFocused) pending = null
                        },
                )
            }
        }
    }
}

/** One plain-text row: selected = amber text + 3 dp amber bar; focused = solid s2 fill, white text, 1.02 scale. */
@Composable
private fun CategoryColumnRow(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Rcx.colors
    RcxClickable(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(8.dp),
        container = androidx.compose.ui.graphics.Color.Transparent,
        focusedContainer = c.s2,
        focusedScale = 1.02f,
    ) { focused ->
        if (selected) {
            Box(Modifier.align(Alignment.CenterStart).width(3.dp).height(28.dp).background(c.acc, RoundedCornerShape(2.dp)))
        }
        Row(
            Modifier.fillMaxWidth().align(Alignment.CenterStart).padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = Rcx.type.body.copy(fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal),
                color = if (focused) c.tx else if (selected) c.acc else c.t2,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Text(count.toString(), style = Rcx.type.caption, color = c.t3, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
        }
    }
}
