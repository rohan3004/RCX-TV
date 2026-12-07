package com.rcx.tv.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import com.rcx.tv.ui.main.rcxPrimaryFocus
import com.rcx.tv.ui.main.rcxLeftEdgeToRail
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.rcx.tv.R
import com.rcx.tv.theme.LocalReduceMotion
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.RcxMotion
import com.rcx.tv.theme.rcxEnter
import com.rcx.tv.theme.rcxPanel
import com.rcx.tv.ui.components.KeyHint
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.RcxClock

/** One settings row, built as data by [SettingsScreen] so both the phone list and the two-pane layout render it. */
internal sealed interface SRow {
    val key: String

    data class Section(val title: String) : SRow {
        override val key get() = "section:$title"
    }

    class Item(
        override val key: String,
        val label: String,
        val value: String,
        val description: String? = null,
        val onClick: () -> Unit,
    ) : SRow
}

/** Inline choice shown as a segmented control (2 to 3 short options) instead of opening a picker. */
internal class Seg(val options: List<Pair<String, String>>, val selected: String, val onSelect: (String) -> Unit)

private class Group(val title: String, val items: List<SRow.Item>)

private fun List<SRow>.toGroups(): List<Group> {
    val out = ArrayList<Group>()
    var title: String? = null
    var cur = ArrayList<SRow.Item>()
    for (r in this) when (r) {
        is SRow.Section -> { title?.let { if (cur.isNotEmpty()) out += Group(it, cur) }; title = r.title; cur = ArrayList() }
        is SRow.Item -> cur += r
    }
    title?.let { if (cur.isNotEmpty()) out += Group(it, cur) }
    return out
}

private val DetailShape = RoundedCornerShape(16.dp)
private val SidebarShape = RoundedCornerShape(24.dp)

/**
 * Settings for TV, tablet and landscape phone: a solid sidebar of groups and a detail pane of large rows.
 * Focus on a group shows its rows at once (content fades and settles in); OK or D-pad right moves into them.
 */
@Composable
internal fun SettingsTwoPane(
    rows: List<SRow>,
    toggles: Map<String, Boolean>,
    segments: Map<String, Seg>,
    now: Long,
    initialGroupFocus: FocusRequester,
    rowFocus: Map<String, FocusRequester>,
    modifier: Modifier = Modifier,
) {
    val c = Rcx.colors
    val groups = remember(rows) { rows.toGroups() }
    var selectedTitle by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(groups.firstOrNull()?.title.orEmpty()) }
    val selected = groups.firstOrNull { it.title == selectedTitle } ?: groups.firstOrNull()
    val detailFocus = remember { FocusRequester() }
    val sidebarFocus = remember { FocusRequester() }
    var detailHasFocus by remember { androidx.compose.runtime.mutableStateOf(false) }
    // Back inside the detail pane returns to the sidebar (then the shell sends it to the rail, then Home).
    androidx.activity.compose.BackHandler(enabled = detailHasFocus) { runCatching { sidebarFocus.requestFocus() } }

    Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        // Sidebar
        Column(
            Modifier.width(340.dp).fillMaxHeight().rcxPanel(SidebarShape, c.s1).padding(horizontal = 14.dp, vertical = 20.dp),
        ) {
            Text(
                stringResource(R.string.common_settings), style = Rcx.type.title2, color = c.tx,
                modifier = Modifier.padding(start = 14.dp, bottom = 14.dp), maxLines = 1,
            )
            LazyColumn(Modifier.weight(1f).focusRequester(sidebarFocus).focusRestorer().rcxLeftEdgeToRail(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(groups, key = { it.title }) { g ->
                    val isSel = g.title == selected?.title
                    val label = if (g.items.firstOrNull()?.key == "hw") stringResource(R.string.settings_group_problems) else g.title
                    val src = remember { MutableInteractionSource() }
                    val focused by src.collectIsFocusedAsState()
                    LaunchedEffect(focused) { if (focused) selectedTitle = g.title }
                    val bar by animateFloatAsState(if (isSel) 1f else 0f, RcxMotion.focusSpec(isSel, LocalReduceMotion.current), label = "bar")
                    RcxClickable(
                        onClick = { runCatching { detailFocus.requestFocus() } },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .then(if (g === groups.first()) Modifier.focusRequester(initialGroupFocus) else Modifier)
                            // Where focus lands when the user enters the page from the rail: the selected group.
                            .then(if (isSel) Modifier.rcxPrimaryFocus() else Modifier),
                        shape = RoundedCornerShape(14.dp),
                        container = Color.Transparent,
                        focusedScale = 1.03f,
                        interactionSource = src,
                    ) { f ->
                        Box(
                            Modifier.matchParentSize().graphicsLayer { alpha = if (f) 0f else bar }.background(c.s2, RoundedCornerShape(14.dp)),
                        )
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.width(4.dp).height(22.dp).graphicsLayer { alpha = if (f) 0f else bar; scaleY = 0.4f + 0.6f * bar }
                                    .background(c.acc, CircleShape),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                label, style = Rcx.type.headline.copy(fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium),
                                color = if (f) c.invTx else if (isSel) c.tx else c.t2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
                            Spacer(Modifier.height(10.dp))
                KeyHint(
                    listOf(stringResource(R.string.settings_hint_ok_key) to stringResource(R.string.settings_hint_change),
                        stringResource(R.string.common_back) to stringResource(R.string.settings_hint_close)),
                    modifier = Modifier.padding(start = 14.dp),
                )
            
        }

        // Detail
        Column(Modifier.weight(1f).fillMaxHeight().onFocusChanged { detailHasFocus = it.hasFocus }) {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    selected?.title.orEmpty(), style = Rcx.type.title1, color = c.tx, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).rcxEnter(selected?.title, offset = 8.dp),
                )
            }
            val listState = rememberLazyListState()
            LaunchedEffect(selected?.title) { listState.scrollToItem(0) }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().rcxEnter(selected?.title, offset = 14.dp).focusRequester(detailFocus).focusRestorer(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp, top = 4.dp),
            ) {
                items(selected?.items.orEmpty(), key = { it.key }) { r ->
                    val mod = rowFocus[r.key]?.let { Modifier.focusRequester(it) } ?: Modifier
                    val seg = segments[r.key]
                    when {
                        seg != null -> SegmentedRow(r.label, r.description, seg)
                        else -> PaneRow(r, toggles[r.key], r.key == "signout", mod)
                    }
                }
            }
        }
    }
}

