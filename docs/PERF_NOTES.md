# Performance notes (Dev A)

## ZapController (fast channel zap, non-UI)

`player/ZapController.kt` pre-resolves the stream URL of the previous and next channel
(same wrap-around as the player's zap) into `StreamUrlCache` via `JioApiClient.prefetchStreamUrl`.

- Structured: batches are children of a `SupervisorJob` under the scope you pass. A new
  `onChannelChanged` cancels the previous batch; `close()` cancels everything. No `GlobalScope`.
- At most 1 (default) or 2 resolves in flight. Starts only after the channel has played 1.5 s.
- A failed id backs off 2 s, 4 s, 8 s ... capped at 60 s; success or `onNetworkChanged()` clears it.

### Integration (3 lines, in the player; not wired yet)

```kotlin
val zap = remember { ZapController.forJio(context, scope) { settingsManager.authDataFlow.first() } }
DisposableEffect(zap) { onDispose { zap.close() } }
LaunchedEffect(playingChannel, currentIndex) { if (ready) zap.onChannelChanged(currentChannels.map { it.id }, currentIndex) }
```

This replaces the inline prefetch `LaunchedEffect` at `TvPlayerScreen.kt` ~line 876 (which is sequential,
has no backoff and polls `playbackState`). Pass ids after the language-variant mapping that block
does (`variantsFor(...)`), and call `zap.cancel()` on playback error.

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

### Integration in TvPlayerScreen (5 lines + executing the action; not wired yet)

```kotlin
val recovery = remember(exoPlayer) { PlaybackRecovery(clock = SystemClock::elapsedRealtime) }
LaunchedEffect(playingChannel) { recovery.reset() }                                   // 1: fresh budget per zap
// in Player.Listener.onPlaybackStateChanged:  if (buffering && !userPaused) recovery.onBuffering()
//   else if (ready && playWhenReady) recovery.onPlaying() else recovery.onIdle()    // 2: feed state
// in onPlayerError:  act(recovery.onError(PlaybackRecovery.infoFrom(error)))        // 3: replaces the retryCount ladder
// stall watchdog, replaces the 6 s `isBuffering` effect:
LaunchedEffect(isBuffering) { while (isBuffering) { delay(1_000); recovery.checkStall()?.let(::act) } }  // 4
// act(): delay(a.delayMs), then ResyncLive -> seekToDefaultPosition()+prepare(); RePrepare -> prepare();
//   RefreshToken -> ensureFreshAccessToken() then streamRefreshTrigger++; ReResolveUrl -> streamRefreshTrigger++;
//   ResetDrm -> stop()+clearMediaItems()+streamRefreshTrigger++; DecoderFallback -> set tunnelingPref=false,
//   hardwareOnlyPref=false (rebuilds the player); GiveUp -> playbackError = PlayerError(...)   // 5
```

Keep the existing `audioKick` step (AudioEnhancer binding) ahead of the stall action: it fixes a different
cause (AudioTrack not starting) that does not raise an error. Guard `act` with
`if (playingRef.value == failed)` as the current code does, so a zap during the delay cancels the retry.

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
- `TvPlayerScreen` (Dev B): `audioEnhancer.release()` and `exoPlayer.release()` are separate effects, so the
  order depends on Compose's disposal order. Safe today (releasing a `LoudnessEnhancer` after its session is
  gone is a no-op), but one effect that releases the enhancer first and the player second is cleaner.
- `TokenRefreshScheduler` alarms do not survive a reboot until the app starts again; `AutoStart` could
  re-schedule. Low impact: the token is refreshed on the next playback anyway.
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

`RcxPlayerFactory` now builds the track selector with `forceHighestSupportedBitrate(true)` and the viewport
limit off, so a new player picks the best track the device decoders can play (ExoPlayer filters by
`RendererCapabilities`; it never prefers a track the codec reports unsupported). Jio's `geturl` request has no
quality parameter (`stream_type=Live&channel_id=…`); the quality tier is chosen from the manifest, and DASH is
already preferred over HLS. HLS master selection is left to ExoPlayer.

UI integration (ui/player, 3 lines; owned by Dev B). Replace the `when (quality)` block in `TvPlayerScreen`
(`LaunchedEffect(exoPlayer, language, quality)`) and add a stall hook:
```kotlin
val qp = remember { QualityPolicy(clock = SystemClock::elapsedRealtime) }                  // 1
QualityPolicy.apply(builder, qp.paramsFor(QualityPolicy.parse(quality)))                   // 2: replaces the when block; re-run when qp.recoveryStep changes
// where recovery.checkStall() returns non-null: qp.onStall(); on READY ticks: qp.onPlaying(); on buffering/idle: qp.onNotPlaying(); on zap: qp.reset()   // 3
```
Until that lands, "auto" still caps at 1080p in the screen (`else -> setMaxVideoSize(1920,1080)`), so Highest is
not fully effective. Labels: the "auto" option should read "Highest" in the settings UI (key stays `auto`; the
default in `SettingsManager` is already `auto`).
