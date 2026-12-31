package com.mtgscanner.app.data

/** Who won a game, as seen by two of its players. */
enum class Winner { ME, THEM, OTHER, NOBODY }

/** A game that the user and a friend were both in. */
data class Meeting(
    val game: HistoryGame,
    /** Null if the user lost, but it wasn't kept to whom. */
    val winner: Winner?,
    /** How it went for the user, if that's known. */
    val result: GameResult?,
    val myDeck: String? = null,
    val theirDeck: String? = null,
    /** Whether the user finished ahead of the friend. Null if that's not known, or they went out together. */
    val ahead: Boolean? = null,
    /** Commander damage the two did to each other. */
    val dealt: Int = 0,
    val taken: Int = 0,
)

/** How the user and a friend do against each other. [meetings] has the newest first. */
data class Rivalry(val friend: String, val meetings: List<Meeting>) {
    val games get() = meetings.size
    val won get() = count(Winner.ME)
    val lost get() = count(Winner.THEM)
    fun count(winner: Winner?) = meetings.count { it.winner == winner }

    /** The user's own record in these games, whoever won them. */
    val record get() = meetings.mapNotNull { it.result }.record()

    /** Who won the last games that either of them won, and how many in a row. */
    val streak: Pair<Winner, Int>? get() {
        val decided = meetings.mapNotNull { it.winner }.filter { it == Winner.ME || it == Winner.THEM }
        return decided.firstOrNull()?.let { last -> last to decided.takeWhile { it == last }.size }
    }

    val myDecks get() = decks({ it.myDeck }) { it.result }
    val theirDecks get() = decks({ it.theirDeck }) { m ->
        when (m.winner) { Winner.THEM -> GameResult.WIN; Winner.NOBODY -> GameResult.DRAW; null -> null; else -> GameResult.LOSS }
    }

    /** What was played most first. */
    private fun decks(deck: (Meeting) -> String?, result: (Meeting) -> GameResult?) = meetings.filter { deck(it) != null }.groupBy { deck(it)!! }
        .map { (name, games) -> name to games.mapNotNull(result).record() }.filter { it.second.games > 0 }
        .sortedWith(compareBy({ -it.second.games }, { -it.second.wins }, { it.first }))
}

private fun List<GameResult>.record() = GameRecord(count { it == GameResult.WIN }, count { it == GameResult.LOSS }, count { it == GameResult.DRAW })

/**
 * Finds the games with a friend. They're known by their account if they played on their own phone, or else by name.
 * [players] are the names of the saved players on this phone.
 */
fun rivalry(uid: String, friend: String, myName: String, history: List<HistoryGame>, players: Map<Long, String>) =
    Rivalry(friend, history.mapNotNull { if (it.over != null) meeting(it, it.over, uid, friend) else meeting(it, friend, myName, players) })

private fun meeting(game: HistoryGame, over: FinishedGame, uid: String, friend: String): Meeting? {
    val me = game.me ?: return null
    val seats = over.game.seats
    val them = seats.indexOfFirst { it.friendId == uid }.takeIf { it >= 0 }
        ?: seats.indices.find { it != me && seats[it].friendId == null && seats[it].name.trim().equals(friend.trim(), ignoreCase = true) } ?: return null
    fun place(seat: Int) = if (seat == over.winner) 0 else over.game.placeOf(seat) ?: 1
    fun damage(from: Int, to: Int) = over.game.players[to].let { it.damageFrom(from, 0) + it.damageFrom(from, 1) }
    return Meeting(
        game, when (over.winner) { null -> Winner.NOBODY; me -> Winner.ME; them -> Winner.THEM; else -> Winner.OTHER }, game.result,
        seats[me].deckName, seats[them].deckName,
        (place(them) - place(me)).takeIf { it != 0 && over.winner != null }?.let { it > 0 }, damage(me, them), damage(them, me),
    )
}

/**
 * From before whole games were kept. One game can have several results, as a phone also keeps those of other saved
 * players. The user's own is the one under [myName], or the only one that's under no other name.
 */
private fun meeting(game: HistoryGame, friend: String, myName: String, players: Map<Long, String>): Meeting? {
    // Opponents are written as "Bo (Burn), Cy".
    val named = Regex("(?:^|, )" + Regex.escape(friend) + "(?: \\(([^()]+)\\))?(?= \\(|, |$)")
    val rows = game.results.filter { named.containsMatchIn(it.opponents) }
    if (rows.isEmpty()) return null
    val names = rows.associateWith { players[it.playerId] }
    val mine = rows.find { names[it].equals(myName, ignoreCase = true) } ?: rows.singleOrNull { names[it] == null } ?: rows.singleOrNull()
    val found = mine?.let { named.find(it.opponents)!! }
    // Whoever the user lost to is only certain if there was nobody else.
    val alone = found != null && found.value == mine.opponents
    return Meeting(
        game, when (mine?.result) { GameResult.WIN -> Winner.ME; GameResult.DRAW -> Winner.NOBODY; GameResult.LOSS -> Winner.THEM.takeIf { alone }; null -> null },
        mine?.result, mine?.deckName, found?.groupValues?.get(1)?.ifEmpty { null },
        when (mine?.result) { GameResult.WIN -> true; GameResult.LOSS -> false.takeIf { alone }; else -> null },
    )
}
