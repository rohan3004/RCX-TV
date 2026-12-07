package com.rcx.tv.ui.main

/** TV top tabs. Order here is the order on screen. */
enum class TvTab { Home, Live, Favorites, Guide, Search, Settings }

/**
 * Tabs to show. Guide goes in simple mode (and with JioTV off, which `LocalSimpleMode` already folds in);
 * Favorites only exists once there is a favourite.
 */
fun shellTabs(simple: Boolean, hasFavorites: Boolean): List<TvTab> = buildList {
    add(TvTab.Home)
    add(TvTab.Live)
    if (hasFavorites) add(TvTab.Favorites)
    if (!simple) add(TvTab.Guide)
    add(TvTab.Search)
    add(TvTab.Settings)
}

/** The tab to highlight: [wanted] if it is shown, else Live TV (e.g. Favorites after the last favourite was removed). */
fun effectiveTab(wanted: TvTab, tabs: List<TvTab>): TvTab =
    if (wanted in tabs) wanted else if (TvTab.Live in tabs) TvTab.Live else tabs.first()

/** The tab bar stays on screen at first; it slides away only on a deep scroll (third row on) and returns on the way back up. */
fun tabBarHiddenForRow(firstVisibleRow: Int): Boolean = firstVisibleRow >= 2

/**
 * Where focus goes on the Home screen, kept across leaving to the player and coming back.
 * [row] is the shelf (0 = hero), [col] the card in it. Out-of-range values (lists shrank) are clamped.
 */
data class HomeFocus(val row: Int = 0, val col: Int = 0) {
    fun clamped(rowCount: Int, colCount: (Int) -> Int): HomeFocus {
        if (rowCount <= 0) return HomeFocus()
        val r = row.coerceIn(0, rowCount - 1)
        val cols = colCount(r)
        return HomeFocus(r, if (cols <= 0) 0 else col.coerceIn(0, cols - 1))
    }

    fun toList(): List<Int> = listOf(row, col)

    companion object {
        fun fromList(l: List<Int>?): HomeFocus = if (l != null && l.size == 2) HomeFocus(l[0].coerceAtLeast(0), l[1].coerceAtLeast(0)) else HomeFocus()
    }
}
