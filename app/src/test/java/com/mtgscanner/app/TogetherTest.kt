package com.mtgscanner.app

import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.GameResult.DRAW
import com.mtgscanner.app.data.GameResult.LOSS
import com.mtgscanner.app.data.GameResult.WIN
import com.mtgscanner.app.data.Together
import com.mtgscanner.app.data.db.PlayedGame
import com.mtgscanner.app.data.together
import org.junit.Assert.assertEquals
import org.junit.Test

class TogetherTest {
    private val players = mapOf(1L to "ann", 2L to "Dee")
    private fun game(at: Long, result: GameResult, opponents: String, player: Long? = null) =
        PlayedGame(deckId = 1, playerId = player, deckName = "Elves", playedAt = at, result = result, opponents = opponents)
    private fun withBo(vararg games: PlayedGame) = together("Bo", "Ann", games.toList(), players)

    @Test fun `each game counts once, with the user's own result`() {
        assertEquals(
            Together(4, GameRecord(1, 1, 1)),
            withBo(
                game(1, WIN, "Bo (Burn), Cy"),
                // Dee is a saved player on the same phone.
                game(2, WIN, "Ann, Bo", player = 2), game(2, LOSS, "Dee, Bo (Burn)", player = 1),
                game(3, DRAW, "Cy, Bo"),
                // Two decks, and nothing to say whose is the user's.
                game(4, WIN, "Bo, Player 3"), game(4, LOSS, "Bo, Player 1"),
            ),
        )
    }

    @Test fun `only the friend's own name counts`() {
        assertEquals(Together(0, GameRecord(0, 0, 0)), withBo(game(1, WIN, "Bob, Jumbo (Bo)"), game(2, WIN, "Rob Bo"), game(3, WIN, "")))
        assertEquals(1, together("A.J. (x)", "Ann", listOf(game(1, WIN, "A.J. (x) (Elves)")), players).games)
    }
}
