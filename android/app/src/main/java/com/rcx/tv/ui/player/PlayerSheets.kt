package com.rcx.tv.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import com.rcx.tv.R
import com.rcx.tv.data.Channel
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.RcxIcons
import com.rcx.tv.ui.components.JText

/**
 * The right-side sheets opened from the Controls row: Audio & language, Picture, More. Each root page
 * is a list of large rows with the current value on the right; a row that has choices opens a sub page
 * (a list with the current one ticked). Picking applies at once and returns to the root page, with
 * focus back on the row that was opened. Back goes up one level, then out to the Controls (see
 * [PlayerUi.sheetBack]). The panel chrome is the same solid panel as the Options panel.
 */
@Composable
internal fun ControlsSheet(
    page: OptionsPage,
    model: OptionsModel,
    channel: Channel?,
    actions: PlayerActions,
    onPage: (OptionsPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Rcx.colors
    val rowH = 64.dp
    val pickable = model.langChoices.size > 1
    // Audio passed through undecoded and one language only: nothing to change, but focus needs a home.
    val nothingToPick = page == OptionsPage.Audio && !pickable && !model.effectsAvailable
    // One requester per row that opens a sub page, plus the one tick row of a choice page.
    val rows = remember { OptionsPage.entries.associateWith { FocusRequester() } }
    val current = remember { FocusRequester() }
    var lastChild by remember { mutableStateOf<OptionsPage?>(null) }

    LaunchedEffect(page) {
        withFrameNanos { }
        runCatching {
            val parent = sheetParent(page)
            when {
                parent != null || nothingToPick -> current.requestFocus() // sub page: the current value
                lastChild != null -> rows.getValue(lastChild!!).requestFocus() // back from a sub page
                else -> rows.getValue(
                    when (page) {
                        OptionsPage.Audio -> if (pickable) OptionsPage.Language else OptionsPage.Voice
                        OptionsPage.Picture -> OptionsPage.Quality
                        else -> OptionsPage.Sleep
                    },
                ).requestFocus()
            }
        }
    }

    fun open(child: OptionsPage) { lastChild = child; onPage(child) }
    /** A pick on a sub page: back to its root page, focus on the row that opened it. */
    fun picked() { onPage(sheetParent(page) ?: page) }

    Column(modifier.verticalScroll(rememberScrollState())) {
        val parent = sheetParent(page)
        val title = when (page) {
            OptionsPage.Audio -> stringResource(R.string.player_sheet_audio)
            OptionsPage.Picture -> stringResource(R.string.player_sheet_picture)
            OptionsPage.More -> stringResource(R.string.player_more)
            OptionsPage.Language -> stringResource(R.string.player_language)
            OptionsPage.Voice -> stringResource(R.string.player_voice_boost)
            OptionsPage.Quality -> stringResource(R.string.player_quality)
            OptionsPage.Aspect -> stringResource(R.string.player_aspect)
            OptionsPage.Sleep -> stringResource(R.string.player_sleep_timer)
            OptionsPage.Help -> stringResource(R.string.player_remote_help)
            OptionsPage.Main -> stringResource(R.string.player_options)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (parent != null) {
                Icon(RcxIcons.Back, contentDescription = null, tint = c.t2, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
            }
            JText(title, 28.sp, weight = FontWeight.Bold)
        }
        if (parent == null && channel != null) {
            JText(
                shownNumber(channel).let { if (it > 0) "$it  ${channel.name}" else channel.name },
                16.sp, color = c.t2, modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (page == OptionsPage.Voice) {
            JText(stringResource(R.string.player_voice_boost_hint), 14.sp, color = c.t2, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(20.dp))

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when (page) {
                OptionsPage.Audio -> {
                    if (pickable) {
                        OptionRow(stringResource(R.string.player_language), model.langLabel, rowH, Modifier.focusRequester(rows.getValue(OptionsPage.Language)), chevron = true) { open(OptionsPage.Language) }
                    } else {
                        InfoRow(stringResource(R.string.player_language), model.langLabel, rowH)
                    }
                    if (model.effectsAvailable) {
                        OptionRow(stringResource(R.string.player_voice_boost), voiceLabel(model.voice), rowH, Modifier.focusRequester(rows.getValue(OptionsPage.Voice)), chevron = true) { open(OptionsPage.Voice) }
                        OptionRow(stringResource(R.string.audio_even_loudness), onOff(model.autoVolume), rowH) { actions.toggleAutoVolume() }
                    } else {
                        InfoRow(stringResource(R.string.player_voice_boost), stringResource(R.string.audio_unavailable_passthrough), rowH)
                        InfoRow(stringResource(R.string.audio_even_loudness), stringResource(R.string.audio_unavailable_passthrough), rowH)
                    }
                    if (nothingToPick) {
                        Spacer(Modifier.height(8.dp))
                        OptionRow(stringResource(R.string.player_help_done), "", rowH, Modifier.focusRequester(current)) { actions.back() }
                    }
                }
                OptionsPage.Picture -> {
                    OptionRow(stringResource(R.string.player_quality), qualityLabel(model.quality), rowH, Modifier.focusRequester(rows.getValue(OptionsPage.Quality)), chevron = true) { open(OptionsPage.Quality) }
                    OptionRow(stringResource(R.string.player_aspect), aspectLabel(model.aspect), rowH, Modifier.focusRequester(rows.getValue(OptionsPage.Aspect)), chevron = true) { open(OptionsPage.Aspect) }
                }
                OptionsPage.More -> {
                    OptionRow(stringResource(R.string.player_sleep_timer), sleepLabel(model.sleep), rowH, Modifier.focusRequester(rows.getValue(OptionsPage.Sleep)), chevron = true) { open(OptionsPage.Sleep) }
                    OptionRow(stringResource(R.string.video_stats_title), onOff(model.statsOn), rowH) { actions.toggleStats() }
                    if (model.showRefresh) {
                        OptionRow(
                            stringResource(R.string.player_refresh_sign_in),
                            stringResource(if (model.refreshing) R.string.player_refreshing else R.string.player_refresh), rowH,
                        ) { actions.refreshLogin() }
                    }
                    OptionRow(stringResource(R.string.player_remote_help), "", rowH, Modifier.focusRequester(rows.getValue(OptionsPage.Help)), chevron = true) { open(OptionsPage.Help) }
                    OptionRow(stringResource(R.string.common_settings), "", rowH) { actions.openSettings() }
                }
                OptionsPage.Help -> {
                    HelpLine(R.string.player_key_up_down, R.string.player_hint_change_channel)
                    HelpLine(R.string.player_key_left, R.string.player_hint_channel_list)
                    HelpLine(R.string.player_key_right, R.string.player_hint_options)
                    HelpLine(R.string.player_key_ok, R.string.player_hint_controls)
                    HelpLine(R.string.player_key_hold_ok, R.string.player_hint_menu)
                    HelpLine(R.string.player_key_digits, R.string.player_hint_channel_number)
                    HelpLine(R.string.player_key_back, R.string.player_hint_hide)
                    Spacer(Modifier.height(8.dp))
                    OptionRow(stringResource(R.string.player_help_done), "", rowH, Modifier.focusRequester(current)) { picked() }
                }
                else -> {
                    val (choices, cur) = when (page) {
                        OptionsPage.Language -> model.langChoices to model.langCurrent
                        OptionsPage.Quality -> QUALITY_OPTIONS.map { it.first to stringResource(it.second) } to model.quality
                        OptionsPage.Aspect -> ASPECT_OPTIONS.map { it.first.toString() to stringResource(it.second) } to
                            (when (model.aspect) { 1 -> 3; 2 -> 4; else -> model.aspect }).toString()
                        OptionsPage.Voice -> VOICE_OPTIONS.map { it.first.toString() to stringResource(it.second) } to model.voice.toString()
                        OptionsPage.Sleep -> SLEEP_OPTIONS.map { it.toString() to sleepLabel(it) } to model.sleep.toString()
                        else -> emptyList<Pair<String, String>>() to ""
                    }
                    val curIndex = choices.indexOfFirst { it.first == cur }.coerceAtLeast(0)
                    choices.forEachIndexed { i, (value, label) ->
                        ChoiceRow(label, value == cur, rowH, if (i == curIndex) Modifier.focusRequester(current) else Modifier) {
                            when (page) {
                                OptionsPage.Language -> actions.pickLanguage(value)
                                OptionsPage.Quality -> actions.pickQuality(value)
                                OptionsPage.Aspect -> actions.pickAspect(value.toInt())
                                OptionsPage.Voice -> actions.pickVoice(value.toInt())
                                OptionsPage.Sleep -> actions.pickSleep(value.toInt())
                                else -> {}
                            }
                            picked()
                        }
                    }
                }
            }
        }
    }
}

/** "Up / Down  change channel": one line of the remote help page. */
@Composable
private fun HelpLine(key: Int, action: Int) {
    val c = Rcx.colors
    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        JText(stringResource(key), 20.sp, Modifier.width(150.dp), color = c.acc, weight = FontWeight.SemiBold)
        JText(stringResource(action), 20.sp, color = c.tx, maxLines = 2)
    }
}
