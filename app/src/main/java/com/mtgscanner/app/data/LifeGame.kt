package com.mtgscanner.app.data

import org.json.JSONArray
import org.json.JSONObject

const val MIN_PLAYERS = 2
const val MAX_PLAYERS = 6
const val LETHAL_POISON = 10
const val LETHAL_COMMANDER_DAMAGE = 21

// From here on a player is close to losing.
private const val LOW_LIFE = 5
private const val MUCH_POISON = 7
private const val MUCH_COMMANDER_DAMAGE = 16

val STARTING_LIFE = listOf(20, 25, 30, 40)

/** Who sits where, before a game starts. */
data class Seat(
    val name: String,
    val deckId: Long? = null,
    val deckName: String? = null,
    /** Two commanders, whose damage and tax count separately. */
    val partners: Boolean = false,
    /** A saved player, or null for a guest. */
    val playerId: Long? = null,
    /** Their colour, as an index. The one shown can differ, as no two seats share one. */
    val colour: Int? = null,
    /** The account of a friend who joined from their own phone, and the id of the deck they chose there. */
    val friendId: String? = null,
    val friendDeck: String? = null,
)

/** How many colours there are, and how many the app had at first, which is all that older versions know. */
const val SEAT_COLOURS = 12
const val FIRST_COLOURS = 6

/** A different colour for every seat. Players get their own where they can, first come first served. */
fun seatColours(seats: List<Seat>): List<Int> {
    val own = seats.mapIndexed { i, s -> s.colour?.takeIf { c -> c in 0 until SEAT_COLOURS && seats.take(i).none { it.colour == c } } }
    val free = ((0 until SEAT_COLOURS) - own.filterNotNull().toSet()).iterator()
    return own.map { it ?: free.next() }
}

data class Player(
    val seat: Seat,
    val life: Int,
    val poison: Int = 0,
    val experience: Int = 0,
    /** Times each commander was cast from the command zone. */
    val casts: List<Int> = listOf(0, 0),
    /** Damage taken from each commander: two entries for every seat, in order. */
    val damage: List<Int>,
    /** Left the game some other way, such as conceding or an empty library. */
    val left: Boolean = false,
    /** A card such as Platinum Angel keeps them in, whatever their life, poison and damage. They can still concede. */
    val cantLose: Boolean = false,
    /** Counts up with everyone who goes out, to tell who came where. Null while they're in. */
    val outAt: Int? = null,
    /** They've left the table, so they aren't in the next game. This one still counts for them. */
    val gone: Boolean = false,
) {
    fun damageFrom(seat: Int, commander: Int) = damage[seat * 2 + commander]

    /** What they lose the game to, or would if they could. */
    val lethal: String?
        get() = when {
            life <= 0 -> "No life left"
            poison >= LETHAL_POISON -> "Poisoned"
            damage.any { it >= LETHAL_COMMANDER_DAMAGE } -> "Commander damage"
            else -> null
        }

    /** Why the player is out, or null while they're still in. */
    val outBecause: String? get() = if (left) "Out" else if (cantLose) null else lethal

    /** What to look out for when they're close to losing. Their life comes last, as that's on show anyway. */
    val danger: String?
        get() = when {
            left || cantLose || lethal != null -> null
            poison >= MUCH_POISON -> "Poison $poison/$LETHAL_POISON"
            damage.max() >= MUCH_COMMANDER_DAMAGE -> "Commander ${damage.max()}/$LETHAL_COMMANDER_DAMAGE"
            life <= LOW_LIFE -> "Only $life life left"
            else -> null
        }
}

/** Extra mana the next cast from the command zone costs. */
fun commanderTax(casts: Int) = casts * 2

enum class GameResult(val label: String) { WIN("Win"), LOSS("Loss"), DRAW("Draw") }

/** How a game went for one player and their deck, either of which may not be known. */
data class GameOutcome(
    val result: GameResult,
    val deckId: Long? = null,
    val playerId: Long? = null,
    val opponents: String = "",
    /** For a friend's deck, which isn't on this phone. */
    val deckName: String? = null,
)

/** A result for a friend, to go on the record on their own phone. */
data class FriendOutcome(val friendId: String, val deckId: String?, val result: GameResult, val opponents: String)

