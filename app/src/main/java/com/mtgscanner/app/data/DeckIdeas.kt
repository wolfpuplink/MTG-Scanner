package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.db.DeckCardItem

/** A job most Commander decks need done. [guide] is a common rule of thumb, not a rule. */
enum class Role(val label: String, val guide: Int, val query: String) {
    LANDS("Lands", 37, "t:land -t:basic"),
    RAMP("Ramp", 10, "otag:ramp -t:land"),
    DRAW("Card draw", 10, "otag:draw -t:land"),
    REMOVAL("Removal", 10, "otag:spot-removal -t:land"),
    WIPES("Board wipes", 3, "otag:board-wipe -t:land"),
}

data class RoleCount(val role: Role, val count: Int) {
    val missing get() = (role.guide - count).coerceAtLeast(0)
}

data class Suggestion(
    val card: Card,
    /** A copy that no deck is using. */
    val spare: CardWithQuantity?,
    val owned: Boolean,
)

data class SuggestionGroup(val title: String, val why: String, val cards: List<Suggestion>)

/** Grows as answers arrive. */
data class DeckIdeas(
    val roles: List<RoleCount> = emptyList(),
    val groups: List<SuggestionGroup> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
)

/** Something a deck can be built around. [query] finds cards that suit it. */
data class Theme(val title: String, val query: String)

private val THEMES = listOf(
    """\+1/\+1 counter""" to Theme("+1/+1 counters", "o:\"+1/+1 counter\""),
    """proliferate""" to Theme("Proliferate", "o:proliferate"),
    """landfall|land (you control )?enters""" to Theme("Landfall", "keyword:landfall"),
    """equipment|equipped""" to Theme("Equipment", "(t:equipment or otag:synergy-equipment)"),
    """\bauras?\b|enchanted creature""" to Theme("Auras", "t:aura"),
    """instant (or|and) sorcery|noncreature spell|magecraft""" to Theme("Instants and sorceries", "otag:synergy-instant"),
    """sacrifice (a|an|another|one|two|x)\b|whenever you sacrifice""" to
        Theme("Sacrifice", "(otag:sacrifice-outlet or otag:synergy-sacrifice)"),
    """gain(ed|s)? (\w+ )?life""" to Theme("Life gain", "otag:synergy-lifegain"),
    """from (your|a) graveyard""" to Theme("Graveyard", "(otag:reanimate or otag:self-mill)"),
    """exile .{0,60}return (it|that card|them|those cards)""" to Theme("Blink", "otag:blink"),
    """create .{0,60}tokens?""" to Theme("Tokens", "(otag:synergy-token or otag:repeatable-token-generator)"),
    """\bartifacts?\b""" to Theme("Artifacts", "otag:synergy-artifact"),
    """\benchantments?\b""" to Theme("Enchantments", "otag:synergy-enchantment"),
).map { (pattern, theme) -> Regex(pattern, RegexOption.IGNORE_CASE) to theme }

private fun subtypes(card: Card): List<String> =
    card.typeLine.orEmpty().substringBefore(" // ").takeIf { "Creature" in it }
        ?.substringAfter("—", "")?.trim()?.split(" ")?.filter { it.isNotEmpty() }.orEmpty()

/** What the commander's text and the deck's creatures point to: at most one creature type and two others. */
fun deckThemes(cards: List<DeckCardItem>): List<Theme> {
    val text = cards.filter { it.commander }.joinToString("\n") { it.card.oracleText.orEmpty() }
        .replace(Regex("""\([^)]*\)"""), "") // Reminder text explains rules, not the deck.
    fun named(type: String): Boolean {
        val plural = if (type.endsWith("f")) type.dropLast(1) + "ves" else type + "s"
        return Regex("""\b($type|$plural)\b""").containsMatchIn(text)
    }
    val counts = cards.flatMap { item -> subtypes(item.card).map { it to item.quantity } }
        .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
    val tribe = counts.keys.filter(::named).maxByOrNull { counts.getValue(it) }
        ?: counts.filter { (type, n) -> type != "Human" && n >= 10 }.maxByOrNull { it.value }?.key
    val tribal = tribe?.let { Theme("$it cards", "(t:\"$it\" or o:\"$it\")") }
    return listOfNotNull(tribal) + THEMES.filter { (pattern, _) -> pattern.containsMatchIn(text) }.map { it.second }.take(2)
}

/** Scryfall searches may be at most 1,000 characters long. */
internal fun nameQueries(names: List<String>, prefix: String, limit: Int = 900): List<String> {
    val queries = mutableListOf<String>()
    var current = ""
    names.forEach { name ->
        val term = "!\"${name.replace("\"", "")}\""
        if (current.isNotEmpty() && prefix.length + current.length + term.length + 7 > limit) {
            queries += "$prefix ($current)"
            current = ""
        }
        current = if (current.isEmpty()) term else "$current or $term"
    }
    if (current.isNotEmpty()) queries += "$prefix ($current)"
    return queries
}
