package com.rcx.tv.ui.main

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.tv.material3.Text
import com.rcx.tv.R
import com.rcx.tv.theme.LocalReduceMotion
import com.rcx.tv.theme.Rcx
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.formatAmPm
import com.rcx.tv.ui.components.formatTimeShort
import com.rcx.tv.ui.components.rememberMinuteClock

/** Width of the collapsed icon rail; every screen inside the shell starts this far from the left edge. */
private val RailCollapsed = 72.dp
private val RailExpanded = 248.dp

/**
 * TV shell: a vertical navigation rail on the left edge. Collapsed it is an icon strip that stays reserved
 * ([RailCollapsed]) so content never shifts; with focus it expands OVER the content, on a left-to-right
 * black scrim (about 55% fading out over ~200dp) so it reads on any background.
 *
 * Key policy: Left from the content goes to the rail (current tab), Up/Down stay inside the rail, Right
 * enters the content (where it last had focus). Back: dialogs / panes first (they register later and win),
 * then content -> rail, then rail -> Home. On Home Back is left unhandled and the activity finishes.
 */
@Composable
fun TvShell(
    selected: TvTab,
    tabs: List<TvTab>,
    onSelect: (TvTab) -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val current = effectiveTab(selected, tabs)
    val selectedFocus = remember { FocusRequester() }
    val contentFocus = remember { FocusRequester() }
    var railHasFocus by remember { mutableStateOf(false) }
    // Set when the user leaves the rail with Right/OK so it collapses at once, before focus has landed.
    var collapsed by remember { mutableStateOf(false) }
    // Bumped to ask the shell to move focus into the content (retried until the content has a target).
    var enterContent by remember { mutableIntStateOf(0) }
    var exitOpen by remember { mutableStateOf(false) }
    val expanded = railHasFocus && !collapsed
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val reduce = LocalReduceMotion.current
    val dim by animateFloatAsState(if (expanded) 0.45f else 0f, if (reduce) tween(0) else tween(180), label = "railDim")
    // Content Back -> rail (not on Home: there Back quits). Rail Back -> Home tab.
    BackHandler(enabled = !railHasFocus && current != TvTab.Home) { runCatching { selectedFocus.requestFocus() } }
    BackHandler(enabled = railHasFocus && current != TvTab.Home) { onSelect(TvTab.Home) }

    // Move focus into the content: its restorer target first, then a geometric Right hop as a fallback.
    // Retries for a few frames so a tab that was just selected (content not composed yet) still gets focus.
    LaunchedEffect(enterContent) {
        if (enterContent == 0) return@LaunchedEffect
        repeat(12) { attempt ->
            withFrameNanos { }
            if (runCatching { contentFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            if (attempt >= 2) {
                exitOpen = true
                withFrameNanos { }
                val moved = focusManager.moveFocus(FocusDirection.Right)
                exitOpen = false
                if (moved) return@LaunchedEffect
            }
        }
    }

    val numberPad = rememberChannelNumberPad() // Menu key: quick channel number pad (ChannelNumberPad.kt)
    Box(
        Modifier.fillMaxSize().background(Rcx.colors.bg)
            .onKeyEvent { e ->
                if (numberPad.onKey(e)) return@onKeyEvent true
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> {
                        if (railHasFocus) return@onKeyEvent true
                        // Content handlers (guide, text fields) saw the key first. Left that nothing in the
                        // content can take goes to the rail; a geometric hop into the rail is normalised to the current tab.
                        val moved = focusManager.moveFocus(FocusDirection.Left)
                        scope.launch {
                            withFrameNanos { }
                            if (!moved || railHasFocus) runCatching { selectedFocus.requestFocus() }
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        val blurNow = expanded && Build.VERSION.SDK_INT >= 31
        Box(
            Modifier.fillMaxSize().padding(start = RailCollapsed)
                .then(if (blurNow) Modifier.blur(16.dp) else Modifier)
                .focusRequester(contentFocus).focusRestorer(),
        ) { content(Modifier) }
        // Dark scrim over the content (the only blur fallback below API 31). Alpha-only animation.
        Box(Modifier.fillMaxSize().drawBehind { if (dim > 0f) drawRect(Color.Black, alpha = dim) })
        NavRail(
            current, tabs,
            onSelect = { tab ->
                collapsed = true
                if (tab != current) onSelect(tab)
                enterContent++
            },
            expanded = expanded, selectedFocus = selectedFocus, exitOpen = exitOpen,
            onRailFocus = {
                railHasFocus = it
                if (it) collapsed = false
            },
            onRight = {
                collapsed = true
                enterContent++
            },
            modifier = Modifier.align(Alignment.CenterStart),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NavRail(
    selected: TvTab,
    tabs: List<TvTab>,
    onSelect: (TvTab) -> Unit,
    expanded: Boolean,
    selectedFocus: FocusRequester,
    exitOpen: Boolean,
    onRailFocus: (Boolean) -> Unit,
    onRight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Rcx.colors
    val reduce = LocalReduceMotion.current
    val width by animateDpAsState(if (expanded) RailExpanded else RailCollapsed, if (reduce) tween(0) else tween(180), label = "railW")
    val labelAlpha by animateFloatAsState(if (expanded) 1f else 0f, if (reduce) tween(0) else tween(140), label = "railLabel")
    val scrimAlpha by animateFloatAsState(if (expanded) 0.55f else 0.4f, if (reduce) tween(0) else tween(180), label = "railScrim")
    val surface = c.s1
    val scrimBrush = remember { Brush.horizontalGradient(listOf(Color.Black, Color.Transparent)) }
    val now = rememberMinuteClock()
    Box(modifier.fillMaxHeight().width(RailExpanded.coerceAtLeast(200.dp))) {
        // The drop: black on the left edge fading to transparent over ~200dp (past the rail when expanded).
        Box(Modifier.fillMaxHeight().width(width + 24.dp).drawBehind { drawRect(scrimBrush, alpha = scrimAlpha) })
        Column(
            Modifier
                .fillMaxHeight().width(width).clipToBounds()
                .background(surface)
                .padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 24.dp)
                .onFocusChanged { onRailFocus(it.hasFocus) }
                // Right is handled before the items see it: collapse and move focus into the content.
                .onPreviewKeyEvent { e ->
                    if (e.key == Key.DirectionRight) {
                        if (e.type == KeyEventType.KeyDown) onRight()
                        true
                    } else false
                }
                // Entering the rail from anywhere lands on the current tab; Up/Down/Left never leave it
                // (exit is opened only for the shell's own Right fallback).
                .focusProperties { enter = { selectedFocus }; exit = { if (exitOpen) FocusRequester.Default else FocusRequester.Cancel } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Image(
                painterResource(R.drawable.rcx_mark), contentDescription = stringResource(R.string.app_name),
                colorFilter = ColorFilter.tint(c.tx),
                modifier = Modifier.padding(start = 10.dp, bottom = 12.dp).size(36.dp),
            )
            tabs.forEach { tab ->
                val sel = tab == selected
                RcxClickable(
                    onClick = { onSelect(tab) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).then(if (sel) Modifier.focusRequester(selectedFocus) else Modifier),
                    shape = RoundedCornerShape(14.dp),
                    container = if (sel) c.s2 else Color.Transparent,
                ) { focused ->
                    if (sel && !focused) {
                        Box(Modifier.align(Alignment.CenterStart).width(4.dp).height(28.dp).background(c.acc, RoundedCornerShape(2.dp)))
                    }
                    Row(Modifier.align(Alignment.CenterStart).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            tabIcon(tab), contentDescription = null, modifier = Modifier.size(24.dp),
                            tint = if (focused) c.invTx else if (sel) c.acc else c.t2,
                        )
                        Text(
                            tabLabel(tab),
                            style = Rcx.type.callout.copy(fontWeight = if (sel || focused) FontWeight.SemiBold else FontWeight.Medium),
                            color = if (focused) c.invTx else if (sel) c.tx else c.t2,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                            modifier = Modifier.padding(start = 16.dp).alpha(labelAlpha),
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            // Wall clock: time and AM/PM only.
            Column(Modifier.padding(start = 10.dp).alpha(0.9f)) {
                Text(formatTimeShort(now), color = c.tx, style = Rcx.type.callout.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
                Text(formatAmPm(now), color = c.t2, style = Rcx.type.caption, maxLines = 1, softWrap = false)
            }
        }
    }
}

private fun tabIcon(tab: TvTab): ImageVector = when (tab) {
    TvTab.Home -> Icons.Filled.Home
    TvTab.Live -> Icons.AutoMirrored.Filled.List
    TvTab.Favorites -> Icons.Filled.Star
    TvTab.Guide -> Icons.Filled.DateRange
    TvTab.Search -> Icons.Filled.Search
    TvTab.Settings -> Icons.Filled.Settings
}

@Composable
private fun tabLabel(tab: TvTab): String = stringResource(
    when (tab) {
        TvTab.Home -> R.string.nav_home
        TvTab.Live -> R.string.nav_live_tv
        TvTab.Favorites -> R.string.nav_favourites
        TvTab.Guide -> R.string.nav_guide
        TvTab.Search -> R.string.nav_search
        TvTab.Settings -> R.string.nav_settings
    },
)
