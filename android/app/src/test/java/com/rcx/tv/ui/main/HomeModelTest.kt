package com.rcx.tv.ui.main

import com.rcx.tv.data.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeModelTest {
    private fun ch(id: String, group: String = "News") = Channel(id, id, "", group, "")
    private val display = listOf(ch("a"), ch("b", "Movies"), ch("c"), ch("d", "Movies"))

    @Test fun recentFavouritesThenCategoriesWithPlayIndices() {
        val favs = listOf(ch("d", "Movies"), ch("a"))
        val shelves = buildShelves(display, favs, listOf("c", "zzz", "a"), listOf("News", "Movies", "Empty"))
        assertEquals(listOf("recent", "fav", "cat:News", "cat:Movies"), shelves.map { it.key })
        // Recent keeps newest first and skips channels that are not in the display list; indices are display indices.
        assertEquals(listOf("c", "a"), shelves[0].channels.map { it.id })
        assertEquals(listOf(2, 0), shelves[0].indices)
        assertEquals(MainViewModel.GROUP_RECENT, shelves[0].group)
        // Favourites index their own list.
        assertEquals(listOf(0, 1), shelves[1].indices)
        assertEquals(MainViewModel.GROUP_FAVORITES, shelves[1].group)
        // Categories index the display list.
        assertEquals(listOf(0, 2), shelves[2].indices)
        assertEquals(listOf(1, 3), shelves[3].indices)
    }

    @Test fun emptyShelvesAreLeftOut() {
        assertEquals(emptyList<Shelf>(), buildShelves(display, emptyList(), emptyList(), listOf("Nope")))
    }

    @Test fun limitsApply() {
        val many = (1..50).map { ch("c$it") }
        val shelves = buildShelves(many, emptyList(), many.map { it.id }, listOf("News"), maxRecent = 3, maxPerShelf = 5)
        assertEquals(3, shelves[0].channels.size)
        assertEquals(5, shelves[1].channels.size)
    }

    @Test fun categoryShelfCountIsCapped() {
        val d = (1..6).map { ch("c$it", "G$it") }
        val shelves = buildShelves(d, emptyList(), emptyList(), d.map { it.group }, maxCategoryShelves = 2)
        assertEquals(2, shelves.size)
    }

    @Test fun duplicateRecentIdsShownOnce() {
        val shelves = buildShelves(display, emptyList(), listOf("a", "a", "b"), emptyList())
        assertEquals(listOf("a", "b"), shelves[0].channels.map { it.id })
    }

    @Test fun heroPrefersLastThenFavouriteThenFirst() {
        val favs = listOf(ch("d", "Movies"))
        assertEquals("c", heroChannel("c", favs, display)?.id)
        assertEquals("d", heroChannel("gone", favs, display)?.id)
        assertEquals("a", heroChannel(null, emptyList(), display)?.id)
        assertNull(heroChannel(null, emptyList(), emptyList()))
    }
}
