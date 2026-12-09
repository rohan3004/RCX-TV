# Audio quality notes (branch rcx-av-quality)

Media3 1.11.1. Targets: Fire TV, Android TV, Google TV.

## 1. Passthrough and surround

- `DefaultAudioSink.Builder(context)` reads `AudioCapabilities` from the platform (HDMI EDID, the
  Android ENCODED surround setting) and re-reads them on HDMI hot-plug. `RcxPlayerFactory` uses it and
  never calls `setAudioCapabilities`, which would freeze the capabilities.
- AC-3 / E-AC-3 (including JOC, the Atmos carriage) is passed through when the sink accepts the
  encoding. Otherwise MediaCodec decodes to PCM. Offload is off (the Media3 default, and not meant for
  live streams).
- Processors never see passthrough audio. `DownmixAudioProcessor` and `DialogueAudioProcessor` report
  inactive for encoded input. `AudioOutputMonitor` exposes `AudioOutputInfo.passthrough` so the UI can mark
  Voice Boost and Even loudness unavailable.
- Decoded 3-8 channel PCM on a route that takes only stereo is folded to stereo by
  `DownmixAudioProcessor` (ITU-R BS.775 coefficients, LFE dropped, limiter after it).
- Fire TV: the user setting is Settings > Display & Sounds > Audio > Surround Sound ("Best available"
  lets the device send Dolby Digital / Digital Plus to an ARC/eARC sink; "PCM" forces stereo). Amazon's
  [Dolby integration guidelines](https://developer.amazon.com/docs/fire-tv/dolby-integration-guidelines)
  describe the Dolby Digital output setting; Amazon's
  [help page](https://www.amazon.com/gp/help/customer/display.html?nodeId=G7AGVQCJXEERZJQ8) covers the
  Surround Sound options. Android's own model is in
  [Audio capabilities](https://developer.android.com/training/tv/playback/audio-capabilities): query the
  routed device's encodings, and expect routes to change during playback.
- Android side: `AudioManager.getSurroundFormats()` / `setSurroundFormatEnabled()` (API 28+) is the
  ENCODED surround setting that Media3's capability probe reflects. An app should not flip it. Show the
  hint string `audio_fire_tv_passthrough_hint` instead.

## 2. Track selection

`player/audio/AudioTrackPolicy`: language first, then channels the sink can use (6 with passthrough or
multichannel PCM, else 2), then bitrate, then codec order JOC, E-AC-3, AC-3, AAC (stereo routes: AAC
first). Applied through `setMaxAudioChannelCount` and `setPreferredAudioMimeTypes`; the existing
`setPreferredAudioLanguage` is untouched, so language still beats quality. `AudioRouteTracker` re-applies it
on HDMI hot-plug.

Known limit: DefaultTrackSelector compares preferred MIME before channel count. A stereo E-AC-3 would
beat a 5.1 AC-3 in the same language on a surround route. Not seen on the live streams in use.

## 3. Processing chain review (what changed)

| Item | Before | Now |
|---|---|---|
| Formats | 16-bit stereo only | 16-bit and float stereo, same encoding out |
| Clipping | static soft clip, knee at -3 dBFS, distorted all loud peaks | `SoftLimiter`: transparent below -1 dBFS, 0.5 ms attack / 120 ms release gain stage plus soft clip to 0.995 |
| Off state | copy | copy (no DSP), inactive for unsupported formats |
| Denormals | possible in silence | 1e-18 offset in `Biquad.process` |
| Allocation | none per sample | none per sample; one scratch array grown on demand |
| Sample rate | block = fs/200, coefficients per fs | same; leveler coefficients also per fs |
| Rounding | truncation, x32767 | round, x32768, clamp |

Float output: both processors accept float, so `setEnableFloatOutput` can be true
(`RcxPlayerFactory.create(floatOutput = true)`). It is false by default because live HLS AAC is
16-bit and some Amlogic/MediaTek AudioTrack float paths are unreliable. No benefit is lost.

## 4. Even loudness

`LoudnessLeveler`: K-weighted (BS.1770) 5 ms block level, followed with 20 ms rise and 400 ms fall,
target -16 LUFS, strength 0.7, gain range -12 to +9 dB, per-sample smoothing with 10 ms attack and
300 ms release, gate at -55 LUFS. No look-ahead. Window is "momentary" (about 0.4 s); a 3 s short-term window
cannot support a 10 ms attack. Followed by `SoftLimiter`.

Dialogue boost keeps the existing 1-4 kHz structure (1.5 kHz peaking lift, 2.2 kHz high shelf, voice-gated
band-pass lift). It is not replaced.

## 5. Native code decision: none

Cost estimate for one 10 ms buffer at 48 kHz stereo (480 frames):
Voice Boost: about 14 biquads (5 mul + 4 add each, about 10 flops) per frame, so about 150 flops; leveler:
4 biquads, 40 flops; limiter and clip: about 20. Roughly 250 flops x 480 = 120 kflop per 10 ms, or 12 Mflop/s.
Even at an assumed 50-100 Mflop/s effective for JIT/ART code on a weak Cortex-A53 TV box, that is
12-25 % of one core worst case for the heaviest setting, and about 1-2 % of a 1.5 GHz core at typical
ART scalar throughput of 500+ Mflop/s. The loop has no allocation and no per-sample transcendental call.
This is an estimate, not a profile: no device was available to this change. Decision: stay in Kotlin.
Revisit only if a Perfetto/`simpleperf` trace on the weakest box shows the audio thread above about 10 %
of a core. The off path is a `ByteBuffer.put` copy.

## 6. A/V sync

No added latency. Output frames equal input frames for every processor, none has look-ahead, and the
limiter's gain follows the signal causally. IIR phase delay is well under 1 ms. The sink's own latency
accounting (AudioTrack timestamps) is unchanged. Sonic (live speed control) stays after our processors
in `DefaultAudioProcessorChain`.

## Sources

- https://developer.android.com/training/tv/playback/audio-capabilities
- https://developer.amazon.com/docs/fire-tv/dolby-integration-guidelines
- https://www.amazon.com/gp/help/customer/display.html?nodeId=G7AGVQCJXEERZJQ8
- ITU-R BS.1770 (K-weighting), ITU-R BS.775 (downmix); Media3 1.11.1 API (javap of the aar).
Content from web results was paraphrased for compliance with licensing restrictions.
