package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.AppNav
import com.mtgscanner.app.ui.AppTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Swiping from tab to tab. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class SwipeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = compose.activity.application as MtgApp

    @Before fun open() {
        startMlKit(app)
        runBlocking {
            val repo = app.repository
            val cards = listOf("Marwyn, the Nurturer" to "Legendary Creature — Elf Druid", "Llanowar Elves" to "Creature — Elf Druid", "Sol Ring" to "Artifact").mapIndexed { i, (name, type) ->
                repo.recordScan(parseCard(JSONObject("""{"id":"c$i","name":"$name","type_line":"$type","color_identity":["G"],"set":"mkm","set_name":"Karlov","collector_number":"$i","rarity":"rare","finishes":["nonfoil"],"prices":{"eur":"2.50"}}""")))
            }
            cards.forEach { repo.changeCollection(it.id, false, 2) }
            repo.createFolder("Binder")
            val elves = repo.createDeck("Elf Ball")
            repo.setDeckFormat(elves, DeckFormat.COMMANDER)
            cards.forEach { repo.changeDeck(elves, it.id, false, 1) }
            repo.createDeck("Burn")
        }
        val models = viewModels(compose.activity)
        compose.setContent {
            AppTheme {
                Surface {
                    AppNav(
                        models[ScannerViewModel::class.java], models[LibraryViewModel::class.java], models[BoxesViewModel::class.java], models[GameViewModel::class.java],
                        app.account, app.valueAlert, app.look, onCheckUpdates = {}, hasCamera = false, cameraPermissionScreen = { Text("Camera needed") },
                    )
                }
            }
        }
    }

    private fun wait(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)
    private fun tap(text: String) { wait(text); compose.onAllNodesWithText(text).onLast().performClick(); compose.waitForIdle() }
    private fun back() { compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle() }
    private fun shot(name: String) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens/swipe-$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun swipe(left: Boolean) {
        compose.onRoot().performTouchInput { if (left) swipeLeft(right * .8f, right * .2f) else swipeRight(right * .2f, right * .8f) }
        compose.waitForIdle()
    }
    private fun on(tab: String) = compose.onAllNodesWithText(tab).filter(isSelectable()).onFirst().assertIsSelected()

    @Test fun `swiping goes through every tab and back to the menu`() {
        on("Scan")
        swipe(left = false)
        on("Decks"); on("My decks")
        swipe(left = false)
        on("Collection"); on("Cards")
        wait("Binder")
        swipe(left = true)
        on("Sets"); on("Collection")
        swipe(left = true)
        on("Boosters")
        wait("No booster boxes yet")
        shot("last")
        swipe(left = true)
        on("Decks"); on("My decks")
        swipe(left = true)
        on("Shopping list")
        swipe(left = true)
        on("Scan")
        swipe(left = true)
        on("Life")

        // Back where it was left, with tapping still doing the same.
        tap("Collection")
        on("Boosters")
        tap("Cards")
        on("Cards")
        swipe(left = false)
        compose.onNodeWithText("Scan history").assertIsDisplayed()
        swipe(left = true)
        compose.onNodeWithText("Scan history").assertIsNotDisplayed()
        on("Cards")
    }

    @Test fun `a small or upright swipe changes nothing`() {
        tap("Collection")
        compose.onRoot().performTouchInput { down(center); repeat(5) { moveBy(Offset(-12f, 0f), 60) }; advanceEventTime(200); up() }
        compose.waitForIdle()
        on("Cards")
        compose.onRoot().performTouchInput { swipeUp() }
        compose.waitForIdle()
        on("Cards"); on("Collection")
    }

    @Test fun `a deck's tabs can be swiped, and nothing past them`() {
        tap("Decks")
        tap("Elf Ball")
        wait("Sol Ring")
        swipe(left = false)
        on("Cards")
        swipe(left = true)
        wait("No maybes yet")
        compose.onNodeWithContentDescription("Add cards", useUnmergedTree = true).assertExists()
        swipe(left = true)
        wait("Playtest")
        swipe(left = true)
        on("Overview")
        tap("Cards")
        wait("Sol Ring")
        on("Cards")
        // Every tab can be tapped, also the one at the other end.
        tap("Overview")
        on("Overview")
        wait("Playtest")
    }

    @Test fun `cards that are picked aren't lost by swiping`() {
        tap("Collection")
        wait("Binder")
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Sol")
        wait("Sol Ring")
        compose.onNodeWithText("Sol Ring").performTouchInput { longClick() }
        wait("1 chosen")
        swipe(left = true)
        swipe(left = false)
        wait("1 chosen")
        on("Collection"); on("Cards")
    }
}
