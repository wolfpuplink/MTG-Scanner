package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.PlayedGame

/** The games someone played with a friend, and how those went for them. Not every game says how. */
data class Together(val games: Int, val record: GameRecord)

/**
 * Finds the games with [friend] among the results on this phone. One game can have several, as a phone also keeps
 * those of other saved players. The user's own is the one under [myName], or the only one that's under no other name.
 */
fun together(friend: String, myName: String, results: List<PlayedGame>, players: Map<Long, String>): Together {
    // Opponents are written as "Bo (Burn), Cy".
    val named = Regex("(^|, )" + Regex.escape(friend) + "(?= \\(|, |$)")
    val games = results.filter { named.containsMatchIn(it.opponents) }.groupBy { it.playedAt }.values
    val mine = games.mapNotNull { rows ->
        val names = rows.associateWith { players[it.playerId] }
        rows.find { names[it].equals(myName, ignoreCase = true) } ?: rows.singleOrNull { names[it] == null } ?: rows.singleOrNull()
    }.map { it.result }
    return Together(games.size, GameRecord(mine.count { it == GameResult.WIN }, mine.count { it == GameResult.LOSS }, mine.count { it == GameResult.DRAW }))
}
