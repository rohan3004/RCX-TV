package com.rcx.tv.player.video

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class StatsSnapshot(
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val frameRate: Float = 0f,
    val videoBitrate: Int = 0,
    val videoCodec: String = "",
    val decoderName: String = "",
    val softwareDecoder: Boolean = false,
    val rendered: Int = 0,
    val dropped: Int = 0,
    val skipped: Int = 0,
    val droppedTotal: Int = 0,
    val bandwidthBps: Long = 0,
    val displayMode: String = "",
    val audioCodec: String = "",
    val audioChannels: Int = 0,
    val audioSampleRate: Int = 0,
    val audioBitrate: Int = 0,
)

/**
 * Collects playback statistics via AnalyticsListener and publishes a [StatsSnapshot] at most once a
 * second while [start]ed. Also runs a [DroppedFrameWatch]: when dropped frames stay above 2% for 10 s
 * at the top rung, [onDroppedFrameStall] is called (wire it to QualityPolicy.onStall).
 * Main-thread only (same thread as the player).
 */
@UnstableApi
class PlaybackStats(
    private val player: ExoPlayer,
    private val displayMode: () -> String = { "" },
    private val atTopRung: () -> Boolean = { true },
    private val onDroppedFrameStall: (() -> Unit)? = null,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
) : AnalyticsListener {

    private val _stats = MutableStateFlow(StatsSnapshot())
    val stats: StateFlow<StatsSnapshot> = _stats

    private val handler = Handler(Looper.getMainLooper())
    private val watch = DroppedFrameWatch(nowMs = nowMs)
    private var counters: DecoderCounters? = null
    private var decoderName = ""
    private var bandwidth = 0L
    private var droppedTotal = 0
    private var lastDropped = 0
    private var lastRendered = 0
    private var started = false

    private val tick = object : Runnable {
        override fun run() {
            if (!started) return
            publish()
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    fun start() {
        if (started) return
        started = true
        player.addAnalyticsListener(this)
        handler.post(tick)
    }

    fun stop() {
        if (!started) return
        started = false
        handler.removeCallbacks(tick)
        player.removeAnalyticsListener(this)
    }

    private fun publish() {
        val c = counters
        c?.ensureUpdated()
        val rendered = c?.renderedOutputBufferCount ?: 0
        val dropped = c?.droppedBufferCount ?: 0
        val skipped = c?.skippedOutputBufferCount ?: 0
        // Counters restart with each decoder instance; a drop in value means a new decoder.
        val dDropped = if (dropped >= lastDropped) dropped - lastDropped else dropped
        val dRendered = if (rendered >= lastRendered) rendered - lastRendered else rendered
        lastDropped = dropped
        lastRendered = rendered

        val v: Format? = player.videoFormat
        val a: Format? = player.audioFormat
        _stats.value = StatsSnapshot(
            videoWidth = v?.width?.coerceAtLeast(0) ?: 0,
            videoHeight = v?.height?.coerceAtLeast(0) ?: 0,
            frameRate = v?.frameRate?.takeIf { it > 0f } ?: 0f,
            videoBitrate = v?.let { if (it.bitrate > 0) it.bitrate else it.averageBitrate.coerceAtLeast(0) } ?: 0,
            videoCodec = v?.codecs ?: v?.sampleMimeType.orEmpty(),
            decoderName = decoderName,
            softwareDecoder = isSoftwareDecoder(decoderName),
            rendered = rendered,
            dropped = dropped,
            skipped = skipped,
            droppedTotal = droppedTotal,
            bandwidthBps = bandwidth,
            displayMode = displayMode(),
            audioCodec = a?.codecs ?: a?.sampleMimeType.orEmpty(),
            audioChannels = a?.channelCount?.coerceAtLeast(0) ?: 0,
            audioSampleRate = a?.sampleRate?.coerceAtLeast(0) ?: 0,
            audioBitrate = a?.let { if (it.bitrate > 0) it.bitrate else it.averageBitrate.coerceAtLeast(0) } ?: 0,
        )
        if (watch.onSample(dDropped, dRendered, atTopRung())) onDroppedFrameStall?.invoke()
    }

    // ---- AnalyticsListener ----

    override fun onVideoEnabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) {
        counters = decoderCounters
        lastDropped = 0
        lastRendered = 0
    }

    override fun onVideoDisabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) {
        counters = null
        lastDropped = 0
        lastRendered = 0
        watch.reset()
    }

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        this.decoderName = decoderName
    }

    override fun onVideoInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) = Unit

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        droppedTotal += droppedFrames
    }

    override fun onBandwidthEstimate(
        eventTime: AnalyticsListener.EventTime,
        totalLoadTimeMs: Int,
        totalBytesLoaded: Long,
        bitrateEstimate: Long,
    ) {
        bandwidth = bitrateEstimate
    }

    override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: VideoSize) = Unit

    companion object {
        const val INTERVAL_MS = 1_000L

        /** Name-based check: Google's reference codecs and ffmpeg are software; vendor codecs are hardware. */
        fun isSoftwareDecoder(name: String): Boolean {
            val n = name.lowercase()
            return n.startsWith("omx.google.") || n.startsWith("c2.android.") ||
                n.contains("ffmpeg") || n.contains(".sw.") || n.endsWith(".sw")
        }
    }
}
