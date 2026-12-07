package com.rcx.tv.ui.main

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import com.rcx.tv.R
import com.rcx.tv.data.Channel
import com.rcx.tv.data.shownNo
import com.rcx.tv.theme.LocalReduceMotion
import com.rcx.tv.theme.Rcx
import com.rcx.tv.ui.components.ChannelPlate
import com.rcx.tv.ui.components.RcxClickable
import com.rcx.tv.ui.components.numberStyle
import kotlinx.coroutines.delay

/**
 * Pure lookup behind every "type a channel number" feature: the channel whose shown number (Jio's, or a
 * playlist's own) is [number]. On a clash the channel from [preferSource] wins ("" = JioTV).
 */
fun findChannelByNumber(channels: List<Channel>, number: Int, preferSource: String = ""): Channel? {
    if (number <= 0) return null
    return channels.firstOrNull { it.shownNo == number && it.source == preferSource }
        ?: channels.firstOrNull { it.shownNo == number }
}

/**
 * Starts playback of a channel from a non-player screen: (index, group) exactly as `openPlayer` in Navigation
 * takes them. Provide it around the shell content; while it is null the number pad is disabled.
 */
val LocalChannelTune = staticCompositionLocalOf<((index: Int, group: String?) -> Unit)?> { null }

private const val AutoCommitMs = 1800
private const val MissMs = 1000
internal const val MaxDigits = 4

/** Appends [d] to the typed [digits]; a 5th digit (beyond [MaxDigits]) is ignored. */
internal fun appendPadDigit(digits: String, d: Char): String = if (digits.length < MaxDigits) digits + d else digits

/** Open/close state and the key policy of the quick channel number pad. */
class ChannelNumberPadState internal constructor(private val tuneAvailable: () -> Boolean) {
    var open by mutableStateOf(false)
        internal set

    /** Call from the shell's key handler. Menu (or the TV "number entry" key) opens the pad; returns true if consumed. */
    fun onKey(e: KeyEvent): Boolean {
        val opener = e.key == Key.Menu || e.key.nativeKeyCode == android.view.KeyEvent.KEYCODE_TV_NUMBER_ENTRY
        if (!opener || !tuneAvailable()) return false
        if (e.type == KeyEventType.KeyDown && !open) open = true
        return true
    }
}

/**
 * Remembers the pad state and hosts the pad itself (a focusable popup, centred in the window, so it sits above
 * whatever screen is showing and takes the remote while open). Hook: `if (pad.onKey(e)) return true` in the shell.
 */
@Composable
fun rememberChannelNumberPad(): ChannelNumberPadState {
    val tune = LocalChannelTune.current
    val latestTune = rememberUpdatedState(tune)
    val state = remember { ChannelNumberPadState { latestTune.value != null } }
    if (state.open && tune != null) {
        val vm: MainViewModel = viewModel()
        val channels by vm.allChannels.collectAsStateWithLifecycle()
        Popup(
            alignment = Alignment.Center,
            onDismissRequest = { state.open = false },
            properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = false),
        ) {
            ChannelNumberPad(
                channels = channels,
                onTune = { ch ->
                    val i = vm.getChannelsByGroup(MainViewModel.GROUP_ALL_GLOBAL).indexOfFirst { it.id == ch.id }
                    if (i >= 0) tune(i, MainViewModel.GROUP_ALL_GLOBAL)
                },
                onClose = { state.open = false },
            )
        }
    }
    return state
}

