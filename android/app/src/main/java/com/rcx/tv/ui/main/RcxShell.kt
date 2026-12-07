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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toIntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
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
 * Focus policy (single source of truth: `expanded = railHasFocus && railArmed`):
 *  - The rail is NOT focusable (canFocus = false) unless [railArmed]. Pane changes, list scrolling, tab
 *    switches, recomposition and focus restoration therefore can never land in it.
 *  - The rail is armed only by an explicit transfer: Left that the content cannot take (its own
 *    moveFocus(Left) fails) or Back from the content. It disarms the moment the rail loses focus.
 *  - OK on a rail item is swallowed (down and up); the navigation happens on KeyUp, the rail collapses and focus
 *    goes to the page's primary element ([PrimaryFocusHolder], see PrimaryFocus.kt). Right does the same.
 *  - A screen that just opened (each tab has its own shell) moves focus into its content, never the rail.
 * Back: dialogs / panes first (they register later and win), then content -> rail, then rail -> Home.
 * On Home Back is left unhandled and the activity finishes.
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
    val primaryFocus = remember { PrimaryFocusHolder() }
    var railHasFocus by remember { mutableStateOf(false) }
    var railArmed by remember { mutableStateOf(false) }
    var contentHasFocus by remember { mutableStateOf(false) }
    // Bumped to ask the shell to move focus into the content. 1 = the screen has just opened.
    var enterContent by remember { mutableIntStateOf(1) }
    val expanded = railHasFocus && railArmed
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val reduce = LocalReduceMotion.current
    // Blur behind the expanded rail: Modifier.blur on API 31+, a one-shot CPU-blurred snapshot below that.
    val softBlur = Build.VERSION.SDK_INT < 31
    val layer = rememberGraphicsLayer()
    var capturing by remember { mutableStateOf(false) }
    var blurred by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val blurShown = (!softBlur && expanded) || blurred != null
    val dim by animateFloatAsState(
        if (expanded) (if (blurShown || !softBlur) 0.35f else 0.45f) else 0f,
        if (reduce) tween(0) else tween(180), label = "railDim",
    )
    val blurAlpha by animateFloatAsState(if (expanded && blurred != null) 1f else 0f, if (reduce) tween(0) else tween(150), label = "railBlur")
    if (softBlur) LaunchedEffect(expanded) {
        if (!expanded) {
            capturing = false
            delay(200) // let the blur fade out, then free the bitmap
            blurred = null
            return@LaunchedEffect
        }
        try {
            capturing = true
            withFrameNanos { }
            withFrameNanos { }
            val shot = layer.toImageBitmap().asAndroidBitmap()
            capturing = false
            val small = withContext(Dispatchers.Default) { softBlurBitmap(shot) }
            if (small != null) blurred = small.asImageBitmap()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Throwable) {
            blurred = null // capture failed: the dim scrim alone
        } finally {
            capturing = false
        }
    }

    // The only way into the rail: arm it, wait for the focus properties to update, then focus the current tab.
    fun transferToRail() {
        if (railArmed) return
        railArmed = true
        scope.launch {
            repeat(4) {
                withFrameNanos { }
                if (runCatching { selectedFocus.requestFocus() }.getOrDefault(false)) return@launch
            }
            railArmed = false
        }
    }
    // Content Back -> rail (not on Home: there Back quits). Rail Back -> Home tab.
    BackHandler(enabled = !railHasFocus && current != TvTab.Home) { transferToRail() }
    BackHandler(enabled = railHasFocus && current != TvTab.Home) {
        railArmed = false
        onSelect(TvTab.Home)
    }

    // Move focus into the content: the screen's primary element, else its first focusable child.
    // Retried for a few frames so a screen that has just been composed still gets focus.
    LaunchedEffect(enterContent) {
        repeat(24) { attempt ->
            withFrameNanos { }
            if (contentHasFocus && !railHasFocus) return@LaunchedEffect
            if (primaryFocus.request()) return@LaunchedEffect
            if (attempt >= 6 && runCatching { contentFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }

    val numberPad = rememberChannelNumberPad() // Menu key: quick channel number pad (ChannelNumberPad.kt)
    Box(
        Modifier.fillMaxSize().background(Rcx.colors.bg)
            .onPreviewKeyEvent { e -> numberPad.onKey(e) }, // preview: Menu always opens the pad, before any screen handler
    ) {
        val blurNow = expanded && Build.VERSION.SDK_INT >= 31
        Box(
            Modifier.fillMaxSize().padding(start = RailCollapsed)
                .then(if (blurNow) Modifier.blur(16.dp) else Modifier)
                // Below API 31 the content is recorded into [layer] only while the one-off snapshot is taken.
                .then(
                    if (capturing) Modifier.drawWithContent {
                        layer.record(this, layoutDirection, size.toIntSize()) { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    } else Modifier,
                )
                // Bubbling: the content's own handlers (text fields, lists) see Left first. Left that it then
                // cannot move anywhere (no focus target further left) is the one way into the rail.
                .onKeyEvent { e ->
                    if (e.key != Key.DirectionLeft) return@onKeyEvent false
                    if (e.type == KeyEventType.KeyDown && !focusManager.moveFocus(FocusDirection.Left)) transferToRail()
                    true
                }
                .focusRequester(contentFocus)
                .onFocusChanged { contentHasFocus = it.hasFocus }
                .focusGroup(),
        ) {
            CompositionLocalProvider(LocalPrimaryFocus provides primaryFocus, LocalRailEntry provides { transferToRail() }) { content(Modifier) }
        }
        // The blurred snapshot (API < 31) over the content, under the dim scrim.
        if (blurred != null) {
            val img = blurred!!
            Box(
                Modifier.fillMaxSize().padding(start = RailCollapsed).drawBehind {
                    if (blurAlpha > 0f) drawImage(img, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = blurAlpha, filterQuality = FilterQuality.Low)
                },
            )
        }
        // Dark scrim over the content. Alpha-only animation.
        Box(Modifier.fillMaxSize().drawBehind { if (dim > 0f) drawRect(Color.Black, alpha = dim) })
        NavRail(
            current, tabs,
            onSelect = { tab ->
                // Collapse at once (disarming also makes the rail unfocusable), navigate, then hand focus to the content.
                railArmed = false
                if (tab != current) onSelect(tab)
                enterContent++
            },
            expanded = expanded, armed = railArmed, selectedFocus = selectedFocus,
            onRailFocus = {
                railHasFocus = it
                if (!it) railArmed = false
            },
            onRight = {
                railArmed = false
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
    armed: Boolean,
    selectedFocus: FocusRequester,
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
    var focusedTab by remember { mutableStateOf<TvTab?>(null) }
    var okDownTab by remember { mutableStateOf<TvTab?>(null) }
    Box(modifier.fillMaxHeight().width(RailExpanded.coerceAtLeast(200.dp))) {
        // The drop: black on the left edge fading to transparent over ~200dp (past the rail when expanded).
        Box(Modifier.fillMaxHeight().width(width + 24.dp).drawBehind { drawRect(scrimBrush, alpha = scrimAlpha) })
        Column(
            Modifier
                .fillMaxHeight().width(width).clipToBounds()
                .background(surface)
                .padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 24.dp)
                .onFocusChanged { onRailFocus(it.hasFocus) }
                // Left never leaves the rail. Right collapses it and enters the content. OK is swallowed (down and up)
                // and acts on KeyUp, so the new page never sees the OK release and nothing re-expands the rail.
                .onPreviewKeyEvent { e ->
                    when (e.key) {
                        Key.DirectionLeft -> true
                        Key.DirectionRight -> {
                            if (e.type == KeyEventType.KeyDown) onRight()
                            true
                        }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            if (e.type == KeyEventType.KeyDown) {
                                if (okDownTab == null) okDownTab = focusedTab
                            } else if (e.type == KeyEventType.KeyUp) {
                                val tab = okDownTab
                                okDownTab = null
                                if (tab != null) onSelect(tab)
                            }
                            true
                        }
                        else -> false
                    }
                }
                // Entering the rail lands on the current tab; Up/Down/Left never leave it. Not focusable at all
                // unless armed (see TvShell).
                .focusProperties {
                    canFocus = armed
                    enter = { selectedFocus }
                    exit = { FocusRequester.Cancel }
                }
                .focusGroup(),
            verticalArrangement = Arrangement.Top,
        ) {
            Image(
                painterResource(R.drawable.rcx_mark), contentDescription = stringResource(R.string.app_name),
                colorFilter = ColorFilter.tint(c.tx),
                modifier = Modifier.padding(start = 6.dp).size(36.dp), // centred in the 72dp rail (48dp inner width)
            )
            Spacer(Modifier.weight(1f))
            // Tab group, vertically centred between the logo and the clock.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tabs.forEach { tab ->
                val sel = tab == selected
                RcxClickable(
                    onClick = { onSelect(tab) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .focusProperties { canFocus = armed }
                        .onFocusChanged { if (it.isFocused) focusedTab = tab }
                        .then(if (sel) Modifier.focusRequester(selectedFocus) else Modifier),
                    shape = RoundedCornerShape(14.dp),
                    container = if (sel) c.s2 else Color.Transparent,
                ) { focused ->
                    if (sel && !focused) {
                        Box(Modifier.align(Alignment.CenterStart).width(4.dp).height(28.dp).background(c.acc, RoundedCornerShape(2.dp)))
                    }
                    Row(Modifier.align(Alignment.CenterStart).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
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
            }
            Spacer(Modifier.weight(1f))
            // Wall clock: time and AM/PM only. Fixed 48dp width, centred, so it stays put when the rail expands.
            Column(Modifier.width(48.dp).alpha(0.9f), horizontalAlignment = Alignment.CenterHorizontally) {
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
