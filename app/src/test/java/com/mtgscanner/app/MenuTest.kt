package com.mtgscanner.app

import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.ui.AppNav
import com.mtgscanner.app.ui.AppTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The tabs, the side menu, players and the life counter's setup, through the whole app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class MenuTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = compose.activity.application as MtgApp
    private var updateChecks = 0

    @Before fun open() {
        startMlKit(app)
        compose.runOnUiThread { WindowCompat.setDecorFitsSystemWindows(compose.activity.window, false) }
        val models = viewModels(compose.activity)
        compose.setContent {
            AppTheme {
                Surface {
                    AppNav(
                        scanner = models[ScannerViewModel::class.java],
                        library = models[LibraryViewModel::class.java],
                        boxes = models[BoxesViewModel::class.java],
                        game = models[GameViewModel::class.java],
                        account = app.account,
                        valueAlert = app.valueAlert,
                        look = app.look,
                        onCheckUpdates = { updateChecks++ },
                        hasCamera = false,
                        cameraPermissionScreen = { Text("Camera needed") },
                    )
                }
            }
        }
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test fun `back closes the menu and stays on the tab`() {
        compose.onNodeWithText("Decks").performClick()
        // Even while it's still sliding open.
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.mainClock.advanceTimeBy(100)
        back()
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Check for updates").assertIsNotDisplayed()
        compose.onNodeWithContentDescription("New deck", useUnmergedTree = true).assertExists()

        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNodeWithText("Check for updates").performClick()
        compose.waitForIdle()
        assertEquals(1, updateChecks)
    }

    @Test fun `history is in the menu, and friends have a tab`() {
        compose.onNodeWithText("Friends").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Log in or create an account"), 10_000)
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNodeWithText("Scan history").performClick()
        compose.waitUntilAtLeastOneExists(hasText("No sessions yet"), 10_000)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Log in or create an account"), 10_000)
    }

    @Test fun `a game fills the screen, and is there again from the tab`() {
        compose.onNodeWithText("Decks").performClick()
        compose.onNodeWithText("Game").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Game settings"), 10_000)
        compose.waitUntilAtLeastOneExists(hasText("Start game"), 10_000)
        compose.onNodeWithText("Start game").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Where's everyone sitting?"), 10_000)
        compose.onNodeWithText("Done").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Player 1, lose life"), 10_000)
        compose.onNodeWithText("Collection").assertDoesNotExist()
        // Nothing has been counted, so there's no game to go back to.
        back()
        compose.onNodeWithText("Game").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Start game"), 10_000)
        compose.onNodeWithText("Start game").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Where's everyone sitting?"), 10_000)
        compose.onNodeWithText("Done").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Player 1, lose life"), 10_000)
        compose.onNodeWithContentDescription("Player 1, lose life").performClick()
        back()
        compose.onNodeWithContentDescription("New deck", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Game").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Player 1, 39 life"), 10_000)
    }

    @Test fun `a saved player is picked for a game and gets its result`() {
        val ann = runBlocking { app.repository.createPlayer("Ann", 4) }
        compose.onNodeWithText("Game").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Start game"), 10_000)
        compose.onNodeWithText("Player 1").performClick()
        compose.onNodeWithContentDescription("Choose a saved player for Player 1").performClick()
        compose.onNodeWithText("Ann").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Saved player"), 10_000)
        compose.onNodeWithText("Start game").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Where's everyone sitting?"), 10_000)
        compose.onNodeWithText("Done").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Ann, 40 life"), 10_000)
        compose.runOnUiThread { viewModels(compose.activity)[GameViewModel::class.java].finish(0) }
        compose.waitUntil(10_000) { runBlocking { app.repository.observePlayerGames(ann).first().size == 1 } }
        assertEquals(GameResult.WIN, runBlocking { app.repository.observePlayerGames(ann).first().single().result })
        // Another one, and then back to choose who plays.
        compose.waitUntilAtLeastOneExists(hasContentDescription("Ann, 40 life"), 10_000)
        compose.runOnUiThread { viewModels(compose.activity)[GameViewModel::class.java].finish(null, again = false, staying = listOf(0, 2, 3)) }
        compose.waitUntilAtLeastOneExists(hasText("Start game"), 10_000)
        compose.onNodeWithText("Player 3").assertExists()
        compose.onNodeWithText("Player 2").assertDoesNotExist()
        // Both are in the history.
        compose.onNodeWithContentDescription("Game history").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Ann won"), 10_000)
        compose.onNodeWithText("Draw").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Start game"), 10_000)
        compose.waitUntil(10_000) { runBlocking { app.repository.observePlayerGames(ann).first().size == 2 } }
        compose.onNodeWithText("Collection").performClick()
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNodeWithText("Players").performClick()
        compose.waitUntilAtLeastOneExists(hasText("1–0–1 record · 50% wins"), 10_000)
        compose.onNodeWithText("Ann").performClick()
        compose.waitUntilAtLeastOneExists(hasText("1 won, 0 lost", substring = true), 10_000)
    }

    @Test fun `the keyboard leaves no gap above it`() {
        compose.onNodeWithText("Game").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Start game"), 10_000)
        val keyboard = 700 // pixels, at 2 to the dp
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 96))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
            .setVisible(WindowInsetsCompat.Type.ime(), true)
            .build()
        compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(compose.activity.window.decorView, insets) }
        compose.waitForIdle()
        val scrolls = SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)
        val form = compose.onAllNodes(scrolls and androidx.compose.ui.test.hasAnyDescendant(hasText("Starting life"))).onFirst().getBoundsInRoot()
        val gap = (891.dp - (keyboard / 2).dp) - form.bottom
        assertTrue("$gap between the form and the keyboard", gap > (-1).dp && gap < 1.dp)
    }
}
