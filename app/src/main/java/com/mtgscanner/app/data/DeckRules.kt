package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.DeckCardItem

/** A way to play. [key] is Scryfall's name for the format in its legality data. */
enum class DeckFormat(val key: String, val label: String, val size: Int, val hasCommander: Boolean = false) {
    COMMANDER("commander", "Commander", 100, hasCommander = true),
    BRAWL("brawl", "Brawl", 100, hasCommander = true),
    STANDARD_BRAWL("standardbrawl", "Standard Brawl", 60, hasCommander = true),
    STANDARD("standard", "Standard", 60),
    PIONEER("pioneer", "Pioneer", 60),
    MODERN("modern", "Modern", 60),
    LEGACY("legacy", "Legacy", 60),
    VINTAGE("vintage", "Vintage", 60),
    PAUPER("pauper", "Pauper", 60);

    companion object {
        fun of(key: String?): DeckFormat? = entries.find { it.key == key }
    }
}

const val MAX_COMMANDERS = 2
const val SIDEBOARD_SIZE = 15

private val Card.frontType: String get() = typeLine.orEmpty().substringBefore(" // ")
private fun Card.hasLine(pattern: String) =
    Regex("(?m)^$pattern", RegexOption.IGNORE_CASE).containsMatchIn(oracleText.orEmpty())

private val Card.isBackground get() = "Background" in frontType
private val Card.isDoctor get() = "Time Lord Doctor" in frontType

fun Card.canBeCommander(format: DeckFormat): Boolean {
    if (!format.hasCommander) return false
    if (oracleText.orEmpty().contains("can be your commander", ignoreCase = true)) return true
    if ("Legendary" !in frontType) return false
    return "Creature" in frontType || isBackground ||
        // Legendary Vehicles and Spacecraft count when they have a power and toughness.
        (power != null && ("Vehicle" in frontType || "Spacecraft" in frontType)) ||
        (format != DeckFormat.COMMANDER && "Planeswalker" in frontType)
}

/** Whether [card] could join the deck's one commander as a second. */
fun canJoin(commanders: List<Card>, card: Card) = commanders.size == 1 && canPair(commanders[0], card)

/** Whether two cards may lead a deck together: partners, a background, or a Doctor and companion. */
fun canPair(a: Card, b: Card): Boolean {
    fun oneWay(x: Card, y: Card) =
        (x.hasLine("Choose a Background") && y.isBackground) ||
            (x.hasLine("Doctor's companion") && y.isDoctor) ||
            Regex("(?m)^Partner with ([^(\n]+)").find(x.oracleText.orEmpty())
                ?.groupValues?.get(1)?.trim() == y.name.substringBefore(" // ")

    fun partnerGroup(c: Card) =
        Regex("(?m)^Partner\\s*[—-]\\s*([^(\n]+)").find(c.oracleText.orEmpty())?.groupValues?.get(1)?.trim()?.lowercase()

    val plainPartner = "Partner\\s*(\\(|$)"
    return a.name != b.name && (
        oneWay(a, b) || oneWay(b, a) ||
            (a.hasLine(plainPartner) && b.hasLine(plainPartner)) ||
            (a.hasLine("Friends forever") && b.hasLine("Friends forever")) ||
            (partnerGroup(a) != null && partnerGroup(a) == partnerGroup(b))
        )
}

