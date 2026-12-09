package com.rcx.tv.ui.player

import com.rcx.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.rcx.tv.ui.main.MainViewModel

/** What is drawn over the video. Exactly one at a time keeps the key model (and Back) simple. */
/**
 * [Banner]: the info strap on TV, and the YouTube-style controls layer on touch. [Controls]: the TV
 * controls layer (OK opens it): top bar, Previous / Play-Pause / Next, seek bar + Live.
 */
enum class PlayerOverlay { None, Banner, Browse, Options, Menu, Controls }

/** Pages of the right-side options panel. Sub pages are inline lists, never a separate dialog window. */
enum class OptionsPage { Main, Language, Quality, Aspect, Voice, Sleep, Audio, Picture, More, Help, Info }

/**
 * The tabs of the Controls overlay (Up from the bar). [page] is the compact panel a tab opens; the
 * Channels and Guide tabs open the browse panel / the guide instead (no panel).
 */
enum class ControlTab(internal val page: OptionsPage?) {
    Info(OptionsPage.Info), Channels(null), Guide(null),
    Audio(OptionsPage.Audio), Picture(OptionsPage.Picture), More(OptionsPage.More),
}

/**
 * The page a panel sub page returns to on Back (Info / Audio / Picture / More are the panel roots: Back
 * closes the panel and goes to the tab strip). Null for the root and legacy options pages.
 */
internal fun sheetParent(page: OptionsPage): OptionsPage? = when (page) {
    OptionsPage.Language, OptionsPage.Voice -> OptionsPage.Audio
    OptionsPage.Quality, OptionsPage.Aspect -> OptionsPage.Picture
    OptionsPage.Sleep, OptionsPage.Help -> OptionsPage.More
    else -> null
}

/** The ways a failed channel is explained. Each maps to one sentence and one or two buttons. */
enum class ErrorAction { Retry, NextChannel, Settings, GoLive }

@Immutable
data class PlayerError(@androidx.annotation.StringRes val message: Int, val primary: ErrorAction, val secondary: ErrorAction? = null)

/**
 * Overlay state, kept apart from playback state so only the small overlay composables that read a field
 * recompose when it changes (the video surface never does).
 */
@Stable
class PlayerUi(initial: PlayerOverlay) {
    var overlay by mutableStateOf(initial)
    /** Bumped to restart the banner's auto-hide timer. */
    var bannerToken by mutableIntStateOf(0)
    /** True from a tune until its first video frame is drawn: the black curtain is up and the banner waits. */
    var curtainClosed by mutableStateOf(true)
    /**
     * The tune loader is up: from [beginTune] until the first frame is drawn AND the display mode has
     * settled (or the 10 s cap). Audio is muted and the banner / zap card wait while it is true.
     */
    var tuneHold by mutableStateOf(true)
    /** Bumped by every [beginTune]; restarts the loader's cap timer. */
    var tuneSeq by mutableIntStateOf(0)
    /** Set by the screen: tells the FrameRateMatcher a tune starts (null = no matcher). Not state. */
    var onTuneBegin: (() -> Unit)? = null

    /** A new channel / replay is being tuned: close the loader, mute, and tell the frame-rate matcher. */
    fun beginTune() {
        curtainClosed = true
        tuneHold = true
        tuneSeq++
        onTuneBegin?.invoke()
    }
    /** Height (px) and frame rate of the video actually playing (0 = unknown). Changes on ABR switches only. */
    var videoHeight by mutableIntStateOf(0)
    var videoFps by mutableFloatStateOf(0f)
    /** Bit rate (bit/s) of the playing video Format, 0 = unknown. */
    var videoBitrate by mutableIntStateOf(0)
    var optionsPage by mutableStateOf(OptionsPage.Main)
    /** The page the panel was opened on (a sub page opened directly closes after a pick). */
    var optionsEntry by mutableStateOf(OptionsPage.Main)

    /** Channel-number entry buffer ("" = not entering). */
    var number by mutableStateOf("")
    /** Short message after a number that matched nothing. */
    var numberMiss by mutableStateOf<String?>(null)

    /** Mouse moved: show the top bar with Back (hidden again by the next arrow key). */
    var pointerChrome by mutableStateOf(false)

    // Channel browse (TV tile rail / touch rail)
    var browseGroup by mutableStateOf<String?>(null)
    var browseIndex by mutableIntStateOf(0)
    /** Bumped to move focus (and scroll) to [browseIndex]. */
    var browseFocusToken by mutableIntStateOf(0)

    /** TV controls layer: bumped to move focus to [controlsFocusTarget] (bar, tab strip). */
    var controlsFocusToken by mutableIntStateOf(0)
    var controlsFocusTarget = ControlFocus.Bar
    /** The tab strip at the top of the Controls is up (Up from the bar). */
    var tabsOpen by mutableStateOf(false)
    /** The tab that has (or last had) focus. */
    var tab by mutableStateOf(ControlTab.Info)
    /** The compact panel under the tab strip (null = closed). Sub pages (Language, Quality ...) reuse it. */
    var panelPage by mutableStateOf<OptionsPage?>(null)

    /** Zap feedback: the compact channel card top-left is up while this is true. */
    var zapCard by mutableStateOf(false)
    /** Bumped on every zap; restarts the card's hide timer. */
    var zapToken by mutableIntStateOf(0)
    /** Which part of the controls holds focus (set by the controls themselves; read by the key handler only). */
    var focusedControl = ControlFocus.None

