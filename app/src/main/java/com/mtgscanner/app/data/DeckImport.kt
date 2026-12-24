package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.db.DeckCard
import java.text.Normalizer

/** One line of a pasted decklist. */
data class DeckLine(
    val quantity: Int,
    val name: String,
    val setCode: String? = null,
    val number: String? = null,
    val foil: Boolean = false,
    val commander: Boolean = false,
    val scryfallId: String? = null,
)

data class DeckText(
    val lines: List<DeckLine>,
    /** Copies in a sideboard, maybeboard or the like. */
    val leftOut: Int,
)

private val LEFT_OUT = setOf("sideboard", "side", "maybeboard", "maybe", "considering", "tokens", "token", "wishlist", "attractions", "stickers")
private val MAIN = setOf(
    "deck", "main", "mainboard", "maindeck", "main deck", "companion", "creature", "creatures", "instant", "instants",
    "sorcery", "sorceries", "artifact", "artifacts", "enchantment", "enchantments", "planeswalker", "planeswalkers",
    "land", "lands", "battle", "battles", "spells", "other", "other spells",
)
private val HEADING = Regex("""^[/#\s]*([A-Za-z ]+?)\s*(?:\(\d+\)|\d+)?\s*:?$""")
private val COUNTED = Regex("""^(SB:\s*)?(\d{1,3})\s*[xX]?\s+(.+)$""")
private val PRINTING = Regex("""\s+\(([A-Za-z0-9]{2,6})\)(?:\s+(\S+))?$""")
private val CATEGORY = Regex("""\s*\[([^\]]*)]""")
private val NOTES = Regex("""\s+\^.*$|\s+#.*$|\s*<[^>]*>""")
private val FINISH = Regex("""\s+\*([A-Za-z]+)\*""")

/**
 * Reads the text that Moxfield, Archidekt, MTG Arena, Magic Online and this app export.
 * With [everything] the sideboard and such are included.
 */
fun parseDeckText(text: String, everything: Boolean = false): DeckText {
    val lines = mutableListOf<DeckLine>()
    var leftOut = 0
    var section = "deck"
    text.lines().map { it.trim() }.forEach { raw ->
        if (raw.isEmpty()) {
            // Plain lists put the commander first, then a gap.
            if (section == "commander") section = "deck"
            return@forEach
        }
        val heading = HEADING.find(raw)?.groupValues?.get(1)?.trim()?.lowercase()
        when {
            heading == "commander" || heading == "commanders" -> { section = "commander"; return@forEach }
            heading in LEFT_OUT -> { section = "left out"; return@forEach }
            heading in MAIN -> { section = "deck"; return@forEach }
            heading == "about" -> { section = "about"; return@forEach }
            raw.startsWith("//") || raw.startsWith("#") || section == "about" -> return@forEach
        }
        val counted = COUNTED.find(raw)
        val quantity = counted?.groupValues?.get(2)?.toInt() ?: 1
        var rest = (counted?.groupValues?.get(3) ?: raw).replace(NOTES, "")
        val category = CATEGORY.findAll(rest).joinToString(" ") { it.groupValues[1].lowercase() }
        rest = rest.replace(CATEGORY, "")
        val foil = FINISH.findAll(rest).any { it.groupValues[1].uppercase() in setOf("F", "E", "FOIL", "ETCHED") }
        rest = rest.replace(FINISH, "").trim()
        val printing = PRINTING.find(rest)
        val name = rest.removeRange(printing?.range ?: IntRange.EMPTY).trim()
        val side = section == "left out" || counted?.groupValues?.get(1).orEmpty().isNotEmpty() || LEFT_OUT.any { it in category }
        when {
            quantity == 0 || name.isEmpty() -> Unit
            side && !everything -> leftOut += quantity
            else -> lines += DeckLine(
                quantity, name, printing?.groupValues?.get(1), printing?.groupValues?.get(2)?.ifEmpty { null }, foil,
                commander = section == "commander" || "commander" in category,
            )
        }
    }
    return DeckText(lines, leftOut)
}

/** The first half of a double card's name, which is all Scryfall's bulk lookup accepts. */
internal fun frontName(name: String) = name.substringBefore("/").trim()

/** Ignores accents, case and punctuation, so different ways of typing a name compare equal. */
internal fun nameKey(name: String): String =
    Normalizer.normalize(frontName(name).lowercase().replace("æ", "ae"), Normalizer.Form.NFD).filter { it.isLetterOrDigit() }

data class ImportCard(val card: Card, val quantity: Int, val foil: Boolean, val commander: Boolean)

/** A pasted decklist, matched to real cards. */
data class DeckImport(
    val cards: List<ImportCard>,
    val notFound: List<String>,
    /** Names that were a little off, and the card each was taken for. */
    val corrected: List<Pair<String, String>>,
    val leftOut: Int,
    val plan: List<PlannedCard>,
)

/** One version of a card for a new deck. [wanted] copies aren't owned, or are busy in another deck. */
data class PlannedCard(val card: Card, val foil: Boolean, val quantity: Int, val wanted: Int, val commander: Boolean) {
    val isBasic get() = card.typeLine.orEmpty().startsWith("Basic")
}

/** What each deck really uses of the collection. */
fun copiesInUse(decks: List<DeckCard>): Map<Pair<String, Boolean>, Int> =
    decks.groupBy { it.cardId to it.foil }.mapValues { (_, cards) -> cards.sumOf { it.quantity - it.wanted } }

/** Copies in the collection that no deck uses. */
fun spareCopies(owned: List<CardWithQuantity>, decks: List<DeckCard>): List<CardWithQuantity> {
    val used = copiesInUse(decks)
    return owned.map { it.copy(quantity = it.quantity - (used[it.card.id to it.foil] ?: 0)) }.filter { it.quantity > 0 }
}

/** Fills a list from spare copies, whatever their version, taking the listed version first. */
fun planImport(cards: List<ImportCard>, spare: List<CardWithQuantity>): List<PlannedCard> {
    val left = spare.associateTo(LinkedHashMap()) { (it.card.id to it.foil) to it.quantity }
    val planned = LinkedHashMap<Pair<String, Boolean>, PlannedCard>()
    fun add(card: Card, foil: Boolean, quantity: Int, wanted: Int, commander: Boolean) {
        val old = planned[card.id to foil]
        planned[card.id to foil] = PlannedCard(
            card, foil, (old?.quantity ?: 0) + quantity, (old?.wanted ?: 0) + wanted, commander || old?.commander == true,
        )
    }
    val byName = spare.groupBy { it.card.name }
    cards.forEach { item ->
        var need = item.quantity
        byName[item.card.name].orEmpty()
            .sortedWith(compareByDescending<CardWithQuantity> { it.card.id == item.card.id }.thenByDescending { it.foil == item.foil })
            .forEach { copy ->
                val key = copy.card.id to copy.foil
                val take = minOf(need, left.getValue(key))
                if (take > 0) {
                    left[key] = left.getValue(key) - take
                    need -= take
                    add(copy.card, copy.foil, take, 0, item.commander)
                }
            }
        if (need > 0) add(item.card, item.foil || item.card.foilOnly, need, need, item.commander)
    }
    return planned.values.toList()
}

/** Names and numbers only, which every shop's list importer takes. */
fun wantedText(cards: List<Pair<String, Int>>): String =
    cards.groupBy({ it.first }, { it.second }).map { (name, n) -> "${n.sum()} $name" }.joinToString("\n")
