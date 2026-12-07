package com.rcx.tv.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp

/**
 * Spacing, safe area and sizes. 8 dp grid. TV safe area is the 5 % overscan rule (48 dp / 27 dp).
 * Card sizes are 1080p dp values.
 */
object RcxDimens {
    val s1 = 4.dp
    val s2 = 8.dp
    val s3 = 12.dp
    val s4 = 16.dp
    val s5 = 24.dp
    val s6 = 32.dp
    val s7 = 48.dp
    val s8 = 64.dp

    val safeH = 48.dp
    val safeV = 27.dp
    val safePadding = PaddingValues(horizontal = safeH, vertical = safeV)

    val radiusCard = 16.dp
    val radiusHero = 24.dp
    val radiusButton = 12.dp
    val radiusThumb = 12.dp
    val radiusDialog = 24.dp
    val radiusPill = 999.dp

    val tabBarHeight = 56.dp
    /** Space a non-Home TV screen leaves for the tab bar (bar + its top margin). */
    val tabBarReserve = 64.dp

    val shelfCardW = 288.dp
    val shelfCardH = 162.dp
    val shelfGap = 20.dp
    val shelfVerticalGap = 32.dp
    /** Room around a shelf for the focus lift, scale and shadow (the lazy row clips to its bounds). */
    val shelfBleed = 24.dp

    val heroHeight = 380.dp
    val settingsRowHeight = 72.dp
    val settingsSidebarWidth = 360.dp
}
