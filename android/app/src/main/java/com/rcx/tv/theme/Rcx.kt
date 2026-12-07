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
 * tvOS-style design system adds [glass], [scrimTop]/[scrimBottom], [live], [success] and [focusHighlight].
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
    /** Translucent panel fill (settings sidebar, tab bar pill, bottom sheets). No blur, see [RcxMotion]/glass notes. */
    val glass: Color = s1.copy(alpha = 0.72f),
    /** Specular highlight painted over a focused card (white 14 % on dark). */
    val focusHighlight: Color = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f),
    val live: Color = if (isDark) Color(0xFFFF453A) else Color(0xFFD70015),
    val success: Color = if (isDark) Color(0xFF32D74B) else Color(0xFF248A3D),
    /** Gradient scrim colour over hero art and under the tab bar (black on dark, bg on light). */
    val scrim: Color = if (isDark) Color.Black else bg,
)

/**
 * Dark theme on the owner's palette: Ink Black #000814 (window), Prussian Blue #001D3D (cards, panels),
 * Regal Navy #003566 (pressed/selected), School Bus Yellow #FFC300 (accent) and Gold #FFD60A (the focused fill).
 * Text is a cool off-white; secondary text #A9B8CC is 9.6:1 on #001D3D, tertiary #7F93AD is 5.3:1.
 */
val RcxDark = RcxColors(
    isDark = true,
    bg = Color(0xFF000814), s1 = Color(0xFF001D3D), s2 = Color(0xFF003566), line = Color(0xFF12406E),
    tx = Color(0xFFF4F6FA), t2 = Color(0xFFA9B8CC), t3 = Color(0xFF7F93AD),
    inv = Color(0xFFFFD60A), invTx = Color(0xFF000814),
    acc = Color(0xFFFFC300), accTx = Color(0xFF000814), plate = Color(0xFF00142B), error = Color(0xFFFF6961),
    scrim = Color(0xFF000814),
)

val RcxLight = RcxColors(
    isDark = false,
    bg = Color(0xFFF5F5F7), s1 = Color(0xFFFFFFFF), s2 = Color(0xFFE8E8ED), line = Color(0xFFD2D2D7),
    tx = Color(0xFF1D1D1F), t2 = Color(0xFF55555A), t3 = Color(0xFF6E6E73),
    inv = Color(0xFF1D1D1F), invTx = Color(0xFFFFFFFF),
    acc = Color(0xFF0A6FE0), accTx = Color(0xFFFFFFFF), plate = Color(0xFF1B1B1F), error = Color(0xFFC4332B),
)

/** Accent choices: (key, label string resource, dark-theme colour, light-theme colour). Light values are deeper for contrast. */
val ACCENTS = listOf(
    Triple("amber", R.string.accent_amber, Color(0xFFFFC300) to Color(0xFFB07F00)),
    Triple("purple", R.string.accent_purple, Color(0xFFB48CFF) to Color(0xFF7C3AED)),
    Triple("blue", R.string.accent_blue, Color(0xFF6CA8FF) to Color(0xFF2563EB)),
    Triple("green", R.string.accent_green, Color(0xFF5FCB86) to Color(0xFF15803D)),
    Triple("rose", R.string.accent_rose, Color(0xFFFF7A90) to Color(0xFFE11D48)),
    Triple("teal", R.string.accent_teal, Color(0xFF3CC8C0) to Color(0xFF0F766E)),
)

/** [base] with the chosen accent; text on the accent is dark or white, whichever reads better. */
fun RcxColors.withAccent(key: String?): RcxColors {
    val a = ACCENTS.firstOrNull { it.first == key } ?: return this
    val acc = if (isDark) a.third.first else a.third.second
    val lum = 0.2126f * acc.red + 0.7152f * acc.green + 0.0722f * acc.blue
    return copy(acc = acc, accTx = if (lum > 0.45f) Color(0xFF141414) else Color(0xFFFFFFFF))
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

enum class FormFactor { Tv, Phone, Tablet }

val LocalRcxColors = staticCompositionLocalOf { RcxDark }
val LocalFormFactor = staticCompositionLocalOf { FormFactor.Tv }
val LocalRcxType = staticCompositionLocalOf { RcxTypography.Tv }
val LocalAccentKey = staticCompositionLocalOf<String?> { null }

object Rcx {
    val colors: RcxColors @Composable @ReadOnlyComposable get() = LocalRcxColors.current
    val type: RcxTypography @Composable @ReadOnlyComposable get() = LocalRcxType.current
    val form: FormFactor @Composable @ReadOnlyComposable get() = LocalFormFactor.current
    val isTv: Boolean @Composable @ReadOnlyComposable get() = LocalFormFactor.current == FormFactor.Tv
    /** Phone held sideways: uses the tablet-style rail/card layouts (the screen is short, not narrow). */
    val isPhoneLandscape: Boolean @Composable @ReadOnlyComposable get() =
        LocalFormFactor.current == FormFactor.Phone &&
            androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    /** Narrow phone layout (portrait): bottom tabs, full-width lists and dialogs. */
    val isPhonePortrait: Boolean @Composable @ReadOnlyComposable get() =
        LocalFormFactor.current == FormFactor.Phone && !isPhoneLandscape
}

/** The player is always dark, whatever the app theme. */
@Composable
fun RcxDarkOnly(content: @Composable () -> Unit) {
    val accent = LocalAccentKey.current
    CompositionLocalProvider(LocalRcxColors provides RcxDark.withAccent(accent), content = content)
}
