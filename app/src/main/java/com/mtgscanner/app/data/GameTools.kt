package com.mtgscanner.app.data

import org.json.JSONArray
import org.json.JSONObject

/** Whose turn it is, and how long everyone has taken. Times are in milliseconds. */
data class Turn(
    val seat: Int,
    /** Goes up when it comes round to [first] again. */
    val number: Int,
    val first: Int,
    /** When the clock started running, or null while it's paused. */
    val since: Long?,
    /** For every seat, without what's running now. */
    val spent: List<Long>,
    /** What the player had [spent] before this turn. */
    val before: Long = 0,
    /** Seats go round the other way. */
    val reversed: Boolean = false,
) {
    fun total(seat: Int, now: Long) = spent[seat] + if (seat == this.seat && since != null) (now - since).coerceAtLeast(0) else 0
    fun current(now: Long) = total(seat, now) - before
    fun paused(now: Long) = copy(spent = spent.mapIndexed { i, _ -> total(i, now) }, since = null)
    fun to(next: Int, number: Int, now: Long) = paused(now).let { it.copy(seat = next, number = number, since = now, before = it.spent[next]) }
}

/** What belongs to the table rather than to one player. */
data class Extras(
    val monarch: Int? = null,
    val initiative: Int? = null,
    /** Null until it first becomes day or night. */
    val night: Boolean? = null,
    val turn: Turn? = null,
    /** Which plane they're on, counting through [planeOrder]. */
    val plane: Int? = null,
) {
    fun toJson(): JSONObject = JSONObject().put("monarch", monarch).put("initiative", initiative).put("night", night).put("plane", plane)
        .put("turn", turn?.let {
            JSONObject().put("seat", it.seat).put("number", it.number).put("first", it.first).put("since", it.since)
                .put("spent", JSONArray(it.spent)).put("before", it.before).put("reversed", it.reversed)
        })

    companion object {
        fun fromJson(o: JSONObject): Extras {
            fun int(name: String) = if (o.has(name)) o.getInt(name) else null
            return Extras(
                int("monarch"), int("initiative"), if (o.has("night")) o.getBoolean("night") else null,
                o.optJSONObject("turn")?.let { t ->
                    val spent = t.getJSONArray("spent")
                    Turn(
                        t.getInt("seat"), t.getInt("number"), t.getInt("first"), if (t.has("since")) t.getLong("since") else null,
                        List(spent.length(), spent::getLong), t.getLong("before"), t.getBoolean("reversed"),
                    )
                },
                int("plane"),
            )
        }
    }
}

/** Places from the second one on, clockwise around the phone: down the right side and up the left. The first comes last. */
fun turnOrder(players: Int, reversed: Boolean = false): List<Int> =
    ((1 until players step 2) + (0 until players step 2).reversed()).let { if (reversed) it.reversed() else it }

/** Seats in the order their turns come. */
fun LifeGame.turnOrder(reversed: Boolean = false) = turnOrder(players.size, reversed).map { table[it] }

private fun LifeGame.extra(edit: Extras.() -> Extras) = copy(extras = (extras ?: Extras()).edit())

fun LifeGame.setMonarch(seat: Int?) = extra { copy(monarch = seat) }
fun LifeGame.setInitiative(seat: Int?) = extra { copy(initiative = seat) }
fun LifeGame.setNight(night: Boolean?) = extra { copy(night = night) }
fun LifeGame.setPlane(plane: Int?) = extra { copy(plane = plane) }

private fun LifeGame.turn(edit: (Turn) -> Turn?) = extra { copy(turn = turn?.let(edit)) }

fun LifeGame.startTurns(seat: Int, now: Long, reversed: Boolean = false) =
    extra { copy(turn = Turn(seat, 1, seat, now, List(players.size) { 0 }, reversed = reversed)) }

fun LifeGame.stopTurns() = turn { null }
fun LifeGame.pauseTurn(now: Long) = turn { it.paused(now) }
fun LifeGame.resumeTurn(now: Long) = turn { if (it.since == null) it.copy(since = now) else it }
fun LifeGame.reverseTurns() = turn { it.copy(reversed = !it.reversed) }

/** For when the order was off: the turn goes to someone else, but still counts as the same one. */
fun LifeGame.giveTurn(seat: Int, now: Long) = turn { if (it.seat == seat) it else it.to(seat, it.number, now) }

