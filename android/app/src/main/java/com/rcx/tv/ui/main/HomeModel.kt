package com.rcx.tv.ui.main

import androidx.compose.runtime.Immutable
import com.rcx.tv.data.Channel

/** What a Home shelf is, so the title and the player's channel list can be chosen without strings here. */
enum class ShelfKind { Recent, Favourites, Category, Popular, Language, Because }

/**
 * One row of Home. [group] is what the player gets as its list (a category, [MainViewModel.GROUP_FAVORITES]
 * or [MainViewModel.GROUP_RECENT]). [indices] are the play indices for [channels]: favourites index their own
 * list, everything else indexes the display list (see [playIndex]).
 */
@Immutable
data class Shelf(
    val key: String,
    val kind: ShelfKind,
    val group: String,
    val channels: List<Channel>,
    val indices: List<Int>,
    /** Language name (Language) or category (Because) the title is built from; "" otherwise. */
    val label: String = "",
) {
    /** Generated rows have no player list of their own: they play from the display list (group null). */
    val playGroup: String? get() = if (kind == ShelfKind.Recent || kind == ShelfKind.Favourites || kind == ShelfKind.Category) group else null
}

/**
 * Builds the shelves from already-ordered inputs (pure, so it is unit-tested).
 * [recentIds] newest first; [favourites] in the user's order; [groups] in the user's category order.
 * Empty shelves are left out; a channel keeps its position in [display] for the play index.
 */
fun buildShelves(
    display: List<Channel>,
    favourites: List<Channel>,
    recentIds: List<String>,
    groups: List<String>,
    maxRecent: Int = 10,
    maxPerShelf: Int = 30,
    maxCategoryShelves: Int = Int.MAX_VALUE,
): List<Shelf> {
    val indexById = HashMap<String, Int>(display.size * 2)
    display.forEachIndexed { i, ch -> indexById[ch.id] = i }
    val out = ArrayList<Shelf>()

    val recent = recentIds.asSequence().mapNotNull { id -> indexById[id]?.let { display[it] } }.distinctBy { it.id }.take(maxRecent).toList()
    if (recent.isNotEmpty()) out += Shelf("recent", ShelfKind.Recent, MainViewModel.GROUP_RECENT, recent, recent.map { indexById.getValue(it.id) })

    if (favourites.isNotEmpty()) {
        val fav = favourites.take(maxPerShelf)
        out += Shelf("fav", ShelfKind.Favourites, MainViewModel.GROUP_FAVORITES, fav, fav.indices.toList())
    }

    val byGroup = display.groupBy { it.group }
    for (g in groups) {
        if (out.count { it.kind == ShelfKind.Category } >= maxCategoryShelves) break
        val list = byGroup[g]?.take(maxPerShelf) ?: continue
        if (list.isEmpty()) continue
        out += Shelf("cat:$g", ShelfKind.Category, g, list, list.map { indexById.getValue(it.id) })
    }
    return out
}

/** The channel the hero shows at rest: the last one watched, else the first favourite, else the first channel. */
fun heroChannel(lastId: String?, favourites: List<Channel>, display: List<Channel>): Channel? =
    display.firstOrNull { it.id == lastId } ?: favourites.firstOrNull() ?: display.firstOrNull()
