package com.rcx.tv.ui.player

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcx.tv.data.SetupMode
import com.rcx.tv.data.shownNo
import com.rcx.tv.R
import androidx.compose.ui.res.stringResource
import android.annotation.SuppressLint
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import com.rcx.tv.theme.RcxDark
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.layout.layout
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.rcx.tv.data.Channel
import com.rcx.tv.data.SettingsManager
import com.rcx.tv.theme.Rcx
import com.rcx.tv.theme.RcxDarkOnly
import com.rcx.tv.theme.LocalRcxColors
import com.rcx.tv.ui.main.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One audio track of the playing stream, raw (de-duplicated later by [buildLanguageChoices]). */
@androidx.annotation.OptIn(UnstableApi::class)
private data class AudioOption(
    val group: androidx.media3.common.TrackGroup,
    val trackIndex: Int,
    val language: String?,
    val name: String?,
    val selected: Boolean,
    val supported: Boolean,
)

@SuppressLint("SetJavaScriptEnabled")
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun TvPlayerScreen(
    channels: List<Channel>,
    initialIndex: Int,
    allChannelsByGroup: Map<String, List<Channel>>,
    groups: List<String>,
    onBack: () -> Unit,
    onSettings: () -> Unit = {},
    variantsFor: (String) -> List<com.rcx.tv.data.ChannelLanguage.Variant> = { emptyList() },
    initialGroup: String? = null,
    modifier: Modifier = Modifier,
    /** Catch-up: replay this programme of the launch channel instead of playing it live (null = live). */
    catchup: com.rcx.tv.data.CatchupRequest? = null,
    /** Remote buttons: open the programme guide or search (the host navigates). */
    onRemoteScreen: (com.rcx.tv.data.RemoteAction) -> Unit = {},
    /** TV: true when this player is on top of backStack, false when obscured (Settings/Guide opened). */
    isActive: Boolean = true,
) {
    val context = LocalContext.current
    val rcxRes = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    // Saveable so the current channel/group survive leaving the player (e.g. opening full Settings and
    // coming back) instead of resetting to the channel the player was originally launched with.
    // Init from the launch group (which may be the "All"/"Favorites" pseudo-category) NOT the first
    // channel's real category — otherwise launching from "All" navigated the wrong list and played a
    // random channel.
    var currentGroup by rememberSaveable { mutableStateOf(initialGroup) }
    var currentIndex by rememberSaveable { mutableIntStateOf(initialIndex.coerceIn(0, (channels.size - 1).coerceAtLeast(0))) }
    // Derived from the saved group so it rebuilds correctly after a state restore. For pseudo-categories
    // ("All"/"Favorites") there's no per-group entry, so fall back to the passed `channels` list.
    // The shared MainViewModel (activity-scoped, same instance Navigation uses) for the guide data and
    // categories the player wasn't handed (e.g. "All" when launched from News).
    val vm = remember(context) {
        context.findActivity()?.let { runCatching { ViewModelProvider(it)[MainViewModel::class.java] }.getOrNull() }
    }
    fun resolveGroup(g: String?): List<Channel> = when {
        g == null -> channels
        g == initialGroup -> allChannelsByGroup[g] ?: channels
        else -> allChannelsByGroup[g] ?: vm?.getChannelsByGroup(g) ?: emptyList()
    }
    val currentChannels = remember(currentGroup, allChannelsByGroup, channels) { resolveGroup(currentGroup) }
    // The list can change under the saved index (a favourite removed, a language hidden, a refresh):
    // stay on the channel being watched; the old index is kept only when that channel is gone.
    var playingId by rememberSaveable { mutableStateOf<String?>(null) }
    @Suppress("UNUSED_VARIABLE")
    val resynced = remember(currentChannels) {
        val id = Snapshot.withoutReadObservation { playingId }
        val i = if (id == null) -1 else currentChannels.indexOfFirst { it.id == id }
        if (i >= 0 && i != Snapshot.withoutReadObservation { currentIndex }) currentIndex = i
        i
    }
    val currentChannel = remember(currentIndex, currentChannels) { currentChannels.getOrNull(currentIndex) }
    SideEffect { currentChannel?.id?.let { if (it != playingId) playingId = it } }

    // Collapsed per-language feeds for the channel on screen (empty when it isn't a language family).
    val currentVariants = remember(currentChannel) { currentChannel?.let { variantsFor(it.id) } ?: emptyList() }
    // When the user picks a different language we play that sibling channel_id without disturbing the
    // visible channel list. Reset whenever the logical channel changes (a zap). `playingChannel` is
    // derived lower down, once `language` (the preferred audio language) is in scope.
    var langOverride by remember { mutableStateOf<Channel?>(null) }
    LaunchedEffect(currentChannel) { langOverride = null }

    // ── Catch-up (replay) state ──
    // The programme being replayed (null = live). Set from the launch request and each re-open; any
    // zap / tune / "Go live" clears it. Only applies to the channel it was made for.
    var replay by rememberSaveable(stateSaver = CatchupRequestSaver) { mutableStateOf(catchup) }
    var replayEnded by remember { mutableStateOf(false) }
    val activeReplay = replay?.takeIf { it.channelId == currentChannel?.id }
    val replayRef = rememberUpdatedState(activeReplay)
    // Last replay loaded and where it was, so a re-fetch (expired token, error) resumes in place.
    val replayResume = remember { object { var req: com.rcx.tv.data.CatchupRequest? = null } }
    // ── end catch-up state ──

    // True when the user paused (quick menu "Pause" or the Play/Pause key).
    var userPaused by remember { mutableStateOf(false) }

    // Overlay state (banner / browse / options / menu / number entry) lives apart from playback state.
    val ui = remember { PlayerUi(PlayerOverlay.Banner) }
    // Live timeshift (DVR window) state for the seek bar, the Live button and "Behind live".
    val ts = remember { Timeshift() }
    // Zap timing (logcat tag "ZapTime"): load start -> stream URL -> prepare -> READY -> first frame,
    // plus where the URL came from. One line per live load, to see where a channel change spends time.
    val zapT = remember { object {
        var t0 = 0L; var url = 0L; var prep = 0L; var ready = 0L; var keys = 0L
        var ch = ""; var via = ""; var reload = false; var open = false
        // Reference for the in-memory stats: the key press when there was one, else load start.
        var statsT0 = 0L
        fun ms(t: Long) = if (t == 0L) "-" else "${t - t0}"
        fun log(frame: Long) {
            if (!open) return
            open = false
            val ref = if (statsT0 != 0L) statsT0 else t0
            fun st(t: Long) = if (t == 0L) 0L else t - ref
            com.rcx.tv.player.ZapStats.record(com.rcx.tv.player.ZapStats.Sample(
                channel = ch, via = via, urlMs = st(url), prepareMs = st(prep), readyMs = st(ready),
                firstFrameMs = st(frame), atMs = frame))
            android.util.Log.i("ZapTime", "ch=$ch via=$via${if (reload) " reload" else ""} url=${ms(url)} prepare=${ms(prep)} " +
                "drmKeys=${ms(keys)} ready=${ms(ready)} firstFrame=${ms(frame)} ms")
        }
    } }
    // Recorded-schedule channels ("VOD playout", e.g. some Sony Yay feeds): Jio's geturl returns the
    // CURRENT programme's file (SonyLIV, partner=jiotvvod), not a live stream. We start it at the
    // scheduled position and load the next file when it ends. Known from the URL at load, and from
    // the timeline (a non-live, non-placeholder window) once it is prepared.
    var vodItem by remember { mutableStateOf(false) }
    // The loaded stream URL without its query: a refreshed token is only applied to the same file.
    val streamBase = remember { java.util.concurrent.atomic.AtomicReference("") }
    
    val settingsManager = remember { SettingsManager.get(context) }
    val favoriteChannels by settingsManager.favoriteChannelsFlow.collectAsStateWithLifecycle(initialValue = emptySet())
    val playerSetupMode by settingsManager.setupModeFlow.collectAsStateWithLifecycle(initialValue = null)
    val upIsNext by settingsManager.upIsNextChannelFlow.collectAsStateWithLifecycle(initialValue = true)
    // "Refresh Login" (server mode) state shown in the right-side overlay.
    var refreshingCreds by remember { mutableStateOf(false) }

    // Programme guide: the channel being watched always gets its guide; other rows follow the setting.
    val epgModeState = settingsManager.epgModeFlow.collectAsStateWithLifecycle(initialValue = false)
    // TV channel browser: two-pane panel (default) or the old tile strip.
    val browserPanel by settingsManager.playerBrowserPanelFlow.collectAsStateWithLifecycle(initialValue = true)
    val epg = remember(vm) { EpgSource(vm, epgModeState) }

    var quality by remember { mutableStateOf("auto") }
    var language by remember { mutableStateOf("hi") }
    var resizeMode by remember { mutableIntStateOf(0) }

    // Follow the user's Default Audio Language: for a collapsed family, auto-select the matching
    // language feed unless the user has manually overridden it for this channel. The feed actually
    // sent to the player is: manual override, else preferred-language feed, else the logical channel.
    val preferredVariant = remember(currentVariants, language) {
        currentVariants.firstOrNull { it.langCode == language }?.channel
    }
    val playingChannel = langOverride ?: preferredVariant ?: currentChannel
    val playingRef = rememberUpdatedState(playingChannel)
    

    // Real audio tracks exposed by the current stream (for reliable language switching).
    var audioTracks by remember { mutableStateOf<List<AudioOption>>(emptyList()) }

    // Sleep timer: 0 = off. When set, the player exits after the chosen number of minutes.
    var sleepTimerMin by remember { mutableIntStateOf(0) }
    LaunchedEffect(sleepTimerMin) {
        if (sleepTimerMin > 0) {
            delay(sleepTimerMin * 60_000L)
            onBack()
        }
    }

    // Gate the first prepare() on the saved prefs being loaded. `quality` starts at "auto" and the real
    // value arrives from DataStore a beat later; because the media-source effect used to key on
    // `quality`, that late arrival re-fetched the stream and re-prepared the player *while it was
    // already playing* — a visible hitch a second into every channel. Quality doesn't affect the stream
    // URL at all (Jio serves one MPD containing every rendition), so it must not drive a reload.
    var prefsLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        quality = settingsManager.defaultQualityFlow.first()
        language = settingsManager.defaultLanguageFlow.first()
        resizeMode = settingsManager.playerResizeModeFlow.first()
        prefsLoaded = true
    }
    LaunchedEffect(Unit) {
        settingsManager.playerResizeModeFlow.collect { mode ->
            resizeMode = mode
        }
    }

    // Player state
    var isBuffering by remember { mutableStateOf(true) }
    val lastTuneKey = remember { object { var value: String? = null } }
    // A load may finish after Home / Settings: it must not start the sound then (read in the load effect).
    val lifecycleOwner = LocalLifecycleOwner.current
    val isActiveState = rememberUpdatedState(isActive)
    // Held CH+/CH-/Up/Down: the zap came from a key repeat, so the load waits for the hold to end.
    val zapHold = remember { object { var repeat = false; var lastAt = 0L } }
    // Non-null only when playback has failed and auto-recovery has been exhausted.
    var playbackError by remember { mutableStateOf<PlayerError?>(null) }

    // Stream auto-recovery: Jio live URLs carry a short-lived Akamai cookie (__hdnea__) that expires
    // after a while, which surfaces as a sudden black screen. On error we re-fetch the stream URL
    // (which regenerates the cookie). The counter resets after a minute of steady playback (STATE_READY),
    // so a long session can recover indefinitely instead of dying after a fixed number of errors.
    val retryCount = remember { mutableIntStateOf(0) }
    val retryReset = remember { object { var job: kotlinx.coroutines.Job? = null } }
    var streamRefreshTrigger by remember { mutableIntStateOf(0) }
    // PlaybackRecovery (player/PlaybackRecovery.kt) decides what to do after an error or a stall; this is
    // the executor. `reconnecting` drives the solid chip while a recovery is pending or loading. The decoder
    // fallback is held here, not saved: it only lasts for this player screen.
    val recovery = remember { com.rcx.tv.player.PlaybackRecovery(clock = android.os.SystemClock::elapsedRealtime) }
    val recoveryRun = remember { object { var job: kotlinx.coroutines.Job? = null } }
    // QualityPolicy: "auto" means Highest. A confirmed stall steps the cap down one rung, 45 s of steady
    // playing steps it back up. `qpStep` mirrors qp.recoveryStep so the track-selector effect re-runs.
    val qp = remember { com.rcx.tv.player.QualityPolicy(clock = android.os.SystemClock::elapsedRealtime) }
    var qpStep by remember { mutableIntStateOf(0) }
    var reconnecting by remember { mutableStateOf(false) }
    var decoderFallback by remember { mutableStateOf(false) }
    val pausedNow = rememberUpdatedState(userPaused)
    // Bumping this re-attaches the audio effect (see the buffering watchdog + AudioEnhancer) to kick a
    // stalled AudioTrack alive without touching the stream.
    var audioKick by remember { mutableIntStateOf(0) }
    val kickCount = remember { mutableIntStateOf(0) }

    // Player-affecting prefs. Read reactively (NEVER block the main thread here — doing so caused
    // jank/black-screen on entry). Tunneling is applied live via track-selection params below; the
    // hardware-decoder mode can only be set at construction, so the player is keyed on it.
    // null until DataStore answers: the player is built once, with the saved values (building it with
    // defaults first meant a second ExoPlayer and a second stream load on every open).
    // "auto" | "on" | "off" (video integration; the old boolean maps to "on"/"auto" in SettingsManager).
    val tunnelingPref by settingsManager.tunnelingModeFlow.collectAsStateWithLifecycle(initialValue = null)
    val frameRatePref by settingsManager.frameRateMatchFlow.collectAsStateWithLifecycle(initialValue = null)
    val statsOverlayOn by settingsManager.statsOverlayFlow.collectAsStateWithLifecycle(initialValue = false)
    val hardwareOnlyPref by settingsManager.hardwareDecoderFlow.collectAsStateWithLifecycle(initialValue = null)
    val bufferSecPref by settingsManager.playbackBufferSecFlow.collectAsStateWithLifecycle(initialValue = null)

    // Audio enhancement settings + the effect engine.
    val voiceBoost by settingsManager.voiceBoostFlow.collectAsStateWithLifecycle(initialValue = 2)
    val audioNormalize by settingsManager.audioNormalizeFlow.collectAsStateWithLifecycle(initialValue = false)
    // LoudnessEnhancer handles makeup loudness; the dialogue processor does center-channel voice
    // isolation. Keyed on player build settings so rebuilt players get their own processor instance.
    val audioEnhancer = remember { com.rcx.tv.player.AudioEnhancer() }
    // What the audio output is doing (PCM vs passthrough); the effects are bypassed on passthrough.
    val audioMonitor = remember { com.rcx.tv.player.audio.AudioOutputMonitor() }
    val audioOut by audioMonitor.info.collectAsStateWithLifecycle()
    val tunnelingOn = tunnelingPref
    val hardwareOnly = hardwareOnlyPref
    val bufferSec = bufferSecPref
    if (tunnelingOn == null || hardwareOnly == null || bufferSec == null || frameRatePref == null) {
        Box(modifier.fillMaxSize().background(Color.Black))
        return
    }
    val frameRateMode = com.rcx.tv.player.video.FrameRateMode.parse(frameRatePref)
    val tunnelingSetting = com.rcx.tv.player.video.TunnelingSetting.parse(tunnelingOn)
    // The stream (DRM or not) is unknown when the player is built, so assume DRM: "On" then needs a secure
    // tunneled decoder, and "Auto" only enables tunneling on models in TunnelingPolicy.knownGood (empty).
    val hasSecureTunnel = remember(tunnelingSetting) {
        tunnelingSetting == com.rcx.tv.player.video.TunnelingSetting.ON &&
            runCatching { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfo(MimeTypes.VIDEO_H264, true, true) != null }.getOrDefault(false)
    }
    val tunnelActive = com.rcx.tv.player.video.TunnelingPolicy.resolve(
        setting = tunnelingSetting, isDrm = true, hasSecureTunneledDecoder = hasSecureTunnel,
    ) && !decoderFallback
    val dialogueProcessor = remember(hardwareOnlyPref, tunnelingPref, bufferSecPref, decoderFallback) {
        com.rcx.tv.player.DialogueAudioProcessor()
    }

    // ExoPlayer is built using our custom factory to ensure Android TV optimizations. Keyed on the
    // settings that can only be applied at construction so changing any of them rebuilds the player;
    // the DisposableEffect below releases the previous instance when that happens.
    val exoPlayer = remember(hardwareOnlyPref, tunnelingPref, bufferSecPref, decoderFallback, frameRateMode) {
        com.rcx.tv.player.RcxPlayerFactory.create(
            context,
            language,
            tunneling = tunnelActive,
            hardwareOnly = hardwareOnly && !decoderFallback,
            maxBufferSec = bufferSec,
            dialogueProcessor = dialogueProcessor,
            audioMonitor = audioMonitor,
            // ALWAYS: FrameRateMatcher owns the display switch, so ExoPlayer's own switching stays off.
            videoChangeFrameRateStrategy = if (frameRateMode == com.rcx.tv.player.video.FrameRateMode.ALWAYS)
                C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
        )
    }

    LaunchedEffect(resizeMode, exoPlayer) {
        val targetScaling = if (resizeMode == 3 || resizeMode == 4 || resizeMode == 6) {
            C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
        } else {
            C.VIDEO_SCALING_MODE_SCALE_TO_FIT
        }
        exoPlayer.videoScalingMode = targetScaling
    }

    // Deterministic audio session id: generate one and bind the player to it so audio-effect
    // attachment is reliable (the onAudioSessionIdChanged callback was unreliable on this hardware).
    val audioSessionId = remember(exoPlayer) {
        val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        val id = am.generateAudioSessionId()
        runCatching { exoPlayer.setAudioSessionId(id) }
        id
    }

    // Holds the freshest Akamai `__hdnea__` token. Read on the player's loader threads, written by the
    // refresh loop below, so it's an AtomicReference.
    val tokenHolder = remember { java.util.concurrent.atomic.AtomicReference("") }
    // Headers for the AES-128 key of the non-DRM HLS. The key lives on tv.media.jio.com and
    // authenticates like the Widevine license server (ssoToken/Accesstoken/crmid…), NOT like the CDN,
    // so sending the CDN stream headers there gets a 403 and the stream never decrypts.
    val keyHeadersHolder = remember { java.util.concurrent.atomic.AtomicReference<Map<String, String>>(emptyMap()) }

    // Reuse data source factories to avoid GC pressure on every channel switch. Manifests, segments
    // and AES keys go over the app's ONE OkHttp client (data/Net.kt): HTTP/2 to the CDN, pooled
    // connections shared with the zap prefetch's manifest probe and with Coil. Redirects (incl.
    // http<->https) are followed by the client; timeouts are set there (connect 8 s, read 15 s).
    // The Widevine license request is not routed here: it keeps Media3's default DRM HTTP stack.
    val httpDataSourceFactory = remember {
        OkHttpDataSource.Factory(com.rcx.tv.data.Net.client)
    }
    // Applies the latest Akamai token to EVERY request (manifest + segments) two ways, because Jio
    // authorizes segments via BOTH the URL query token AND a `Cookie: __hdnea__=...` header:
    //   1) rewrite the `__hdnea__` query param in the URL (if present), and
    //   2) override the Cookie header with the fresh token.
    // So the CDN never sees an expired token -> no 403 -> no reload. With no fresh token yet, the
    // original (still-valid) request is used unchanged.
    val resolvingDataSourceFactory = remember {
        androidx.media3.datasource.ResolvingDataSource.Factory(httpDataSourceFactory) { dataSpec ->
            val token = tokenHolder.get()
            val keyHeaders = keyHeadersHolder.get()
            if (keyHeaders.isNotEmpty() && isHlsKeyUri(dataSpec.uri.toString())) {
                dataSpec.withRequestHeaders(keyHeaders)
            } else if (token.isEmpty()) {
                dataSpec
            } else {
                val marker = "__hdnea__="
                var spec = dataSpec
                val uriStr = spec.uri.toString()
                val i = uriStr.indexOf(marker)
                if (i >= 0) {
                    spec = spec.withUri(android.net.Uri.parse(uriStr.substring(0, i) + marker + token))
                }
                val headers = HashMap(spec.httpRequestHeaders)
                headers["Cookie"] = marker + token
                spec.withRequestHeaders(headers)
            }
        }
    }
    val mediaSourceFactory = remember {
        DefaultMediaSourceFactory(context)
            .setDataSourceFactory(resolvingDataSourceFactory)
            // Retry transient/expiry errors (incl. 403/404 from an expired token) instead of failing
            // fatally and reloading. Works with the token rewrite above so the retry uses a fresh token.
            .setLoadErrorHandlingPolicy(com.rcx.tv.player.JioLoadErrorHandlingPolicy())
    }

    LaunchedEffect(exoPlayer, language, quality, qpStep) {
        // NOTE: the anti-glitch setAllowVideoNonSeamlessAdaptiveness(false) is applied in
        // RcxPlayerFactory — it lives on DefaultTrackSelector.Parameters.Builder, not on the base
        // TrackSelectionParameters.Builder that buildUpon() returns here. It persists across these
        // updates because buildUpon() carries the existing parameters forward.
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(language)
        // Tunneling is applied at construction (see remember key above), not here, because the base
        // TrackSelectionParameters.Builder doesn't expose setTunnelingEnabled in Media3 1.4.

        // An explicit quality choice is a FLOOR as well as a ceiling. Previously these were max-only
        // caps, so ABR was free to sit on Jio's ~80 kbps / 480p rendition even when the user had asked
        // for 1080p — the "doesn't follow my quality setting, starts blurry and creeps up" complaint.
        // Pinning min == max keeps the chosen tier locked. This can't black-screen: DefaultTrackSelector
        // has exceedVideoConstraintsIfNecessary=true by default, so a channel whose top rendition is
        // below the floor still falls back to its best available.
        // "auto" (shown as "Highest") = no cap; recovery may lower it temporarily. Manual choices are never
        // lowered by QualityPolicy. Pinned min==max for high/medium keeps the chosen tier locked; the
        // selector's exceedVideoConstraintsIfNecessary stops that from black-screening.
        com.rcx.tv.player.QualityPolicy.apply(
            builder,
            qp.paramsFor(com.rcx.tv.player.QualityPolicy.parse(quality)),
        )

        exoPlayer.trackSelectionParameters = builder.build()
    }

    // Carries out what PlaybackRecovery decided: wait the backoff, then act, unless the user zapped away in the
    // meantime (a stale retry must not reload the new channel). One recovery at a time: a new one replaces it.
    fun act(a: com.rcx.tv.player.PlaybackRecovery.Action) {
        recoveryRun.job?.cancel()
        if (a is com.rcx.tv.player.PlaybackRecovery.Action.GiveUp) {
            android.util.Log.d("TvPlayer", "Recovery gave up (${a.category})")
            reconnecting = false
            isBuffering = false
            playbackError = PlayerError(R.string.player_err_picture_stopped, ErrorAction.Retry, ErrorAction.NextChannel)
            return
        }
        val failed = playingRef.value
        reconnecting = true
        // Reloading the URL: a non-zero retryCount also makes a Zee channel use Jio's own stream, as before.
        fun reload() { if (retryCount.intValue == 0) retryCount.intValue = 1; streamRefreshTrigger++ }
        recoveryRun.job = scope.launch {
            android.util.Log.d("TvPlayer", "Recovery: $a")
            delay(a.delayMs)
            if (playingRef.value != failed) return@launch
            when (a) {
                is com.rcx.tv.player.PlaybackRecovery.Action.ResyncLive -> {
                    ts.reset()
                    exoPlayer.seekToDefaultPosition()
                    exoPlayer.prepare()
                }
                is com.rcx.tv.player.PlaybackRecovery.Action.RePrepare ->
                    // Nothing loaded yet (the URL fetch is what stalled): load it instead.
                    if (exoPlayer.mediaItemCount == 0) reload() else exoPlayer.prepare()
                is com.rcx.tv.player.PlaybackRecovery.Action.RefreshToken -> {
                    val ch = playingRef.value
                    if (ch != null && !com.rcx.tv.data.CustomPlaylist.isCustom(ch.channelNumber)) {
                        val auth = settingsManager.currentAuth()
                        if (auth != null) com.rcx.tv.data.suspendRunCatching {
                            com.rcx.tv.data.JioApiClient.refreshCredentials(context, failedAuthToken = auth.authToken)
                        }
                    }
                    if (playingRef.value == failed) reload()
                }
                is com.rcx.tv.player.PlaybackRecovery.Action.ReResolveUrl -> reload()
                is com.rcx.tv.player.PlaybackRecovery.Action.ResetDrm -> {
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    reload()
                }
                is com.rcx.tv.player.PlaybackRecovery.Action.DecoderFallback ->
                    // Rebuilds the player (software decoders allowed, no tunneling); the load effect then
                    // gives the new instance its media source.
                    if (decoderFallback) exoPlayer.prepare() else {
                        decoderFallback = true
                        // Software decoding can't keep up with the top rendition: take one rung off so the
                        // fallback and QualityPolicy cooperate instead of stalling again.
                        if (qp.onStall()) qpStep = qp.recoveryStep
                    }
                is com.rcx.tv.player.PlaybackRecovery.Action.GiveUp -> Unit
            }
        }
    }

    // Listen for errors (keyed on exoPlayer so a rebuilt player gets its own listener)
    DisposableEffect(exoPlayer) {
        // What is really on screen: decoded size (VideoSize, shorter side after rotation / pixel ratio) and the
        // playing Format's frame rate / bitrate. Hidden until the first frame. State is written only on change.
        fun updateVideoBadge(fmt: androidx.media3.common.Format? = exoPlayer.videoFormat) {
            if (ui.curtainClosed) return
            val h = decodedShortSide(exoPlayer.videoSize)
            val fr = fmt?.frameRate ?: -1f
            val fps = if (fr > 0f) fr else 0f
            val br = fmt?.let { formatBitrate(it) } ?: 0
            if (ui.videoHeight != h) ui.videoHeight = h
            if (ui.videoFps != fps) ui.videoFps = fps
            if (ui.videoBitrate != br) ui.videoBitrate = br
        }
        val badgeAnalytics = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onVideoInputFormatChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
            ) = updateVideoBadge(format)
        }
        exoPlayer.addAnalyticsListener(badgeAnalytics)
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                updateVideoBadge()
                val opts = mutableListOf<AudioOption>()
                // Diagnostic: log EVERY audio track the loaded manifest exposes, including ones the
                // device can't decode (adaptiveSupported/isSupported), so "missing language" reports can
                // be traced to (a) not present in the stream, or (b) unsupported codec. Filter logcat by
                // tag "TvPlayerAudio".
                val diag = StringBuilder()
                for (g in tracks.groups) {
                    if (g.type == androidx.media3.common.C.TRACK_TYPE_AUDIO) {
                        for (i in 0 until g.length) {
                            val f = g.getTrackFormat(i)
                            val lang = f.language
                            diag.append("\n  [${lang ?: "?"}] label=${f.label} codec=${f.codecs ?: f.sampleMimeType} " +
                                "ch=${f.channelCount} supported=${g.isTrackSupported(i)} selected=${g.isTrackSelected(i)}")
                            opts.add(AudioOption(g.mediaTrackGroup, i, lang, f.label, g.isTrackSelected(i), g.isTrackSupported(i)))
                        }
                    }
                }
                android.util.Log.d("TvPlayerAudio", "audio tracks (${opts.size}):$diag")
                // Offer only tracks the device can play, unless none are (then offer all, so the
                // language never looks "missing"; the log above says which codec failed).
                audioTracks = opts.filter { it.supported }.ifEmpty { opts }

                // Diagnostic: which VIDEO rendition did ABR actually pick? Filter logcat by tag
                // "TvPlayerVideo" to confirm the quality setting is being honoured (the selected line
                // should match the chosen tier, not Jio's ~80 kbps floor).
                val vdiag = StringBuilder()
                for (g in tracks.groups) {
                    if (g.type == androidx.media3.common.C.TRACK_TYPE_VIDEO) {
                        for (i in 0 until g.length) {
                            val f = g.getTrackFormat(i)
                            vdiag.append("\n  ${f.width}x${f.height} @${f.bitrate}bps " +
                                "codec=${f.codecs} supported=${g.isTrackSupported(i)} " +
                                "SELECTED=${g.isTrackSelected(i)}")
                        }
                    }
                }
                android.util.Log.d("TvPlayerVideo", "video renditions:$vdiag")
            }
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (timeline.isEmpty) return
                val w = timeline.getWindow(exoPlayer.currentMediaItemIndex.coerceIn(0, timeline.windowCount - 1),
                    androidx.media3.common.Timeline.Window())
                // A replay is a file too, but not a recorded-schedule channel (catch-up).
                if (!w.isPlaceholder && !w.isLive && !vodItem && replayRef.value == null) vodItem = true
            }
            override fun onRenderedFirstFrame() {
                zapT.log(android.os.SystemClock.elapsedRealtime())
                ui.curtainClosed = false
                updateVideoBadge()
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) = updateVideoBadge()
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && zapT.open && zapT.ready == 0L) zapT.ready = android.os.SystemClock.elapsedRealtime()
                // Catch-up: the replayed programme is over -> "Watch next programme" / "Go live".
                if (state == Player.STATE_ENDED && replayRef.value != null) replayEnded = true
                // Schedule file finished: Jio now hands out the next programme's file.
                if (state == Player.STATE_ENDED && vodItem) {
                    android.util.Log.d("TvPlayer", "Schedule file ended: loading the next programme")
                    streamRefreshTrigger++
                }
                isBuffering = state == Player.STATE_BUFFERING
                when {
                    state == Player.STATE_BUFFERING && !pausedNow.value -> recovery.onBuffering()
                    state == Player.STATE_READY && exoPlayer.playWhenReady -> recovery.onPlaying()
                    else -> recovery.onIdle()
                }
                // Any non-READY state (incl. a stall) means this READY spell wasn't steady.
                retryReset.job?.cancel()
                if (state == Player.STATE_READY) {
                    // Playback recovered -> clear any error. Reset the recovery budget only after a minute
                    // of steady playback: resetting on every READY let a play-freeze-reload loop run forever
                    // without ever showing the error.
                    retryReset.job = scope.launch {
                        delay(60_000)
                        retryCount.intValue = 0
                    }
                    playbackError = null
                    reconnecting = false
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) recovery.onPlaying()
            }
            override fun onPlayerError(error: PlaybackException) {
                // Classify, then back off, refresh the token, re-resolve the URL, reset DRM, resync to live or
                // rebuild with software decoding (PlaybackRecovery); it gives up after its budget.
                act(recovery.onError(com.rcx.tv.player.PlaybackRecovery.infoFrom(error)))
            }
        }
        exoPlayer.addListener(listener)
        val drmTiming = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDrmKeysLoaded(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime) {
                if (zapT.open && zapT.keys == 0L) zapT.keys = android.os.SystemClock.elapsedRealtime()
            }
        }
        exoPlayer.addAnalyticsListener(drmTiming)
        onDispose { exoPlayer.removeListener(listener); exoPlayer.removeAnalyticsListener(drmTiming); exoPlayer.removeAnalyticsListener(badgeAnalytics) }
    }

    LaunchedEffect(playingChannel) {
        retryCount.intValue = 0 // Reset retries on intentional channel/language change
        playbackError = null
        recoveryRun.job?.cancel()
        reconnecting = false
        recovery.reset() // fresh budget per zap
        qp.reset(); qpStep = 0
    }
    // Steady-playing ticks let QualityPolicy climb back up a rung at a time after a downshift.
    LaunchedEffect(exoPlayer) {
        while (true) {
            delay(5_000)
            if (exoPlayer.isPlaying) { if (qp.onPlaying()) qpStep = qp.recoveryStep } else qp.onNotPlaying()
        }
    }
    // A quality change doesn't reload the stream, so it must not hide an error (that left a black screen).
    LaunchedEffect(quality) { retryCount.intValue = 0 }

    // Keyed on exoPlayer too: if the player is rebuilt (e.g. saved buffer/decoder/tunneling prefs load
    // a moment after open, or the hardware-decoder toggle changes), the NEW instance must be given the
    // media source — otherwise it buffers forever until some other change re-triggers this. That was the
    // "loads until I change a setting" bug.
    // Set while the app is stopped in the background, so error / retry / timer paths don't re-prepare the
    // stopped player there; the return to the foreground loads a fresh stream.
    val background = remember { object { var stopped = false } }
    // A retry (error or stuck load) plays Jio's own stream instead of a third-party one, and the token
    // loop then keeps renewing that same stream. Reset by every zap (retryCount back to 0).
    val ownStream = remember { object { var only = false } }
    LaunchedEffect(exoPlayer, playingChannel, prefsLoaded, streamRefreshTrigger, activeReplay) {
        if (background.stopped) return@LaunchedEffect
        val ch = playingChannel
        // Catch-up: replay this programme (from Jio's catch-up CDN) instead of the live stream.
        val cu = activeReplay
        // Re-loading the same replay (token expiry, error): carry on from where it was.
        val resumeMs = if (cu != null && cu == replayResume.req) exoPlayer.currentPosition.coerceAtLeast(0L) else 0L
        replayResume.req = cu
        ts.replay = cu != null
        // Wait for the saved prefs before the first prepare(), so the correct quality constraints are
        // already in place and playback never has to switch rendition (and re-init the secure decoder)
        // right after it starts. NOTE: `quality` is deliberately NOT a key here — it does not change
        // the stream URL, only track selection, which the separate effect below applies live.
        if (ch != null && prefsLoaded) {
            // New channel / replay: cover the old picture with black (fades out at the first frame).
            val tuneKey = ch.id + "|" + (cu?.toString() ?: "")
            if (lastTuneKey.value != tuneKey) {
                lastTuneKey.value = tuneKey
                ui.videoHeight = 0; ui.videoFps = 0f; ui.videoBitrate = 0
                ui.beginTune()
            }
            if (cu == null) zapT.apply {
                reload = this.ch == ch.channelNumber.toString() && open.not() && t0 != 0L
                t0 = android.os.SystemClock.elapsedRealtime(); url = 0L; prep = 0L; ready = 0L; keys = 0L
                this.ch = ch.channelNumber.toString(); via = ""; open = true
                statsT0 = com.rcx.tv.player.ZapStats.begin(t0)
            } else { zapT.open = false; com.rcx.tv.player.ZapStats.abandon() }
            // Persist the representative (logical) channel for autoplay, not the language sibling, and
            // move it to the front of "Recent". These are DataStore disk writes, so they run in their
            // own child coroutine AFTER prepare() (or once the load has failed) instead of being
            // awaited before the stream request: they used to sit in front of every zap. A child of
            // this effect, so a newer zap cancels a stale write and the last channel/group always
            // come from the same tune.
            val lastId = currentChannel?.id
            val lastGroup = currentGroup
            fun persistLastChannel() = launch {
                lastId?.let { settingsManager.setLastChannelId(it) }
                settingsManager.setLastChannelGroup(lastGroup)
            }
            // Held zap: only the banner follows each step; the stream loads once the keys stop.
            if (zapHold.repeat) {
                delay(ZapHoldSettleMs)
                zapHold.repeat = false
            }
            // The old stream keeps playing while auth (memory-cached, off-main) and the stream URL
            // resolve; it is stopped only when the new source is ready to replace it (or on failure),
            // so the stop/decoder teardown no longer sits in front of the network round trip.
            isBuffering = true
            fun stopOld() {
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                // After stop/clear: their (synchronous) IDLE callback would clear it again.
                isBuffering = true
            }

            // Own-playlist channels need no Jio sign-in (their streams never go to Jio).
            val authData = settingsManager.currentAuth()
                ?: if (com.rcx.tv.data.CustomPlaylist.isCustom(ch.channelNumber)) com.rcx.tv.data.JioApiClient.AuthData("", "", "", "", "", "") else null

            if (authData == null) {
                android.util.Log.e("TvPlayer", "Missing auth data")
                stopOld()
                persistLastChannel()
                isBuffering = false
                com.rcx.tv.player.ZapStats.abandon()
                playbackError = PlayerError(R.string.player_err_not_signed_in, ErrorAction.Settings)
                return@LaunchedEffect
            }
            
            val chNumber = ch.channelNumber.toString()
            android.util.Log.d("TvPlayer", "Fetching stream URL for channel $chNumber")
            
            val result = if (cu != null) {
                // The channel the guide entry belongs to (not a language sibling): its srno is for it.
                com.rcx.tv.data.JioApiClient.getStreamUrl(context, cu.channelNumber.toString(), authData, catchup = cu.toParams())
            } else {
                ownStream.only = retryCount.intValue > 0
                val own = com.rcx.tv.data.JioApiClient.getStreamUrl(context, chNumber, authData, thirdParty = !ownStream.only)
                // Jio refuses it (not in the plan, e.g. Zee TV): back to the third-party stream, not an error.
                // Also when the 15-minute memory sent it to Jio: forget it, so the fallback really asks the third party.
                if (own.isFailure && com.rcx.tv.data.ZeeRepository.isZeeChannel(chNumber) &&
                    (ownStream.only || com.rcx.tv.data.JioApiClient.forgetOwnStream(chNumber))) {
                    ownStream.only = false
                    com.rcx.tv.data.JioApiClient.getStreamUrl(context, chNumber, authData)
                } else own
            }

            if (result.isSuccess) {
                val streamData = result.getOrNull()!!
                val finalUrl = streamData.streamUrl
                // Before the shared token / header holders change, so the old stream's requests never see them.
                stopOld()
                zapT.url = android.os.SystemClock.elapsedRealtime(); zapT.via = streamData.via

                // Seed the token holder so the ResolvingDataSource and refresh loop have the current token.
                tokenHolder.set(com.rcx.tv.data.JioApiClient.extractHdneaToken(finalUrl))
                streamBase.set(finalUrl.substringBefore('?'))
                vodItem = cu == null && isScheduleFileUrl(finalUrl)
                replayEnded = false
                keyHeadersHolder.set(if (streamData.isMpd) emptyMap() else streamData.licenseHeaders)

                // Host only: Xtream links carry the login in the path.
                android.util.Log.d("TvPlayer", "Loading stream: ${android.net.Uri.parse(finalUrl).host} (isMpd: ${streamData.isMpd})")

                val mediaItemBuilder = MediaItem.Builder()
                    .setUri(finalUrl)
                    .setMimeType(when {
                        streamData.isMpd -> MimeTypes.APPLICATION_MPD
                        streamData.detectType -> null // own playlist (e.g. Xtream MPEG-TS): detect from the stream
                        else -> MimeTypes.APPLICATION_M3U8
                    })
                    // What the MediaSession shows ("now playing"). Live: the channel only, since a show title
                    // set here would go stale at the next programme (no reload). Catch-up: the replayed show.
                    .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().apply {
                        val name = currentChannel?.name ?: ch.name
                        if (cu != null) setTitle(cu.title).setArtist(name) else setTitle(name)
                    }.build())
                    // Play ~20s behind the live edge so brief network/CDN jitter is absorbed by the
                    // buffer instead of starving the player and causing a rebuffer (the "loading").
                    .setLiveConfiguration(
                        MediaItem.LiveConfiguration.Builder()
                            .setTargetOffsetMs(20000)
                            .build()
                    )

                val isJwk = streamData.licenseUrl.startsWith("jwk:")
                if (streamData.isMpd && streamData.licenseUrl.isNotEmpty() && !isJwk) {
                    val drmConfig = MediaItem.DrmConfiguration.Builder(androidx.media3.common.C.WIDEVINE_UUID)
                        .setLicenseUri(streamData.licenseUrl)
                        .setLicenseRequestHeaders(streamData.licenseHeaders)
                        // Don't hard-block the pipeline on the Widevine license round-trip: render any
                        // clear leading segments while the key is still being fetched. Shaves the
                        // license RTT off every channel zap. The device already does secure hardware
                        // (L1) decode, so protected segments still wait for their key as required.
                        .setPlayClearContentWithoutKey(true)
                        // NOTE: multiSession is deliberately left at the default (false). Enabling it
                        // spun up a fresh Widevine session on every key rotation, and logcat showed the
                        // resulting CryptoHal/CDM churn contributing to the mid-playback hitch.
                        .build()
                    mediaItemBuilder.setDrmConfiguration(drmConfig)
                }

                httpDataSourceFactory.setDefaultRequestProperties(streamData.headers)
                ts.reset()
                ts.replay = cu != null

                val mediaSource = if (isJwk) {
                    val jwkJson = streamData.licenseUrl.removePrefix("jwk:")
                    val drmCallback = androidx.media3.exoplayer.drm.LocalMediaDrmCallback(jwkJson.toByteArray(Charsets.UTF_8))
                    val drmSessionManager = androidx.media3.exoplayer.drm.DefaultDrmSessionManager.Builder()
                        .setUuidAndExoMediaDrmProvider(androidx.media3.common.C.CLEARKEY_UUID, androidx.media3.exoplayer.drm.FrameworkMediaDrm.DEFAULT_PROVIDER)
                        .build(drmCallback)
                    DefaultMediaSourceFactory(context)
                        .setDataSourceFactory(resolvingDataSourceFactory)
                        .setDrmSessionManagerProvider { drmSessionManager }
                        .setLoadErrorHandlingPolicy(com.rcx.tv.player.JioLoadErrorHandlingPolicy())
                        .createMediaSource(mediaItemBuilder.build())
                } else {
                    mediaSourceFactory.createMediaSource(mediaItemBuilder.build())
                }

                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    // A track override belongs to one stream; a new stream picks by preferred language.
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                        .clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_AUDIO).build()
                    com.rcx.tv.player.ZapStats.section("rcx.zap.prepare") {
                        exoPlayer.setMediaSource(mediaSource)
                        if (resumeMs > 0) exoPlayer.seekTo(resumeMs) // catch-up: same replay, same place
                        exoPlayer.prepare()
                    }
                    zapT.prep = android.os.SystemClock.elapsedRealtime()
                    // Never un-pause the user, nor start sound behind Settings/Guide or in the background.
                    exoPlayer.playWhenReady = !userPaused && isActiveState.value &&
                        lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                    ts.paused = userPaused
                }
                persistLastChannel()
            } else {
                persistLastChannel()
                val fetchEx = result.exceptionOrNull()
                val fetchErr = fetchEx?.message ?: ""
                android.util.Log.e("TvPlayer", "Failed to fetch stream: $fetchErr")
                // No stream for this channel: drop the old one so its last frame doesn't sit under the
                // new channel's name and error (issue #4).
                withContext(kotlinx.coroutines.Dispatchers.Main) { stopOld(); isBuffering = false }
                com.rcx.tv.player.ZapStats.abandon()
                // Jio refusing the channel, or its stream being gone from the CDN, won't fix itself in
                // the next few seconds — say so at once instead of retrying 5x and then blaming the login.
                if (cu != null && fetchEx !is com.rcx.tv.data.JioApiClient.SessionExpiredException &&
                    (fetchEx is com.rcx.tv.data.JioApiClient.ChannelBlockedException || retryCount.intValue >= 2)) {
                    // Catch-up: Jio won't hand out this show (any more). Say so; live is one press away.
                    isBuffering = false
                    playbackError = PlayerError(R.string.player_err_no_replay, ErrorAction.GoLive, ErrorAction.Retry)
                } else if (fetchEx is com.rcx.tv.data.JioApiClient.SessionExpiredException) {
                    isBuffering = false
                    playbackError = if (SetupMode.isServerBacked(playerSetupMode))
                        PlayerError(R.string.player_err_server_sign_in_expired, ErrorAction.Retry)
                    else PlayerError(R.string.player_err_sign_in_expired, ErrorAction.Settings, ErrorAction.Retry)
                } else if (fetchEx is com.rcx.tv.data.JioApiClient.AllChannelsRefusedException) {
                    isBuffering = false
                    playbackError = if (SetupMode.isServerBacked(playerSetupMode))
                        PlayerError(R.string.player_err_all_refused_server, ErrorAction.Retry)
                    else PlayerError(R.string.player_err_all_refused, ErrorAction.Retry, ErrorAction.Settings)
                } else if (fetchEx is com.rcx.tv.data.JioApiClient.ChannelBlockedException) {
                    isBuffering = false
                    playbackError = PlayerError(
                        if (fetchEx is com.rcx.tv.data.JioApiClient.ChannelNotInPlanException) R.string.error_not_in_plan
                        else R.string.player_err_not_provided,
                        ErrorAction.NextChannel, ErrorAction.Retry)
                } else if (fetchEx is com.rcx.tv.data.JioApiClient.ChannelUnavailableException) {
                    isBuffering = false
                    playbackError = PlayerError(R.string.player_err_offline, ErrorAction.Retry, ErrorAction.NextChannel)
                // Let the auto-recovery budget retry transient fetch failures; only show the error
                // once it's exhausted, so a one-off hiccup doesn't flash a message.
                } else if (retryCount.intValue >= 5) {
                    isBuffering = false
                    // A persistent 401/403 after the built-in credential refresh means the upstream
                    // Jio login is dead — retrying won't help. In server/RCX-TV mode that's fixed by
                    // re-logging-in the Jio account on the server, so say so instead of "press OK".
                    val authExpired = fetchErr.contains("401") || fetchErr.contains("403")
                    playbackError = when {
                        authExpired && (SetupMode.isServerBacked(playerSetupMode)) ->
                            PlayerError(R.string.player_err_server_sign_in_expired, ErrorAction.Retry)
                        authExpired -> PlayerError(R.string.player_err_sign_in_expired, ErrorAction.Settings, ErrorAction.Retry)
                        else -> PlayerError(R.string.player_err_did_not_load, ErrorAction.Retry, ErrorAction.NextChannel)
                    }
                } else {
                    retryCount.intValue++
                    delay(800L * retryCount.intValue)
                    streamRefreshTrigger++
                }
            }
        }
    }

    // Buffering watchdog. A stuck first load (the stream is prepare()d but playback never leaves
    // STATE_BUFFERING and no PlaybackException is thrown, so onPlayerError can't fire) used to sit on the
    // spinner forever. The real cause can be the AudioTrack for our explicit audio session not starting until
    // an audio effect is bound (see AudioEnhancer), so it escalates:
    //   1) at 6 s re-attach the audio effect (audioKick, up to 3 per channel), the manual "Voice Boost" fix;
    //   2) PlaybackRecovery.checkStall(): after 10 s buffering it re-prepares (x2), re-resolves the URL,
    //      and finally gives up with the "picture stopped" panel.
    // The per-channel kick budget resets on every zap.
    LaunchedEffect(playingChannel) { kickCount.intValue = 0 }
    LaunchedEffect(isBuffering, playingChannel, streamRefreshTrigger) {
        if (!isBuffering || playingChannel == null || playbackError != null || userPaused) return@LaunchedEffect
        var waited = 0
        while (isBuffering && playbackError == null && !userPaused) {
            // Also covers the URL fetch (isBuffering is set before the player has anything to buffer).
            recovery.onBuffering()
            delay(1_000)
            waited++
            if (waited == 6 && kickCount.intValue < 3) {
                kickCount.intValue++
                android.util.Log.d("TvPlayer", "Buffering watchdog: audio kick ${kickCount.intValue}")
                audioKick++
            }
            recovery.checkStall()?.let { stall ->
                if (qp.onStall()) qpStep = qp.recoveryStep
                act(stall)
            }
        }
    }

    // ─── Transparent token refresh ───
    // The Jio `__hdnea__` token expires ~120s after issue. This loop fetches a fresh stream URL a few
    // seconds BEFORE expiry and publishes the new token to tokenHolder, so the ResolvingDataSource
    // keeps rewriting requests with a valid token. Playback never sees a 403 -> no reload, no buffering.
    // Catch-up: keyed on the replay too, and it asks geturl for the SAME catch-up programme, so a
    // replay's token is only ever refreshed from a replay URL (never swapped for the live stream's).
    // Also keyed on the reload trigger, so a loop that stopped on a tokenless URL restarts after a reload.
    LaunchedEffect(exoPlayer, playingChannel, activeReplay, streamRefreshTrigger) {
        val ch = playingChannel ?: return@LaunchedEffect
        if (com.rcx.tv.data.CustomPlaylist.isCustom(ch.channelNumber)) return@LaunchedEffect // no Jio token to keep fresh
        val cu = activeReplay
        while (true) {
            val token = tokenHolder.get()
            val expSec = com.rcx.tv.data.JioApiClient.extractTokenExpiryEpochSec(token)
            val nowSec = com.rcx.tv.data.JioClock.nowMs() / 1000
            // Refresh 15s before expiry; if we can't read an expiry, re-check in 60s.
            val waitMs = if (expSec > 0) ((expSec - nowSec - 15) * 1000).coerceIn(5_000, 110_000)
                         else 60_000L
            delay(waitMs)

            // Nothing is playing while an error is on screen (e.g. "sign-in expired"); polling then
            // only re-runs failing refreshes every minute. The user's OK press reloads the stream.
            // Same when the player is stopped (background / standby): the return loads a fresh stream.
            if (playbackError != null || exoPlayer.playbackState == Player.STATE_IDLE) continue
            val authData = settingsManager.currentAuth() ?: continue
            val res = if (cu != null) com.rcx.tv.data.JioApiClient.getStreamUrl(
                context, cu.channelNumber.toString(), authData, catchup = cu.toParams(), useCache = false
            ) else com.rcx.tv.data.JioApiClient.getStreamUrl(
                context, ch.channelNumber.toString(), authData, useCache = false, thirdParty = !ownStream.only
            )
            if (res.isSuccess) {
                val newUrl = res.getOrNull()!!.streamUrl
                val newToken = com.rcx.tv.data.JioApiClient.extractHdneaToken(newUrl)
                // Schedule file: geturl may already point at the NEXT programme's file; its token is for
                // that file, so only take it when it is the same file (never reload mid-programme).
                // Catch-up: likewise only for the same replay file.
                if ((vodItem || cu != null) && newUrl.substringBefore('?') != streamBase.get()) continue
                if (newToken.isEmpty()) {
                    // This channel's URLs carry no expiring token, so there is nothing to keep fresh.
                    android.util.Log.d("TvPlayer", "No token on channel ${ch.channelNumber}; stopping refresh loop")
                    return@LaunchedEffect
                }
                tokenHolder.set(newToken)
                android.util.Log.d("TvPlayer", "Token refreshed for channel ${ch.channelNumber}")
            }
        }
    }

    // ─── Zap prefetch (player/ZapController.kt) ───
    // Once the channel is READY (the controller waits 300 ms more), resolve the stream URL of
    // the channel a zap up and a zap down would land on (same wrap-around as doZap, same language feed
    // the zap would pick), so that zap skips the geturl round trip. Bounded, cancellable, with backoff.
    val zap = remember { com.rcx.tv.player.ZapController.forJio(context, scope) { settingsManager.currentAuth() } }
    DisposableEffect(zap) { onDispose { zap.close() } }
    LaunchedEffect(exoPlayer, playingChannel, currentChannels, currentIndex, prefsLoaded, streamRefreshTrigger, playbackError) {
        val playing = playingChannel ?: return@LaunchedEffect
        zap.cancel() // a stale batch (previous channel) must not keep running while this one loads
        if (!prefsLoaded || playbackError != null) return@LaunchedEffect
        while (exoPlayer.playbackState != Player.STATE_READY) delay(50) // start the pre-resolve right at READY
        val list = currentChannels
        val neighbours = com.rcx.tv.data.zapNeighbourIndices(currentIndex, list.size)
            .mapNotNull { list.getOrNull(it) }
            .map { ch -> variantsFor(ch.id).firstOrNull { it.langCode == language }?.channel ?: ch }
            .map { it.channelNumber.toString() }
        zap.onChannelChanged(playing.channelNumber.toString(), neighbours)
    }

    // Channel list / browse panel: the channel under the cursor is the likely next pick. Resolve it once
    // the cursor rests for 250 ms (no request per step while scrolling fast).
    LaunchedEffect(ui.overlay, ui.browseGroup, ui.browseIndex, playbackError) {
        if (ui.overlay != PlayerOverlay.Browse || playbackError != null) return@LaunchedEffect
        delay(250)
        val ch = resolveGroup(ui.browseGroup ?: MainViewModel.GROUP_ALL).getOrNull(ui.browseIndex) ?: return@LaunchedEffect
        if (ch.id == currentChannel?.id) return@LaunchedEffect
        val target = variantsFor(ch.id).firstOrNull { it.langCode == language }?.channel ?: ch
        zap.preResolve(target.channelNumber.toString())
    }

    // Recorded-schedule channels: start at the scheduled position, move on at the programme end.
    // Keyed on each load (streamRefreshTrigger) so every new file gets its own start seek + end timer.
    LaunchedEffect(vodItem, playingChannel, streamRefreshTrigger) {
        if (!vodItem) return@LaunchedEffect
        val ids = listOfNotNull(playingChannel?.id, currentChannel?.id).distinct()
        if (ids.isEmpty() || vm == null) return@LaunchedEffect
        ids.forEach { vm.fetchNativeEpgIfMissing(it) }
        fun programme(m: Map<String, List<com.rcx.tv.data.EpgProgram>>): com.rcx.tv.data.EpgProgram? {
            val now = com.rcx.tv.data.JioClock.nowMs()
            return ids.firstNotNullOfOrNull { id -> m[id]?.firstOrNull { it.startMs <= now && now < it.stopMs } }
        }
        val p = kotlinx.coroutines.withTimeoutOrNull(15_000) { vm.epgData.first { programme(it) != null } }
            ?.let { programme(it) } ?: return@LaunchedEffect
        // (a) Once the file is ready, jump to where the broadcast is now (only if that's inside the file).
        val ready = kotlinx.coroutines.withTimeoutOrNull(30_000) {
            while (exoPlayer.playbackState != Player.STATE_READY) delay(200)
            true
        } ?: false
        ts.scheduleStartMs = p.startMs
        if (ready) {
            val target = com.rcx.tv.data.JioClock.nowMs() - p.startMs
            val dur = exoPlayer.duration
            if (dur != androidx.media3.common.C.TIME_UNSET && target in 5_000 until dur - 5_000 &&
                kotlin.math.abs(exoPlayer.currentPosition - target) > 5_000) {
                android.util.Log.d("TvPlayer", "Schedule file: start at ${target / 1000}s of ${dur / 1000}s")
                exoPlayer.seekTo(target)
            }
            ts.update(exoPlayer)
        }
        // (b) The programme's end (+2 s): fetch the next programme's file.
        val wait = p.stopMs + 2_000 - com.rcx.tv.data.JioClock.nowMs()
        if (wait > 0) delay(wait)
        android.util.Log.d("TvPlayer", "Schedule: programme over, loading the next one")
        streamRefreshTrigger++
    }

    // Apply audio enhancements whenever the session id or any audio setting changes.
    // - dialogueProcessor: center-channel voice isolation (live, no rebuild needed), level 0..4
    // - audioEnhancer: LoudnessEnhancer makeup/normalize bound to the session id
    LaunchedEffect(dialogueProcessor, voiceBoost) {
        dialogueProcessor.setLevel(voiceBoost)
    }
    // Auto Volume uses the new leveler on the (re)built processor.
    LaunchedEffect(dialogueProcessor) { audioEnhancer.attach(dialogueProcessor) }
    LaunchedEffect(audioSessionId, voiceBoost, audioNormalize, audioKick) {
        audioEnhancer.apply(audioSessionId, audioNormalize, voiceBoost)
    }
    DisposableEffect(Unit) {
        onDispose { audioEnhancer.release() }
    }

    // Release the player when it is replaced (hardware-decoder toggle) or the screen leaves.
    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.volume = 0f
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            exoPlayer.release()
        }
    }

    // ─── Video (docs/INTEGRATION_VIDEO.md): display frame-rate matching + stats ───
    val frameMatcher = remember(context) {
        context.findActivity()?.let { com.rcx.tv.player.video.FrameRateMatcher(it, frameRateMode) }
    }
    val frameMatcherState = rememberUpdatedState(frameMatcher)
    SideEffect { ui.onTuneBegin = { frameMatcher?.beginTune() } }
    LaunchedEffect(frameMatcher, frameRateMode, exoPlayer) {
        val m = frameMatcher ?: return@LaunchedEffect
        m.mode = frameRateMode
        if (frameRateMode == com.rcx.tv.player.video.FrameRateMode.OFF) m.restore()
        else exoPlayer.videoFormat?.let { m.onVideoFormat(it) }
    }
    DisposableEffect(exoPlayer, frameMatcher) {
        val m = frameMatcher
        val formatListener = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onVideoInputFormatChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
            ) { m?.onVideoFormat(format) }
            // Earliest point the rate is known: the selected video track (DASH @frameRate), before decoding starts,
            // so the display switch happens while the tune loader is still up.
            override fun onTracksChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                tracks: androidx.media3.common.Tracks,
            ) {
                val mm = m ?: return
                for (g in tracks.groups) {
                    if (g.type != androidx.media3.common.C.TRACK_TYPE_VIDEO) continue
                    for (i in 0 until g.length) if (g.isTrackSelected(i)) { mm.onTracksFormat(g.getTrackFormat(i)); return }
                }
            }
        }
        val frameListener = androidx.media3.exoplayer.video.VideoFrameMetadataListener { us, _, _, _ -> m?.onFrameTimestamp(us) }
        if (m != null) {
            exoPlayer.addAnalyticsListener(formatListener)
            exoPlayer.setVideoFrameMetadataListener(frameListener)
        }
        onDispose {
            if (m != null) {
                exoPlayer.removeAnalyticsListener(formatListener)
                exoPlayer.clearVideoFrameMetadataListener(frameListener)
                m.release() // before navigation completes: puts the display back to its own mode
            }
        }
    }
    val frameMatcherFlow = remember(frameMatcher) {
        frameMatcher?.state ?: kotlinx.coroutines.flow.MutableStateFlow<com.rcx.tv.player.video.FrameRateMatcher.State>(
            com.rcx.tv.player.video.FrameRateMatcher.State.Idle)
    }
    val frameMatchState by frameMatcherFlow.collectAsStateWithLifecycle()
    val qualityNow = rememberUpdatedState(quality)
    val playbackStats = remember(exoPlayer) {
        com.rcx.tv.player.video.PlaybackStats(
            player = exoPlayer,
            displayMode = {
                context.findActivity()?.display?.mode
                    ?.let { "${it.physicalWidth}x${it.physicalHeight} @ ${"%.2f".format(it.refreshRate)} Hz" }.orEmpty()
            },
            atTopRung = { com.rcx.tv.player.QualityPolicy.parse(qualityNow.value) == com.rcx.tv.player.QualityPolicy.Mode.HIGHEST },
            // Same handling as a buffering stall: one rung down, never a player restart.
            onDroppedFrameStall = { if (qp.onStall()) qpStep = qp.recoveryStep },
        )
    }
    DisposableEffect(playbackStats) { playbackStats.start(); onDispose { playbackStats.stop() } }
    val statsSnapshot by playbackStats.stats.collectAsStateWithLifecycle()

    // When the TV player is obscured by another screen (e.g. Settings or Guide), pause playback
    // so no ghost audio plays and hardware decoders are relieved. Resume when returning to top.
    LaunchedEffect(isActive) {
        if (!isActive) {
            exoPlayer.pause()
        } else if (!userPaused && prefsLoaded) {
            exoPlayer.play()
        }
    }

    // Stop playback when the app is backgrounded (Home / app switch) so audio doesn't keep playing in
    // the background, and resume when it returns to the foreground (unless the user had paused).
    val userPausedState = rememberUpdatedState(userPaused)
    DisposableEffect(lifecycleOwner, exoPlayer) {
        // A paused live stream keeps its old buffer and token, so after standby it would replay stale video
        // and then fail. Stop it instead and load a fresh stream (new URL, token, live edge) on return.
        // A user pause or PiP (the video stays on screen) keeps the old pause-only behaviour.
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    frameMatcherState.value?.restore()
                    if (userPausedState.value) exoPlayer.pause()
                    else {
                        exoPlayer.stop()
                        background.stopped = true
                    }
                }
                Lifecycle.Event.ON_START -> {
                    frameMatcherState.value?.reapply()
                    // The load effect re-runs on the trigger (fresh URL) and keeps Settings-on-top silent.
                    if (background.stopped) { background.stopped = false; streamRefreshTrigger++ }
                    else if (!userPausedState.value) exoPlayer.play()
                    if (!userPausedState.value) ui.showBanner()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // ─────────────────────────── v2 overlay + key model ───────────────────────────

    val errorFocus = remember { FocusRequester() }
    // Plain (non-state) bookkeeping for the hold-OK gesture and Back de-duplication.
    val press = remember {
        object {
            var job: kotlinx.coroutines.Job? = null
            var longFired = false
            var swallow = false
            /** OK went down here in clean/banner state (a key-up alone, e.g. after tuning from the rail, is ignored). */
            var downSeen = false
            var lastKeyBack = 0L
        }
    }
    var numberJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    val activity = remember(context) { context.findActivity() }

    val browseGroups = remember(groups, currentGroup) {
        buildList {
            if (MainViewModel.GROUP_FAVORITES in groups) add(MainViewModel.GROUP_FAVORITES)
            add(MainViewModel.GROUP_ALL)
            groups.forEach { if (it != MainViewModel.GROUP_FAVORITES && it != MainViewModel.GROUP_ALL) add(it) }
            currentGroup?.let { if (it !in this) add(0, it) }
        }
    }

    // Banner on every tune.
    LaunchedEffect(currentChannel?.id) { if (currentChannel != null) ui.showBanner() }
    // Catch-up: the strap ("Replay · …") on every replay start too; the end panel only while expanded.
    LaunchedEffect(activeReplay) { if (activeReplay != null) ui.showBanner() }
    // A start-over (the show on now, from its start) has no end panel: it goes back to live instead.
    val replayEndShown = replayEnded && activeReplay != null && !activeReplay.isStartOver && playbackError == null

    fun setPaused(p: Boolean) {
        if (p) { exoPlayer.pause(); userPaused = true } else { exoPlayer.play(); userPaused = false }
        ts.paused = userPaused
        ts.update(exoPlayer)
    }

    // Timeshift polling: at most every 500 ms, and only while the controls / strap are up or the user
    // has paused (nothing reads the values otherwise; while playing behind live the offset is constant).
    LaunchedEffect(exoPlayer) {
        snapshotFlow {
            val ov = ui.overlay
            ov == PlayerOverlay.Banner || ov == PlayerOverlay.Controls || userPaused
        }.collectLatest { active ->
            if (active) while (true) {
                ts.update(exoPlayer)
                delay(500)
            }
        }
    }

    /** Seek inside the live window; at (or past) the right end it means live. Keeps play/pause as is. */
    fun commitSeek(ms: Long) {
        if (!ts.seekable) return
        if (ts.vod) {
            val t = ms.coerceIn(0L, (ts.spanMs - 1_000).coerceAtLeast(0L))
            exoPlayer.seekTo(t)
            ts.positionMs = t
        } else if (ms >= ts.spanMs - LiveToleranceMs) {
            exoPlayer.seekToDefaultPosition()
            ts.positionMs = ts.spanMs
        } else {
            val t = ms.coerceAtLeast(0L)
            exoPlayer.seekTo(t)
            ts.positionMs = t
        }
        ui.bannerToken++
    }

    // ── Catch-up actions ──
    /** Leave the replay: the same channel, live (the load effect re-tunes on the change). */
    fun exitReplay() {
        replay = null
        replayEnded = false
        playbackError = null
        retryCount.intValue = 0
        ui.showBanner()
    }

    /** "Watch next programme": replay the show after the one that ended, else go live. */
    fun replayNext(next: com.rcx.tv.data.EpgProgram?) {
        val ch = currentChannel
        val req = if (ch != null && next != null) com.rcx.tv.data.Catchup.request(ch, next) else null
        if (req == null) { exitReplay(); return }
        replay = req
        replayEnded = false
        ui.showBanner()
    }

    /** "Watch from the start": the show on now, replayed from its start up to a minute ago. */
    fun doWatchFromStart(p: com.rcx.tv.data.EpgProgram) {
        val req = currentChannel?.let { com.rcx.tv.data.Catchup.startOver(it, p) } ?: return
        replay = req
        replayEnded = false
        playbackError = null
        retryCount.intValue = 0
        ui.showBanner()
    }

    // The start-over recording caught up with the broadcast: carry on live (the show is still on).
    LaunchedEffect(replayEnded) { if (replayEnded && activeReplay?.isStartOver == true) exitReplay() }
    // ── end catch-up actions ──

    fun doGoLive() {
        if (replay != null) { exitReplay(); return } // catch-up: "Go live"
        if (ts.vod) {
            // Back to schedule: where the broadcast is now.
            val t = ts.scheduleMs
            android.util.Log.d("TvPlayer", "Back to schedule: ${t / 1000}s")
            if (t >= 0) { exoPlayer.seekTo(t); ts.positionMs = t }
            setPaused(false)
            ui.bannerToken++
            return
        }
        exoPlayer.seekToDefaultPosition()
        ts.positionMs = ts.spanMs
        setPaused(false)
        ts.positionMs = ts.spanMs
        ui.bannerToken++
    }

    /** [held]: from a key repeat; the stream then loads only once the hold ends. */
    fun doZap(delta: Int, held: Boolean = false) {
        val n = currentChannels.size
        if (n == 0) return
        // A held key, or presses less than ZapBurstMs apart, are one burst: the channel card follows
        // every step and the stream loads once the burst has been quiet for ZapHoldSettleMs. A single
        // press still loads at once.
        val at = android.os.SystemClock.uptimeMillis()
        zapHold.repeat = held || at - zapHold.lastAt < ZapBurstMs
        zapHold.lastAt = at
        com.rcx.tv.player.ZapStats.keyPressed()
        replay = null; replayEnded = false // catch-up: a zap goes to the live neighbour
        userPaused = false // a channel the user picked always starts playing
        currentIndex = ((currentIndex + delta) % n + n) % n
        // Clean picture: the compact channel card (top-left). Banner / Controls already show the channel.
        if (ui.overlay == PlayerOverlay.None) { ui.zapCard = true; ui.zapToken++ } else ui.showBanner()
    }

    fun doTune(group: String?, index: Int) {
        val list = if (group == currentGroup) currentChannels else resolveGroup(group)
        if (list.isEmpty()) return
        com.rcx.tv.player.ZapStats.keyPressed()
        replay = null; replayEnded = false // catch-up: tuning anywhere is live
        userPaused = false
        zapHold.repeat = false
        currentGroup = group
        currentIndex = index.coerceIn(0, list.size - 1)
        // Set now, not in SideEffect, so the remap on the group's list change keeps this target.
        playingId = list[currentIndex].id
        ui.overlay = PlayerOverlay.Banner
        ui.bannerToken++
    }

    fun doRetry() {
        recoveryRun.job?.cancel()
        reconnecting = false
        recovery.reset()
        playbackError = null
        retryCount.intValue = 0
        isBuffering = true
        streamRefreshTrigger++
    }

    // MediaSession while the player is up: Google Assistant ("pause"), headset / Bluetooth media keys and
    // the Android TV "now playing" card. Media keys the player's own key handling consumes never reach it;
    // D-pad / OK aren't media keys. Play / pause go through setPaused, so they count as a user pause.
    // An HDMI mode switch (frame-rate matching) can make Fire OS / the TV (HDMI-CEC) send a pause or stop to the
    // active session or as a media key. That is not the user: ignore it while our display change is in flight
    // or just finished (FrameRateMatcher.inDisplayChangeWindow), and keep playing. Logged so a logcat shows it.
    fun externalPause(source: String): Boolean {
        val m = frameMatcherState.value
        if (m != null && m.inDisplayChangeWindow()) {
            android.util.Log.i("RcxPlayer", "ignored external pause from $source during display mode switch")
            if (!userPaused) exoPlayer.play()
            return true
        }
        android.util.Log.i("RcxPlayer", "pause from $source")
        return false
    }
    val sessionCalls = rememberUpdatedState(object {
        fun paused(p: Boolean, source: String) { if (p && externalPause(source)) return; setPaused(p) }
        fun retry() = doRetry()
    })
    DisposableEffect(exoPlayer) {
        val player = object : androidx.media3.common.ForwardingPlayer(exoPlayer) {
            override fun play() = sessionCalls.value.paused(false, "session.play")
            override fun pause() = sessionCalls.value.paused(true, "session.pause")
            override fun setPlayWhenReady(playWhenReady: Boolean) = sessionCalls.value.paused(!playWhenReady, "session.setPlayWhenReady")
            override fun stop() = sessionCalls.value.paused(true, "session.stop")
            // Play from idle (stopped / error): load a fresh URL and token, never the stale source.
            override fun prepare() = sessionCalls.value.retry()
        }
        val session = androidx.media3.session.MediaSession.Builder(context, player)
            .setId("rcx-player-${System.identityHashCode(exoPlayer)}")
            .build()
        onDispose { session.release() }
    }

    fun openBrowse() {
        val gs = browseGroups
        var g: String = currentGroup ?: MainViewModel.GROUP_ALL
        var list = resolveGroup(g)
        if (list.isEmpty()) {
            g = gs.firstOrNull { resolveGroup(it).isNotEmpty() } ?: return
            list = resolveGroup(g)
        }
        ui.browseGroup = g
        ui.browseIndex = list.indexOfFirst { it.id == currentChannel?.id }.coerceAtLeast(0)
        ui.browseFocusToken++
        ui.overlay = PlayerOverlay.Browse
    }

    fun browseCategory(delta: Int) {
        val gs = browseGroups
        if (gs.isEmpty()) return
        var i = gs.indexOf(ui.browseGroup ?: MainViewModel.GROUP_ALL).coerceAtLeast(0)
        // Skip empty categories so focus always has a tile to land on.
        repeat(gs.size) {
            i = ((i + delta) % gs.size + gs.size) % gs.size
            val list = resolveGroup(gs[i])
            if (list.isNotEmpty()) {
                ui.browseGroup = gs[i]
                ui.browseIndex = list.indexOfFirst { it.id == currentChannel?.id }.takeIf { it >= 0 } ?: 0
                ui.browseFocusToken++
                return
            }
        }
    }

    /**
     * Shown channel number (Jio's, or a playlist's own) → (group, index): the current category first,
     * then the playing channel's own source (JioTV or that playlist), then all channels.
     */
    fun findByNumber(num: Int): Pair<String?, Int>? {
        // Favourites are numbered by position (1, 2, 3…), as the lists show them (#7).
        if (currentGroup == MainViewModel.GROUP_FAVORITES && num in 1..currentChannels.size) return currentGroup to num - 1
        val src = currentChannel?.source.orEmpty()
        // All / Recent hold every source: the playing channel's own source first there too.
        val i = currentChannels.indexOfFirst { it.shownNo == num && it.source == src }.takeIf { it >= 0 }
            ?: currentChannels.indexOfFirst { it.shownNo == num }
        if (i >= 0) return currentGroup to i
        val all = resolveGroup(MainViewModel.GROUP_ALL)
        val j = all.indexOfFirst { it.shownNo == num && it.source == src }.takeIf { it >= 0 } ?: all.indexOfFirst { it.shownNo == num }
        return if (j >= 0) MainViewModel.GROUP_ALL to j else null
    }

    fun commitNumber() {
        numberJob?.cancel()
        val num = ui.number.toIntOrNull()
        ui.number = ""
        if (num == null) return
        val hit = findByNumber(num)
        if (hit != null) {
            doTune(hit.first, hit.second)
        } else {
            ui.numberMiss = rcxRes.getString(R.string.player_no_channel, num.toString())
            scope.launch { delay(2_000); if (ui.number.isEmpty()) ui.numberMiss = null }
        }
    }
    val commitLatest by rememberUpdatedState({ commitNumber() })

    fun restartNumberTimer() {
        numberJob?.cancel()
        numberJob = scope.launch { delay(1_500); commitLatest() }
    }

    /** Back ladder: entry/menu/panel/browse → close; banner → hide; clean video → leave the player. */
    fun backLadder() {
        when {
            ui.number.isNotEmpty() -> { numberJob?.cancel(); ui.number = "" }
            ui.overlay == PlayerOverlay.Menu || ui.overlay == PlayerOverlay.Browse -> ui.overlay = PlayerOverlay.None
            ui.overlay == PlayerOverlay.Options ->
                if (ui.optionsPage != OptionsPage.Main && ui.optionsEntry == OptionsPage.Main) ui.optionsPage = OptionsPage.Main
                else ui.overlay = PlayerOverlay.None
            // Controls: panel (one level up, then out) -> tab strip -> bar -> close.
            ui.overlay == PlayerOverlay.Controls && ui.panelPage != null -> ui.panelBack()
            ui.overlay == PlayerOverlay.Controls && ui.tabsOpen -> ui.closeTabs()
            ui.overlay == PlayerOverlay.Controls -> { ui.overlay = PlayerOverlay.None; ui.pointerChrome = false }
            ui.overlay == PlayerOverlay.Banner -> { ui.overlay = PlayerOverlay.None; ui.pointerChrome = false }
            else -> onBack()
        }
    }

    val actions = object : PlayerActions {
        override fun toggleFavourite() {
            val id = currentChannel?.id ?: return
            scope.launch { settingsManager.toggleFavoriteChannel(id) }
        }
        override fun pickLanguage(value: String) {
            when {
                value.startsWith(LANG_AUDIO) -> {
                    // In-stream language: a preference, not an override, so ExoPlayer picks the matching
                    // rendition for whichever video variant is playing (HD masters carry one per group).
                    val code = value.removePrefix(LANG_AUDIO)
                    // Stay on this feed: the language preference must not also hop to a sibling channel.
                    if (currentVariants.isNotEmpty()) langOverride = playingChannel
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                        .clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_AUDIO)
                        .setPreferredAudioLanguage(code)
                        .build()
                    language = code
                    scope.launch { settingsManager.setDefaultLanguage(code) }
                }
                value.startsWith(LANG_TRACK) -> {
                    // Unnamed track: only an override can tell them apart.
                    val opt = value.removePrefix(LANG_TRACK).toIntOrNull()?.let { audioTracks.getOrNull(it) } ?: return
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                        .setOverrideForType(androidx.media3.common.TrackSelectionOverride(opt.group, listOf(opt.trackIndex)))
                        .build()
                }
                value.startsWith(LANG_CHANNEL) -> {
                    val id = value.removePrefix(LANG_CHANNEL)
                    val v = currentVariants.firstOrNull { it.channel.id == id } ?: return
                    langOverride = v.channel
                    // Remember the chosen language so other channels + this one default to it.
                    v.langCode?.let { lc ->
                        language = lc
                        scope.launch { settingsManager.setDefaultLanguage(lc) }
                    }
                }
            }
        }
        override fun pickQuality(value: String) {
            quality = value
            scope.launch { settingsManager.setDefaultQuality(value) }
        }
        override fun pickAspect(mode: Int) {
            resizeMode = mode
            scope.launch { settingsManager.setPlayerResizeMode(mode) }
        }
        override fun pickVoice(level: Int) { scope.launch { settingsManager.setVoiceBoost(level) } }
        override fun toggleAutoVolume() { scope.launch { settingsManager.setAudioNormalize(!audioNormalize) } }
        override fun pickSleep(minutes: Int) { sleepTimerMin = minutes }
        override fun togglePause() { setPaused(!userPaused) }
        override fun openChannelList() {
            openBrowse()
        }
        override fun openGuide() {
            // The full guide when it is on; otherwise the channel list (as the Guide remote key does).
            if (epgModeState.value) { ui.overlay = PlayerOverlay.None; onRemoteScreen(com.rcx.tv.data.RemoteAction.Guide) } else openBrowse()
        }
        override fun toggleStats() { scope.launch { settingsManager.setStatsOverlay(!statsOverlayOn) } }
        override fun openSettings() {
            ui.overlay = PlayerOverlay.None
            onSettings()
        }
        override fun refreshLogin() {
            // Server mode: force a credential re-pull from the proxy and reload the stream, so a
            // rotated/expired shared token can be fixed without leaving the player.
            if (!refreshingCreds) scope.launch {
                refreshingCreds = true
                com.rcx.tv.data.JioApiClient.refreshCredentials(context)
                refreshingCreds = false
                doRetry()
                ui.overlay = PlayerOverlay.None
            }
        }
        override fun zap(delta: Int) = doZap(delta)
        override fun tune(group: String?, index: Int) = doTune(group, index)
        override fun back() = backLadder()
        override fun leave() = onBack()
        override fun retry() = doRetry()
        override fun seekTo(ms: Long) = commitSeek(ms)
        override fun goLive() = doGoLive()
        override fun watchFromStart(p: com.rcx.tv.data.EpgProgram) = doWatchFromStart(p)
    }
    val actionsState = rememberUpdatedState<PlayerActions>(actions)

    // ─────────── Remote buttons (INTERACTION.md §6): custom keys → player actions ───────────
    val remoteMap by settingsManager.remoteKeyMapFlow.collectAsStateWithLifecycle(initialValue = com.rcx.tv.data.RemoteKeys.Default)
    val remoteView = androidx.compose.ui.platform.LocalView.current
    val remoteHook = remember(remoteView) { RemoteKeyHook(scope, remoteView) }
    remoteHook.map = remoteMap
    var muted by remember { mutableStateOf(false) }
    // Silent while the tune loader is up, so the display switch is not heard as a glitch; then back to the user's level.
    LaunchedEffect(exoPlayer, muted) {
        snapshotFlow { ui.tuneHold }.collect { hold -> exoPlayer.volume = if (muted || hold) 0f else 1f }
    }
    // Previous channel: the (group, index) tuned before the current one.
    var tunedNow by remember { mutableStateOf<Pair<String?, Int>?>(null) }
    var tunedBefore by remember { mutableStateOf<Pair<String?, Int>?>(null) }
    LaunchedEffect(currentGroup, currentIndex) {
        val pos = currentGroup to currentIndex
        if (tunedNow != null && tunedNow != pos) tunedBefore = tunedNow
        tunedNow = pos
    }
    // Number entry without number keys: ▲/▼ change the last digit, ▶ adds one, ◀ deletes, OK goes.
    var numberPicker by remember { mutableStateOf(false) }
    fun flash(msg: String) {
        if (ui.number.isNotEmpty()) return
        ui.numberMiss = msg
        scope.launch { delay(2_000); if (ui.numberMiss == msg) ui.numberMiss = null }
    }
    fun restartPickerTimer() {
        numberJob?.cancel()
        numberJob = scope.launch { delay(6_000); commitLatest() }
    }
    fun doRemote(a: com.rcx.tv.data.RemoteAction) {
        val ov = ui.overlay
        when (a) {
            com.rcx.tv.data.RemoteAction.QuickMenu ->
                ui.overlay = if (ov == PlayerOverlay.Menu) PlayerOverlay.None else PlayerOverlay.Menu
            com.rcx.tv.data.RemoteAction.Options -> ui.openOptions()
            com.rcx.tv.data.RemoteAction.Favourite -> {
                val id = currentChannel?.id ?: return
                flash(rcxRes.getString(if (id in favoriteChannels) R.string.player_fav_removed else R.string.player_fav_added))
                actions.toggleFavourite()
            }
            // The full guide when it is on; otherwise the channel list (what the Guide key did before).
            com.rcx.tv.data.RemoteAction.Guide ->
                if (epgModeState.value) onRemoteScreen(a) else if (ov != PlayerOverlay.Browse) openBrowse()
            com.rcx.tv.data.RemoteAction.ChannelList -> if (ov != PlayerOverlay.Browse) openBrowse()
            com.rcx.tv.data.RemoteAction.ChannelUp -> doZap(1)
            com.rcx.tv.data.RemoteAction.ChannelDown -> doZap(-1)
            com.rcx.tv.data.RemoteAction.PreviousChannel -> {
                val p = tunedBefore
                if (p == null) flash(rcxRes.getString(R.string.player_no_previous)) else doTune(p.first, p.second)
            }
            com.rcx.tv.data.RemoteAction.PlayPause -> {
                setPaused(!userPaused)
                ui.openControls()
            }
            com.rcx.tv.data.RemoteAction.Language -> ui.openOptions(OptionsPage.Language)
            com.rcx.tv.data.RemoteAction.Quality -> ui.openOptions(OptionsPage.Quality)
            com.rcx.tv.data.RemoteAction.Aspect -> ui.openOptions(OptionsPage.Aspect)
            com.rcx.tv.data.RemoteAction.Sleep -> ui.openOptions(OptionsPage.Sleep)
            com.rcx.tv.data.RemoteAction.VoiceBoost -> {
                val next = (voiceBoost + 1) % VOICE_OPTIONS.size
                actions.pickVoice(next)
                flash(rcxRes.getString(R.string.player_voice_boost_is, rcxRes.getString(voiceLabelRes(next))))
            }
            com.rcx.tv.data.RemoteAction.Mute -> { muted = !muted; flash(rcxRes.getString(if (muted) R.string.player_sound_off else R.string.player_sound_on)) }
            // The system volume, with its usual on-screen slider (for controllers without volume keys).
            com.rcx.tv.data.RemoteAction.VolumeUp, com.rcx.tv.data.RemoteAction.VolumeDown ->
                (context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager).adjustStreamVolume(
                    android.media.AudioManager.STREAM_MUSIC,
                    if (a == com.rcx.tv.data.RemoteAction.VolumeUp) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER,
                    android.media.AudioManager.FLAG_SHOW_UI,
                )
            com.rcx.tv.data.RemoteAction.Search -> onRemoteScreen(a)
            com.rcx.tv.data.RemoteAction.GoLive -> if (ts.seekable) { doGoLive(); flash(rcxRes.getString(R.string.common_live)) }
            com.rcx.tv.data.RemoteAction.Info ->
                if (ov == PlayerOverlay.Banner) ui.overlay = PlayerOverlay.None else if (ov == PlayerOverlay.None) ui.showBanner()
            com.rcx.tv.data.RemoteAction.SeekBack, com.rcx.tv.data.RemoteAction.SeekForward ->
                if (ts.seekable && ov != PlayerOverlay.Browse && ov != PlayerOverlay.Options && ov != PlayerOverlay.Menu) {
                    val base = if (ts.atLive && !ts.vod) ts.spanMs else ts.positionMs
                    commitSeek(base + if (a == com.rcx.tv.data.RemoteAction.SeekForward) 10_000 else -10_000)
                    ui.openControls(ControlFocus.Bar)
                }
            com.rcx.tv.data.RemoteAction.AutoVolume -> {
                actions.toggleAutoVolume()
                flash(rcxRes.getString(if (audioNormalize) R.string.player_auto_volume_off else R.string.player_auto_volume_on))
            }
            com.rcx.tv.data.RemoteAction.NumberEntry -> {
                if (ov == PlayerOverlay.Options || ov == PlayerOverlay.Menu || ov == PlayerOverlay.Browse) ui.overlay = PlayerOverlay.None
                ui.numberMiss = null
                ui.number = (currentChannel?.shownNo?.takeIf { it > 0 } ?: 1).toString().take(4) // playlist channels: their own number, not 50000+
                numberPicker = true
                restartPickerTimer()
            }
        }
    }
    // ─────────── end remote buttons ───────────


    val originalSound = stringResource(R.string.player_original_sound)
    val soundNFormat = stringResource(R.string.player_sound_n)
    val appLanguage = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val langChoices = remember(audioTracks, currentVariants, playingChannel, appLanguage) {
        val pid = playingChannel?.id
        buildLanguageChoices(
            tracks = audioTracks.mapIndexed { i, t -> StreamAudio(i, t.language, t.name, t.selected) },
            variants = currentVariants,
            playingId = pid,
            playingLang = currentVariants.firstOrNull { it.channel.id == pid }?.langCode,
            fallbackLabel = playingChannel?.language?.takeIf { it.isNotBlank() } ?: originalSound,
            originalSound = originalSound,
            soundN = { n -> String.format(appLanguage, soundNFormat, n) },
            nameOf = { code -> languageName(code, appLanguage) },
        )
    }
    val model = OptionsModel(
        favourite = currentChannel?.id?.let { it in favoriteChannels } ?: false,
        langChoices = langChoices.options,
        langCurrent = langChoices.current,
        langLabel = langChoices.label,
        quality = quality,
        aspect = resizeMode,
        voice = voiceBoost,
        autoVolume = audioNormalize,
        effectsAvailable = audioOut.effectsAvailable,
        sleep = sleepTimerMin,
        paused = userPaused,
        showRefresh = SetupMode.isServerBacked(playerSetupMode),
        refreshing = refreshingCreds,
        statsOn = statsOverlayOn,
    )

    val overlayData = OverlayData(
        playing = currentChannel,
        currentGroup = currentGroup,
        browseGroups = browseGroups,
        resolveGroup = ::resolveGroup,
        findByNumber = { n ->
            findByNumber(n)?.let { (g, i) -> if (g == currentGroup) currentChannels.getOrNull(i) else resolveGroup(g).getOrNull(i) }
        },
        epg = epg,
        model = model,
        actions = actions,
        timeshift = ts,
        buffering = isBuffering && playbackError == null,
        browserPanel = browserPanel,
        guideEnabled = epgModeState.value,
    )

    // Keep focus somewhere sensible: on the error's first button (TV), else on the player itself, so
    // keys keep arriving after a panel, rail or pointer bar goes away.
    // Not while mini: the screen behind owns focus then (restarted on expand, which re-takes focus).
    LaunchedEffect(Unit) {
        // (The catch-up end panel takes focus like the error panel: it uses the same first-button focus.)
        snapshotFlow { Triple(ui.overlay, ui.pointerChrome, (playbackError != null && !isBuffering) || (replayEnded && replay != null)) }
            .collect { (ov, _, err) ->
                if (ov == PlayerOverlay.None || ov == PlayerOverlay.Banner) {
                    withFrameNanos { }
                    runCatching { if (err) errorFocus.requestFocus() else focusRequester.requestFocus() }
                }
            }
    }

    // System back (gesture / predictive back). Key-event Back is handled in the key handler below; skip
    // the duplicate if both arrive for one press.
    // Mini: no handler, so Back works normally for the screen behind. Composed conditionally (not
    // `enabled = !mini`) so expanding re-registers it ON TOP of any handler a screen added meanwhile.
    androidx.activity.compose.BackHandler {
        if (android.os.SystemClock.uptimeMillis() - press.lastKeyBack > 1_000) backLadder()
    }

    RcxDarkOnly {
      // Catch-up: overlays show "Replay · …" for the replayed show (see PlayerReplay.kt).
      val favNumbers = remember(currentGroup, currentChannels) {
          if (currentGroup == MainViewModel.GROUP_FAVORITES) positions(currentChannels) else emptyMap()
      }
      CompositionLocalProvider(LocalReplay provides activeReplay, LocalFavNumbers provides favNumbers) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(focusRequester)
                .focusable()
                .playerPointerInput(ui, actionsState)
                .onPreviewKeyEvent { ev ->
                    // Remote buttons: mapped keys and hold slots first (null = not mapped, carry on).
                    if (ui.number.isEmpty()) numberPicker = false
                    remoteHook.handle(
                        ev.nativeKeyEvent,
                        lockedHoldAllowed = (ui.overlay == PlayerOverlay.None || ui.overlay == PlayerOverlay.Banner) &&
                            ui.number.isEmpty() && !userPaused && ts.scrubMs == null,
                        perform = ::doRemote,
                    )?.let { return@onPreviewKeyEvent it }
                    val k = ev.key
                    val down = ev.type == KeyEventType.KeyDown
                    val isCenter = k == Key.Enter || k == Key.DirectionCenter || k == Key.NumPadEnter
                    val ov = ui.overlay
                    val clean = ov == PlayerOverlay.None || ov == PlayerOverlay.Banner
                    val errShown = (playbackError != null && !isBuffering) || replayEndShown // catch-up end panel keeps OK / Left / Right
                    val entering = ui.number.isNotEmpty()
                    val controlsUp = ov == PlayerOverlay.Controls
                    // Any key inside the TV controls layer keeps it up.
                    if ((controlsUp || ov == PlayerOverlay.Banner) && down) ui.bannerToken++

                    // TV timeshift: Left/Right seek (10 s, held: 30 s then 60 s; the seek happens on release)
                    // on the seek bar, or anywhere while paused (except Prev/Next and the top bar).
                    if (!entering && !errShown && (k == Key.DirectionLeft || k == Key.DirectionRight)) {
                        val onBar = controlsUp && ui.focusedControl == ControlFocus.Bar
                        // In the Controls only the bar scrubs (the tab strip and panel use the arrows to move).
                        val scrubHere = ts.scrubMs != null || onBar || (clean && userPaused)
                        if (scrubHere && ts.seekable) {
                            if (clean && down) ui.openControls(ControlFocus.Bar)
                            if (ts.scrubKey(ev, yieldAtLive = false, commit = ::commitSeek)) return@onPreviewKeyEvent true
                        }
                    }

                    // The rest of a hold-OK that already opened the menu (repeats + key-up) is swallowed so
                    // it doesn't also press the menu's first item.
                    if (isCenter && press.swallow) {
                        if (!down) press.swallow = false
                        return@onPreviewKeyEvent true
                    }
                    // Number entry: OK goes now.
                    if (isCenter && entering) {
                        if (down) commitNumber()
                        return@onPreviewKeyEvent true
                    }
                    // Clean / banner: short OK toggles the banner (or resumes), hold OK opens the quick menu.
                    if (isCenter && clean && !errShown) {
                        if (down) {
                            if (ev.nativeKeyEvent.repeatCount == 0) {
                                press.downSeen = true
                                press.longFired = false
                                press.job?.cancel()
                                // Hold OK: the remote-buttons hold slot (Standard: the quick menu).
                                val holdOk = remoteHook.holdOkAction()
                                press.job = if (holdOk == null) null else scope.launch {
                                    delay(450) // long-press threshold
                                    press.longFired = true
                                    press.swallow = true
                                    doRemote(holdOk)
                                }
                            }
                        } else {
                            press.job?.cancel()
                            if (press.downSeen && !press.longFired) {
                                if (userPaused) setPaused(false)
                                ui.openControls()
                            }
                            press.longFired = false
                            press.downSeen = false
                        }
                        return@onPreviewKeyEvent true
                    }

                    // Controls, focus on the bar: OK = play / pause (the buttons are gone; the tab strip
                    // is above, reached with Up). The key-up is swallowed with the key-down.
                    if (isCenter && controlsUp && !errShown && ui.focusedControl == ControlFocus.Bar) {
                        if (down && ev.nativeKeyEvent.repeatCount == 0) setPaused(!userPaused)
                        return@onPreviewKeyEvent true
                    }

                    if (!down) return@onPreviewKeyEvent false

                    val digit = when (k) {
                        Key.Zero, Key.NumPad0 -> 0; Key.One, Key.NumPad1 -> 1; Key.Two, Key.NumPad2 -> 2
                        Key.Three, Key.NumPad3 -> 3; Key.Four, Key.NumPad4 -> 4; Key.Five, Key.NumPad5 -> 5
                        Key.Six, Key.NumPad6 -> 6; Key.Seven, Key.NumPad7 -> 7; Key.Eight, Key.NumPad8 -> 8
                        Key.Nine, Key.NumPad9 -> 9
                        else -> null
                    }
                    if (digit != null) {
                        if (ov == PlayerOverlay.Options || ov == PlayerOverlay.Menu) return@onPreviewKeyEvent false
                        if (!(ui.number.isEmpty() && digit == 0) && ui.number.length < 4) {
                            ui.number += digit.toString()
                            ui.numberMiss = null
                            restartNumberTimer()
                        }
                        return@onPreviewKeyEvent true
                    }

                    if (k == Key.Back || k == Key.Escape) {
                        press.lastKeyBack = android.os.SystemClock.uptimeMillis()
                        // Held Back: one step only (repeats would run the whole ladder and leave).
                        if (ev.nativeKeyEvent.repeatCount == 0) backLadder()
                        return@onPreviewKeyEvent true
                    }

                    // Number entry started from a remote button (no number keys): arrows pick the digits.
                    if (entering && numberPicker) {
                        val last = ui.number.last().digitToInt()
                        when (k) {
                            Key.DirectionUp, Key.DirectionDown -> {
                                val d = (last + if (k == Key.DirectionUp) 1 else 9) % 10
                                ui.number = ui.number.dropLast(1) + d
                                restartPickerTimer()
                                return@onPreviewKeyEvent true
                            }
                            Key.DirectionRight -> {
                                if (ui.number.length < 4) ui.number += "0"
                                restartPickerTimer()
                                return@onPreviewKeyEvent true
                            }
                            Key.DirectionLeft -> {
                                ui.number = ui.number.dropLast(1)
                                if (ui.number.isEmpty()) numberJob?.cancel() else restartPickerTimer()
                                return@onPreviewKeyEvent true
                            }
                            else -> {}
                        }
                    }
                    if (entering) {
                        when (k) {
                            Key.DirectionLeft, Key.Backspace -> {
                                ui.number = ui.number.dropLast(1)
                                if (ui.number.isEmpty()) numberJob?.cancel() else restartNumberTimer()
                                return@onPreviewKeyEvent true
                            }
                            Key.DirectionUp, Key.DirectionDown, Key.DirectionRight -> return@onPreviewKeyEvent true
                            else -> {}
                        }
                    }

                    if (!controlsUp && (k == Key.DirectionUp || k == Key.DirectionDown || k == Key.DirectionLeft || k == Key.DirectionRight)) {
                        ui.pointerChrome = false
                    }
                    val panel = ov == PlayerOverlay.Options || ov == PlayerOverlay.Menu
                    val held = ev.nativeKeyEvent.repeatCount > 0
                    val replaying = replayRef.value != null || ts.vod

                    when (k) {
                        Key.ChannelUp, Key.MediaNext, Key.PageUp -> { if (!panel) doZap(1, held); true }
                        Key.ChannelDown, Key.MediaPrevious, Key.PageDown -> { if (!panel) doZap(-1, held); true }
                        Key.MediaPlayPause -> {
                            if (!userPaused && externalPause("key.MEDIA_PLAY_PAUSE")) return@onPreviewKeyEvent true
                            setPaused(!userPaused)
                            ui.openControls()
                            true
                        }
                        Key.MediaPlay -> { setPaused(false); true }
                        Key.MediaPause -> { if (!externalPause("key.MEDIA_PAUSE")) { setPaused(true); ui.openControls() }; true }
                        Key.MediaFastForward, Key.MediaRewind -> {
                            if (ts.seekable && !panel) {
                                val base = if (ts.atLive && !ts.vod) ts.spanMs else ts.positionMs
                                commitSeek(base + if (k == Key.MediaFastForward) 10_000 else -10_000)
                                ui.openControls(ControlFocus.Bar)
                            }
                            true
                        }
                        Key.Menu -> { ui.overlay = if (ov == PlayerOverlay.Menu) PlayerOverlay.None else PlayerOverlay.Menu; true }
                        Key.Guide -> { if (ov != PlayerOverlay.Browse) openBrowse(); true }
                        Key.Info -> {
                            if (ov == PlayerOverlay.Banner) ui.overlay = PlayerOverlay.None
                            else if (ov == PlayerOverlay.None) ui.showBanner()
                            true
                        }
                        Key.DirectionUp -> when (ov) {
                            // Strip: Up/Down switch category. Panel: its own columns take the arrows.
                            PlayerOverlay.Browse -> if (browserPanel) false else { browseCategory(-1); true }
                            PlayerOverlay.Options, PlayerOverlay.Menu -> false
                            // Controls: Up on the bar shows the tab strip; elsewhere the focus moves itself.
                            PlayerOverlay.Controls ->
                                if (ui.focusedControl == ControlFocus.Bar && !held) { ui.openTabs(); true } else ui.focusedControl == ControlFocus.Bar
                            else -> { doZap(if (upIsNext) 1 else -1, held); true }
                        }
                        // Replay / older episode: Down shows the seek bar first; Down again on the bar
                        // changes channel. Live channels zap straight away.
                        Key.DirectionDown -> when (ov) {
                            PlayerOverlay.Browse -> if (browserPanel) false else { browseCategory(1); true }
                            // Controls: Down on the bar closes them (a replay: changes channel); Down on a
                            // tab opens its panel; inside a panel the focus moves itself.
                            PlayerOverlay.Controls -> when (ui.focusedControl) {
                                ControlFocus.Bar ->
                                    if (replaying) {
                                        if (!held) doZap(if (upIsNext) -1 else 1, false)
                                        true
                                    } else {
                                        if (!held) { ui.overlay = PlayerOverlay.None; ui.pointerChrome = false }
                                        true
                                    }
                                ControlFocus.Tabs -> { if (!held) ui.activateTab(ui.tab, actionsState.value); true }
                                else -> false
                            }
                            PlayerOverlay.Options, PlayerOverlay.Menu -> false
                            else -> {
                                if (replaying && !errShown) {
                                    ui.openControls(ControlFocus.Bar)
                                } else doZap(if (upIsNext) -1 else 1, held)
                                true
                            }
                        }
                        Key.DirectionLeft -> when (ov) {
                            PlayerOverlay.Browse, PlayerOverlay.Menu -> false
                            // Controls, bar not seekable: Left = channels (as on the clean picture).
                            PlayerOverlay.Controls ->
                                if (ui.focusedControl == ControlFocus.Bar && !ts.seekable) { openBrowse(); true } else false
                            PlayerOverlay.Options -> { backLadder(); true }
                            else -> if (errShown) false else { openBrowse(); true }
                        }
                        Key.DirectionRight -> when (ov) {
                            PlayerOverlay.Browse, PlayerOverlay.Options, PlayerOverlay.Menu -> false
                            // Controls, bar not seekable: Right = options (as on the clean picture).
                            PlayerOverlay.Controls ->
                                if (ui.focusedControl == ControlFocus.Bar && !ts.seekable) { ui.openOptions(); true } else false
                            else -> if (errShown) false else { ui.openOptions(); true }
                        }
                        else -> false
                    }
                }
        ) {
            // The ONE video surface: always the first child, in every mode (full, portrait page, mini),
            // so it is never recreated; only its box changes (layout phase). Everything else draws over it.
            VideoSurface(exoPlayer, resizeMode, Modifier.fillMaxSize(), currentChannel,
                keepScreenOn = !userPaused && playbackError == null && !replayEnded,
                onVideoSurface = { surf -> frameMatcherState.value?.setSurface(surf) })

            TuneLoader(
                ui, currentChannel, epg,
                settled = if (frameMatcher != null && frameRateMode != com.rcx.tv.player.video.FrameRateMode.OFF) frameMatcher.settled else null,
            )

            val name = currentChannel?.name
            val buffering = isBuffering && playbackError == null
            val paused = userPaused && !isBuffering
            val status: @Composable BoxScope.() -> Unit = {
                // One loading sign: with the controls up, the ring around Play/Pause already shows it.
                // TV shows them as the Controls overlay; touch as the Banner (or while paused).
                val controlsUp = ui.overlay == PlayerOverlay.Controls
                if (buffering && !controlsUp) BufferingUnlessTuning(ui, name, Modifier.align(Alignment.Center))
                if (paused) TvPausedBadge(ui, Modifier.align(Alignment.Center))
            }

            Box(Modifier.fillMaxSize()) { status() }
            TvOverlays(ui, overlayData)

            // "Switching display to 50 Hz": only while the matcher is changing the TV's mode.
            (frameMatchState as? com.rcx.tv.player.video.FrameRateMatcher.State.Switching)?.let { sw ->
                androidx.tv.material3.Text(
                    stringResource(R.string.video_switching_display, "%.0f".format(sw.hz)),
                    color = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(24.dp)
                        .background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            // Stats for nerds (Settings toggle): playback stats plus the zap timing ring buffer.
            if (statsOverlayOn) {
                val st = statsSnapshot
                val lines = listOf(
                    stringResource(R.string.video_stats_video, st.videoWidth, st.videoHeight, "%.2f".format(st.frameRate), st.videoCodec) +
                        (if (ui.videoHeight > 0) "  [${qualityText(ui.videoHeight, ui.videoFps, ui.videoBitrate)}]" else ""),
                    stringResource(R.string.video_stats_decoder, st.decoderName,
                        stringResource(if (st.softwareDecoder) R.string.video_stats_decoder_sw else R.string.video_stats_decoder_hw)),
                    stringResource(R.string.video_stats_frames, st.rendered, st.dropped, st.skipped),
                    stringResource(R.string.video_stats_bandwidth, "%.1f".format(st.bandwidthBps / 1_000_000.0)),
                    stringResource(R.string.video_stats_display, st.displayMode),
                    stringResource(R.string.video_stats_audio, st.audioCodec, st.audioChannels, st.audioSampleRate),
                    com.rcx.tv.player.ZapStats.summary(),
                )
                androidx.tv.material3.Text(
                    lines.joinToString("\n"),
                    color = Color.White,
                    modifier = Modifier.align(Alignment.TopStart).padding(24.dp)
                        .background(Color(0xB3000000)).padding(12.dp),
                )
            }

            if (playbackError == null) {
                // With the Controls' tab strip up (top centre) the chip steps to the top-left corner.
                val chipAside = ui.overlay == PlayerOverlay.Controls && ui.tabsOpen
                ReconnectingChip(
                    reconnecting && ui.overlay != PlayerOverlay.Options && ui.overlay != PlayerOverlay.Menu,
                    if (chipAside) Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 40.dp)
                    else Modifier.align(Alignment.TopCenter).padding(top = 40.dp),
                )
            }

            val err = playbackError
            if (err != null && !isBuffering) {
                val errBox = Modifier.matchParentSize()
                PlayerErrorLayer(
                    box = errBox, error = err, channel = currentChannel, firstFocus = errorFocus,
                    onAction = { a ->
                        when (a) {
                            ErrorAction.Retry -> doRetry()
                            ErrorAction.NextChannel -> doZap(1)
                            ErrorAction.Settings -> onSettings()
                            ErrorAction.GoLive -> exitReplay()
                        }
                    },
                )
            }

            // ── Catch-up: the replayed programme ended ──
            val endedReplay = activeReplay
            if (replayEndShown && endedReplay != null) {
                val errBox = Modifier.matchParentSize()
                val next = remember(endedReplay) {
                    val ch = currentChannel
                    val progs = vm?.epgData?.value?.get(endedReplay.channelId).orEmpty()
                    com.rcx.tv.data.Catchup.nextProgramme(progs, endedReplay)
                        ?.takeIf { ch != null && com.rcx.tv.data.Catchup.isReplayable(ch, it, System.currentTimeMillis()) }
                }
                ReplayEndLayer(
                    box = errBox, finished = endedReplay.title, next = next, firstFocus = errorFocus,
                    onNext = { replayNext(next) }, onLive = { exitReplay() },
                )
            }
        }
      }
    }

    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
}
