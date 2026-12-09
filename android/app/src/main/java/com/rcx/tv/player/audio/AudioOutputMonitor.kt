package com.rcx.tv.player.audio

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the audio sink is currently playing. */
data class AudioOutputInfo(
    /** True when encoded audio (AC-3, E-AC-3, ...) is sent to the HDMI sink untouched. */
    val passthrough: Boolean = false,
    val encoding: Int = C.ENCODING_INVALID,
    val sampleRate: Int = 0,
    val channels: Int = 0,
) {
    /**
     * Voice Boost, Even Loudness and any other sample processing need PCM. With passthrough the
     * receiver decodes the audio, so these must be shown as unavailable.
     */
    val effectsAvailable: Boolean get() = !passthrough

    companion object {
        fun fromTrack(encoding: Int, sampleRate: Int, channelMask: Int): AudioOutputInfo =
            AudioOutputInfo(
                passthrough = encoding != C.ENCODING_INVALID && !isLinearPcm(encoding),
                encoding = encoding,
                sampleRate = sampleRate,
                channels = Integer.bitCount(channelMask),
            )

        fun isLinearPcm(encoding: Int): Boolean = encoding == C.ENCODING_PCM_16BIT ||
            encoding == C.ENCODING_PCM_8BIT || encoding == C.ENCODING_PCM_16BIT_BIG_ENDIAN ||
            encoding == C.ENCODING_PCM_24BIT || encoding == C.ENCODING_PCM_32BIT ||
            encoding == C.ENCODING_PCM_FLOAT
    }
}

/**
 * Add with `player.addAnalyticsListener(monitor)` (RcxPlayerFactory does it when given one).
 * [info] updates whenever an AudioTrack is created, so it follows a zap from AAC to a Dolby channel.
 */
@UnstableApi
class AudioOutputMonitor : AnalyticsListener {
    private val _info = MutableStateFlow(AudioOutputInfo())
    val info: StateFlow<AudioOutputInfo> = _info

    override fun onAudioTrackInitialized(
        eventTime: AnalyticsListener.EventTime,
        audioTrackConfig: AudioSink.AudioTrackConfig,
    ) {
        _info.value = AudioOutputInfo.fromTrack(
            audioTrackConfig.encoding, audioTrackConfig.sampleRate, audioTrackConfig.channelConfig,
        )
    }

    override fun onPlayerReleased(eventTime: AnalyticsListener.EventTime) {
        _info.value = AudioOutputInfo()
    }
}
