package com.rcx.tv.player.audio

import androidx.media3.common.TrackSelectionParameters

/**
 * Pure policy for choosing the best audio rendition. No Android types except the final
 * [applyTo], so it is unit-testable on the JVM.
 *
 * Rules:
 * 1. **Language wins.** A track in the preferred language always beats one that is not, whatever
 *    its quality. Quality only separates tracks of the same language.
 * 2. **Channels.** Within a language, the most channels the sink can use: 6 (5.1) when it can pass
 *    through AC-3 / E-AC-3 or play multichannel PCM, otherwise 2. Tracks above the limit rank after
 *    all tracks within it.
 * 3. **Bitrate.** Higher is better.
 * 4. **Codec order** as the final tie-break: E-AC-3 JOC (Atmos), E-AC-3, AC-3, AAC.
 *
 * [pick] models these rules. On a device, Media3's DefaultTrackSelector does the real selection from
 * the parameters [applyTo] writes: preferred language, max channel count, preferred MIME order.
 * Media3 compares the MIME order before channel count, so a stereo E-AC-3 would beat a 5.1 AC-3 in the
 * same language on a surround sink. That combination does not occur on the live streams we play.
 */
object AudioTrackPolicy {
    const val MIME_EAC3_JOC = "audio/eac3-joc"
    const val MIME_EAC3 = "audio/eac3"
    const val MIME_AC3 = "audio/ac3"
    const val MIME_AAC = "audio/mp4a-latm"

    /** What the current audio route can play. Built from Media3 AudioCapabilities. */
    data class SinkCaps(
        /** Max PCM channels the route accepts (2 for TV speakers, 6 or 8 over HDMI to an AVR). */
        val maxChannels: Int,
        val ac3: Boolean,
        val eac3: Boolean,
        val eac3Joc: Boolean,
    ) {
        val passthrough: Boolean get() = ac3 || eac3 || eac3Joc

        companion object {
            val STEREO = SinkCaps(2, ac3 = false, eac3 = false, eac3Joc = false)
        }
    }

    /** Values written into the track selector. */
    data class Settings(val maxChannels: Int, val mimeOrder: List<String>)

    fun settings(caps: SinkCaps): Settings {
        val channels = when {
            caps.passthrough -> maxOf(6, caps.maxChannels).coerceAtMost(8)
            else -> caps.maxChannels.coerceIn(2, 8)
        }
        val order = if (caps.passthrough || channels >= 6) {
            // Surround-capable route: prefer the richest codec the route can use.
            if (caps.eac3 || caps.eac3Joc || !caps.passthrough) {
                listOf(MIME_EAC3_JOC, MIME_EAC3, MIME_AC3, MIME_AAC)
            } else {
                listOf(MIME_AC3, MIME_AAC, MIME_EAC3_JOC, MIME_EAC3) // AC-3 only: E-AC-3 would be decoded
            }
        } else {
            // Stereo route: AAC needs no downmix and the least CPU.
            listOf(MIME_AAC, MIME_AC3, MIME_EAC3, MIME_EAC3_JOC)
        }
        return Settings(channels, order)
    }

    /** Writes the settings into a track selection builder. Preferred language is left untouched. */
    fun applyTo(builder: TrackSelectionParameters.Builder, settings: Settings) {
        builder.setMaxAudioChannelCount(settings.maxChannels)
        builder.setPreferredAudioMimeTypes(*settings.mimeOrder.toTypedArray())
    }

    data class Candidate(
        val id: String,
        val language: String?,
        val mimeType: String?,
        val channelCount: Int,
        val bitrate: Int,
    )

    /** Best candidate under the rules above, or null if [candidates] is empty. */
    fun pick(candidates: List<Candidate>, preferredLanguage: String?, settings: Settings): Candidate? {
        val want = normalizeLanguage(preferredLanguage)
        return candidates.minWithOrNull(
            compareBy<Candidate> { if (want != null && normalizeLanguage(it.language) == want) 0 else 1 }
                .thenBy { if (it.channelCount <= settings.maxChannels) 0 else 1 }
                .thenBy { if (it.channelCount <= settings.maxChannels) -it.channelCount else it.channelCount }
                .thenBy { -it.bitrate }
                .thenBy { mimeRank(it.mimeType, settings.mimeOrder) },
        )
    }

    private fun mimeRank(mime: String?, order: List<String>): Int {
        val i = order.indexOf(mime)
        return if (i < 0) order.size else i
    }

    private val ISO3_TO_ISO2 = mapOf(
        "eng" to "en", "hin" to "hi", "tam" to "ta", "tel" to "te", "mar" to "mr", "ben" to "bn",
        "guj" to "gu", "kan" to "kn", "mal" to "ml", "pan" to "pa", "urd" to "ur", "ori" to "or",
        "ory" to "or", "asm" to "as", "nep" to "ne", "san" to "sa",
    )

    /** "hin", "hi-IN" and "HI" all become "hi". Null and "und" become null. */
    internal fun normalizeLanguage(lang: String?): String? {
        if (lang.isNullOrBlank()) return null
        val base = lang.trim().lowercase().substringBefore('-').substringBefore('_')
        if (base == "und" || base.isEmpty()) return null
        return ISO3_TO_ISO2[base] ?: base
    }
}
