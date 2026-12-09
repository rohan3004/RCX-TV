package com.rcx.tv.player

import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi

/**
 * Decides which video constraints the track selector gets. Pure logic (clock injected), unit-tested in
 * QualityPolicyTest.
 *
 * - [Mode.HIGHEST] (setting values "auto", "highest", missing or unknown): no size or bitrate cap, no viewport
 *   limit, and ABR left ON ([Params.forceHighest] false). Playback starts on the top rung (the 12 Mbps
 *   bandwidth seed in RcxPlayerFactory clears it) and AdaptiveTrackSelection steps down only when under ~8 s is
 *   buffered, and back up after 2 s of cushion. Never a track the decoder cannot handle: ExoPlayer filters on
 *   RendererCapabilities first.
 *
 *   Design trade-off. Previously HIGHEST forced the highest bitrate, which disables ABR: a short Wi-Fi dip
 *   that outlasts the buffer is a stall (rebuffer spinner) instead of a brief soft picture. Alternatives
 *   considered: (a) keep forceHighest and drop it from the UI when the buffer falls below 8 s: needs a buffer
 *   poll and a trackSelectionParameters change per transition (a selector reset), and reacts later than ABR;
 *   (b) ABR with a min-bitrate floor at the 2nd-highest rung: the floor makes a dip below that rung a stall
 *   again and needs per-channel bitrates. Chosen: plain ABR tuned fast-up/slow-down, with [onStall] /
 *   [onPlaying] as the backstop (cap one rung per confirmed stall, restore one rung per 45 s of steady play).
 *   Cost: on a dip longer than the buffer the picture can briefly drop one rung before returning, instead of
 *   freezing. DRM note: the factory keeps allowVideoNonSeamlessAdaptiveness(false), so on secure decoders ABR
 *   will not make a non-seamless switch; there the stall backstop (a new max-height cap) does the stepping.
 *
 * - [Mode.HIGH]/[Mode.MEDIUM]/[Mode.LOW]: the user's manual override. Same constraints the player screen used
 *   before (floor and ceiling for 720p/1080p, ceiling only for 480p).
 *
 * Recovery: adaptive downshift is a repair, not a mode. [onStall] steps the cap down one rung of [LADDER_HEIGHTS]
 * (ABR then chooses among the rungs at or below the cap). After [Config.stableAfterMs] of
 * uninterrupted playing [onPlaying] steps back up one rung, until the cap is gone and HIGHEST is restored.
 * A manual override is never lowered below the user's choice by this class: recovery only applies to HIGHEST.
 */
class QualityPolicy(
    private val config: Config = Config(),
    private val clock: () -> Long,
) {
    data class Config(
        /** Uninterrupted playing needed before stepping back up one rung. */
        val stableAfterMs: Long = 45_000,
    )

    enum class Mode { HIGHEST, HIGH, MEDIUM, LOW }

    /** Constraints for the track selector. [Int.MAX_VALUE] means "unbounded". */
    data class Params(
        val minWidth: Int = 0,
        val minHeight: Int = 0,
        val maxWidth: Int = Int.MAX_VALUE,
        val maxHeight: Int = Int.MAX_VALUE,
        /** Disables ABR and pins the top track. Not used by any mode now; kept for callers/tests. */
        val forceHighest: Boolean = false,
    )

    private var step = 0
    private var playingSince = NONE

    /** 0 = full quality; >0 = number of rungs stepped down by recovery. */
    val recoveryStep: Int get() = step

    fun reset() { step = 0; playingSince = NONE }

    /** Buffering stall confirmed (PlaybackRecovery.checkStall returned an action). Returns true if the cap changed. */
    fun onStall(): Boolean {
        playingSince = NONE
        if (step >= LADDER_HEIGHTS.size - 1) return false
        step++
        return true
    }

    /** Call on every playing tick / state change to READY. Returns true if the cap went up a rung. */
    fun onPlaying(): Boolean {
        val now = clock()
        if (playingSince == NONE) { playingSince = now; return false }
        if (step > 0 && now - playingSince >= config.stableAfterMs) {
            step--
            playingSince = now // earn the next rung separately
            return true
        }
        return false
    }

    /** Buffering/idle: the stable-playing timer restarts. */
    fun onNotPlaying() { playingSince = NONE }

    fun paramsFor(mode: Mode): Params = when (mode) {
        Mode.HIGHEST ->
            if (step == 0) Params()
            else Params(maxHeight = LADDER_HEIGHTS[step], maxWidth = widthFor(LADDER_HEIGHTS[step]))
        Mode.HIGH -> Params(1920, 1080, 1920, 1080)
        Mode.MEDIUM -> Params(1280, 720, 1280, 720)
        Mode.LOW -> Params(maxWidth = 854, maxHeight = 480)
    }

    companion object {
        private const val NONE = Long.MIN_VALUE

        /** Cap per recovery step: index 0 = unbounded. */
        val LADDER_HEIGHTS = intArrayOf(Int.MAX_VALUE, 1080, 720, 480, 360)

        fun parse(key: String?): Mode = when (key?.trim()?.lowercase()) {
            "high" -> Mode.HIGH
            "medium" -> Mode.MEDIUM
            "low" -> Mode.LOW
            else -> Mode.HIGHEST // "auto", "highest", null, anything unknown
        }

        private fun widthFor(height: Int): Int = if (height == Int.MAX_VALUE) Int.MAX_VALUE else height * 16 / 9

        /**
         * Writes [p] onto [builder]. Viewport constraints are switched off so a 720p panel still gets the
         * 1080p track (the TV scales it).
         */
        @androidx.annotation.OptIn(UnstableApi::class)
        fun apply(builder: TrackSelectionParameters.Builder, p: Params): TrackSelectionParameters.Builder =
            builder
                .setMinVideoSize(p.minWidth, p.minHeight)
                .setMaxVideoSize(p.maxWidth, p.maxHeight)
                .setForceHighestSupportedBitrate(p.forceHighest)
                .setViewportSizeToPhysicalDisplaySize(false)
    }
}
