package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.DeckCardItem
import kotlin.random.Random

const val HAND_SIZE = 7

enum class Zone(val label: String) {
    LIBRARY("Library"), HAND("Hand"), FIELD("Battlefield"), GRAVEYARD("Graveyard"), EXILE("Exile"), COMMAND("Command zone"),
}

/** One copy of a card in a playtest. [id] tells copies apart. */
data class PlayCard(val id: Int, val card: Card, val foil: Boolean, val commander: Boolean, val tapped: Boolean = false, val casts: Int = 0, val token: Boolean = false) {
    val isLand get() = card.mainType == "Land"

    /** Instants and sorceries go to the graveyard once they're cast. */
    val stays get() = card.typeLine.orEmpty().substringBefore(" // ").let { "Instant" !in it && "Sorcery" !in it }

    /** What a commander costs on top for each time it was cast before. */
    val tax get() = if (commander) casts * 2 else 0
}

/**
 * A deck played alone to see how it runs. Every change gives a new one, so earlier ones can be gone back to.
 * It only moves cards. Following the rules is up to the player.
 */
data class Playtest(
    val zones: Map<Zone, List<PlayCard>>,
    /** 0 while the opening hand is being chosen. */
    val turn: Int = 0,
    val mulligans: Int = 0,
    /** Games with commanders are for more than two players: the first mulligan is free and everyone draws on their first turn. */
    val multiplayer: Boolean = false,
    val goingFirst: Boolean = true,
) {
    /** The library's first card is its top one. */
    operator fun get(zone: Zone) = zones[zone].orEmpty()

    /** Cards that go to the bottom for the mulligans taken. */
    val toBottom get() = (mulligans - if (multiplayer) 1 else 0).coerceIn(0, HAND_SIZE)

    fun shuffled(random: Random = Random) = copy(zones = zones + (Zone.LIBRARY to this[Zone.LIBRARY].shuffled(random)))

    fun draw(count: Int = 1) = copy(
        zones = zones + (Zone.HAND to this[Zone.HAND] + this[Zone.LIBRARY].take(count)) + (Zone.LIBRARY to this[Zone.LIBRARY].drop(count)),
    )

    fun mulligan(random: Random = Random) =
        copy(zones = zones + (Zone.LIBRARY to this[Zone.LIBRARY] + this[Zone.HAND]) + (Zone.HAND to emptyList()), mulligans = mulligans + 1)
            .shuffled(random).draw(HAND_SIZE)

    /** Keeps the hand but for [bottom], and starts the first turn. */
    fun keep(bottom: Set<Int>): Playtest {
        val (away, kept) = this[Zone.HAND].partition { it.id in bottom }
        val start = copy(zones = zones + (Zone.HAND to kept) + (Zone.LIBRARY to this[Zone.LIBRARY] + away), turn = 1)
        return if (multiplayer || !goingFirst) start.draw() else start
    }

    fun nextTurn() = copy(zones = zones + (Zone.FIELD to this[Zone.FIELD].map { it.copy(tapped = false) }), turn = turn + 1).draw()

    fun tap(id: Int) = copy(zones = zones + (Zone.FIELD to this[Zone.FIELD].map { if (it.id == id) it.copy(tapped = !it.tapped) else it }))

    /** Puts a card last in a zone, or first in the library if [onTop]. */
    fun move(id: Int, to: Zone, onTop: Boolean = false): Playtest {
        val (from, cards) = zones.entries.find { (_, cards) -> cards.any { it.id == id } } ?: return this
        val card = cards.first { it.id == id }
        val cast = from == Zone.COMMAND && to == Zone.FIELD
        val moved = card.copy(tapped = false, casts = card.casts + if (cast) 1 else 0)
        val left = zones + (from to cards - card)
        // Tokens are gone once they leave the battlefield.
        if (card.token && to != Zone.FIELD) return copy(zones = left)
        val there = left[to].orEmpty()
        return copy(zones = left + (to to if (onTop) listOf(moved) + there else there + moved))
    }

    fun make(token: Card) = copy(
        zones = zones + (Zone.FIELD to this[Zone.FIELD] + PlayCard((zones.values.flatten().maxOfOrNull { it.id } ?: -1) + 1, token, foil = false, commander = false, token = true)),
    )

    /** Plays a card to where it ends up. */
    fun play(id: Int): Playtest {
        val card = zones.values.flatten().find { it.id == id } ?: return this
        return move(id, if (card.stays) Zone.FIELD else Zone.GRAVEYARD)
    }

    companion object {
        fun start(deck: List<DeckCardItem>, multiplayer: Boolean, goingFirst: Boolean = true, random: Random = Random): Playtest {
            var id = 0
            val cards = deck.flatMap { item -> List(item.quantity) { PlayCard(id++, item.card, item.foil, item.commander) } }
            val (commanders, library) = cards.partition { it.commander }
            return Playtest(mapOf(Zone.COMMAND to commanders, Zone.LIBRARY to library), multiplayer = multiplayer, goingFirst = goingFirst)
                .shuffled(random).draw(HAND_SIZE)
        }
    }
}

/** The chances of each number of hits in [drawn] cards out of [size], of which [good] fit. */
fun drawChances(size: Int, good: Int, drawn: Int): List<Double> {
    fun choose(n: Int, k: Int): Double = if (k < 0 || k > n) 0.0 else (1..k).fold(1.0) { all, i -> all * (n - k + i) / i }
    val take = drawn.coerceAtMost(size)
    val all = choose(size, take)
    return (0..take).map { choose(good, it) * choose(size - good, take - it) / all }
}

/** How a deck's first turns tend to go, as chances from 0 to 1, before any mulligan. */
data class HandOdds(
    val lands: Double,
    val fewLands: Double,
    val goodLands: Double,
    val manyLands: Double,
    /** A spell for two mana or less in the opening hand. */
    val earlyPlay: Double,
    /** Three lands or more by the third turn. */
    val thirdLand: Double,
)

/** Null when there aren't enough cards for a hand. */
fun handOdds(deck: List<DeckCardItem>, multiplayer: Boolean, goingFirst: Boolean = true): HandOdds? {
    val library = deck.filter { !it.commander }
    val size = library.sumOf { it.quantity }
    if (size < HAND_SIZE) return null
    val lands = library.filter { it.card.mainType == "Land" }.sumOf { it.quantity }
    val early = library.filter { it.card.mainType != "Land" && (it.card.manaValue ?: 99.0) <= 2 }.sumOf { it.quantity }
    val hand = drawChances(size, lands, HAND_SIZE)
    return HandOdds(
        lands = HAND_SIZE.toDouble() * lands / size,
        fewLands = hand.take(2).sum(), goodLands = hand.subList(2, 5).sum(), manyLands = hand.drop(5).sum(),
        earlyPlay = 1 - drawChances(size, early, HAND_SIZE)[0],
        thirdLand = drawChances(size, lands, HAND_SIZE + if (multiplayer || !goingFirst) 3 else 2).drop(3).sum(),
    )
}
