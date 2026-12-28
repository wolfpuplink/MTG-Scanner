package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.CardWithQuantity

val RARITIES = listOf("Common", "Uncommon", "Rare", "Mythic")
const val COLOURLESS = 'C'

/** Narrows the collection. Within a group any choice will do; every group with a choice has to fit. */
data class CardFilter(
    /** Letters from WUBRG, or [COLOURLESS]. */
    val colours: Set<Char> = emptySet(),
    val multicolour: Boolean = false,
    /** 7 stands for 7 and above. Lands never match. */
    val manaValues: Set<Int> = emptySet(),
    val types: Set<String> = emptySet(),
    val rarities: Set<String> = emptySet(),
    val foil: Boolean = false,
    val tags: Set<CardTag> = emptySet(),
    /** What the owner noted. The last two hold [Condition] and [Language] keys. */
    val labels: Set<String> = emptySet(),
    val conditions: Set<String> = emptySet(),
    val languages: Set<String> = emptySet(),
) {
    val count: Int
        get() = colours.size + manaValues.size + types.size + rarities.size + tags.size + labels.size + conditions.size + languages.size +
            (if (multicolour) 1 else 0) + (if (foil) 1 else 0)

    fun matches(item: CardWithQuantity, cardTags: List<CardTag>, extras: CardExtras? = null): Boolean {
        val card = item.card
        val identity = card.colorIdentity.orEmpty()
        return (colours.isEmpty() || identity.any { it in colours } || (COLOURLESS in colours && identity.isEmpty())) &&
            (!multicolour || identity.length > 1) &&
            (manaValues.isEmpty() || (card.mainType != "Land" && (card.manaValue ?: 0.0).toInt().coerceIn(0, 7) in manaValues)) &&
            (types.isEmpty() || types.any { it in card.typeLine.orEmpty() }) &&
            (rarities.isEmpty() || card.rarity in rarities) &&
            (!foil || item.foil) &&
            (tags.isEmpty() || cardTags.any { it in tags }) &&
            (labels.isEmpty() || extras?.labels.orEmpty().any { it in labels }) &&
            ((conditions.isEmpty() && languages.isEmpty()) || extras?.details.orEmpty().any {
                it.foil == item.foil && (conditions.isEmpty() || it.condition in conditions) && (languages.isEmpty() || it.language in languages)
            })
    }
}

/** Finds words in the name or type line, so "elf" also finds every Elf. */
fun Card.matchesText(text: String): Boolean =
    text.isBlank() || name.contains(text.trim(), ignoreCase = true) || typeLine.orEmpty().contains(text.trim(), ignoreCase = true)
