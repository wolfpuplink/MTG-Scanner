package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.db.FolderSummary

/** What cards in a box can be sorted by. [descending] is how each starts out, as the dearest cards matter more than the cheapest. */
enum class CardOrder(val label: String, val descending: Boolean = false) {
    NAME("Name"), PRICE("Price", true), COPIES("Copies", true), MANA("Mana value"), COLOUR("Colour"), RARITY("Rarity", true), SET("Set");
}

enum class BoxOrder(val label: String, val descending: Boolean = false) { NAME("Name"), VALUE("Value", true), CARDS("Number of cards", true) }

data class Sorting<T>(val by: T, val descending: Boolean)

/** Cards that are alike in what they're sorted by go by name. Those without a price or the like come last either way. */
fun List<CardWithQuantity>.sortedBy(sorting: Sorting<CardOrder>): List<CardWithQuantity> {
    fun <C : Comparable<C>> by(value: (CardWithQuantity) -> C?): Comparator<CardWithQuantity> {
        val way = if (sorting.descending) reverseOrder<C>() else naturalOrder<C>()
        return compareBy(nullsLast(way), value)
    }
    val order = when (sorting.by) {
        CardOrder.NAME -> by { it.card.name.lowercase() }
        CardOrder.PRICE -> by { it.card.eurValue(it.foil) }
        CardOrder.COPIES -> by { it.quantity }
        CardOrder.MANA -> by { it.card.manaValue.takeIf { _ -> it.card.mainType != "Land" } }
        CardOrder.COLOUR -> by { it.card.colourRank() }
        CardOrder.RARITY -> by { RARITIES.indexOf(it.card.rarity).takeIf { r -> r >= 0 } }
        CardOrder.SET -> by { it.card.setName.lowercase() }
    }
    val inSet = compareBy<CardWithQuantity> { it.card.collectorNumber.filter(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE }
    val name = compareBy<CardWithQuantity>({ it.card.name.lowercase() }, { it.card.setCode })
    return sortedWith((if (sorting.by == CardOrder.SET) order.then(inSet) else order).then(name).then(inSet).thenBy { it.foil })
}

/** White, blue, black, red, green, then more than one, then none. */
private fun Card.colourRank(): Int {
    val identity = colorIdentity.orEmpty()
    return when (identity.length) { 0 -> 6; 1 -> "WUBRG".indexOf(identity); else -> 5 }
}

fun List<FolderSummary>.sortedBoxes(sorting: Sorting<BoxOrder>): List<FolderSummary> {
    val order: Comparator<FolderSummary> = when (sorting.by) {
        BoxOrder.NAME -> compareBy { it.name.lowercase() }
        BoxOrder.VALUE -> compareBy { it.value }
        BoxOrder.CARDS -> compareBy { it.cardCount }
    }
    return sortedWith((if (sorting.descending) order.reversed() else order).thenBy { it.name.lowercase() })
}