/** How many copies the card's own text allows, or null when the format's normal limit applies. */
private fun Card.ownCopyLimit(): Int? {
    if ("Basic" in frontType) return Int.MAX_VALUE
    val text = oracleText.orEmpty()
    if (text.contains("A deck can have any number of cards named", ignoreCase = true)) return Int.MAX_VALUE
    val word = Regex("A deck can have up to (\\w+) cards named", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
    return when (word?.lowercase()) {
        null -> null
        "seven" -> 7
        "nine" -> 9
        else -> word.toIntOrNull()
    }
}

/** Everything that stops the deck being legal, in plain words. Empty means it is legal. */
fun deckProblems(format: DeckFormat, cards: List<DeckCardItem>, sideboard: List<DeckCardItem> = emptyList()): List<String> = buildList {
    val count = cards.sumOf { it.quantity }
    val commanders = cards.filter { it.commander }.map { it.card }

    if (format.hasCommander) {
        if (count != format.size) add("$count cards instead of ${format.size}.")
        when {
            commanders.isEmpty() -> add("No commander chosen. Tap the star next to a card.")
            commanders.size > MAX_COMMANDERS -> add("Has ${commanders.size} commanders; the most allowed is two.")
            commanders.size == 2 && !canPair(commanders[0], commanders[1]) ->
                add("${commanders[0].name} and ${commanders[1].name} can't be commanders together.")
        }
        commanders.filterNot { it.canBeCommander(format) }.forEach { add("${it.name} can't be a commander.") }
        if (commanders.size == 1 && commanders[0].isBackground) {
            add("${commanders[0].name} needs a commander with “Choose a Background”.")
        }
        if (commanders.isNotEmpty()) {
            val identity = commanders.flatMap { it.colorIdentity.orEmpty().toList() }.toSet()
            cards.filter { item -> item.card.colorIdentity.orEmpty().any { it !in identity } }
                .forEach { add("${it.card.name} is outside your commander's colours.") }
        }
    } else if (count < format.size) {
        add("$count of at least ${format.size} cards.")
    }
    // Decks with a commander have no sideboard, so what's in one is only a list.
    val side = if (format.hasCommander) emptyList() else sideboard
    side.sumOf { it.quantity }.let { if (it > SIDEBOARD_SIZE) add("$it cards in the sideboard; the most is $SIDEBOARD_SIZE.") }

    // Different printings of a card count as the same card.
    (cards + side).groupBy { it.card.name }.forEach { (name, copies) ->
        val card = copies.first().card
        val legality = card.legalityIn(format)
        when (legality) {
            "banned" -> add("$name is banned in ${format.label}.")
            "not_legal" -> add("$name isn't legal in ${format.label}.")
        }
        val limit = card.ownCopyLimit() ?: if (format.hasCommander || legality == "restricted") 1 else 4
        val quantity = copies.sumOf { it.quantity }
        if (quantity > limit) add("$quantity copies of $name; the limit is $limit.")
    }
}

data class DeckStats(
    val lands: Int,
    val averageManaValue: Double,
    /** Non-land cards by mana value: index 0 to 6, then 7 and above. */
    val curve: List<Int>,
    val types: List<Pair<String, Int>>,
)

internal val TYPES = listOf("Creature", "Planeswalker", "Battle", "Instant", "Sorcery", "Artifact", "Enchantment", "Land")

/** The first type that fits, so each card counts once. A front-face land is always a land. */
val Card.mainType: String
    get() = if ("Land" in frontType) "Land" else TYPES.find { it in frontType } ?: "Other"

enum class DeckGrouping(val label: String) { TYPE("Type"), MANA_VALUE("Mana value") }

/** Splits a deck under headings: commanders first, lands last. */
fun deckGroups(cards: List<DeckCardItem>, by: DeckGrouping): List<Pair<String, List<DeckCardItem>>> {
    val (commanders, rest) = cards.partition { it.commander }
    val groups = when (by) {
        DeckGrouping.TYPE -> rest.groupBy { it.card.mainType }.toList()
            .sortedBy { (type, _) -> TYPES.indexOf(type).let { if (it < 0) TYPES.size else it } }
            .map { (type, items) -> (if (type == "Sorcery") "Sorceries" else if (type == "Other") type else type + "s") to items }
        DeckGrouping.MANA_VALUE -> rest.groupBy {
            if (it.card.mainType == "Land") 8 else (it.card.manaValue ?: 0.0).toInt().coerceIn(0, 7)
        }.toSortedMap().map { (value, items) ->
            (when (value) { 8 -> "Lands"; 7 -> "7+ mana"; else -> "$value mana" }) to items
        }
    }
    return (if (commanders.isEmpty()) emptyList() else listOf((if (commanders.size == 1) "Commander" else "Commanders") to commanders)) + groups
}

/** How often each colour appears in the deck's mana costs, in WUBRG order. Hybrid symbols count for both. */
fun manaSymbols(cards: List<DeckCardItem>): List<Pair<Char, Int>> = "WUBRG".map { colour ->
    colour to cards.sumOf { item ->
        Regex("\\{[^}]*$colour[^}]*\\}").findAll(item.card.manaCost.orEmpty()).count() * item.quantity
    }
}.filter { it.second > 0 }

/** The commander's colours, or failing that every colour in the deck, in WUBRG order. */
fun deckColours(cards: List<DeckCardItem>): String {
    val identity = cards.filter { it.commander }.ifEmpty { cards }.flatMap { it.card.colorIdentity.orEmpty().toList() }.toSet()
    return "WUBRG".filter { it in identity }
}

fun deckStats(cards: List<DeckCardItem>): DeckStats {
    val spells = cards.filter { it.card.mainType != "Land" }
    val spellCount = spells.sumOf { it.quantity }
    val curve = MutableList(8) { 0 }
    spells.forEach { curve[(it.card.manaValue ?: 0.0).toInt().coerceIn(0, 7)] += it.quantity }
    return DeckStats(
        lands = cards.sumOf { if (it.card.mainType == "Land") it.quantity else 0 },
        averageManaValue = if (spellCount == 0) 0.0
        else spells.sumOf { (it.card.manaValue ?: 0.0) * it.quantity } / spellCount,
        curve = curve,
        types = cards.groupBy { it.card.mainType }.map { (type, items) -> type to items.sumOf { it.quantity } }
            .sortedByDescending { it.second },
    )
}
