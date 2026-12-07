package com.rcx.tv.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Type scale (sp, 1080p TV; phone and tablet use [scaled] 0.8). Nothing is below 15 sp on TV.
 * Fonts: [RcxFonts.text] (Latin + Devanagari merged per weight) and [RcxFonts.wide] for numbers.
 *
 * | token    | size / line | weight   | use                              |
 * |----------|-------------|----------|----------------------------------|
 * | display  | 56 / 64     | Bold     | hero title                       |
 * | title1   | 40 / 48     | Bold     | screen title                     |
 * | title2   | 30 / 38     | SemiBold | shelf header                     |
 * | title3   | 24 / 32     | SemiBold | focused card title, dialog title |
 * | headline | 22 / 28     | SemiBold | settings row title, tab          |
 * | body     | 20 / 28     | Regular  | descriptions                     |
 * | callout  | 18 / 24     | Medium   | metadata, unfocused card title   |
 * | caption  | 15 / 20     | Medium   | EPG time, hints                  |
 * | numeric  | 28 / 32     | Bold     | channel numbers, clock (tabular) |
 *
 * Devanagari needs about 10 % more line height; [RcxTypography.forScript] adds it for Hindi.
 */
@Immutable
class RcxTypography(
    val display: TextStyle,
    val title1: TextStyle,
    val title2: TextStyle,
    val title3: TextStyle,
    val headline: TextStyle,
    val body: TextStyle,
    val callout: TextStyle,
    val caption: TextStyle,
    val numeric: TextStyle,
) {
    /** Every size and line height multiplied by [factor] (phone 0.8, never below 12 sp). */
    fun scaled(factor: Float): RcxTypography {
        if (factor == 1f) return this
        fun TextStyle.s() = copy(fontSize = (fontSize.value * factor).coerceAtLeast(12f).sp, lineHeight = (lineHeight.value * factor).coerceAtLeast(16f).sp)
        return RcxTypography(display.s(), title1.s(), title2.s(), title3.s(), headline.s(), body.s(), callout.s(), caption.s(), numeric.s())
    }

    /** Taller lines for Devanagari (Hindi), whose marks above and below the line otherwise touch. */
    fun forScript(devanagari: Boolean): RcxTypography {
        if (!devanagari) return this
        fun TextStyle.h() = copy(lineHeight = (lineHeight.value * 1.1f).sp)
        return RcxTypography(display.h(), title1.h(), title2.h(), title3.h(), headline.h(), body.h(), callout.h(), caption.h(), numeric.h())
    }

    companion object {
        private fun t(size: Int, line: Int, w: FontWeight, ls: Float = 0f) = TextStyle(
            fontFamily = RcxFonts.text, fontWeight = w, fontSize = size.sp, lineHeight = line.sp, letterSpacing = ls.sp,
        )
        val Tv = RcxTypography(
            display = t(56, 64, FontWeight.Bold, -0.3f),
            title1 = t(40, 48, FontWeight.Bold, -0.3f),
            title2 = t(30, 38, FontWeight.SemiBold),
            title3 = t(24, 32, FontWeight.SemiBold),
            headline = t(22, 28, FontWeight.SemiBold),
            body = t(20, 28, FontWeight.Normal),
            callout = t(18, 24, FontWeight.Medium),
            caption = t(15, 20, FontWeight.Medium, 0.2f),
            numeric = TextStyle(
                fontFamily = RcxFonts.wide, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 32.sp,
                fontFeatureSettings = "tnum",
            ),
        )
    }
}
