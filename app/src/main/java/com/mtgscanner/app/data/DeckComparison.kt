package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.DeckCardItem

/** A card's copies in two decks, whatever the versions. [left] or [right] is 0 when that deck doesn't have it. */
data class CardDifference(val card: Card, val foil: Boolean, val left: Int, val right: Int, val price: Double?)

data class DeckComparison(
    val onlyLeft: List<CardDifference>,
    val onlyRight: List<CardDifference>,
    val otherCount: List<CardDifference>,
    val same: List<CardDifference>,
) {
    /** Copies that come in when the left deck is turned into the right one. */
    val added get() = onlyRight.sumOf { it.right } + otherCount.sumOf { (it.right - it.left).coerceAtLeast(0) }
    val removed get() = onlyLeft.sumOf { it.left } + otherCount.sumOf { (it.left - it.right).coerceAtLeast(0) }

    /** Of what comes in, the copies there are no [spare] ones for. */
    fun toGet(spare: Map<String, Int>): List<Pair<CardDifference, Int>> = (onlyRight + otherCount)
        .map { it to it.right - it.left - (spare[it.card.name] ?: 0) }.filter { it.second > 0 }
}

fun compareDecks(left: List<DeckCardItem>, right: List<DeckCardItem>): DeckComparison {
    val a = left.groupBy { it.card.name }
    val b = right.groupBy { it.card.name }
    val all = (a.keys + b.keys).sortedBy { it.lowercase() }.map { name ->
        // What comes in is what has to be paid for, so the right deck's version goes first.
        val shown = (b[name] ?: a.getValue(name)).first()
        CardDifference(shown.card, shown.foil, a[name].orEmpty().sumOf { it.quantity }, b[name].orEmpty().sumOf { it.quantity }, shown.card.eurValue(shown.foil))
    }
    return DeckComparison(
        onlyLeft = all.filter { it.right == 0 }, onlyRight = all.filter { it.left == 0 },
        otherCount = all.filter { it.left > 0 && it.right > 0 && it.left != it.right }, same = all.filter { it.left == it.right },
    )
}
