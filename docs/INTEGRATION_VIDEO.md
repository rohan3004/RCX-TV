# Video integration steps (frame-rate matching, stats, tunneling)

Code lives in `android/app/src/main/java/com/rcx/tv/player/video/` (package `com.rcx.tv.player.video`). Nothing here is wired yet: the owners of `TvPlayerScreen.kt`, `MainActivity`, `SettingsManager` and the settings UI apply the steps below. Strings are in `res/values/strings_video.xml` and `res/values-hi/strings_video.xml`. Gradle was not run for this change; compile and run `VideoLogicTest` first.

## 1. Settings (SettingsManager + settings UI)
| Key | Type | Default | Values | Strings |
|---|---|---|---|---|
| `frame_rate_match` | String | `always` | `off`, `seamless`, `always` (`FrameRateMode.parse`) | `video_match_rate_*` |
| `tunneling_mode` | String | `auto` | `auto`, `on`, `off` (`TunnelingSetting.parse`) | `video_tunneling_*` |
| `stats_overlay` | Boolean | false | | `video_stats_title` |

The existing boolean tunneling setting (`tunnelingFlow`) can be migrated: `true` -> `on`, `false` -> `auto`. Auto currently never enables tunneling (see section 3).

## 2. Frame-rate matching (TvPlayerScreen)
1. Build the player with the strategy: `RcxPlayerFactory.create(..., videoChangeFrameRateStrategy = if (mode == FrameRateMode.ALWAYS) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)`. Add `mode` to the `remember(...)` keys that rebuild the player. (Parameter already added; default is Media3's seamless-only.)
2. Create `val matcher = remember(activity, mode) { FrameRateMatcher(activity, mode) }` where `activity` is the `MainActivity` (must be the same activity as the player, not a dialog window).
3. Hooks:
   - Format: an `AnalyticsListener.onVideoInputFormatChanged(eventTime, format, _)` (or `onTracksChanged`) calls `matcher.onVideoFormat(format)`.
   - Timestamps (formats without frame rate): `exoPlayer.setVideoFrameMetadataListener { presentationTimeUs, _, _, _ -> matcher.onFrameTimestamp(presentationTimeUs) }`. It is cheap after the first 48 frames. Clear it on dispose with `clearVideoFrameMetadataListener`.
   - Surface (API 30+ `Surface.setFrameRate`, optional): `matcher.setSurface((playerView.videoSurfaceView as? SurfaceView)?.holder?.surface)` after the view is created, and `setSurface(null)` in `surfaceDestroyed`.
   - Lifecycle: `ON_STOP` -> `matcher.restore()`, `ON_START` -> `matcher.reapply()`, `DisposableEffect.onDispose` / leaving the player route -> `matcher.release()` before navigation completes.
   - Mode setting change: `matcher.mode = newMode` (and restore if `OFF`).
4. UI: collect `matcher.state`; on `FrameRateMatcher.State.Switching(hz)` show `stringResource(R.string.video_switching_display, "%.0f".format(hz))` for up to 2.5 s. `State.Failed` means two switches timed out; the matcher stops trying for that session.
5. Behaviour summary: debounce 1.5 s per channel (zapping does not switch); same rate means no switch; picks the same-resolution mode with the lowest integer multiple (25 -> 25, else 50; 30 -> 30, else 60; 24/23.976 -> 24, else 48/72/96/120); 25 fps on a 60 Hz-only panel stays as is. Playback is not paused during the switch. `Seamless only` and `Off` do no mode switch from the matcher.
6. Keep every player dialog in the one activity (Fire OS 8 mode-flip bug, research 4a). Needs a device test on Fire TV Stick 4K Max, Lite/HD, 4K gen 1, Chromecast with Google TV, Onn 4K.

## 3. Tunneling
In `TvPlayerScreen` replace `tunneling = tunnelingOn && !decoderFallback` with:
```kotlin
val tunnel = TunnelingPolicy.resolve(
    setting = TunnelingSetting.parse(tunnelingModePref),
    isDrm = channelIsDrm,                       // channel has a Widevine DrmConfiguration
    hasSecureTunneledDecoder = hasSecureTunnel, // see below
) && !decoderFallback
```
`hasSecureTunnel` can come from `MediaCodecUtil.getDecoderInfo(MimeTypes.VIDEO_H264, /*secure*/ true, /*tunneling*/ true) != null` (wrap in try/catch `DecoderQueryException`; `@UnstableApi`). For non-DRM streams pass `true`.

`TunnelingPolicy.knownGood` is intentionally empty: no device has been tested. Amazon documents tunneling on Fire OS 6+ for H.264/H.265/VP9, secure and non-secure, and Media3 says it must be tested per device; this app has had tunneling black screens on Amlogic/MediaTek. Candidate models (Build.MODEL, unverified, confirm with `adb shell getprop ro.product.model`): Fire TV Stick 4K Max `AFTKA`, Fire TV Cube `AFTR`/`AFTGAZL`. Add a model to the set only after a DRM soak test. The existing recovery path that turns tunneling off after a failure stays.

## 4. Stats for nerds (optional overlay)
```kotlin
val stats = remember(exoPlayer) {
    PlaybackStats(
        player = exoPlayer,
        displayMode = { activity.display?.mode?.let { "${it.physicalWidth}x${it.physicalHeight} @ ${"%.2f".format(it.refreshRate)} Hz" }.orEmpty() },
        atTopRung = { qualityMode == QualityPolicy.Mode.HIGHEST },
        onDroppedFrameStall = { qualityPolicy.onStall() /* same handling as a buffering stall */ },
    )
}
DisposableEffect(stats) { stats.start(); onDispose { stats.stop() } }
val snap by stats.stats.collectAsState()
```
Always start it if you want the dropped-frame feedback; render the overlay only when `stats_overlay` is on. `StatsSnapshot` fields map to the `video_stats_*` strings. A snapshot is published once per second. `onDroppedFrameStall` fires when dropped/(rendered+dropped) stays above 2% for 10 consecutive seconds at the top rung, then stays quiet for 30 s. Please check what `QualityPolicy.onStall()` returns and does before wiring it: it must step quality down, not restart the player.

## 5. Renderer config (`RcxPlayerFactory`, done)
Decoder fallback unchanged; `videoScalingMode = SCALE_TO_FIT`; video is a SurfaceView (PlayerView default, no `surface_type` set anywhere, no TextureView); no tone mapping or colour changes, so SDR/HDR goes to the display as decoded.

## 6. Enhance picture: future work (not implemented)
`ExoPlayer.setVideoEffects()` cannot be used on DRM streams, conflicts with tunneling, and the top Jio rung is about 3 Mbps where sharpening amplifies compression blocking. See research section 2 and 5.3. Revisit only for clear (non-DRM) HLS on devices with headroom, after the stats overlay shows the dropped-frame budget.

## 7. Native/C++
Not needed. All work is policy and platform API calls (Display modes, `Surface.setFrameRate`, Media3 analytics); decoding and rendering stay in MediaCodec and the display pipeline. Native code would add ABI build and crash-surface cost with no measurable gain, and the per-frame hook only reads a timestamp for the first 48 frames.


## Loader gating

`FrameRateMatcher` exposes `val settled: StateFlow<Boolean>`. It is `false` while a tune is in progress and a
display switch (HDMI re-sync, 1-3 s black) may still happen. The UI keeps its loader up while it is `false`.

`settled` becomes `true` when: the content rate equals the current display mode (no switch needed), the switch
completed (`onDisplayChanged` matched the target mode), the switch timed out or failed, the mode is
OFF/SEAMLESS_ONLY, `restore()`/`release()` ran, or nothing is known 4 s after `beginTune()` (if a switch is in
flight at 4 s, its own 2.5 s timeout settles it).

Calls Dev 2 must make (all main thread):

1. `matcher.beginTune()` on every new channel/replay load, before `prepare()`. It sets `settled=false`
   synchronously. Calls within 1.5 s of each other are treated as a zap burst: the switch then waits until the
   rate has been stable for 600 ms. A calm tune switches immediately, with no debounce.
2. `matcher.onVideoFormat(format)` from `onVideoInputFormatChanged` (AnalyticsListener) as before.
3. `matcher.onTracksFormat(format)` (alias of `onVideoFormat`) from `Player.Listener.onTracksChanged` with the
   selected video track's `Format` (`tracks.groups` of type video with `isSelected`, `getTrackFormat(i)`).
   DASH manifests usually carry `@frameRate`, so this starts the switch before the first frame.
4. `matcher.onFrameTimestamp(us)` from the VideoFrameMetadataListener, as before. It is used only while the
   format has no frame rate; the estimate needs about 24 frames.
5. Collect `matcher.settled` and hide the loader when it is `true` (and the player is ready). Keep your own
   hard timeout as a safety net. Keep using `inDisplayChangeWindow()` to ignore external pause/stop during the
   re-sync.