/** On to the next player who's still in. */
fun LifeGame.passTurn(now: Long) = turn { t ->
    val order = turnOrder(t.reversed)
    val at = order.indexOf(t.seat)
    val following = order.indices.map { order[(at + 1 + it) % order.size] }
    val next = following.indexOfFirst { players[it].outBecause == null }
    if (next < 0) t else t.to(following[next], t.number + if (t.first in following.take(next + 1)) 1 else 0, now)
}

/** Null extras come from a version of the app that doesn't know of them, and drops them. */
internal fun mergeExtras(agreed: Extras?, local: Extras?, online: Extras?): Extras? {
    if (online == null || local == null) return online ?: local
    val a = agreed ?: Extras()
    fun <T> pick(of: (Extras) -> T) = if (of(local) != of(a)) of(local) else of(online)
    return Extras(pick { it.monarch }, pick { it.initiative }, pick { it.night }, pick { it.turn }, pick { it.plane })
}

enum class LogKind { LIFE, POISON, EXPERIENCE, CASTS, DAMAGE, OUT, CANT_LOSE, MONARCH, INITIATIVE, NIGHT, TURN }

data class LogEntry(
    val id: Long,
    val at: Long,
    val kind: LogKind,
    /** Whose it is, or -1 for nobody. */
    val seat: Int,
    val by: Int,
    /** The count afterwards. */
    val to: Int = 0,
    /** Which commander: two for every seat, in order. */
    val from: Int = 0,
    val undone: Boolean = false,
) {
    val canUndo get() = !undone && kind < LogKind.MONARCH

    fun takeBack(game: LifeGame): LifeGame = when (kind) {
        LogKind.LIFE -> game.changeLife(seat, -by)
        LogKind.POISON -> game.changePoison(seat, -by)
        LogKind.EXPERIENCE -> game.changeExperience(seat, -by)
        LogKind.CASTS -> game.changeCasts(seat, from, -by)
        LogKind.DAMAGE -> game.changeDamage(seat, from / 2, from % 2, -by)
        LogKind.OUT -> game.setLeft(seat, by < 0)
        LogKind.CANT_LOSE -> game.setCantLose(seat, by < 0)
        else -> game
    }

    fun text(seats: List<Seat>): String {
        val name = seats.getOrNull(seat)?.name
        fun signed(n: Int) = if (n < 0) "−${-n}" else "+$n"
        return when (kind) {
            LogKind.LIFE -> "$name: ${signed(by)} life, now $to"
            LogKind.POISON -> "$name: ${signed(by)} poison, now $to"
            LogKind.EXPERIENCE -> "$name: ${signed(by)} experience, now $to"
            LogKind.CASTS -> "$name: commander tax now +${commanderTax(to)}"
            LogKind.DAMAGE -> "$name: ${signed(by)} commander damage from ${seats[from / 2].name}, now $to"
            LogKind.OUT -> if (by > 0) "$name is out of the game" else "$name is back in the game"
            LogKind.CANT_LOSE -> if (by > 0) "$name can't lose" else "$name can lose again"
            LogKind.MONARCH -> if (name == null) "Nobody is the monarch" else "$name is the monarch"
            LogKind.INITIATIVE -> if (name == null) "Nobody has the initiative" else "$name has the initiative"
            LogKind.NIGHT -> when { by == 0 -> "No day or night"; by > 0 -> "It becomes night"; else -> "It becomes day" }
            LogKind.TURN -> "Turn $by: $name"
        }
    }
}

/**
 * What happened in a game, newest first. It's worked out by comparing the game with how it was [last],
 * so it also has what others count on their own phones.
 */
data class GameLog(val last: LifeGame? = null, val entries: List<LogEntry> = emptyList()) {