data class LifeGame(
    val startingLife: Int, val players: List<Player>, val startedAt: Long,
    /** Null until used, and in games from versions of the app without them. */
    val extras: Extras? = null,
    /** The game before this one, if friends played it from their own phones. */
    val last: FinishedGame? = null,
    /** The seat at each place around the phone, once someone has moved. See [table]. */
    val places: List<Int>? = null,
) {
    /** The seat at each place: odd ones down the right side of the phone, even ones down the left. */
    val table: List<Int> get() = places?.takeIf { it.sorted() == players.indices.toList() } ?: players.indices.toList()

    fun swapPlaces(one: Int, other: Int) = copy(places = table.map { when (it) { one -> other; other -> one; else -> it } })

    /** Everyone sits where they did in [before], if it's the same people. */
    fun placedLike(before: LifeGame?): LifeGame {
        val names = seats.map { it.name }
        val then = before?.table?.map { names.indexOf(before.seats[it].name) } ?: return this
        return if (then.sorted() == players.indices.toList()) copy(places = then) else this
    }

    val seats get() = players.map { it.seat }
    /** Whether anything has been counted yet. */
    val started get() = players.map { it.copy(gone = false) } != newGame(seats, startingLife, startedAt).players
    /** The only player still in, if it has come to that. */
    val lastStanding: Int? get() = players.indices.singleOrNull { players[it].outBecause == null }

    private fun change(seat: Int, edit: (Player) -> Player) =
        copy(players = players.mapIndexed { i, p -> if (i == seat) edit(p) else p }).settled()

    /** Notes who has just gone out, and forgets it for those who are back in. */
    fun settled(): LifeGame {
        val next = (players.mapNotNull { it.outAt }.maxOrNull() ?: 0) + 1
        return copy(players = players.map { it.copy(outAt = if (it.outBecause == null) null else it.outAt ?: next) })
    }

    /** Where someone who's out came, behind all who are in or went out later. Null while they're in. */
    fun placeOf(seat: Int): Int? = players[seat].outAt?.let { mine ->
        // Nobody who's out has won, even when nobody is left.
        (1 + players.count { it.outAt == null || it.outAt > mine }).coerceAtLeast(2)
    }

    fun changeLife(seat: Int, by: Int) = change(seat) { it.copy(life = it.life + by) }
    fun changePoison(seat: Int, by: Int) = change(seat) { it.copy(poison = (it.poison + by).coerceAtLeast(0)) }
    fun changeExperience(seat: Int, by: Int) = change(seat) { it.copy(experience = (it.experience + by).coerceAtLeast(0)) }
    fun changeCasts(seat: Int, commander: Int, by: Int) = change(seat) { it.copy(casts = it.casts.add(commander, by)) }
    fun setColour(seat: Int, colour: Int) = change(seat) { it.copy(seat = it.seat.copy(colour = colour)) }
    fun setCantLose(seat: Int, on: Boolean) = change(seat) { it.copy(cantLose = on) }
    fun setGone(seat: Int) = change(seat) { it.copy(gone = true) }
    fun setLeft(seat: Int, left: Boolean) = change(seat) { it.copy(left = left) }

    /** Commander damage costs life too. Taking some back returns it. */
    fun changeDamage(seat: Int, from: Int, commander: Int, by: Int) = change(seat) {
        val damage = it.damage.add(from * 2 + commander, by)
        it.copy(damage = damage, life = it.life - (damage.sum() - it.damage.sum()))
    }

    /** New names and decks for a game that carries on. */
    fun withSeats(seats: List<Seat>) = copy(players = players.zip(seats) { p, s -> p.copy(seat = s) })

    /** Who's still at the table. */
    val stayed: List<Int> get() = players.indices.filter { !players[it].gone }

    /** The next game, for the seats in [staying]. */
    fun reset(now: Long, staying: List<Int> = stayed): LifeGame {
        if (staying.size == players.size) return newGame(seats, startingLife, now).copy(places = places)
        val kept = staying.map { seats[it] }
        // Until someone takes the place, as nobody plays alone.
        val filled = kept + (1..MIN_PLAYERS).map { "Player $it" }.filter { name -> kept.none { it.name == name } }.take((MIN_PLAYERS - kept.size).coerceAtLeast(0)).map { Seat(it) }
        val next = newGame(filled, startingLife, now)
        if (places == null || kept.size <= 2) return next
        // The others stay in the same order around the table.
        val around = turnOrder().filter { it in staying }.map(staying::indexOf)
        return next.copy(places = turnOrder(kept.size).zip(around).sortedBy { it.first }.map { it.second })
    }

    /**
     * The next game, which knows how this one ended. It starts once everyone has seen that. [stop] is for when the
     * host wants to change who plays first.
     */
    fun finish(winner: Int?, now: Long, staying: List<Int> = stayed, stop: Boolean = false): LifeGame {
        val wins = seats.mapIndexed { i, s ->
            val before = last?.let { l -> l.wins.getOrNull(l.game.seats.indexOfFirst { it.name == s.name }) } ?: 0
            if (i == winner) before + 1 else before
        }
        // The wait for everyone to be ready isn't part of the game.
        val began = maxOf(startedAt, last?.seen?.values?.maxOrNull() ?: 0)
        return reset(now, staying).copy(last = FinishedGame(copy(extras = null, last = null), winner, began, now, wins, stopped = stop))
    }

    /** Someone has left before anything was counted, so it goes on without them. */
    fun withoutGone(now: Long) = reset(now).copy(last = last)
    /** The host has finished changing who plays, or doesn't want to after all. */
    fun carryOn() = copy(last = last?.copy(stopped = false))

    /** Friends who follow this on their own phones. Those who only played the last game still get to see how it ended. */
    val phones: List<String> get() = (seats + last?.let { l -> l.game.players.filter { !it.gone }.map { it.seat } }.orEmpty()).mapNotNull { it.friendId }.distinct()

    /** [who] has seen how the last game ended. */
    fun seenLast(who: String, now: Long) = copy(last = last?.let { it.copy(seen = it.seen + (who to now)) })
    /** Carries on without those who haven't. */
    fun dontWait() = copy(last = last?.copy(skipped = true))
    /** The seats, or null for the host's phone, that haven't seen yet how the last game ended. */
    fun waitingFor(host: String): List<Int?> {
        val seen = last?.takeIf { !it.skipped }?.seen ?: return emptyList()
        return (if (host in seen) emptyList() else listOf<Int?>(null)) + seats.indices.filter { i -> seats[i].friendId.let { it != null && it !in seen } }
    }

    /** A result for each saved player and deck. No [winner] means a draw. */
    fun outcomes(winner: Int?): List<GameOutcome> = players.mapIndexedNotNull { i, p ->
        if (p.seat.deckId == null && p.seat.playerId == null) null
        else {
            GameOutcome(
                result(i, winner), p.seat.deckId, p.seat.playerId, opponents(i), p.seat.deckName.takeIf { p.seat.friendId != null },
            )
        }
    }

    fun friendOutcomes(winner: Int?): List<FriendOutcome> = seats.mapIndexedNotNull { i, s ->
        s.friendId?.let { FriendOutcome(it, s.friendDeck, result(i, winner), opponents(i)) }
    }

    private fun result(seat: Int, winner: Int?) =
        when (winner) { null -> GameResult.DRAW; seat -> GameResult.WIN; else -> GameResult.LOSS }

    private fun opponents(seat: Int) =
        seats.filterIndexed { other, _ -> other != seat }.joinToString { s -> s.name + s.deckName?.let { " ($it)" }.orEmpty() }

    fun toJson(): String = JSONObject()
        .put("startingLife", startingLife).put("startedAt", startedAt)
        .put("players", JSONArray(players.map {
            JSONObject().put("name", it.seat.name).put("deckId", it.seat.deckId).put("deckName", it.seat.deckName)
                .put("playerId", it.seat.playerId).put("colour", it.seat.colour?.rem(FIRST_COLOURS)).put("newColour", it.seat.colour)
                .put("partners", it.seat.partners)
                .put("friendId", it.seat.friendId).put("friendDeck", it.seat.friendDeck)
                .put("life", it.life).put("poison", it.poison).put("experience", it.experience).put("casts", JSONArray(it.casts))
                .put("damage", JSONArray(it.damage)).put("left", it.left).put("cantLose", it.cantLose).put("outAt", it.outAt).put("gone", it.gone)
        }))
        .put("extras", extras?.toJson()).put("last", last?.toJson()).put("places", places?.let(::JSONArray)).toString()

    companion object {
        fun newGame(seats: List<Seat>, startingLife: Int, now: Long) =
            LifeGame(startingLife, seats.map { Player(it, startingLife, damage = List(seats.size * 2) { 0 }) }, now)

        fun fromJson(json: String): LifeGame {
            val o = JSONObject(json)
            fun ints(a: JSONArray) = List(a.length(), a::getInt)
            val players = o.getJSONArray("players")
            return LifeGame(
                o.getInt("startingLife"),
                List(players.length()) { i ->
                    val p = players.getJSONObject(i)
                    Player(
                        Seat(
                            p.getString("name"), if (p.has("deckId")) p.getLong("deckId") else null,
                            if (p.has("deckName")) p.getString("deckName") else null, p.getBoolean("partners"),
                            if (p.has("playerId")) p.getLong("playerId") else null, listOf("newColour", "colour").find(p::has)?.let(p::getInt),
                            if (p.has("friendId")) p.getString("friendId") else null, if (p.has("friendDeck")) p.getString("friendDeck") else null,
                        ),
                        p.getInt("life"), p.getInt("poison"), p.getInt("experience"),
                        ints(p.getJSONArray("casts")), ints(p.getJSONArray("damage")), p.getBoolean("left"), p.optBoolean("cantLose"),
                        if (p.has("outAt")) p.getInt("outAt") else null, p.optBoolean("gone"),
                    )
                },
                o.getLong("startedAt"), o.optJSONObject("extras")?.let(Extras::fromJson),
                o.optJSONObject("last")?.let(FinishedGame::fromJson), o.optJSONArray("places")?.let(::ints),
            )
        }
    }
}

