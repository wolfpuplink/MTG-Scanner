package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.DeckCardItem

/** Cards found on Scryfall, the most played first. [total] counts those that aren't in [cards] too. */
data class FoundCards(val cards: List<Card>, val total: Int)

/** What a deck lets in: its format's cards, within its commanders' colours once it has any. */
data class DeckLimits(val format: DeckFormat, val identity: String?, val commandersOnly: Boolean = false)

/**
 * A search in Scryfall's own language for cards whose name or type has every word of [text], narrowed like the collection is.
 * Null when there's nothing to go by.
 */
fun cardQuery(text: String, filter: CardFilter, limits: DeckLimits?): String? {
    val words = text.replace('"', ' ').split(Regex("\\s+")).filter { w -> w.any { it.isLetterOrDigit() } }
    fun any(parts: List<String>) = parts.takeIf { it.isNotEmpty() }?.joinToString(" or ", "(", ")")
    val parts = words.map { "(name:\"$it\" or t:\"$it\")" } + listOfNotNull(
        any(filter.colours.map { if (it == COLOURLESS) "id=c" else "id>=${it.lowercase()}" }),
        if (filter.multicolour) "id>=2" else null,
        any(filter.manaValues.sorted().map { if (it == 7) "mv>=7" else "mv=$it" })?.plus(" -t:land"),
        any(filter.types.map { "t:${it.lowercase()}" }),
        any(filter.rarities.map { "r:${it.lowercase()}" }),
        if (filter.foil) "is:foil" else null,
        any(filter.tags.flatMap { it.slugs.toList() }.map { "otag:$it" }),
        limits?.let { "f:${it.format.key}" },
        limits?.identity?.let { if (it.isEmpty()) "id=c" else "id<=${it.lowercase()}" },
        if (limits?.commandersOnly == true) "is:commander" else null,
    )
    return if (parts.isEmpty()) null else "game:paper " + parts.joinToString(" ")
}

/** Puts the card that was typed first, then those that start with it. The rest stay as they were. */
fun List<Card>.nearestFirst(text: String): List<Card> {
    val typed = text.trim()
    if (typed.isEmpty()) return this
    return sortedBy {
        when {
            it.name.equals(typed, ignoreCase = true) || it.name.substringBefore(" // ").equals(typed, ignoreCase = true) -> 0
            it.name.startsWith(typed, ignoreCase = true) -> 1
            else -> 2
        }
    }
}

/**
 * Marks a deck that's only being tried out. Its cards are all wanted ones, so it leaves the collection alone.
 * It's kept among the deck's tags, which are saved to the account already.
 */
const val TEST_DECK = "Test deck"

/** Marks a deck that friends don't see, even those its owner shares decks with. Kept among the tags like [TEST_DECK]. */
const val HIDDEN_DECK = "Hidden from friends"

/** Marks that are set elsewhere, so they aren't offered as tags to choose. */
val DECK_MARKS = setOf(TEST_DECK, HIDDEN_DECK)

/** What's still to be got of [cards], going by the names in [spare] and how many of each there are. */
fun stillToGet(cards: List<DeckCardItem>, spare: Map<String, Int>): List<DeckCardItem> {
    val left = spare.toMutableMap()
    return cards.filter { it.wanted > 0 }.mapNotNull {
        val have = minOf(it.wanted, left[it.card.name] ?: 0)
        left[it.card.name] = (left[it.card.name] ?: 0) - have
        it.copy(wanted = it.wanted - have).takeIf { rest -> rest.wanted > 0 }
    }
}
