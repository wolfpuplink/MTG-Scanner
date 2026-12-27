package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.DeckCardItem
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Something a score is made of. [tip] says how to get the missing points, if that's worth doing. */
data class ScorePart(val label: String, val points: Int, val max: Int, val detail: String, val tip: String? = null)

enum class ScoreKind(val label: String, val about: String) {
    POWER("Power", "How fast and strong the deck is. Higher isn't better, just stronger: aim for what your table plays."),
    MANA("Mana", "Whether you can cast your cards on time."),
    BALANCE("Balance", "Whether the deck has enough of what every deck needs."),
}

data class DeckScore(val kind: ScoreKind, val parts: List<ScorePart>) {
    val total get() = parts.sumOf { it.points }
    val word get() = if (kind == ScoreKind.POWER) when {
        total < 25 -> "Relaxed"
        total < 50 -> "Casual"
        total < 75 -> "Strong"
        else -> "Very strong"
    } else when {
        total < 50 -> "Needs work"
        total < 75 -> "Fair"
        total < 90 -> "Good"
        else -> "Excellent"
    }
    /** What would help most. */
    val tip get() = parts.filter { it.tip != null }.maxByOrNull { it.max - it.points }?.tip
}

/** How many cards a deck needs before scoring it says anything. */
fun cardsToScore(format: DeckFormat, cards: List<DeckCardItem>) =
    (ceil(format.size * 0.9).toInt() - cards.sumOf { it.quantity }).coerceAtLeast(0)

/**
 * Scores out of 100. The limits are rules of thumb, except for the number of lands. Power and balance are for
 * Commander only, as other formats have no common yardstick for them. [tags] is what each card does, by card id, or
 * null when that isn't known.
 */
fun deckScores(
    format: DeckFormat, cards: List<DeckCardItem>, tags: Map<String, List<CardTag>>?,
    bracket: BracketEstimate?, spellbook: SpellbookReport?,
): List<DeckScore> {
    if (cardsToScore(format, cards) > 0) return emptyList()
    return listOfNotNull(
        if (format == DeckFormat.COMMANDER && tags != null && bracket != null) powerScore(cards, tags, bracket, spellbook) else null,
        manaScore(format, cards, tags.orEmpty()),
        if (format == DeckFormat.COMMANDER && tags != null) balanceScore(cards, tags) else null,
    )
}

