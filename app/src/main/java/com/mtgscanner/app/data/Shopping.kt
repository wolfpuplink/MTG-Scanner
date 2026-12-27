package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.DeckCard
import com.mtgscanner.app.data.db.DeckSummary

/** Copies of a card that a deck lists but nobody has got for it. */
data class DeckNeed(val deckId: Long, val deckName: String, val test: Boolean, val card: Card, val foil: Boolean, val count: Int) {
    val isBasic get() = card.typeLine.orEmpty().startsWith("Basic")
    val price get() = card.eurValue(foil)?.times(count)
}

/** A card to buy, whatever version each deck lists. */
data class ToBuy(val needs: List<DeckNeed>) {
    val card get() = needs.first().card
    val foil get() = needs.first().foil
    val count get() = needs.sumOf { it.count }

    /** Null when no version has a price. */
    val price get() = needs.mapNotNull { it.price }.takeIf { it.isNotEmpty() }?.sum()
    val decks get() = needs.map { it.deckName }.distinct()
}

/** [have] are cards real decks are missing although there are spare copies to use. */
data class ShoppingList(val buy: List<ToBuy>, val have: List<DeckNeed>) {
    val count get() = buy.sumOf { it.count }
    val value get() = buy.sumOf { it.price ?: 0.0 }
}

/** What every deck lacks. Real decks come first, so that they get the spare copies. */
fun deckNeeds(decks: List<DeckSummary>, cards: List<DeckCard>, known: List<Card>): List<DeckNeed> {
    val byId = known.associateBy { it.id }
    val byDeck = cards.filter { it.wanted > 0 }.groupBy { it.deckId }
    return decks.flatMap { d ->
        byDeck[d.id].orEmpty().mapNotNull { c -> byId[c.cardId]?.let { DeckNeed(d.id, d.name, TEST_DECK in d.tags, it, c.foil, c.wanted) } }
    }.sortedBy { it.test }
}

/** Sets aside what the [spare] copies cover, by card name, and adds up the rest. */
fun shoppingList(needs: List<DeckNeed>, spare: Map<String, Int>): ShoppingList {
    val left = spare.toMutableMap()
    val have = mutableListOf<DeckNeed>()
    val buy = needs.mapNotNull { need ->
        val covered = minOf(need.count, left[need.card.name] ?: 0)
        if (covered > 0) {
            left[need.card.name] = left.getValue(need.card.name) - covered
            // A test deck doesn't take cards, so there's nothing to do there.
            if (!need.test) have += need.copy(count = covered)
        }
        need.copy(count = need.count - covered).takeIf { it.count > 0 }
    }
    return ShoppingList(buy.groupBy { it.card.name }.values.map(::ToBuy), have)
}

/** The first [count] copies, in the order the decks get them. */
fun ToBuy.first(count: Int): List<DeckNeed> {
    var left = count
    return needs.mapNotNull { need -> need.copy(count = minOf(left, need.count)).also { left -= it.count }.takeIf { it.count > 0 } }
}
