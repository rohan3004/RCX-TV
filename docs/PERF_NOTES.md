# Performance notes

Status: `ZapController`, `PlaybackRecovery` and `QualityPolicy` are wired into `TvPlayerScreen` (checked against the
code, with line numbers below). Nothing here has been measured on a device yet.

## ZapController (fast channel zap, non-UI)

`player/ZapController.kt` pre-resolves the stream URL of the previous and next channel
(same wrap-around as the player's zap) into `StreamUrlCache` via `JioApiClient.prefetchStreamUrl`.

- Structured: batches are children of a `SupervisorJob` under the scope you pass. A new
  `onChannelChanged` cancels the previous batch; `close()` cancels everything. No `GlobalScope`.
- At most 1 (default) or 2 resolves in flight. Starts only after the channel has played 1.5 s.
- A failed id backs off 2 s, 4 s, 8 s ... capped at 60 s; success or `onNetworkChanged()` clears it.

### Integration (wired)

In `TvPlayerScreen.kt` (~L898-915): `ZapController.forJio(context, scope) { settingsManager.authDataFlow.first() }`
is created with `remember`, closed in a `DisposableEffect`, and a `LaunchedEffect` keyed on the player, playing
channel, channel list, index and `streamRefreshTrigger` calls `zap.cancel()` and, once the player is `READY`,
`zap.onChannelChanged(playingNumber, neighbourNumbers)`. The neighbours come from `zapNeighbourIndices` and are mapped
through the language variants, so they match what a zap would pick. The old inline prefetch effect is gone.
`MainViewModel` also calls `JioApiClient.prefetchStreamUrl` for its own prefetch (not through `ZapController`).

Not measured: zap latency on a device. Targets are in ARCHITECTURE_PLAN 3.8.

## PlaybackRecovery (error classification, bounded retries, stall watchdog)

`player/PlaybackRecovery.kt` is pure Kotlin with an injected clock and jitter source (23 tests in
`PlaybackRecoveryTest`). The class KDoc has the full policy table. In short: backoff is 800 ms doubling to a
15 s cap, ±20 % jitter. Budgets: network 5, token 3 (one `RefreshToken`, then `ReResolveUrl`), DRM 3
(`ResetDrm`), decoder 3 (`RePrepare`, then `DecoderFallback`), live window 6 (`ResyncLive`, then
`ReResolveUrl`), parse 3, unknown 3, and 8 overall. The budget resets after 60 s of uninterrupted
playing. A stall (buffering ≥ 10 s) gives `RePrepare` ×2, `ReResolveUrl`, then `GiveUp`.
Decoder fallback is already on in `RcxPlayerFactory` (`setEnableDecoderFallback(true)`); the
`DecoderFallback` action is the second step: rebuild the player with `tunneling=false, hardwareOnly=false`.

### Integration in TvPlayerScreen (wired)

`TvPlayerScreen.kt` creates `PlaybackRecovery(clock = SystemClock::elapsedRealtime)` (~L270) and:
- resets it on every zap (`recovery.reset()`, ~L584);
- feeds playback state from the player listener (`onBuffering`, `onPlaying`, `onIdle`, ~L540-561);
- routes `onPlayerError` through `act(recovery.onError(PlaybackRecovery.infoFrom(error)))` (~L566);
- runs the stall watchdog in the `isBuffering` effect (`recovery.checkStall()`, ~L830-845);
- `act()` (~L423) waits the backoff and then executes the action: `ResyncLive`, `RePrepare`, `RefreshToken`,
  `ReResolveUrl`, `ResetDrm`, `DecoderFallback` (rebuilds the player without tunneling and with software decoders
  allowed), and `GiveUp` (shows the "picture stopped" error with Retry and Next channel). A zap during the delay
  cancels the retry (`playingRef` guard).

The `audioKick` step (re-attach the audio effect at 6 s, up to 3 times per channel) still runs ahead of the stall
action: it fixes an AudioTrack that did not start and raises no error.

## Audit: player/ and stream resolution (pass 3)

Fixed:
- `RcxPlayerFactory`: added audio focus (`USAGE_MEDIA`/`MOVIE`, handled), `setHandleAudioBecomingNoisy(true)`
  and `setWakeMode(WAKE_MODE_NETWORK)` (CPU + Wi-Fi lock only while playing; `WAKE_LOCK` is in the manifest).
  None of the three was set anywhere.
- Cancellation: `JioApiClient` (sendOTP, verifyOTP, refreshCredentials, readChannelCache, dictionary and
  channel fetch, getMobileChannelList, getStreamUrl) turned a `CancellationException` into `Result.failure` or
  a swallowed log line. They now rethrow it. New `data/Coroutines.kt` `suspendRunCatching` (tested) replaces
  `runCatching` around suspend calls in `RcxApplication`. `LanSync.start` and `TokenRefreshReceiver` rethrow.
- Scopes: `RcxApplication.startDeferred`, `LanSync.appScope` and the `TokenRefreshReceiver` scope are
  documented as process- or broadcast-lifetime. `LanSync`'s session scope is cancelled in `stop()`.

Already right, left as is: decoder fallback on; tunneling off by default; software extension renderers off
by default; load control per RAM class (`LoadTuning`); `StreamUrlCache` is synchronized, bounded (6), and
single-use; `JioLoadErrorHandlingPolicy` bounds 403/404/410 retries and stops on an expired token;
`AudioEnhancer` releases before re-attaching.

Not fixed (listed):
- `TvPlayerScreen`: `audioEnhancer.release()` and `exoPlayer.release()` are still separate effects, so the
  order depends on Compose's disposal order. Safe today (releasing a `LoudnessEnhancer` after its session is
  gone is a no-op), but one effect that releases the enhancer first and the player second is cleaner.
