package com.rcx.tv.data

/**
 * Chooses which of Jio's playback-response URLs to play. geturl returns, per format, a plain URL
 * (HLS: root `result`, DASH: `mpd.result`) and a `bitrates` map with `auto`, `high`, `medium`, `low`
 * variants (HLS: root `bitrates`, DASH: `mpd.bitrates`). Any of them may be missing or empty.
 * Pure (no Android, no JSON types) so it is unit-tested; [JioApiClient] feeds it the raw strings.
 */
internal object JioVariantPicker {

    const val PLAIN = "plain"

    /** One format's URLs. Blank or non-http values count as absent. */
    data class Variants(
        val plain: String = "",
        val auto: String = "",
        val high: String = "",
        val medium: String = "",
        val low: String = "",
    )

    /** A URL to try and the name of the response field it came from (`high`, `auto`, ..., [PLAIN]). */
    data class Candidate(val label: String, val url: String) {
        val isVariant get() = label != PLAIN
    }

    /**
     * Builds [Variants] from a field reader, e.g. `{ bitrates.optString(it, "") }`. [field] gets the
     * bitrate names `auto`/`high`/`medium`/`low` and may return null (absent, JSON null).
     */
    fun variants(plain: String?, field: (String) -> String?): Variants = Variants(
        plain = plain.orEmpty().trim(),
        auto = field("auto").orEmpty().trim(),
        high = field("high").orEmpty().trim(),
        medium = field("medium").orEmpty().trim(),
        low = field("low").orEmpty().trim(),
    )

    /** Maps the stored setting to `auto`/`high`/`medium`/`low`. `highest`, null and unknown mean `auto`. */
    fun normalizeQuality(setting: String?): String = when (setting?.trim()?.lowercase()) {
        "high" -> "high"
        "medium" -> "medium"
        "low" -> "low"
        else -> "auto"
    }

    /**
     * URLs to try, best first, without duplicates and ending with the plain URL (when present).
     * auto (and the highest default) and high: high, auto. medium: medium, then upward (high, auto).
     * low: low, then medium, high, auto.
     */
    fun candidates(v: Variants, quality: String?): List<Candidate> {
        val order = when (normalizeQuality(quality)) {
            "medium" -> listOf("medium", "high", "auto")
            "low" -> listOf("low", "medium", "high", "auto")
            else -> listOf("high", "auto")
        }
        val out = ArrayList<Candidate>(order.size + 1)
        val seen = HashSet<String>()
        for (label in order) {
            val url = when (label) {
                "high" -> v.high
                "medium" -> v.medium
                "low" -> v.low
                else -> v.auto
            }
            if (isUrl(url) && seen.add(url)) out += Candidate(label, url)
        }
        if (isUrl(v.plain) && seen.add(v.plain)) out += Candidate(PLAIN, v.plain)
        return out
    }

    /**
     * The first candidate that is not [skip]ped (a variant known bad for this channel), else the
     * plain URL, else null. [skip] is asked only about variants, never about the plain URL.
     */
    fun pick(v: Variants, quality: String?, skip: (Candidate) -> Boolean = { false }): Candidate? =
        candidates(v, quality).firstOrNull { !it.isVariant || !skip(it) }

    private fun isUrl(s: String) = s.startsWith("http://") || s.startsWith("https://")
}