private val DeckCardItem.isLand get() = card.mainType == "Land"
private val DeckCardItem.mana get() = card.manaValue ?: 0.0
/** A spell with a land on its back. */
private val Card.landBehind get() = mainType != "Land" && "Land" in typeLine.orEmpty().substringAfter(" // ", "")
private fun List<DeckCardItem>.count(test: (DeckCardItem) -> Boolean) = sumOf { if (test(it)) it.quantity else 0 }
private fun Double.short() = String.format(Locale.UK, "%.1f", this)
private fun points(max: Int, share: Double) = (max * share.coerceIn(0.0, 1.0)).roundToInt()
private fun number(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

// ---------- Mana ----------

/** Frank Karsten's formulas for the number of lands, by average mana value and cheap ramp and card draw. */
internal fun landsNeeded(format: DeckFormat, averageMana: Double, cheapHelp: Int) =
    if (format.size == 100) 31.42 + 3.13 * averageMana - 0.28 * cheapHelp else 19.59 + 1.90 * averageMana - 0.28 * cheapHelp

fun manaScore(format: DeckFormat, cards: List<DeckCardItem>, tags: Map<String, List<CardTag>>): DeckScore {
    val spells = cards.filter { !it.isLand }
    val lands = cards.count { it.isLand } + 0.5 * cards.count { it.card.landBehind }
    val cheapHelp = spells.count { it.mana <= 2 && tags[it.card.id].orEmpty().any { t -> t == CardTag.RAMP || t == CardTag.DRAW } }
    val needed = landsNeeded(format, deckStats(cards).averageManaValue, cheapHelp).roundToInt()
    // One more or less makes little difference, and too few hurts more than too many.
    val off = lands - needed
    val landPart = ScorePart(
        "Lands", points(35, 1 - (abs(off) - 1).coerceAtLeast(0.0) / if (off < 0) 7 else 12), 35,
        "${if (lands % 1 == 0.0) lands.toInt().toString() else lands.short()} lands; about $needed suits these cards",
        when {
            off < -1 -> "Add about ${number(ceil(-off).toInt(), "land")}."
            off > 1 -> "You could swap about ${number(off.toInt(), "land")} for other cards."
            else -> null
        },
    )
    val count = spells.sumOf { it.quantity }.coerceAtLeast(1)
    val early = spells.count { it.mana <= 2 }
    val late = spells.count { it.mana >= 6 }
    val wanted = ceil(count * EARLY).toInt()
    val most = (count * LATE).toInt()
    return DeckScore(
        ScoreKind.MANA,
        listOf(
            landPart,
            colourPart(cards),
            ScorePart(
                "Early plays", points(15, early / (count * EARLY)), 15, "${number(early, "card")} for two mana or less; $wanted or more is good",
                if (early < wanted) "Add ${number(wanted - early, "card")} for two mana or less." else null,
            ),
            ScorePart(
                "Expensive cards", points(10, 1 - (late.toDouble() / count - LATE) / 0.18), 10, "$late for six mana or more; up to $most is fine",
                if (late > most) "Swap ${number(late - most, "card")} for six mana or more for something cheaper." else null,
            ),
        ),
    )
}

/** Shares of the cards that aren't lands. */
private const val EARLY = 0.28
private const val LATE = 0.12

private val BASICS = mapOf("Plains" to 'W', "Island" to 'U', "Swamp" to 'B', "Mountain" to 'R', "Forest" to 'G')
private val COLOUR_NAMES = mapOf('W' to "white", 'U' to "blue", 'B' to "black", 'R' to "red", 'G' to "green")
private val ADDS = Regex("""\badds? ([^.]*)""", RegexOption.IGNORE_CASE)
private val ANY_COLOUR = Regex("""any (one )?(color|type)|any combination of colors|chosen color|color identity""", RegexOption.IGNORE_CASE)
private val FETCHES = Regex("""search your library for ([^.]*?)\bcards?\b""", RegexOption.IGNORE_CASE)
private val SYMBOL = Regex("""\{([^}]+)\}""")

/** The colours a land gives, or can fetch, out of a deck's [colours]. */
internal fun landColours(land: Card, colours: Set<Char>): Set<Char> {
    val type = land.typeLine.orEmpty()
    val found = BASICS.filterKeys { it in type }.values.toMutableSet()
    val text = land.oracleText.orEmpty()
    ADDS.findAll(text).map { it.groupValues[1] }.forEach { added ->
        if (ANY_COLOUR.containsMatchIn(added)) return colours
        SYMBOL.findAll(added).forEach { symbol -> found += symbol.groupValues[1].filter { it in "WUBRG" }.toSet() }
    }
    FETCHES.findAll(text).map { it.groupValues[1] }.forEach { what ->
        val named = BASICS.filterKeys { it in what }.values
        if (named.isEmpty() && "land" in what) return colours
        found += named
    }
    return found.intersect(colours)
}

/** How many mana of which colours a cost asks for. Hybrid mana can be either, and what can be paid otherwise doesn't count. */
internal fun colourNeeds(card: Card): Map<Set<Char>, Int> =
    SYMBOL.findAll(card.manaCost.orEmpty().substringBefore(" // ")).map { it.groupValues[1] }
        .filter { symbol -> symbol.split("/").all { it.length == 1 && it[0] in "WUBRG" } }
        .map { symbol -> symbol.split("/").map { it[0] }.toSet() }
        .groupingBy { it }.eachCount()

/** For each spell, the chance that the lands you'd usually have by the turn it can be cast give its colours. */
private fun colourPart(cards: List<DeckCardItem>): ScorePart {
    val needs = cards.filter { !it.isLand }.map { it to colourNeeds(it.card) }.filter { it.second.isNotEmpty() }
    if (needs.isEmpty()) return ScorePart("Colours", 40, 40, "Nothing here needs coloured mana")
    val colours = needs.flatMap { it.second.keys.flatten() }.toSet()
    val library = cards.filter { !it.commander }
    val size = library.sumOf { it.quantity }
    val lands = library.filter { it.isLand }
    val landCount = lands.sumOf { it.quantity }
    val gives = lands.map { landColours(it.card, colours) to it.quantity }
    val byColour = HashMap<Char, MutableList<Pair<Double, Int>>>()
    val chances = needs.map { (item, need) ->
        val turn = item.mana.toInt().coerceIn(1, 7)
        val chance = need.minOf { (either, count) ->
            val seen = ceil((HAND_SIZE + turn) * landCount.toDouble() / size).toInt().coerceAtLeast(count).coerceAtMost(landCount)
            val good = gives.sumOf { (given, n) -> if (given.any { it in either }) n else 0 }
            (if (seen < count) 0.0 else drawChances(landCount, good, seen).drop(count).sum())
                .also { c -> either.forEach { byColour.getOrPut(it) { ArrayList() } += c to item.quantity } }
        }
        chance to item.quantity
    }
    fun List<Pair<Double, Int>>.average() = sumOf { it.first * it.second } / sumOf { it.second }
    val average = chances.average()
    val weakest = byColour.minBy { it.value.average() }.key
    return ScorePart(
        "Colours", points(40, (average - 0.6) / 0.35), 40,
        "The right colours are there about ${(average * 100).roundToInt()}% of the time",
        if (average < 0.93) "Add lands that give ${COLOUR_NAMES[weakest]}, such as ones with two colours." else null,
    )
}

// ---------- Balance ----------

private fun balanceScore(cards: List<DeckCardItem>, tags: Map<String, List<CardTag>>): DeckScore {
    fun part(role: Role, max: Int, label: String, what: String, vararg fits: CardTag): ScorePart {
        val have = cards.count { !it.isLand && tags[it.card.id].orEmpty().any { t -> t in fits } }
        val missing = role.guide - have
        return ScorePart(
            label, points(max, have.toDouble() / role.guide), max, "$have; around ${role.guide} is usual",
            if (missing > 0) "Add about $missing more ${what}." else null,
        )
    }
    return DeckScore(
        ScoreKind.BALANCE,
        listOf(
            part(Role.RAMP, 25, "Ramp", "ramp", CardTag.RAMP),
            part(Role.DRAW, 30, "Card draw", "card draw", CardTag.DRAW),
            part(Role.REMOVAL, 30, "Removal and counterspells", "removal or counterspells", CardTag.REMOVAL, CardTag.COUNTERSPELL),
            part(Role.WIPES, 15, "Board wipes", "board wipes", CardTag.BOARD_WIPE),
        ),
    )
}

// ---------- Power ----------

private fun powerScore(cards: List<DeckCardItem>, tags: Map<String, List<CardTag>>, bracket: BracketEstimate, spellbook: SpellbookReport?): DeckScore {
    fun has(item: DeckCardItem, vararg any: CardTag) = tags[item.card.id].orEmpty().any { it in any }
    val average = deckStats(cards).averageManaValue
    val changers = bracket.gameChangers.size
    // Finding a land is ramp.
    val tutors = cards.count { !it.isLand && has(it, CardTag.TUTOR) && !has(it, CardTag.RAMP) }
    val quickAnswers = cards.count { !it.isLand && it.mana <= 2 && has(it, CardTag.REMOVAL, CardTag.COUNTERSPELL) }
    val twoCard = spellbook?.combos.orEmpty().count { it.twoCard }
    val combos = spellbook?.combos.orEmpty().size
    return DeckScore(
        ScoreKind.POWER,
        listOf(
            ScorePart("Game Changers", points(25, changers / 6.0), 25, if (changers == 0) "None" else "$changers"),
            ScorePart(
                "Combos", if (twoCard > 0) 25 else if (combos > 0) (12 + 4 * (combos - 1)).coerceAtMost(20) else 0, 25,
                when {
                    spellbook == null -> "Couldn't be checked, so the real score may be higher"
                    combos == 0 -> "None"
                    twoCard > 0 -> "${number(combos, "combo")}, $twoCard with just two cards"
                    else -> number(combos, "combo")
                },
            ),
            ScorePart("Tutors", points(20, tutors / 8.0), 20, if (tutors == 0) "None" else "${number(tutors, "card")} that ${if (tutors == 1) "finds" else "find"} others"),
            ScorePart("Speed", points(20, (4 - average) / 2), 20, "Average mana value ${String.format(Locale.UK, "%.2f", average)}"),
            ScorePart("Cheap answers", points(10, quickAnswers / 10.0), 10, "${number(quickAnswers, "removal spell")} or counterspell${if (quickAnswers == 1) "" else "s"} for two mana or less"),
        ),
    )
}