    fun seen(game: LifeGame, now: Long): GameLog {
        val old = last
        if (old == null || old.startedAt != game.startedAt || old.players.size != game.players.size) return GameLog(game)
        if (old == game) return this
        val new = mutableListOf<LogEntry>()
        fun note(kind: LogKind, seat: Int, by: Int, to: Int = 0, from: Int = 0) { if (by != 0) new += LogEntry(0, now, kind, seat, by, to, from) }
        game.players.forEachIndexed { i, p ->
            val o = old.players[i]
            // Commander damage has its own line, so only other life is listed.
            note(LogKind.LIFE, i, p.life - o.life + p.damage.sum() - o.damage.sum(), p.life)
            p.damage.forEachIndexed { from, n -> note(LogKind.DAMAGE, i, n - o.damage[from], n, from) }
            note(LogKind.POISON, i, p.poison - o.poison, p.poison)
            note(LogKind.EXPERIENCE, i, p.experience - o.experience, p.experience)
            p.casts.forEachIndexed { which, n -> note(LogKind.CASTS, i, n - o.casts[which], n, which) }
            note(LogKind.OUT, i, p.left.compareTo(o.left))
            note(LogKind.CANT_LOSE, i, p.cantLose.compareTo(o.cantLose))
        }
        val a = old.extras ?: Extras()
        val b = game.extras ?: Extras()
        if (a.monarch != b.monarch) note(LogKind.MONARCH, b.monarch ?: -1, 1)
        if (a.initiative != b.initiative) note(LogKind.INITIATIVE, b.initiative ?: -1, 1)
        if (a.night != b.night) new += LogEntry(0, now, LogKind.NIGHT, -1, when (b.night) { null -> 0; true -> 1; false -> -1 })
        b.turn?.let { if (it.seat != a.turn?.seat || it.number != a.turn.number) note(LogKind.TURN, it.seat, it.number) }
        return GameLog(game, new.fold(entries, ::add).take(MAX))
    }

    /** Taps in a row become one line, which goes if they cancel out. */
    private fun add(entries: List<LogEntry>, new: LogEntry): List<LogEntry> {
        val run = entries.indexOfFirst {
            it.canUndo && it.kind == new.kind && it.seat == new.seat && it.from == new.from && new.at - it.at in 0..RUN_MS
        }
        if (run < 0) return listOf(new.copy(id = (entries.maxOfOrNull { it.id } ?: 0) + 1)) + entries
        val sum = entries[run].by + new.by
        val rest = entries.filterIndexed { i, _ -> i != run }
        return if (sum == 0) rest else listOf(entries[run].copy(at = new.at, by = sum, to = new.to)) + rest
    }

    /** To go with taking the entry back in the game itself, which then isn't news. */
    fun undone(entry: LogEntry) = copy(
        last = last?.let(entry::takeBack), entries = entries.map { if (it.id == entry.id) it.copy(undone = true) else it },
    )

    fun toJson(): String = JSONObject().put("last", last?.toJson()).put("entries", JSONArray(entries.map {
        JSONArray(listOf(it.id, it.at, it.kind.name, it.seat, it.by, it.to, it.from, it.undone))
    })).toString()

    companion object {
        private const val RUN_MS = 5_000L
        private const val MAX = 200

        fun fromJson(json: String): GameLog {
            val o = JSONObject(json)
            val entries = o.getJSONArray("entries")
            return GameLog(
                if (o.has("last")) LifeGame.fromJson(o.getString("last")) else null,
                List(entries.length()) { i ->
                    entries.getJSONArray(i).run {
                        LogEntry(getLong(0), getLong(1), LogKind.valueOf(getString(2)), getInt(3), getInt(4), getInt(5), getInt(6), getBoolean(7))
                    }
                },
            )
        }
    }
}

/** An official answer about how a card works. */
data class Ruling(val date: String, val text: String)

/** The cards that can be looked up during a game. All throw an IOException without a connection. */
interface GameCards {
    suspend fun find(name: String): List<Card>
    suspend fun rulings(card: Card): List<Ruling>
    suspend fun planes(): List<Card>
}

/** The planar deck of a game. It's the same on everyone's phone. */
fun planeOrder(planes: List<Card>, game: LifeGame): List<Card> =
    planes.sortedBy { it.name }.shuffled(kotlin.random.Random(game.startedAt))

enum class PlanarRoll(val label: String) { BLANK("Nothing happens"), CHAOS("Chaos ensues"), WALK("Planeswalk") }

/** One side is chaos, one is planeswalk, and four are blank. */
fun planarRoll(side: Int) = when (side) { 0 -> PlanarRoll.CHAOS; 1 -> PlanarRoll.WALK; else -> PlanarRoll.BLANK }

/** 0:00, or 0:00:00 from an hour on. */
fun clock(ms: Long): String = (ms / 1000).let { s ->
    if (s < 3600) "%d:%02d".format(s / 60, s % 60) else "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
}
