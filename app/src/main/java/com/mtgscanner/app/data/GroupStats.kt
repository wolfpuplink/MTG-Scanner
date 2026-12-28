package com.mtgscanner.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/**
 * Someone's part in a playgroup's game. [person] is their account's id, or [guest] of their name for those without one.
 * [deck] is the id the deck has in its owner's account, as names change.
 */
data class GroupSeat(val person: String, val name: String, val deck: String?, val deckName: String?, val result: GameResult)

data class GroupGame(val id: String, val at: Long, /** Whose phone it was counted on. */ val by: String, val seats: List<GroupSeat>) {
    val winner get() = seats.find { it.result == GameResult.WIN }
}

private const val GUEST = "name:"
fun guest(name: String) = GUEST + name.trim().lowercase()

fun seatsToJson(seats: List<GroupSeat>): String = JSONArray(
    seats.map { JSONObject().put("person", it.person).put("name", it.name).put("deck", it.deck).put("deckName", it.deckName).put("result", it.result.name) },
).toString()

/** Null for what this version of the app can't read. */
fun seatsFromJson(json: String): List<GroupSeat>? = runCatching {
    val seats = JSONArray(json)
    List(seats.length()) { i ->
        seats.getJSONObject(i).let {
            GroupSeat(
                it.getString("person"), it.getString("name").take(40), it.optString("deck").ifEmpty { null }, it.optString("deckName").take(60).ifEmpty { null },
                GameResult.valueOf(it.getString("result")),
            )
        }
    }.takeIf { it.isNotEmpty() }
}.getOrNull()

/**
 * A finished game as a playgroup keeps it. [mySeat] is the user's own, if they played. [deckIds] are the accounts' ids of
 * the decks on this phone.
 */
fun groupSeats(game: LifeGame, winner: Int?, me: String, mySeat: Int?, deckIds: Map<Long, String>): List<GroupSeat> =
    game.seats.mapIndexed { i, s ->
        GroupSeat(
            s.friendId ?: if (i == mySeat) me else guest(s.name), s.name, if (s.friendId != null) s.friendDeck else s.deckId?.let(deckIds::get), s.deckName,
            when (winner) { null -> GameResult.DRAW; i -> GameResult.WIN; else -> GameResult.LOSS },
        )
    }

enum class Period(val label: String) {
    ALL("All time"), YEAR("This year"), MONTH("This month");

    fun start(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Long = when (this) {
        ALL -> 0
        YEAR -> today.withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()
        MONTH -> today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }
}

data class GroupDeck(val owner: String, val ownerName: String, val name: String, val record: GameRecord)

/** How someone did in games with one other. The rest of those games went to somebody else, or nobody. */
data class Rival(val person: String, val name: String, val games: Int, val won: Int, val lost: Int)

data class GroupPlayer(val person: String, val name: String, val record: GameRecord, val decks: List<GroupDeck>, val rivals: List<Rival>) {
    val ranked get() = record.games >= RANKED_FROM
}

data class GroupStats(val games: Int, val players: List<GroupPlayer>, val decks: List<GroupDeck>)

/** With fewer games, a win rate says little. */
const val RANKED_FROM = 3

private fun List<GameResult>.record() = GameRecord(count { it == GameResult.WIN }, count { it == GameResult.LOSS }, count { it == GameResult.DRAW })
private val BEST = compareByDescending<GameRecord> { it.games >= RANKED_FROM }
    .thenByDescending { if (it.games == 0) 0.0 else it.wins.toDouble() / it.games }.thenByDescending { it.wins }.thenBy { it.games }

/** [members] are the names of those in the group by id. A guest counts as the member of the same name, as they may have joined since. */
fun groupStats(games: List<GroupGame>, members: Map<String, String>): GroupStats {
    val byName = members.entries.groupBy { guest(it.value) }.filterValues { it.size == 1 }.mapValues { it.value.single().key }
    val latest = games.sortedByDescending { it.at }
    val played = latest.map { game ->
        val there = game.seats.map { it.person }.toMutableSet()
        game.seats.map { seat ->
            // Unless that member was there as well.
            val member = byName[seat.person]?.takeIf { there.add(it) }
            if (member != null) seat.copy(person = member) else seat
        }
    }
    // Members go by their name of today, and others by the one they last played under.
    val names = HashMap(members)
    played.flatten().forEach { names.putIfAbsent(it.person, it.name) }
    fun name(person: String) = names.getValue(person)

    val decks = played.flatten().filter { it.deckName != null }.groupBy { it.person to (it.deck ?: it.deckName!!.trim().lowercase()) }
        .map { (key, seats) -> GroupDeck(key.first, name(key.first), seats.first().deckName!!, seats.map { it.result }.record()) }
        .sortedWith(compareBy(BEST) { d: GroupDeck -> d.record }.thenBy { it.name.lowercase() })
    val players = played.flatten().groupBy { it.person }.map { (person, seats) ->
        val rivals = played.filter { game -> game.any { it.person == person } }
            .flatMap { game -> val mine = game.first { it.person == person }; game.filter { it.person != person }.distinctBy { it.person }.map { mine to it } }
            .groupBy { it.second.person }
            .map { (other, met) ->
                Rival(other, name(other), met.size, met.count { it.first.result == GameResult.WIN }, met.count { it.second.result == GameResult.WIN })
            }.sortedWith(compareByDescending<Rival> { it.games }.thenBy { it.name.lowercase() })
        GroupPlayer(person, name(person), seats.map { it.result }.record(), decks.filter { it.owner == person }, rivals)
    }.sortedWith(compareBy(BEST) { p: GroupPlayer -> p.record }.thenBy { it.name.lowercase() })
    return GroupStats(games.size, players, decks)
}
