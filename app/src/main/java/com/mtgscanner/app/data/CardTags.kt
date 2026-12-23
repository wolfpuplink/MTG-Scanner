package com.mtgscanner.app.data

import com.squareup.moshi.JsonReader
import okio.BufferedSource

/**
 * What a card does. [slugs] are tags from Scryfall's community tagging project, sub-tags included.
 * The order is the order they're shown in. Raise [TAGS_VERSION] after changing any slugs.
 */
enum class CardTag(val label: String, vararg val slugs: String) {
    LIFEGAIN("Lifegain", "lifegain", "lifegain-matters"),
    MILL("Mill", "mill"),
    TOKENS("Tokens", "repeatable-token-generator", "synergy-token"),
    COUNTERS(
        "Counters", "gives-p1-p1-counters", "gains-p1-p1-counters", "p1-p1-counters-matter", "counters-matter",
        "synergy-proliferate", "repeatable-proliferate",
    ),
    REMOVAL("Removal", "spot-removal"),
    BOARD_WIPE("Board wipe", "sweeper"),
    COUNTERSPELL("Counterspell", "counterspell"),
    RAMP("Ramp", "ramp"),
    DRAW("Card draw", "draw"),
    TUTOR("Tutor", "tutor"),
    BURN("Burn", "burn"),
    SACRIFICE("Sacrifice", "sacrifice-outlet", "sacrifice-matters"),
    GRAVEYARD("Graveyard", "recursion"),
    DISCARD("Discard", "discard"),
    BLINK("Blink", "flicker"),
    LANDFALL("Landfall", "landfall"),
    THEFT("Theft", "theft"),
    COPY("Copy", "copy"),
    SPELLS("Spellslinger", "synergy-instant"),
    ARTIFACTS("Artifact synergy", "synergy-artifact"),
    ENCHANTMENTS("Enchantment synergy", "synergy-enchantment"),
    EQUIPMENT("Equipment synergy", "synergy-equipment"),
    TYPAL("Creature type synergy", "typal"),
    PROTECTION("Protection", "protection"),
    BUFF("Buff", "anthem", "combat-trick"),
    EVASION("Evasion", "evasion"),
}

const val TAGS_VERSION = 1

/** Reminder text explains rules. "Creates" is left out because it's usually another player who gets the token. */
private val REMINDER = Regex("""\([^)]*\)""")
private val MAKES_TOKENS = Regex("""\bcreate\b[^.]*\btokens?\b""", RegexOption.IGNORE_CASE)

/** A card's tags, given the ones stored for it. Scryfall has no tag for making tokens just once, so the text decides. */
fun cardTags(card: Card, stored: String?): List<CardTag> {
    val names = stored.orEmpty().split(",").toSet()
    return CardTag.entries.filter {
        it.name in names ||
            (it == CardTag.TOKENS && MAKES_TOKENS.containsMatchIn(card.oracleText.orEmpty().replace(REMINDER, "")))
    }
}

/** Reads Scryfall's tag file, one JSON object per line, into the [CardTag] names of each card by oracle id. */
fun readCardTags(source: BufferedSource): Map<String, String> {
    class Tag(val children: List<String>, val cards: List<String>)

    val byId = HashMap<String, Tag>()
    val idBySlug = HashMap<String, String>()
    // The same ids come up over and over, so keep one string for each.
    val ids = HashMap<String, String>()
    val reader = JsonReader.of(source).apply { isLenient = true }

    fun strings(): List<String> = buildList {
        reader.beginArray()
        while (reader.hasNext()) add(reader.nextString())
        reader.endArray()
    }

    while (reader.peek() != JsonReader.Token.END_DOCUMENT) {
        var id = ""
        var slugs = emptyList<String>()
        var children = emptyList<String>()
        val cards = ArrayList<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "id" -> id = reader.nextString()
                "slug" -> slugs = slugs + reader.nextString()
                "aliases" -> slugs = slugs + strings()
                "child_ids" -> children = strings()
                "taggings" -> {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            if (reader.nextName() == "oracle_id") reader.nextString().let { cards += ids.getOrPut(it) { it } }
                            else reader.skipValue()
                        }
                        reader.endObject()
                    }
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        byId[id] = Tag(children, cards)
        slugs.forEach { idBySlug.putIfAbsent(it, id) }
    }

    val names = HashMap<String, MutableList<String>>()
    CardTag.entries.forEach { tag ->
        val seen = HashSet<String>()
        val cards = HashSet<String>()
        fun visit(id: String) {
            if (!seen.add(id)) return
            byId[id]?.let { cards += it.cards; it.children.forEach(::visit) }
        }
        tag.slugs.forEach { slug -> idBySlug[slug]?.let(::visit) }
        cards.forEach { names.getOrPut(it) { mutableListOf() } += tag.name }
    }
    return names.mapValues { it.value.joinToString(",") }
}

/** Ready-made names for deck tags. People can add their own. */
val DECK_TAGS = listOf(
    "Aggro", "Aristocrats", "Artifacts", "Blink", "Burn", "Clones", "Combo", "Control", "Counters", "Discard",
    "Enchantress", "Equipment", "Graveyard", "Group hug", "Landfall", "Lifegain", "Mill", "Poison", "Ramp",
    "Sacrifice", "Spellslinger", "Stax", "Superfriends", "Theft", "Tokens", "Typal", "Voltron", "Wheels",
)

private val DECK_TAG_FOR = mapOf(
    CardTag.LIFEGAIN to "Lifegain", CardTag.MILL to "Mill", CardTag.TOKENS to "Tokens", CardTag.COUNTERS to "Counters",
    CardTag.BURN to "Burn", CardTag.SACRIFICE to "Sacrifice", CardTag.GRAVEYARD to "Graveyard",
    CardTag.DISCARD to "Discard", CardTag.BLINK to "Blink", CardTag.LANDFALL to "Landfall", CardTag.THEFT to "Theft",
    CardTag.COPY to "Clones", CardTag.SPELLS to "Spellslinger", CardTag.ARTIFACTS to "Artifacts",
    CardTag.ENCHANTMENTS to "Enchantress", CardTag.EQUIPMENT to "Equipment", CardTag.TYPAL to "Typal",
)

/** Deck tags that enough of the deck's cards point to, strongest first. Takes the tags of each copy. */
fun suggestedDeckTags(cards: List<List<CardTag>>): List<String> = cards.flatten().groupingBy { it }.eachCount()
    .filter { (tag, count) -> tag in DECK_TAG_FOR && count >= 8 }
    .entries.sortedByDescending { it.value }.take(4).map { DECK_TAG_FOR.getValue(it.key) }