@Composable
private fun PaneRow(r: SRow.Item, on: Boolean?, destructive: Boolean, modifier: Modifier) {
    val c = Rcx.colors
    RcxClickable(
        onClick = r.onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 76.dp),
        shape = DetailShape,
        container = c.s1,
        focusedScale = 1.02f,
    ) { f ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    r.label, style = Rcx.type.headline,
                    color = when { f -> c.invTx; destructive -> c.error; else -> c.tx }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (!r.description.isNullOrBlank()) {
                    Text(
                        r.description, style = Rcx.type.callout,
                        color = if (f) c.invTx.copy(alpha = 0.72f) else c.t2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(20.dp))
            if (on != null) {
                RcxSwitch(on, f)
            } else {
                if (r.value.isNotEmpty()) Text(
                    r.value, style = Rcx.type.callout, color = if (f) c.invTx else c.t2,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 320.dp),
                )
                if (!destructive && r.value.isNotEmpty()) {
                    Spacer(Modifier.width(10.dp))
                    Text("›", style = Rcx.type.title3, color = if (f) c.invTx else c.t3)
                }
            }
        }
    }
}

/** iOS-style switch: the knob slides (translation) and the track colour fades. Both read inside draw/graphics lambdas. */
@Composable
internal fun RcxSwitch(on: Boolean, rowFocused: Boolean) {
    val c = Rcx.colors
    val reduce = LocalReduceMotion.current
    val p by animateFloatAsState(if (on) 1f else 0f, androidx.compose.animation.core.tween(if (reduce) 0 else 180, easing = RcxMotion.Decelerate), label = "switch")
    val trackOff = if (rowFocused) c.invTx.copy(alpha = 0.25f) else c.tx.copy(alpha = 0.22f)
    val trackOn = c.acc
    Box(
        Modifier.size(width = 58.dp, height = 34.dp).drawBehind {
            drawRoundRect(androidx.compose.ui.graphics.lerp(trackOff, trackOn, p), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
        },
    ) {
        Box(
            Modifier.padding(3.dp).size(28.dp)
                .graphicsLayer { translationX = p * 24.dp.toPx() }
                .background(Color.White, CircleShape),
        )
    }
}

@Composable
private fun SegmentedRow(label: String, description: String?, seg: Seg) {
    val c = Rcx.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 76.dp).background(c.s1, DetailShape)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = Rcx.type.headline, color = c.tx, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!description.isNullOrBlank()) Text(description, style = Rcx.type.callout, color = c.t2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(20.dp))
        Row(
            Modifier.background(c.s2, RoundedCornerShape(14.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            seg.options.forEach { (value, text) ->
                val isSel = value == seg.selected
                val reduce = LocalReduceMotion.current
                val a by animateFloatAsState(if (isSel) 1f else 0f, RcxMotion.focusSpec(isSel, reduce), label = "seg")
                RcxClickable(
                    onClick = { seg.onSelect(value) },
                    modifier = Modifier.heightIn(min = 44.dp),
                    shape = RoundedCornerShape(11.dp),
                    container = Color.Transparent,
                    focusedScale = 1.04f,
                ) { f ->
                    Box(Modifier.matchParentSize().graphicsLayer { alpha = if (f) 0f else a }.background(c.acc, RoundedCornerShape(11.dp)))
                    Text(
                        text, style = Rcx.type.callout.copy(fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium),
                        color = when { f -> c.invTx; isSel -> c.accTx; else -> c.t2 },
                        maxLines = 1, modifier = Modifier.align(Alignment.Center).padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}