    private var lastBump = 0L

    /**
     * TV: open the controls layer (or keep it open). Focus starts on the bar. With [focus] given on an
     * open layer, the tab strip and panel close and focus goes there (a seek key pressed in a panel).
     */
    fun openControls(focus: ControlFocus? = null) {
        if (overlay == PlayerOverlay.None || overlay == PlayerOverlay.Banner || overlay == PlayerOverlay.Controls) {
            val opening = overlay != PlayerOverlay.Controls
            overlay = PlayerOverlay.Controls
            bannerToken++
            if (opening || focus != null) {
                tabsOpen = false
                panelPage = null
                controlsFocusTarget = focus ?: ControlFocus.Bar
                controlsFocusToken++
            }
        }
    }

    /** Up from the bar: show the tab strip and focus the last used tab. */
    fun openTabs() {
        tabsOpen = true
        controlsFocusTarget = ControlFocus.Tabs
        controlsFocusToken++
    }

    /** Back from the tab strip: hide it, focus the bar. */
    fun closeTabs() {
        tabsOpen = false
        panelPage = null
        controlsFocusTarget = ControlFocus.Bar
        controlsFocusToken++
    }

    /** OK / Down on a tab: its compact panel, or the browse panel / guide for Channels / Guide. */
    internal fun activateTab(t: ControlTab, act: PlayerActions) {
        tab = t
        when (t) {
            ControlTab.Channels -> act.openChannelList()
            ControlTab.Guide -> act.openGuide()
            else -> panelPage = t.page
        }
    }

    /** Back inside the panel: one level up, or out to the tab strip. */
    fun panelBack() {
        val page = panelPage ?: return
        val parent = sheetParent(page)
        if (parent != null) panelPage = parent
        else {
            panelPage = null
            focusedControl = ControlFocus.Tabs
            controlsFocusTarget = ControlFocus.Tabs
            controlsFocusToken++
        }
    }

    fun showBanner() {
        if (overlay == PlayerOverlay.None || overlay == PlayerOverlay.Banner) {
            overlay = PlayerOverlay.Banner
            bannerToken++
        }
    }

    /** Restart the auto-hide timer at most twice a second (pointer moves arrive at 60+ Hz). */
    fun bumpThrottled() {
        val t = System.currentTimeMillis()
        if (t - lastBump > 500) { lastBump = t; bannerToken++ }
    }

    fun openOptions(page: OptionsPage = OptionsPage.Main) {
        optionsPage = page
        optionsEntry = page
        overlay = PlayerOverlay.Options
    }
}

/** The one solid strap colour (approved mockups). Everything else uses Rcx.colors tokens. */
internal val StrapBg = com.rcx.tv.theme.RcxDark.s1.copy(alpha = 0.96f) // solid dark panel (96%), same as PlayerPanelColor

@Composable
internal fun groupLabel(group: String?): String = when (group) {
    null, MainViewModel.GROUP_ALL -> stringResource(R.string.player_group_all)
    MainViewModel.GROUP_FAVORITES -> stringResource(R.string.common_favourites)
    MainViewModel.GROUP_RECENT -> stringResource(R.string.player_group_recent)
    else -> com.rcx.tv.ui.main.groupLabel(group)
}

internal val QUALITY_OPTIONS = listOf(
    "auto" to R.string.player_quality_auto, "high" to R.string.player_quality_high,
    "medium" to R.string.player_quality_medium, "low" to R.string.player_quality_low,
)
internal val ASPECT_OPTIONS = listOf(
    0 to R.string.player_aspect_fit,
    3 to R.string.player_aspect_stretch,
    4 to R.string.player_aspect_zoom,
    5 to R.string.player_aspect_4_3,
    6 to R.string.player_aspect_16_9
)
internal val VOICE_OPTIONS = listOf(
    0 to R.string.common_off, 1 to R.string.player_voice_low, 2 to R.string.player_voice_medium,
    3 to R.string.player_voice_high, 4 to R.string.player_voice_most,
)
/** Sleep timer choices in minutes (0 = off). */
internal val SLEEP_OPTIONS = listOf(0, 15, 30, 60, 90, 120)

internal fun voiceLabelRes(v: Int) = VOICE_OPTIONS.firstOrNull { it.first == v }?.second ?: R.string.common_off

@Composable
internal fun qualityLabel(q: String) = stringResource(QUALITY_OPTIONS.firstOrNull { it.first == q }?.second ?: R.string.player_quality_auto)
@Composable
internal fun aspectLabel(m: Int) = stringResource(ASPECT_OPTIONS.firstOrNull { it.first == (when (m) { 1 -> 3; 2 -> 4; else -> m }) }?.second ?: R.string.player_aspect_fit)
@Composable
internal fun voiceLabel(v: Int) = stringResource(voiceLabelRes(v))

internal fun sleepLabel(res: android.content.res.Resources, m: Int): String = when (m) {
    0 -> res.getString(R.string.common_off)
    60 -> res.getString(R.string.player_sleep_1h)
    90 -> res.getString(R.string.player_sleep_1h30)
    120 -> res.getString(R.string.player_sleep_2h)
    else -> res.getQuantityString(R.plurals.player_minutes, m, m)
}

@Composable
internal fun sleepLabel(m: Int): String {
    androidx.compose.ui.platform.LocalConfiguration.current // re-read when the language changes
    return sleepLabel(androidx.compose.ui.platform.LocalContext.current.resources, m)
}
