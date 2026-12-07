package com.rcx.tv.ui.main

import com.rcx.tv.data.Channel
import com.rcx.tv.data.shownNo
import kotlin.random.Random

/** Home never builds more than this many rows (bounds memory); endless browsing cycles inside it. */
const val HomeMaxRows = 60
const val HomeInitialRows = 10
const val HomePageRows = 6

private const val MinLanguageRow = 4
private const val MaxLanguageRows = 8

/**
 * One pass of Home rows, in order: Continue watching, Favourites, Live now: popular, Because you watched,
 * then every category with a language row after each third category. Pure; unit-tested.
 */
fun buildHomePool(
    display: List<Channel>,
    favourites: List<Channel>,
    recentIds: List<String>,
    groups: List<String>,
    lastId: String?,
    maxPerShelf: Int = 30,
): List<Shelf> {
    val base = buildShelves(display, favourites, recentIds, groups, maxPerShelf = maxPerShelf)
    val lead = base.filter { it.kind != ShelfKind.Category }
    val cats = base.filter { it.kind == ShelfKind.Category }
    val indexById = HashMap<String, Int>(display.size * 2)
    display.forEachIndexed { i, ch -> indexById[ch.id] = i }
    fun shelf(key: String, kind: ShelfKind, list: List<Channel>, label: String = "") =
        Shelf(key, kind, "", list, list.map { indexById.getValue(it.id) }, label)

    val out = ArrayList<Shelf>(base.size + 12)
    out += lead
    val popular = display.filter { it.shownNo > 0 }.sortedBy { it.shownNo }.take(maxPerShelf)
    if (popular.size >= MinLanguageRow) out += shelf("popular", ShelfKind.Popular, popular)
    val last = lastId?.let { id -> display.firstOrNull { it.id == id } }
    if (last != null) {
        val similar = display.filter { it.group == last.group && it.id != last.id }.take(maxPerShelf)
        if (similar.isNotEmpty()) out += shelf("because", ShelfKind.Because, similar, last.group)
    }
    val languages = display.groupBy { it.language }.filter { it.key.isNotBlank() && it.value.size >= MinLanguageRow }
        .entries.sortedWith(compareByDescending<Map.Entry<String, List<Channel>>> { it.value.size }.thenBy { it.key })
        .take(MaxLanguageRows).map { shelf("lang:${it.key}", ShelfKind.Language, it.value.take(maxPerShelf), it.key) }
    var li = 0
    cats.forEachIndexed { i, c ->
        out += c
        if ((i + 1) % 3 == 0 && li < languages.size) out += languages[li++]
    }
    while (li < languages.size) out += languages[li++]
    return out
}

/**
 * The first [count] rows of the endless feed (capped at [max]). After the pool is used up, its rows (minus
 * Continue watching and Favourites) come around again in a deterministic shuffle with new keys ("key#pass").
 */
fun homeFeed(pool: List<Shelf>, count: Int, max: Int = HomeMaxRows): List<Shelf> {
    val total = count.coerceAtMost(max)
    if (pool.size >= total) return if (pool.size == total) pool else pool.subList(0, total)
    val cycle = pool.filter { it.kind != ShelfKind.Recent && it.kind != ShelfKind.Favourites }
    if (cycle.isEmpty()) return pool
    val out = ArrayList<Shelf>(total)
    out += pool
    var pass = 1
    while (out.size < total) {
        val order = cycle.shuffled(Random(pass))
        for (s in order) {
            if (out.size >= total) break
            out += reshuffled(s, pass)
        }
        pass++
    }
    return out
}

private fun reshuffled(s: Shelf, pass: Int): Shelf {
    val perm = s.channels.indices.shuffled(Random(pass * 31 + s.key.hashCode()))
    return s.copy(key = "${s.key}#$pass", channels = perm.map { s.channels[it] }, indices = perm.map { s.indices[it] })
}

/** True when more rows can still be appended (below [max] and the feed has something to repeat). */
fun homeCanGrow(pool: List<Shelf>, count: Int, max: Int = HomeMaxRows): Boolean =
    count < max && (pool.size > count || pool.any { it.kind != ShelfKind.Recent && it.kind != ShelfKind.Favourites })

/** A row loops (infinite carousel) only when its cards do not all fit on screen. */
fun rowLoops(size: Int, fitsOnScreen: Int): Boolean = size > fitsOnScreen

/** Copies to show after focus reaches item [col] of [size] items now shown as [copies] copies; capped at [maxCopies]. */
fun nextCopies(copies: Int, size: Int, col: Int, maxCopies: Int = 12): Int =
    if (size > 0 && copies < maxCopies && col >= size * copies - 3) copies + 1 else copies
