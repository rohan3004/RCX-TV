package com.rcx.tv.player

import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi

/**
 * Decides which video constraints the track selector gets. Pure logic (clock injected), unit-tested in
 * QualityPolicyTest.
 *
 * - [Mode.HIGHEST] (setting values "auto", "highest", missing or unknown): always select the best video
 *   rendition the device can decode. No size or bitrate cap, no viewport limit, and
 *   [Params.forceHighest] true (setForceHighestSupportedBitrate). The factory also sets
 *   exceedRendererCapabilitiesIfNecessary=false, so only tracks the decoder reports as supported are used.
 *   forceHighest makes the selection non-adaptive: the track selector picks one track, ranked (Media3 1.8
 *   source, VideoTrackInfo.compareQualityPreferences) by pixel count and then bitrate, among tracks within
 *   the max constraints and renderer capabilities. So the pick is the highest-resolution, highest-bitrate
 *   decodable rendition, and it does not move with bandwidth.
 *
 *   Audio. The same flag also applies to audio, but in Media3's AudioTrackInfo ordering the bitrate is
 *   compared last: preferred language, default/role flags, within max constraints (channel count from
 *   AudioTrackPolicy), preferred MIME order, decoder, object-based audio, channel count, sample rate, and only
 *   then bitrate (and only between tracks with the same language). The flag only removes audio adaptation.
 *   So it picks the highest-bitrate track within the preferred language and the AudioTrackPolicy channel/codec
 *   choice; it cannot override them. No audio-specific workaround is needed.
 *
 *   Design trade-off. With ABR off, a Wi-Fi dip that outlasts the buffer is a stall (spinner) instead of a
 *   brief soft picture. The mitigations are the deeper buffer in LoadTuning and the recovery below. The
 *   owner chose maximum quality over adaptivity. DRM note: the factory keeps
 *   allowVideoNonSeamlessAdaptiveness(false); with a fixed selection no adaptive switch happens anyway, and a
 *   recovery cap change is a plain re-selection.
 *
 * - [Mode.HIGH]/[Mode.MEDIUM]/[Mode.LOW]: the user's manual override. Same constraints the player screen used
 *   before (floor and ceiling for 720p/1080p, ceiling only for 480p).
 *
 * Recovery: stepping down is a repair, not a mode. [onStall] steps the max-height cap down one rung of
 * [LADDER_HEIGHTS]; forceHighest stays on, so the highest rendition at or below the cap is chosen. After [Config.stableAfterMs] of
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
        /** Disables ABR and picks the best track within the other constraints. True for [Mode.HIGHEST]. */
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
            if (step == 0) Params(forceHighest = true)
            else Params(
                maxHeight = LADDER_HEIGHTS[step],
                maxWidth = widthFor(LADDER_HEIGHTS[step]),
                forceHighest = true,
            )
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

        /** Badge text for a video height in pixels: SD (<720), HD (<1080), Full HD (<2160), 4K (>=2160). */
        fun label(heightPx: Int): String = when {
            heightPx < 720 -> "SD"
            heightPx < 1080 -> "HD"
            heightPx < 2160 -> "Full HD"
            else -> "4K"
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
