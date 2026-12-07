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
        MaterialTheme(colorScheme = scheme, typography = Typography, content = content)
    }
}
