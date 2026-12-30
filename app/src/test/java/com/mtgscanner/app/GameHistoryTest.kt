package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import com.mtgscanner.app.data.GameOutcome
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.HistoryGame
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.GameHistoryScreen
import com.mtgscanner.app.ui.PastGameContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class GameHistoryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val repo get() = (compose.activity.application as MtgApp).repository

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `past games are listed, and show how they went`() {
        val day = 24 * 3600_000L
        val now = 1_767_000_000_000
        val four = listOf(Seat("Ann", deckName = "Elves", colour = 1), Seat("Bo", deckName = "Scorpion God", colour = 4), Seat("Cy", deckName = "Zombies", colour = 7), Seat("Dee", colour = 10))
        fun ended(minutes: Int, at: Long, winner: Int?, change: LifeGame.() -> LifeGame = { this }) =
            LifeGame.newGame(four, 40, at - minutes * 60_000L).change().finish(winner, at).last!!
        val won = ended(74, now, 0) { changeLife(0, -23).changeDamage(1, 0, 0, 21).changeLife(2, -40).changePoison(3, 10) }
        var open by mutableStateOf<HistoryGame?>(null)
        compose.setContent {
            AppTheme { Surface { open?.let { PastGameContent(it) { open = null } } ?: GameHistoryScreen(LibraryViewModel(compose.activity.application)) {} } }
        }
        compose.waitUntilAtLeastOneExists(hasText("No games yet"), 10_000)
        runBlocking {
            repo.keepGame(won, 0)
            repo.keepGame(ended(41, now - day, 2), 0)
            repo.keepGame(ended(55, now - 3 * day, 3), null)
            repo.keepGame(ended(30, now - 5 * day, null), 1)
            repo.addResults(listOf(GameOutcome(GameResult.LOSS, repo.createDeck("Elves"), opponents = "Bo (Scorpion God)")), now - 9 * day)
        }
        listOf("You won", "Cy won", "Dee won", "Draw", "You lost", "1–2–1", "50 min", "With Elves against Bo (Scorpion God)").forEach {
            compose.waitUntilAtLeastOneExists(hasText(it), 10_000)
        }
        shot("game-history")
        val games = runBlocking { repo.gameHistory.first() }
        compose.runOnUiThread { open = games.first() }
        compose.waitUntilAtLeastOneExists(hasText("1 h 14 min", substring = true), 10_000)
        shot("game-history-one")
        compose.runOnUiThread { open = games.last() }
        compose.waitUntilAtLeastOneExists(hasText("Only the result of this game was kept.", substring = true), 10_000)
        compose.onNodeWithText("Remove").performClick()
        compose.runOnIdle { assertEquals(null, open) }
    }
}
