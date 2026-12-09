package com.rcx.tv.player.audio

import com.rcx.tv.player.audio.AudioTrackPolicy.Candidate
import com.rcx.tv.player.audio.AudioTrackPolicy.SinkCaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioTrackPolicyTest {
    private val surround = SinkCaps(6, ac3 = true, eac3 = true, eac3Joc = true)
    private val ac3Only = SinkCaps(6, ac3 = true, eac3 = false, eac3Joc = false)
    private val pcm51 = SinkCaps(6, false, false, false)
    private val stereo = SinkCaps.STEREO

    private fun c(id: String, lang: String?, mime: String, ch: Int, br: Int) = Candidate(id, lang, mime, ch, br)

    @Test fun maxChannels_followsSink() {
        assertEquals(6, AudioTrackPolicy.settings(surround).maxChannels)
        assertEquals(6, AudioTrackPolicy.settings(ac3Only).maxChannels)
        assertEquals(6, AudioTrackPolicy.settings(pcm51).maxChannels)
        assertEquals(2, AudioTrackPolicy.settings(stereo).maxChannels)
        assertEquals(8, AudioTrackPolicy.settings(SinkCaps(8, true, true, true)).maxChannels)
        assertEquals(2, AudioTrackPolicy.settings(SinkCaps(1, false, false, false)).maxChannels)
    }

    @Test fun mimeOrder_surround() {
        assertEquals(
            listOf("audio/eac3-joc", "audio/eac3", "audio/ac3", "audio/mp4a-latm"),
            AudioTrackPolicy.settings(surround).mimeOrder,
        )
        assertEquals(
            listOf("audio/eac3-joc", "audio/eac3", "audio/ac3", "audio/mp4a-latm"),
            AudioTrackPolicy.settings(pcm51).mimeOrder,
        )
        assertEquals("audio/ac3", AudioTrackPolicy.settings(ac3Only).mimeOrder.first())
    }

    @Test fun mimeOrder_stereoPrefersAac() {
        assertEquals("audio/mp4a-latm", AudioTrackPolicy.settings(stereo).mimeOrder.first())
    }

    @Test fun pick_prefersMoreChannelsWithinSink() {
        val list = listOf(
            c("st", "hi", AudioTrackPolicy.MIME_AAC, 2, 128_000),
            c("51", "hi", AudioTrackPolicy.MIME_AC3, 6, 384_000),
        )
        assertEquals("51", AudioTrackPolicy.pick(list, "hi", AudioTrackPolicy.settings(surround))?.id)
        assertEquals("st", AudioTrackPolicy.pick(list, "hi", AudioTrackPolicy.settings(stereo))?.id)
    }

    @Test fun pick_languageBeatsQuality() {
        val list = listOf(
            c("en51", "en", AudioTrackPolicy.MIME_EAC3, 6, 640_000),
            c("hi2", "hi", AudioTrackPolicy.MIME_AAC, 2, 64_000),
        )
        assertEquals("hi2", AudioTrackPolicy.pick(list, "hi", AudioTrackPolicy.settings(surround))?.id)
    }

    @Test fun pick_qualityWithinSameLanguage_bitrateThenCodec() {
        val list = listOf(
            c("lo", "hi", AudioTrackPolicy.MIME_AAC, 2, 64_000),
            c("hi", "hi", AudioTrackPolicy.MIME_AAC, 2, 192_000),
        )
        assertEquals("hi", AudioTrackPolicy.pick(list, "hi", AudioTrackPolicy.settings(stereo))?.id)
        val tie = listOf(
            c("aac", "hi", AudioTrackPolicy.MIME_AAC, 6, 256_000),
            c("ac3", "hi", AudioTrackPolicy.MIME_AC3, 6, 256_000),
        )
        assertEquals("ac3", AudioTrackPolicy.pick(tie, "hi", AudioTrackPolicy.settings(surround))?.id)
    }

    @Test fun pick_overLimitRanksAfterWithinLimit() {
        val list = listOf(
            c("71", "hi", AudioTrackPolicy.MIME_EAC3, 8, 768_000),
            c("st", "hi", AudioTrackPolicy.MIME_AAC, 2, 128_000),
        )
        assertEquals("st", AudioTrackPolicy.pick(list, "hi", AudioTrackPolicy.settings(stereo))?.id)
    }

    @Test fun pick_languageCodesNormalised() {
        val list = listOf(
            c("a", "eng", AudioTrackPolicy.MIME_AAC, 2, 128_000),
            c("b", "hin", AudioTrackPolicy.MIME_AAC, 2, 64_000),
        )
        assertEquals("b", AudioTrackPolicy.pick(list, "hi-IN", AudioTrackPolicy.settings(stereo))?.id)
    }

    @Test fun pick_empty_isNull() {
        assertNull(AudioTrackPolicy.pick(emptyList(), "hi", AudioTrackPolicy.settings(stereo)))
    }
}
