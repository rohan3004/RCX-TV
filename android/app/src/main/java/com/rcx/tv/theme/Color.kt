package com.rcx.tv.theme

import androidx.compose.ui.graphics.Color

// v1 colour names, re-pointed at the v2 owner palette (Ink Black, Prussian Blue, Regal Navy, School Bus Yellow, Gold) so screens that still use them match the
// new look. New code reads the theme-aware tokens from [Rcx.colors] instead (light + dark).
val TvDarkBackground = Color(0xFF000814)
val TvDarkSurface = Color(0xFF001D3D)
val TvDarkSurfaceVariant = Color(0xFF003566)

val TvPrimary = Color(0xFFFFC300)
val TvPrimaryContainer = Color(0xFF003566)
val TvOnPrimary = Color(0xFF000814)
val TvOnPrimaryContainer = Color(0xFFFFD60A)

val TvSecondary = Color(0xFF6FBF73)
val TvOnSecondary = Color(0xFF000814)

val TvOnBackground = Color(0xFFF5F5F7)
val TvOnSurface = Color(0xFFF5F5F7)
val TvOnSurfaceVariant = Color(0xFFA8A8B0)

val TvError = Color(0xFFF2726B)
val TvLiveRed = Color(0xFFE5484D)
val TvOnlineGreen = Color(0xFF6FBF73)

val TvFocusBorder = Color(0xFFECECEE)
val TvSelectedGlow = Color(0x33FFC300)
