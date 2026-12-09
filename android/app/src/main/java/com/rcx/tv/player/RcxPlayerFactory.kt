package com.rcx.tv.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter

@UnstableApi
object RcxPlayerFactory {

    /**
     * Optimistic first-chunk bandwidth estimate (12 Mbps). Jio's top live rendition is ~3 Mbps
     * (`maxrate=3024000`), so this comfortably clears the highest rung and ABR selects it immediately
     * instead of ramping from the ~80 kbps floor.
     */
    private const val INITIAL_VIDEO_BITRATE_ESTIMATE = 12_000_000L

    /** Sliding-percentile window weight for the bandwidth meter (Media3 default 2000). */
    private const val BANDWIDTH_SLIDING_WINDOW_WEIGHT = 3_000

    /**
     * @param tunneling  Tunneled playback. Off by default: on many Amlogic/MediaTek TVs (incl. MiTV)
     *                   tunneling is the main cause of random black screens / video freezing while
     *                   audio keeps playing. Only enable if a specific device needs it for A/V sync.
     * @param hardwareOnly  When true (default), software extension renderers are disabled so the app
     *                      never falls back to ffmpeg/software decode that would max out a weak CPU.
     *                      When false, software decoding is allowed as a fallback.
     */
    @androidx.annotation.OptIn(UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class)
    fun create(
        context: Context,
        preferredAudioLang: String,
        tunneling: Boolean = false,
        hardwareOnly: Boolean = true,
        maxBufferSec: Int = 60,
        dialogueProcessor: androidx.media3.common.audio.AudioProcessor? = null,
        // Video: with FrameRateMode.ALWAYS pass VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF (FrameRateMatcher owns
        // the display switch); Off/Seamless keep ExoPlayer's default seamless-only behaviour.
        videoChangeFrameRateStrategy: Int = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS,
        audioMonitor: com.rcx.tv.player.audio.AudioOutputMonitor? = null,
        floatOutput: Boolean = false
    ): ExoPlayer {
        // Amlogic Audio Sync Fix + optional dialogue (center-channel) processor. We insert the
        // processor via DefaultAudioProcessorChain so the built-in Sonic processor (used by the live
        // speed control) is preserved.
        //
        // Audio route: Builder(context) makes the sink read AudioCapabilities from the platform (HDMI
        // EDID plus the Fire OS / Android ENCODED surround setting) and re-read them on HDMI hot-plug,
        // so AC-3 / E-AC-3 (incl. JOC) is passed through when the sink accepts it and decoded to PCM
        // otherwise. Do NOT call setAudioCapabilities: it would freeze the capabilities. Audio offload
        // stays off (the default; it is for long on-demand playback, not live). Encoded passthrough
        // bypasses the processor chain. Chain: downmix to stereo when the route cannot take multichannel
        // PCM, then Voice Boost / Even loudness / limiter. Both handle float PCM, so [floatOutput] is
        // safe; it stays off by default because live AAC is 16-bit anyway.
        val routeTracker = com.rcx.tv.player.audio.AudioRouteTracker(context)
        val sinkBuilder = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(floatOutput)
            .setEnableAudioOutputPlaybackParameters(false)
        val chain = ArrayList<androidx.media3.common.audio.AudioProcessor>(2)
        chain += com.rcx.tv.player.audio.DownmixAudioProcessor { routeTracker.maxPcmChannels() }
        if (dialogueProcessor != null) chain += dialogueProcessor
        sinkBuilder.setAudioProcessorChain(
            DefaultAudioSink.DefaultAudioProcessorChain(*chain.toTypedArray())
        )
        val audioSink = sinkBuilder.build()

        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return audioSink
            }
        }

        // HW+ Fix: Prefer MediaCodec Hardware decoders
        renderersFactory.setMediaCodecSelector(MediaCodecSelector.DEFAULT)
        // On low-end TVs, disabling software extension renderers prevents an ffmpeg fallback that
        // would max out the CPU. Controlled by the "Hardware Decoder" setting.
        renderersFactory.setExtensionRendererMode(
            if (hardwareOnly) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
            else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        )
        renderersFactory.setEnableDecoderFallback(true)

        // ── Start at HIGH quality, not the bottom rung ──────────────────────────────────────────────
        // Jio's manifest advertises renditions all the way down to ~80 kbps (see `minrate=80000` in the
        // stream URL). ExoPlayer's ABR picks its first rendition from the bandwidth *estimate*, and the
        // built-in default estimate is deliberately pessimistic — so playback began at ~480p and only
        // crawled up over ~30s. These TVs are on wired/strong Wi-Fi, so seed an optimistic estimate and
        // let ABR correct downward if it's wrong (fast) rather than upward from the floor (slow).
        val bandwidthMeter = DefaultBandwidthMeter.Builder(context)
            .setInitialBitrateEstimate(C.TRACK_TYPE_VIDEO, INITIAL_VIDEO_BITRATE_ESTIMATE)
            // DefaultBandwidthMeter is already a sliding-percentile (median) estimator, weighted by
            // sqrt(bytes). A larger window (default 2000) lets a short Wi-Fi dip move the median less.
            .setSlidingWindowMaxWeight(BANDWIDTH_SLIDING_WINDOW_WEIGHT)
            .build()

        // "Fast up, slow down": step up after 2 s of cushion (and only when the buffer holds >= 75% of
        // the way to the live edge), step down only when less than 8 s is buffered, so a short Wi-Fi dip
        // is ridden out on the buffer. 8 s (not 25 s) because a live buffer is bounded by the live offset
        // and would sit below 25 s nearly always, which would make "drop only if low" meaningless.
        // After an upshift keep 25 s of the old-quality buffer instead of discarding it.
        // bandwidthFraction 0.85: a little more headroom than 0.9 against throughput variance.
        val adaptiveFactory = AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 2_000,
            /* maxDurationForQualityDecreaseMs = */ 8_000,
            /* minDurationToRetainAfterDiscardMs = */ 25_000,
            /* bandwidthFraction = */ 0.85f,
            /* bufferedFractionToLiveEdgeForQualityIncrease = */ 0.75f,
            androidx.media3.common.util.Clock.DEFAULT
        )

        val trackSelector = DefaultTrackSelector(context, adaptiveFactory)
        trackSelector.parameters = trackSelector.buildUponParameters()
            .setPreferredAudioLanguage(preferredAudioLang)
            .setAudioOffloadPreferences(
                androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.DEFAULT
            )
            .setTunnelingEnabled(tunneling)
            // ─── The "picture glitches for a second mid-programme" fix ───
            // On these boxes every ABR resolution change tears down and re-initialises the SECURE AVC
            // decoder and renegotiates the Widevine session. Logcat during a 720p->1080p switch showed
            // repeated CryptoHal re-init, "WIDEVINE_FLOW_CONTROL Command 16505: 43993 us" (a 44ms
            // block), OMX "MS.AVC.Decoder.secure ... ParamPortDefinition ERROR", and the AudioTrack
            // being recreated. That is the visible hitch.
            //
            // Secure decoders on MediaTek/Amlogic TV SoCs don't support seamless adaptation, so we
            // refuse switches that would not be seamless: ABR holds its rendition instead of glitching.
            // For a LIVE TV app a rock-steady picture beats chasing the last rung of bitrate.
            .setAllowVideoNonSeamlessAdaptiveness(false)
            // Default = HIGHEST quality (QualityPolicy): no size/bitrate cap, no viewport limit, and the best
            // decodable rendition is always chosen (forceHighest disables ABR). exceedRendererCapabilities
            // is off so only tracks the decoder reports as supported are considered. For audio the flag
            // only removes adaptation: language, channel/codec preference rank above bitrate in Media3.
            // Manual overrides and recovery caps are applied later with QualityPolicy.apply.
            .setViewportSizeToPhysicalDisplaySize(false)
            .setForceHighestSupportedBitrate(true)
            .setExceedRendererCapabilitiesIfNecessary(true) // only used when NO rendition is reported supported: try rather than fail
            .build()

        // Buffering tuned for smooth LIVE playback on a wired connection. Large buffers ride out CDN
        // stalls at the live edge (the main cause of mid-view "loading" + black flashes). largeHeap is
        // set in the manifest so this is comfortably within RAM. After a rebuffer we wait for a solid
        // cushion (3s) before resuming so playback doesn't stutter-loop. Depth: see LoadTuning.
        val tuning = LoadTuning.forDevice(context, maxBufferSec)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                tuning.minBufferMs,
                tuning.maxBufferMs,
                tuning.bufferForPlaybackMs,               // START threshold: low so zapping stays fast
                tuning.bufferForPlaybackAfterRebufferMs   // resume threshold: short so a stall isn't a long freeze
            )
            .setTargetBufferBytes(tuning.targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(tuning.prioritizeTimeOverSize)
            // Smaller back-buffer: already-played video is wasted RAM on weak TVs (they only rewind
            // within the ~1-min live window anyway) and adds GC pressure.
            .setBackBuffer(tuning.backBufferMs, true)
            .build()
            .let { TrimmableLoadControl(it) } // zero back buffer under memory pressure (MemoryTrim)

        // ─── The "picture blinks/judders every few seconds" fix ───
        // Hold a stable distance from the live edge — but do it RARELY and GENTLY.
        //
        // The defaults are far too twitchy for a TV: DefaultLivePlaybackSpeedControl re-evaluates every
        // 1s and corrects as soon as the live offset drifts by just 20ms, over a wide 0.97x–1.03x range.
        // On 25fps broadcast content that meant playback speed was being modulated continuously — the
        // MediaTek decoder log showed the decode rate oscillating 25 -> 24 -> 25 fps forever, with
        // E:0,D:0,S:0 (no dropped or skipped frames, so the decoder was fine). A constantly shifting
        // frame cadence against a fixed-Hz panel is seen as a periodic judder/blink.
        //
        // So: tolerate a full second of drift before touching speed, re-evaluate at most every 5s, keep
        // the correction sub-perceptual (±0.5%), and apply it gently. Live-edge tracking still works
        // (over minutes, which is all it needs to do) without ever visibly changing cadence.
        val liveSpeedControl = DefaultLivePlaybackSpeedControl.Builder()
            .setFallbackMinPlaybackSpeed(0.995f)
            .setFallbackMaxPlaybackSpeed(1.005f)
            .setMaxLiveOffsetErrorMsForUnitSpeed(1_000)
            .setMinUpdateIntervalMs(5_000)
            .setProportionalControlFactor(0.1f)
            .build()

        return ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setBandwidthMeter(bandwidthMeter)
            .setLivePlaybackSpeedControl(liveSpeedControl)
            // Audio focus: pause for a call/assistant and resume after, instead of talking over it.
            // CONTENT_TYPE_MOVIE + USAGE_MEDIA is what a TV stream is. Applied once here, so the
            // screen needs no per-player setup.
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true
            )
            // Pause when headphones unplug or a Bluetooth speaker drops, rather than blaring from the TV.
            .setHandleAudioBecomingNoisy(true)
            // Keeps CPU and Wi-Fi awake while playing. Without it a Fire TV Stick on Wi-Fi power-save can
            // stall the live edge when the screen saver or idle timer kicks in. The WAKE_LOCK permission
            // is in the manifest; the lock is held only while the player is playing.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // Dynamic scheduling is explicitly turned OFF. Since Media3 1.11 ExoPlayer.Builder enables
            // it by default, so leaving the call out silently switched it on. It alters the playback
            // loop's timing and was live on the build where mid-playback stutter was reported; the
            // theoretical CPU saving isn't worth risking a steady picture on a live TV app. Revisit
            // only with an on-device A/B on the weakest TV box.
            .experimentalSetDynamicSchedulingEnabled(false)
            .setVideoChangeFrameRateStrategy(videoChangeFrameRateStrategy)
            .build()
            .also {
                // Video output is always a SurfaceView (PlayerView default; never TextureView) and
                // scales to fit; aspect handling is done in the UI. SDR/HDR is passed through to the
                // display untouched: no tone mapping or effects are applied by the app.
                it.videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            }
            .also { player ->
                // Audio: policy for the current route + HDMI hot-plug updates; optional output monitor.
                routeTracker.bind(trackSelector, player)
                audioMonitor?.let { player.addAnalyticsListener(it) }
            }
    }
}
