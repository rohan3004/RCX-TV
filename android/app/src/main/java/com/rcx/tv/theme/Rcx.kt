package com.rcx.tv.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.rcx.tv.R

/**
 * Colour tokens. Field names are the v2 short names (bg, s1, s2 ...) kept so existing screens compile; the
 * tvOS-style design system adds [scrimTop]/[scrimBottom], [live], [success] and [focusHighlight].
 * Mapping to the design doc: s1 = bgElevated, s2 = bgElevated2, tx/t2/t3 = textPrimary/Secondary/Tertiary,
 * acc = accent, inv = the solid fill a focused button/row takes (tvOS "white pill").
 */
@Immutable
data class RcxColors(
    val isDark: Boolean,
    val bg: Color,
    val s1: Color,
    val s2: Color,
    val line: Color,
    val tx: Color,
    val t2: Color,
    val t3: Color,
    val inv: Color,
    val invTx: Color,
    val acc: Color,
    val accTx: Color,
    val plate: Color,
    val error: Color,
    /** Specular highlight painted over a focused card (white 14 % on dark). */
    val focusHighlight: Color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f),
    val live: Color = if (isDark) Color(0xFFFF453A) else Color(0xFFD70015),
    val success: Color = if (isDark) Color(0xFF32D74B) else Color(0xFF248A3D),
    /** Gradient scrim colour over hero art and under the tab bar (black on dark, bg on light). */
    val scrim: Color = if (isDark) Color.Black else bg,
)

val RcxDark = RcxColors(
    isDark = true,
    bg = Color(0xFF0F1115), s1 = Color(0xFF161A21), s2 = Color(0xFF1F242D), line = Color(0xFF2B313C),
    tx = Color(0xFFEEF0F4), t2 = Color(0xFFA9B0BD), t3 = Color(0xFF8A92A1),
    inv = Color(0xFFEEF0F4), invTx = Color(0xFF0F1115),
    acc = Color(0xFF5B93FF), accTx = Color(0xFF0B0D12), plate = Color(0xFF1C2028), error = Color(0xFFF2726B),
)

val RcxLight = RcxColors(
    isDark = false,
    bg = Color(0xFFF1F3F7), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFE4E8EE), line = Color(0xFFD5DAE2),
    tx = Color(0xFF12151B), t2 = Color(0xFF4A5260), t3 = Color(0xFF5C6472),
    inv = Color(0xFF12151B), invTx = Color(0xFFFFFFFF),
    acc = Color(0xFF2563EB), accTx = Color(0xFFFFFFFF), plate = Color(0xFF1C2028), error = Color(0xFFC4332B),
)

/** Accent choices: (key, label string resource, dark-theme colour, light-theme colour). Light values are deeper for contrast. */
val ACCENTS = listOf(
    Triple("blue", R.string.accent_blue, Color(0xFF5B93FF) to Color(0xFF2563EB)), // default
    Triple("teal", R.string.accent_teal, Color(0xFF36C5BD) to Color(0xFF0F766E)),
    Triple("purple", R.string.accent_purple, Color(0xFFA98BFF) to Color(0xFF7C3AED)),
    Triple("green", R.string.accent_green, Color(0xFF4CC38A) to Color(0xFF15803D)),
    Triple("amber", R.string.accent_amber, Color(0xFFF2A93B) to Color(0xFFE28E0B)),
    Triple("rose", R.string.accent_rose, Color(0xFFFF7A8A) to Color(0xFFE11D48)),
)

/** Key of the default accent (first entry of [ACCENTS]). */
const val DEFAULT_ACCENT_KEY = "blue"

/** [base] with the chosen accent; text on the accent is dark or white, whichever reads better. */
fun RcxColors.withAccent(key: String?): RcxColors {
    val a = ACCENTS.firstOrNull { it.first == key } ?: return this
    val acc = if (isDark) a.third.first else a.third.second
    val lum = 0.2126f * acc.red + 0.7152f * acc.green + 0.0722f * acc.blue
    return copy(acc = acc, accTx = if (lum > 0.45f) Color(0xFF0B0D12) else Color(0xFFFFFFFF))
}

/**
 * Inter (Latin) merged with Anek Devanagari (Hindi letters) in one file per weight (third_party/fonts/build_inter.py).
 * Compose picks a font per weight, not per character, so both scripts must share a file for Hindi to use the same
 * family; any other script falls back to the system font. `wide` is Inter Display Bold (Latin) for numbers; pair it
 * with the "tnum" feature.
 */
object RcxFonts {
    val text = FontFamily(
        Font(R.font.rcx_text_regular, FontWeight.Normal),
        Font(R.font.rcx_text_medium, FontWeight.Medium),
        Font(R.font.rcx_text_semibold, FontWeight.SemiBold),
        Font(R.font.rcx_text_bold, FontWeight.Bold),
    )
    val wide = FontFamily(Font(R.font.rcx_num_bold, FontWeight.Bold))
}

val LocalRcxColors = staticCompositionLocalOf { RcxDark }
val LocalRcxType = staticCompositionLocalOf { RcxTypography.Tv }
val LocalAccentKey = staticCompositionLocalOf<String?> { null }

object Rcx {
    val colors: RcxColors @Composable @ReadOnlyComposable get() = LocalRcxColors.current
    val type: RcxTypography @Composable @ReadOnlyComposable get() = LocalRcxType.current
}

/** The player is always dark, whatever the app theme. */
@Composable
fun RcxDarkOnly(content: @Composable () -> Unit) {
    val accent = LocalAccentKey.current
    CompositionLocalProvider(LocalRcxColors provides RcxDark.withAccent(accent), content = content)
}
