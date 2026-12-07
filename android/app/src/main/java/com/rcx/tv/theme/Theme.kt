package com.rcx.tv.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme

private fun tvScheme(c: RcxColors) = if (c.isDark) darkColorScheme(
    primary = c.acc, onPrimary = c.accTx, primaryContainer = TvPrimaryContainer, onPrimaryContainer = TvOnPrimaryContainer,
    secondary = c.t2, onSecondary = c.bg, background = c.bg, onBackground = c.tx,
    surface = c.s1, onSurface = c.tx, surfaceVariant = c.s2, onSurfaceVariant = c.t2,
    inverseSurface = c.inv, inverseOnSurface = c.invTx, border = c.line, error = c.error,
) else lightColorScheme(
    primary = c.acc, onPrimary = c.accTx, primaryContainer = c.s2, onPrimaryContainer = c.tx,
    secondary = c.t2, onSecondary = c.bg, background = c.bg, onBackground = c.tx,
    surface = c.s1, onSurface = c.tx, surfaceVariant = c.s2, onSurfaceVariant = c.t2,
    inverseSurface = c.inv, inverseOnSurface = c.invTx, border = c.line, error = c.error,
)

/**
 * App theme. [themeMode] is the stored setting ("system" | "dark" | "light" | null). TV defaults to dark
 * (living rooms, OLED/LCD bloom); phone and tablet follow the system unless the user picks one.
 */
@Composable
fun RcxTheme(
    form: FormFactor = FormFactor.Tv,
    themeMode: String? = null,
    accent: String? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        "dark" -> true
        "light" -> false
        "system" -> systemDark
        else -> form == FormFactor.Tv || systemDark
    }
    val colors = remember(dark, accent) { (if (dark) RcxDark else RcxLight).withAccent(accent) }
    val scheme = remember(colors) { tvScheme(colors) }
    // Status/navigation bar icons follow the theme (dark icons on the light background).
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            androidx.core.view.WindowInsetsControllerCompat(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    // System "animation scale: off" (also the accessibility setting) turns RCX motion off.
    val reduceMotion = remember(context) {
        runCatching { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val devanagari = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "hi"
    val type = remember(form, devanagari) {
        RcxTypography.Tv.scaled(if (form == FormFactor.Tv) 1f else 0.8f).forScript(devanagari)
    }
    CompositionLocalProvider(
        LocalRcxColors provides colors, LocalFormFactor provides form, LocalAccentKey provides accent,
        LocalRcxType provides type, LocalReduceMotion provides reduceMotion,
    ) {
        MaterialTheme(colorScheme = scheme, typography = Typography) { RcxDesignDensity(content) }
    }
}

/** Layout width every dp value in the app is authored for (1080p at 2x = Fire TV's usual 320 dpi). */
const val DESIGN_WIDTH_DP = 960f
const val DESIGN_HEIGHT_DP = 540f

/**
 * Fire TV and Android TV report wildly different densities for the same 1920x1080 panel (320 dpi gives
 * 960x540 dp, 240 dpi gives 1280x720 dp, a 4K stick at 480 dpi gives 640x360 dp). Sizes, the 5 % overscan
 * margins, the hero and the shelves are all authored in dp for 960x540, so on a different density they
 * were too big (cropped) or too small. This re-bases [LocalDensity] so the window is always 960x540
 * layout dp (the larger of the two axis ratios never wins, so nothing can overflow), keeping the user's
 * system font scale. Everything below it, including dialogs and popups, measures in the same units.
 */
@Composable
private fun RcxDesignDensity(content: @Composable () -> Unit) {
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val base = androidx.compose.ui.platform.LocalDensity.current
    val d = remember(cfg.screenWidthDp, cfg.screenHeightDp, base.density, base.fontScale) {
        val wPx = cfg.screenWidthDp * base.density
        val hPx = cfg.screenHeightDp * base.density
        val scale = minOf(wPx / DESIGN_WIDTH_DP, hPx / DESIGN_HEIGHT_DP).coerceIn(0.5f, 6f)
        if (wPx <= 0f || hPx <= 0f) base else androidx.compose.ui.unit.Density(scale, base.fontScale)
    }
    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides d, content = content)
}