/** Adds what [local] and [online] each counted since they were both [agreed]. A new game replaces the old one. */
fun mergeGames(agreed: LifeGame, local: LifeGame, online: LifeGame): LifeGame {
    if (local.startedAt != agreed.startedAt) return local
    if (online.startedAt != agreed.startedAt || online.players.size != agreed.players.size) return online
    fun <T> pick(a: T, l: T, o: T) = if (l != a) l else o
    fun sum(a: Int, l: Int, o: Int) = o + l - a
    fun count(a: Int, l: Int, o: Int) = sum(a, l, o).coerceAtLeast(0)
    fun counts(a: List<Int>, l: List<Int>, o: List<Int>) = o.mapIndexed { i, n -> count(a[i], l[i], n) }
    return online.copy(players = online.players.mapIndexed { i, o ->
        val a = agreed.players[i]
        val l = local.players[i]
        Player(
            pick(a.seat, l.seat, o.seat), sum(a.life, l.life, o.life), count(a.poison, l.poison, o.poison),
            count(a.experience, l.experience, o.experience), counts(a.casts, l.casts, o.casts), counts(a.damage, l.damage, o.damage),
            pick(a.left, l.left, o.left), pick(a.cantLose, l.cantLose, o.cantLose),
            // Older versions of the app leave it out.
            pick(a.outAt, l.outAt, o.outAt) ?: o.outAt ?: l.outAt,
            pick(a.gone, l.gone, o.gone),
        )
    }, extras = mergeExtras(agreed.extras, local.extras, online.extras), last = mergeLast(agreed.last, local.last, online.last),
        // Older versions of the app leave it out.
        places = pick(agreed.places, local.places, online.places) ?: local.places,
    ).settled()
}

