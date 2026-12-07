package com.rcx.tv.ui.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import com.rcx.tv.theme.rcxGlass
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.rcx.tv.R
import com.rcx.tv.theme.LocalReduceMotion
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.RcxDimens
import com.rcx.tv.theme.RcxMotion
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.formatAmPm
import com.rcx.tv.ui.components.formatTimeShort
import com.rcx.tv.ui.components.rememberMinuteClock

/**
 * Shared state between the TV shell and the screen inside it. A screen sets [hidden] when it has scrolled
 * past its first row; the bar reads it and slides away (transform + alpha only).
 */
@Stable
class ShellChrome {
    var hidden by mutableStateOf(false)
}

/** Null outside the TV shell (phone, tablet, player). */
val LocalShellChrome = staticCompositionLocalOf<ShellChrome?> { null }

/**
 * TV shell: the tvOS-style top tab bar (centred pill) over the screen. Home draws full-bleed underneath the
 * bar ([overlay] = true); other screens get [RcxDimens.tabBarReserve] of space above them.
 *
 * Back: from the content the first Back moves focus to the current tab (and brings the bar back if it slid
 * away); Back on the tab bar then falls through to the normal navigation (pop, or leave the app at the root).
 * Screens that handle Back themselves (sub-pages, dialogs, reorder mode) register later and win.
 */
@Composable
fun TvShell(
    selected: TvTab,
    tabs: List<TvTab>,
    onSelect: (TvTab) -> Unit,
    overlay: Boolean,
    content: @Composable (Modifier) -> Unit,
) {
    val chrome = remember { ShellChrome() }
    val current = effectiveTab(selected, tabs)
    val selectedFocus = remember { FocusRequester() }
    var barHasFocus by remember { mutableStateOf(false) }
    var focusTick by remember { mutableIntStateOf(0) }
    val focusManager = LocalFocusManager.current
    val contentFocus = remember { FocusRequester() }
    var contentHasFocus by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    BackHandler(enabled = !barHasFocus) { chrome.hidden = false; focusTick++ }
    LaunchedEffect(focusTick) {
        if (focusTick == 0) return@LaunchedEffect
        withFrameNanos { }
        runCatching { selectedFocus.requestFocus() }
    }
    Box(
        Modifier.fillMaxSize().background(Rcx.colors.bg)
            // D-pad Up that nothing in the content can take (top row of any screen) goes to the current tab;
            // Down from the bar goes back to where content focus was (focusRestorer on the content group).
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionUp -> {
                        if (barHasFocus) return@onKeyEvent false
                        chrome.hidden = false
                        if (focusManager.moveFocus(FocusDirection.Up)) {
                            // Moved inside the content; if that landed on the bar group itself, the enter rule picks the tab.
                            true
                        } else { focusTick++; true }
                    }
                    Key.DirectionDown -> {
                        if (!barHasFocus) return@onKeyEvent false
                        val ok = runCatching { contentFocus.requestFocus() }.isSuccess
                        // A restore that lands on nothing visible (the child is gone) falls back to a normal Down.
                        scope.launch {
                            withFrameNanos { }
                            withFrameNanos { }
                            if (!contentHasFocus) focusManager.moveFocus(FocusDirection.Down)
                        }
                        ok
                    }
                    else -> false
                }
            },
    ) {
        CompositionLocalProvider(LocalShellChrome provides chrome) {
            Box(Modifier.fillMaxSize().onFocusChanged { contentHasFocus = it.hasFocus }.focusRequester(contentFocus).focusRestorer().focusGroup()) {
                content(if (overlay) Modifier else Modifier.padding(top = RcxDimens.tabBarReserve))
            }
        }
        TabBar(
            current, tabs, onSelect, chrome, scrim = overlay, selectedFocus = selectedFocus,
            onBarFocus = { barHasFocus = it },
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun TabBar(
    selected: TvTab,
    tabs: List<TvTab>,
    onSelect: (TvTab) -> Unit,
    chrome: ShellChrome,
    scrim: Boolean,
    selectedFocus: FocusRequester,
    onBarFocus: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Rcx.colors
    val reduce = LocalReduceMotion.current
    val hide = remember { Animatable(0f) }
    LaunchedEffect(reduce) {
        snapshotFlow { chrome.hidden }.collect { h -> hide.animateTo(if (h) 1f else 0f, RcxMotion.slideSpec(reduce)) }
    }
    val slidePx = with(LocalDensity.current) { (RcxDimens.tabBarReserve + 8.dp).toPx() }
    val scrimBrush = remember(c.scrim) { Brush.verticalGradient(listOf(c.scrim.copy(alpha = 0.6f), Color.Transparent)) }
    val hidden = chrome.hidden
    val now = rememberMinuteClock()
    Box(
        modifier
            .fillMaxWidth()
            .height(RcxDimens.tabBarReserve + 24.dp)
            .graphicsLayer {
                val h = hide.value
                translationY = -slidePx * h
                alpha = 1f - h
            }
            .then(if (scrim) Modifier.drawBehind { drawRect(scrimBrush) } else Modifier)
            // A hidden bar must not take focus (its bounds still sit at the top of the screen).
            .focusProperties { canFocus = !hidden }
            .focusGroup(),
    ) {
        // The owner's seal, drawn in the theme's text colour (the PNG is black ink on transparent).
        Image(
            painterResource(R.drawable.rcx_mark), contentDescription = stringResource(R.string.app_name),
            colorFilter = ColorFilter.tint(c.tx),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = RcxDimens.safeH, top = 8.dp).size(44.dp),
        )
        Text(
            "${formatTimeShort(now)} ${formatAmPm(now)}", color = c.t2, style = Rcx.type.callout,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = RcxDimens.safeH, top = 8.dp),
        )
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 16.dp)
                .rcxGlass(RoundedCornerShape(50), c.tx)
                .padding(4.dp)
                .onFocusChanged { onBarFocus(it.hasFocus) }
                .focusProperties { enter = { selectedFocus } }
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            tabs.forEach { tab ->
                val sel = tab == selected
                RcxClickable(
                    onClick = { if (!sel) onSelect(tab) },
                    modifier = Modifier.heightIn(min = 44.dp).then(if (sel) Modifier.focusRequester(selectedFocus) else Modifier),
                    shape = RoundedCornerShape(50),
                    container = if (sel) c.tx.copy(alpha = 0.18f) else Color.Transparent,
                    focusedScale = 1.06f,
                ) { focused ->
                    Text(
                        tabLabel(tab),
                        style = Rcx.type.callout.copy(fontWeight = if (sel || focused) FontWeight.SemiBold else FontWeight.Medium),
                        color = if (focused) c.invTx else if (sel) c.tx else c.t2,
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 20.dp),
                    )
                }
            }
        }
    }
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
