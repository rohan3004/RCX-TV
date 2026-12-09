package com.rcx.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fixtures mirror geturl's `bitrates` objects as name -> value maps (org.json is stubbed in local
 * unit tests, so the maps stand in for the parsed JSON object).
 */
class JioVariantPickerTest {

    private val plain = "https://cdn.example/ch/index.m3u8?__hdnea__=a"
    private val full = mapOf(
        "auto" to "https://cdn.example/ch/auto.m3u8?__hdnea__=a",
        "high" to "https://cdn.example/ch/high.m3u8?__hdnea__=a",
        "medium" to "https://cdn.example/ch/medium.m3u8?__hdnea__=a",
        "low" to "https://cdn.example/ch/low.m3u8?__hdnea__=a",
    )

    private fun v(fields: Map<String, String>?, p: String? = plain) =
        JioVariantPicker.variants(p) { fields?.get(it) }

    private fun labels(q: String?, fields: Map<String, String>?, p: String? = plain) =
        JioVariantPicker.candidates(v(fields, p), q).map { it.label }

    @Test
    fun autoAndHighestPreferHighThenAutoThenPlain() {
        assertEquals(listOf("high", "auto", "plain"), labels("auto", full))
        assertEquals(listOf("high", "auto", "plain"), labels("highest", full))
        assertEquals(listOf("high", "auto", "plain"), labels(null, full))
        assertEquals(listOf("high", "auto", "plain"), labels("garbage", full))
        assertEquals("high", JioVariantPicker.pick(v(full), "auto")?.label)
    }

    @Test
    fun highUsesHighThenFallsBack() {
        assertEquals("high", JioVariantPicker.pick(v(full), "high")?.label)
        assertEquals("auto", JioVariantPicker.pick(v(full - "high"), "high")?.label)
        assertEquals("plain", JioVariantPicker.pick(v(mapOf("medium" to full.getValue("medium"))), "high")?.label)
    }

    @Test
    fun mediumAndLowFallBackUpward() {
        assertEquals(listOf("medium", "high", "auto", "plain"), labels("medium", full))
        assertEquals(listOf("low", "medium", "high", "auto", "plain"), labels("low", full))
        assertEquals("high", JioVariantPicker.pick(v(full - "medium" - "low"), "low")?.label)
        assertEquals("medium", JioVariantPicker.pick(v(full - "low"), "low")?.label)
        assertEquals("auto", JioVariantPicker.pick(v(mapOf("auto" to full.getValue("auto"))), "medium")?.label)
    }

    @Test
    fun qualityNamesAreCaseAndSpaceInsensitive() {
        assertEquals("high", JioVariantPicker.normalizeQuality(" HIGH "))
        assertEquals("medium", JioVariantPicker.normalizeQuality("Medium"))
        assertEquals("auto", JioVariantPicker.normalizeQuality("Highest"))
        assertEquals("auto", JioVariantPicker.normalizeQuality(null))
    }

    @Test
    fun absentOrPartialBitratesGivePlain() {
        assertEquals(listOf("plain"), labels("auto", null))
        assertEquals(listOf("plain"), labels("high", emptyMap()))
        assertEquals(listOf("auto", "plain"), labels("auto", mapOf("auto" to full.getValue("auto"))))
    }

    @Test
    fun emptyBlankAndNonHttpValuesAreIgnored() {
        val f = mapOf("high" to "", "auto" to "   ", "medium" to "null", "low" to "ftp://x/y")
        assertEquals(listOf("plain"), labels("low", f))
        assertEquals("plain", JioVariantPicker.pick(v(f), "auto")?.label)
    }

    @Test
    fun valueEqualToPlainIsNotListedTwice() {
        val c = JioVariantPicker.candidates(v(mapOf("high" to plain)), "auto")
        assertEquals(listOf("high"), c.map { it.label })
        assertEquals(plain, c.single().url)
    }

    @Test
    fun skippedVariantsFallThroughToPlain() {
        val bad = { c: JioVariantPicker.Candidate -> c.label == "high" }
        assertEquals("auto", JioVariantPicker.pick(v(full), "auto", bad)?.label)
        val all = { _: JioVariantPicker.Candidate -> true }
        val picked = JioVariantPicker.pick(v(full), "auto", all)
        assertEquals("plain", picked?.label)
        assertEquals(plain, picked?.url)
    }

    @Test
    fun nothingUsableGivesNull() {
        assertNull(JioVariantPicker.pick(v(null, ""), "auto"))
        assertNull(JioVariantPicker.pick(v(null, null), "high"))
        assertTrue(JioVariantPicker.candidates(v(null, null), "low").isEmpty())
    }

    @Test
    fun dashVariantsPickTheSameWay() {
        val mpd = mapOf(
            "high" to "https://cdn.example/ch/high.mpd?__hdnea__=a",
            "auto" to "https://cdn.example/ch/auto.mpd?__hdnea__=a",
        )
        val p = JioVariantPicker.pick(v(mpd, "https://cdn.example/ch/index.mpd?__hdnea__=a"), "auto")
        assertEquals("high", p?.label)
        assertEquals(mpd.getValue("high"), p?.url)
    }
}
