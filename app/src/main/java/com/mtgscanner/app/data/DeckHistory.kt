package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.DeckChangeItem

/** A pause this long starts a new entry in a deck's history. */
const val CHANGE_GAP_MS = 60 * 60 * 1000L

/** Copies of one card that came or went. */
data class NetChange(val card: Card, val foil: Boolean, val delta: Int, val commander: Boolean)

/** What was changed in one go. Swapping one version of a card for another isn't a change. */
data class DeckEdit(
    /** The first change, which with those after it is undone by going back. */
    val since: Long,
    val at: Long,
    val changes: List<NetChange>,
) {
    val added get() = changes.filter { it.delta > 0 }.sumOf { it.delta }
    val cut get() = changes.filter { it.delta < 0 }.sumOf { -it.delta }
}

/** By name, leaving out what came to nothing. For a card that was cut, the version that was cut last. */
fun netChanges(rows: List<DeckChangeItem>): List<NetChange> = rows.groupBy { it.card.name }.mapNotNull { (_, same) ->
    val delta = same.sumOf { it.delta }
    if (delta == 0) return@mapNotNull null
    val row = same.filter { (it.delta > 0) == (delta > 0) }.maxBy { it.at }
    NetChange(row.card, row.foil, delta, same.any { it.commander && it.delta < 0 })
}.sortedWith(compareByDescending<NetChange> { it.delta > 0 }.thenBy { it.card.name })

/** Newest first. */
fun deckEdits(rows: List<DeckChangeItem>): List<DeckEdit> {
    val groups = mutableListOf<MutableList<DeckChangeItem>>()
    rows.sortedByDescending { it.at }.forEach { row ->
        val last = groups.lastOrNull()
        if (last != null && last.last().at - row.at < CHANGE_GAP_MS) last += row else groups += mutableListOf(row)
    }
    return groups.map { DeckEdit(it.last().at, it.first().at, netChanges(it)) }.filter { it.changes.isNotEmpty() }
}