@Composable
private fun ChannelNumberPad(channels: List<Channel>, onTune: (Channel) -> Unit, onClose: () -> Unit) {
    val c = Rcx.colors
    val reduce = LocalReduceMotion.current
    var digits by remember { mutableStateOf("") }
    var miss by remember { mutableStateOf(false) }
    val match = remember(digits, channels) { digits.toIntOrNull()?.let { findChannelByNumber(channels, it) } }
    val countdown = remember { Animatable(0f) }
    val enter = remember { Animatable(if (reduce) 1f else 0f) }
    val first = remember { FocusRequester() }
    val latestMatch = rememberUpdatedState(match)

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
        if (!reduce) enter.animateTo(1f, tween(180))
    }
    // Auto-commit: every digit restarts the countdown; when it runs out the number is played (or "No channel").
    LaunchedEffect(digits) {
        if (digits.isEmpty()) { countdown.snapTo(0f); return@LaunchedEffect }
        miss = false
        // Four digits is the longest number: play it at once when it matches (no need to wait out the timer).
        if (digits.length >= MaxDigits) {
            latestMatch.value?.let { onClose(); onTune(it); return@LaunchedEffect }
        }
        countdown.snapTo(1f)
        countdown.animateTo(0f, tween(AutoCommitMs, easing = LinearEasing))
        val hit = latestMatch.value
        if (hit != null) { onClose(); onTune(hit) } else miss = true
    }
    LaunchedEffect(miss) {
        if (!miss) return@LaunchedEffect
        delay(MissMs.toLong())
        onClose()
    }

    fun type(d: Char) { digits = appendPadDigit(digits, d) }
    fun back() { digits = digits.dropLast(1) }

    Column(
        Modifier
            .graphicsLayer { val s = 0.92f + 0.08f * enter.value; scaleX = s; scaleY = s; alpha = enter.value }
            .width(400.dp)
            .background(c.s1, RoundedCornerShape(24.dp))
            .padding(horizontal = 28.dp, vertical = 24.dp)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val d = digitOf(e.key)
                when {
                    d != null -> { type(d); true }
                    e.key == Key.Backspace || e.key == Key.Delete -> { back(); true }
                    e.key == Key.Menu -> { onClose(); true }
                    else -> false
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.numpad_title), style = Rcx.type.caption, color = c.t2, maxLines = 1)
        Spacer(Modifier.height(8.dp))
        Text(
            if (digits.isEmpty()) stringResource(R.string.numpad_placeholder) else digits,
            style = numberStyle(52.sp), color = if (digits.isEmpty()) c.t3 else c.tx,
            maxLines = 1, softWrap = false, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        // Thin countdown under the number: drains over the auto-commit delay.
        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).background(c.line, RoundedCornerShape(2.dp))) {
            Box(
                Modifier.fillMaxWidth().height(3.dp)
                    .graphicsLayer { scaleX = countdown.value; transformOrigin = TransformOrigin(0f, 0.5f) }
                    .background(c.acc, RoundedCornerShape(2.dp)),
            )
        }
        Spacer(Modifier.height(14.dp))
        // What the digits resolve to, live.
        Box(Modifier.height(40.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                miss || (digits.isNotEmpty() && match == null) ->
                    Text(stringResource(R.string.numpad_no_channel), style = Rcx.type.callout, color = c.t3, maxLines = 1)
                match != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    ChannelPlate(match.logoUrl, 56.dp, 32.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(match.name, style = Rcx.type.callout, color = c.tx, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(250.dp))
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.focusGroup()) {
            listOf("123", "456", "789").forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { d -> PadKey(d.toString(), Modifier.then(if (d == '5') Modifier.focusRequester(first) else Modifier)) { type(d) } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PadKey("⌫") { back() }
                PadKey("0") { type('0') }
                PadKey(stringResource(R.string.numpad_clear), small = true) { digits = "" }
            }
        }
    }
}

private fun digitOf(k: Key): Char? = when (k) {
    Key.Zero, Key.NumPad0 -> '0'
    Key.One, Key.NumPad1 -> '1'
    Key.Two, Key.NumPad2 -> '2'
    Key.Three, Key.NumPad3 -> '3'
    Key.Four, Key.NumPad4 -> '4'
    Key.Five, Key.NumPad5 -> '5'
    Key.Six, Key.NumPad6 -> '6'
    Key.Seven, Key.NumPad7 -> '7'
    Key.Eight, Key.NumPad8 -> '8'
    Key.Nine, Key.NumPad9 -> '9'
    else -> null
}

/** One keypad key; OK on it types its digit (there is no confirm key: the pad commits by itself). */
@Composable
private fun PadKey(label: String, modifier: Modifier = Modifier, small: Boolean = false, onClick: () -> Unit) {
    val c = Rcx.colors
    RcxClickable(
        onClick = onClick,
        modifier = modifier.size(width = 96.dp, height = 56.dp),
        shape = RoundedCornerShape(14.dp),
        container = c.s2,
    ) { focused ->
        Text(
            label,
            style = if (small) Rcx.type.callout else numberStyle(26.sp),
            fontWeight = FontWeight.SemiBold,
            color = if (focused) c.invTx else c.tx,
            maxLines = 1, softWrap = false,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}