- `TokenRefreshScheduler` alarms do not survive a reboot until the app starts again (it is scheduled only from
  `RcxApplication.onCreate`); `AutoStart` could re-schedule. Low impact: the token is refreshed on the next playback anyway.
- `JioLoadErrorHandlingPolicy` uses fixed 500 ms × n delays without jitter; `PlaybackRecovery` jitters the
  app-level retries, which is where a thundering herd would matter.
- `infoFrom` (HTTP status from the cause chain) is not unit-tested: building a `PlaybackException` needs
  Android's `SystemClock`.
- Not measured on a device: wake-lock battery cost (TV boxes are mains powered), audio-focus behaviour with
  Fire TV's Alexa overlay (it should pause and resume; check once).

## Is native code warranted? No.

Nothing in the playback path is CPU-bound in our code:
- Decode, demux (MP4/TS), and DRM run in the platform's `MediaCodec`/`MediaDrm` (hardware). That is already native.
- Our own per-sample work is `DialogueAudioProcessor`, a small block filter on 48 kHz PCM, a few hundred
  float operations per frame, optional, and off by default.
- Everything else is network and I/O waits (`geturl`, segment fetches, token refresh), where the failures are
  state-machine problems (expired token, live window, stalls), not throughput. Native code would not fix them.
- No profile in this repo shows a hot spot in app code. Without one, JNI would add crash risk (a native crash
  kills the process; a Kotlin exception is recoverable by `PlaybackRecovery`), ABI builds and a larger APK.

Revisit only if a device profile (Perfetto/simpleperf) shows `DialogueAudioProcessor.queueInput` above ~5 % of
one core on the weakest box.

## Highest quality by default (`player/QualityPolicy`)

`RcxPlayerFactory` builds the track selector with `forceHighestSupportedBitrate(true)` and the viewport
limit off, so a new player picks the best track the device decoders can play (ExoPlayer filters by
`RendererCapabilities`; it never prefers a track the codec reports unsupported). Jio's `geturl` request has no
quality parameter (`stream_type=Live&channel_id=…`); the quality tier is chosen from the manifest, and DASH is
already preferred over HLS. HLS master selection is left to ExoPlayer.

UI integration (wired). `TvPlayerScreen` creates `QualityPolicy(clock = SystemClock::elapsedRealtime)` (~L274) and
applies `QualityPolicy.apply(builder, qp.paramsFor(QualityPolicy.parse(quality)))` (~L413) in the track-selector
effect, which re-runs when `qp.recoveryStep` changes (`qpStep`). The stall watchdog calls `qp.onStall()` where
`recovery.checkStall()` fires (~L844), ready ticks call `qp.onPlaying()`, buffering or idle calls
`qp.onNotPlaying()`, and a zap calls `qp.reset()` (~L585). The old fixed 1080p cap for "auto" is gone. The "auto"
option reads "Highest" in the player and settings UI (`player_quality_auto`, `settings_quality_auto`); the stored key
stays `auto`, which is also the default.

Still open: no device has confirmed the picked track on a 4K channel, and the step-down and step-up timing of
`QualityPolicy` has only been tested with a fake clock.