/** How a game with friends ended, for everyone to see on their own phone. */
data class FinishedGame(
    val game: LifeGame,
    /** The winner's seat, or null after a draw. */
    val winner: Int?,
    val began: Long, val ended: Long,
    /** Games won since these people sat down, this one included, by seat. */
    val wins: List<Int>,
    /** The accounts that have seen it, and when. */
    val seen: Map<String, Long> = emptyMap(),
    /** The host didn't want to wait for the others. */
    val skipped: Boolean = false,
    /** The host is changing who plays, so there's no next game yet. */
    val stopped: Boolean = false,
) {
    val minutes: Int get() = ((ended - began).coerceAtLeast(0) / 60_000).toInt()
    /** Commander damage that [seat] did to the others. */
    fun damageBy(seat: Int) = game.players.sumOf { it.damageFrom(seat, 0) + it.damageFrom(seat, 1) }

    fun toJson(): JSONObject = JSONObject().put("game", JSONObject(game.toJson())).put("winner", winner).put("began", began).put("ended", ended)
        .put("wins", JSONArray(wins)).put("seen", JSONObject(seen)).put("skipped", skipped).put("stopped", stopped)

    companion object {
        fun fromJson(o: JSONObject): FinishedGame {
            val seen = o.getJSONObject("seen")
            return FinishedGame(
                LifeGame.fromJson(o.getJSONObject("game").toString()), if (o.has("winner")) o.getInt("winner") else null, o.getLong("began"), o.getLong("ended"),
                o.getJSONArray("wins").let { a -> List(a.length(), a::getInt) }, seen.keys().asSequence().associateWith(seen::getLong), o.getBoolean("skipped"), o.optBoolean("stopped"),
            )
        }
    }
}

/** What's seen stays seen. Versions of the app that don't know of it leave it out. */
private fun mergeLast(agreed: FinishedGame?, local: FinishedGame?, online: FinishedGame?): FinishedGame? =
    if (local == null || online == null || local.ended != online.ended) online ?: local
    else online.copy(seen = local.seen + online.seen, skipped = local.skipped || online.skipped, stopped = if (local.stopped != agreed?.stopped) local.stopped else online.stopped)

private fun List<Int>.add(index: Int, by: Int) = mapIndexed { i, n -> if (i == index) (n + by).coerceAtLeast(0) else n }

/** 1st, 2nd and so on. */
fun ordinal(n: Int) = "$n" + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}

data class GameRecord(val wins: Int, val losses: Int, val draws: Int) {
    val games get() = wins + losses + draws
    /** Wins out of all games, draws included. */
    val winRate get() = if (games == 0) 0 else Math.round(wins * 100f / games)
    val short get() = "$wins–$losses" + if (draws > 0) "–$draws" else ""
}
