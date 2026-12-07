package com.rcx.tv.ui.main

import com.rcx.tv.data.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedTest {
    private fun ch(i: Int, g: String, lang: String = "Hindi") = Channel("c$i", "c$i", "", g, "", channelNumber = i + 1, language = lang)
    private val display = (0 until 20).map { ch(it, if (it % 2 == 0) "News" else "Movies") }
    private val pool = buildHomePool(display, emptyList(), listOf("c3"), listOf("News", "Movies"), "c3")

    @Test fun poolHasGeneratedRows() {
        val kinds = pool.map { it.kind }
        assertTrue(ShelfKind.Recent in kinds && ShelfKind.Popular in kinds && ShelfKind.Because in kinds && ShelfKind.Language in kinds)
        assertEquals(pool.size, pool.map { it.key }.toSet().size)
    }

    @Test fun feedCyclesWithUniqueKeysAndCaps() {
        val f = homeFeed(pool, 1000)
        assertEquals(HomeMaxRows, f.size)
        assertEquals(f.size, f.map { it.key }.toSet().size)
        // Play indices stay paired with their channels after shuffling.
        f.forEach { s -> s.channels.forEachIndexed { i, c -> assertEquals(c.id, display[s.indices[i]].id) } }
    }

    @Test fun feedIsDeterministic() {
        assertEquals(homeFeed(pool, 40).map { it.key }, homeFeed(pool, 40).map { it.key })
    }

    @Test fun loopHelpers() {
        assertEquals(2, nextCopies(1, 10, 8))
        assertEquals(1, nextCopies(1, 10, 3))
        assertEquals(12, nextCopies(12, 10, 119))
    }
}
