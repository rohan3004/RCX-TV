package com.rcx.tv.ui.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellLogicTest {
    @Test fun fullTabsInOrder() {
        assertEquals(
            listOf(TvTab.Home, TvTab.Live, TvTab.Favorites, TvTab.Guide, TvTab.Search, TvTab.Settings),
            shellTabs(simple = false, hasFavorites = true),
        )
    }

    @Test fun simpleModeDropsGuideAndNoFavouritesDropsFavourites() {
        assertEquals(listOf(TvTab.Home, TvTab.Live, TvTab.Search, TvTab.Settings), shellTabs(simple = true, hasFavorites = false))
    }

    @Test fun effectiveTabFallsBackToLive() {
        val tabs = shellTabs(simple = false, hasFavorites = false)
        assertEquals(TvTab.Live, effectiveTab(TvTab.Favorites, tabs))
        assertEquals(TvTab.Guide, effectiveTab(TvTab.Guide, tabs))
    }

    @Test fun tabBarHidesPastFirstRow() {
        assertFalse(tabBarHiddenForRow(0))
        assertFalse(tabBarHiddenForRow(1))
        assertTrue(tabBarHiddenForRow(2))
        assertTrue(tabBarHiddenForRow(7))
    }

    @Test fun homeFocusClampsWhenListsShrink() {
        val cols = { r: Int -> if (r == 0) 1 else 3 }
        assertEquals(HomeFocus(2, 2), HomeFocus(2, 9).clamped(4, cols))
        assertEquals(HomeFocus(3, 0), HomeFocus(8, 0).clamped(4, cols))
        assertEquals(HomeFocus(0, 0), HomeFocus(5, 5).clamped(0, cols))
    }

    @Test fun homeFocusRoundTripsThroughSavedState() {
        assertEquals(HomeFocus(3, 4), HomeFocus.fromList(HomeFocus(3, 4).toList()))
        assertEquals(HomeFocus(), HomeFocus.fromList(null))
        assertEquals(HomeFocus(), HomeFocus.fromList(listOf(1)))
    }
}
