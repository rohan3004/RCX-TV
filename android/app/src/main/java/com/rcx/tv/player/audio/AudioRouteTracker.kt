package com.rcx.tv.player.audio

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioCapabilitiesReceiver
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector

/**
 * Keeps [AudioTrackPolicy] in step with the audio route. It reads Media3 [AudioCapabilities] (which
 * already include the Fire OS / Android ENCODED surround settings and the HDMI sink's EDID), pushes
 * the max channel count and MIME order into the track selector, and listens for HDMI hot-plug and
 * surround-setting changes through [AudioCapabilitiesReceiver] so a TV to AVR switch re-selects the
 * audio track without a restart. The receiver is unregistered when the player is released.
 *
 * [caps] is also read by [DownmixAudioProcessor] to decide whether decoded 5.1 must be folded to stereo.
 */
@UnstableApi
class AudioRouteTracker(
    context: Context,
    private val audioAttributes: AudioAttributes = DEFAULT_ATTRIBUTES,
) : AudioCapabilitiesReceiver.Listener {

    private val appContext = context.applicationContext
    private var selector: DefaultTrackSelector? = null
    private var receiver: AudioCapabilitiesReceiver? = null

    @Volatile
    var caps: AudioTrackPolicy.SinkCaps = probe(AudioCapabilities.getCapabilities(appContext, audioAttributes, null))
        private set

    /** Max PCM channels of the current route; used by the downmix processor. */
    fun maxPcmChannels(): Int = caps.maxChannels

    /** Call once after the player exists. Applies the policy now and on every route change. */
    fun bind(selector: DefaultTrackSelector, player: ExoPlayer) {
        this.selector = selector
        applyPolicy()
        val r = AudioCapabilitiesReceiver(appContext, this, audioAttributes, null)
        receiver = r
        r.register()
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onPlayerReleased(eventTime: AnalyticsListener.EventTime) {
                r.unregister()
                receiver = null
                this@AudioRouteTracker.selector = null
            }
        })
    }

    override fun onAudioCapabilitiesChanged(audioCapabilities: AudioCapabilities) {
        val next = probe(audioCapabilities)
        if (next == caps) return
        caps = next
        applyPolicy()
    }

    private fun applyPolicy() {
        val s = selector ?: return
        val builder = s.buildUponParameters()
        AudioTrackPolicy.applyTo(builder, AudioTrackPolicy.settings(caps))
        s.setParameters(builder)
    }

    companion object {
        val DEFAULT_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        fun probe(c: AudioCapabilities): AudioTrackPolicy.SinkCaps = AudioTrackPolicy.SinkCaps(
            maxChannels = c.maxChannelCount,
            ac3 = c.supportsEncoding(C.ENCODING_AC3),
            eac3 = c.supportsEncoding(C.ENCODING_E_AC3),
            eac3Joc = c.supportsEncoding(C.ENCODING_E_AC3_JOC),
        )
    }
}
