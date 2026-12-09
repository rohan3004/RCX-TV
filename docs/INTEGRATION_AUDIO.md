# Audio integration (for the integrator)

All code is in place. These lines wire it into `TvPlayerScreen.kt` and settings. Do not run before
the build owner merges; nothing here was compiled (no gradle run by the audio dev).

## 1. TvPlayerScreen.kt

Near `val audioEnhancer = remember { ... }`:

```kotlin
val audioMonitor = remember { com.rcx.tv.player.audio.AudioOutputMonitor() }
val audioOut by audioMonitor.info.collectAsState()
val effectsAvailable = audioOut.effectsAvailable
```

In `RcxPlayerFactory.create(...)` add `audioMonitor = audioMonitor,`.

After creating the enhancer, so Auto Volume uses the new leveler:

```kotlin
LaunchedEffect(dialogueProcessor) { audioEnhancer.attach(dialogueProcessor) }
```
(`audioEnhancer.apply(...)` already forwards `audioNormalize` to `setEvenLoudness`.)

Optional, only when passthrough is active: the processors are bypassed automatically (encoded audio
never reaches them). Show the rows as unavailable in the options panel:

```kotlin
// PlayerOptions rows: Voice Boost and Auto Volume
enabled = effectsAvailable
value   = if (effectsAvailable) onOff(...) else stringResource(R.string.audio_unavailable_passthrough)
```

`LaunchedEffect(language, ...)` already uses `buildUpon()`, so the max channel count and MIME order that
`AudioRouteTracker` sets are preserved.

## 2. Settings rows (optional)

- Audio output line: `audio_output_passthrough` (format name from `audioOut.encoding`),
  `audio_output_pcm_stereo` / `audio_output_pcm_surround` by `audioOut.channels`.
- Hint under it on Fire TV (`Build.MANUFACTURER == "Amazon"`): `audio_fire_tv_passthrough_hint`.
- The "Auto Volume" label may be renamed to `audio_even_loudness` with `audio_even_loudness_hint`.

Strings: `res/values/strings_audio.xml`, `res/values-hi/strings_audio.xml`.

## 3. App loader (new, from steering request)

`ui/splash/RcxLoader.kt` is a self-contained composable. Hook, in `MainActivity` / the root content,
while startup (settings/server init) is not ready:

```kotlin
if (!ready) com.rcx.tv.ui.splash.RcxLoader() else AppContent()
```
Optionally wrap with `AnimatedContent`/`Crossfade(tween(250))` for a smooth hand-off. Colours default to
neutral blues; pass theme colours when the designer provides them. The animation is vsync driven, so
it runs at the display rate (120 Hz where available); to confirm, enable "Profile GPU rendering" or
`adb shell dumpsys gfxinfo com.rcx.tv framestats` on a 120 Hz display.

## 4. Optional

`RcxPlayerFactory.create(floatOutput = true)` to allow float PCM at the sink (default false).
