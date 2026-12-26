package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import com.mtgscanner.app.ui.AppTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.ScanControls
import com.mtgscanner.app.ui.SettingsScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Scanning straight into a deck, and the sound for valuable cards. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class ScanTargetTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = compose.activity.application as MtgApp
    private val repo get() = app.repository
    private val vm by lazy { viewModels(compose.activity)[ScannerViewModel::class.java] }
    private val played = mutableListOf<Uri>()

    @Before fun setUp() {
        startMlKit(app)
        app.valueAlert.player = { played += it }
    }

    private fun card(name: String, eur: String? = "1.00", foil: String? = null): Card = parseCard(
        JSONObject().put("id", name).put("name", name).put("set", "tst").put("set_name", "Test")
            .put("collector_number", "1").put("rarity", "rare")
            .put("prices", JSONObject().put("eur", eur ?: JSONObject.NULL).put("eur_foil", foil ?: JSONObject.NULL))
    )

    private fun deckNamed(name: String) = runBlocking { repo.createDeck(name) }
    private fun deckCards(id: Long) = runBlocking { repo.observeDeckCards(id).first().map { it.card.name to it.quantity } }
    private fun owned(name: String) = runBlocking { repo.ownedCount(name) }
    private fun scan(card: Card) = runBlocking { vm.handleFound(card, null, sure = true) }

    /** Runs the main thread too, which Compose only does while something is on screen. */
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }
    private fun waitForTarget(target: AddTarget) = waitFor { vm.addTarget.value == target }

    @Test fun `scans go to the chosen deck and can be undone`() {
        val id = deckNamed("Elves")
        val elves = AddTarget.InDeck(id, "Elves")
        vm.setAddTarget(elves)
        waitForTarget(elves)

        val first = scan(card("Llanowar Elves")) as UiState.Added
        assertEquals("Elves" to "1 in deck", first.into to first.tally)
        val second = scan(card("Llanowar Elves")) as UiState.Added
        assertEquals("2 in deck", second.tally)
        assertEquals(listOf("Llanowar Elves" to 2), deckCards(id))
        assertEquals("cards in decks are owned", 2, owned("Llanowar Elves"))

        vm.undoAdd(second)
        waitFor { deckCards(id) == listOf("Llanowar Elves" to 1) && owned("Llanowar Elves") == 1 }
    }

    @Test fun `target follows a rename and is dropped with its deck`() {
        val id = deckNamed("Old")
        vm.setAddTarget(AddTarget.InDeck(id, "Old"))
        waitForTarget(AddTarget.InDeck(id, "Old"))
        runBlocking { repo.renameDeck(id, "New") }
        waitForTarget(AddTarget.InDeck(id, "New"))
        runBlocking { repo.deleteDeck(id) }
        waitForTarget(AddTarget.Session)
        assertTrue(scan(card("Bear")) is UiState.Added)
        vm.setAddTarget(AddTarget.None)
        waitForTarget(AddTarget.None)
        assertTrue(scan(card("Bear")) is UiState.Result)
    }

    @Test fun `collection target and a new deck`() {
        vm.setAddTarget(AddTarget.Collection)
        waitForTarget(AddTarget.Collection)
        scan(card("Bear"))
        assertEquals(1, owned("Bear"))
        vm.addToNewDeck(" Fresh ")
        waitFor { (vm.addTarget.value as? AddTarget.InDeck)?.name == "Fresh" }
    }

    @Test fun `sound plays from the set amount up`() {
        scan(card("Mox", "500"))
        assertEquals("off until switched on", 0, played.size)

        val sound = Uri.parse("content://sounds/1")
        app.valueAlert.update(AlertSettings(enabled = true, minimumEur = 10.0, sound = sound))
        scan(card("Cheap", "9.99"))
        scan(card("Unpriced", null))
        assertEquals(0, played.size)
        scan(card("Exact", "10.00"))
        assertEquals(listOf(sound), played)

        app.valueAlert.onCorrected(2.0, 30.0)
        assertEquals(2, played.size)
        app.valueAlert.onCorrected(10.0, 30.0)
        assertEquals("it already played when scanned", 2, played.size)

        assertEquals("kept after a restart", app.valueAlert.settings.value, ValueAlert(app).settings.value)
    }

    @Test fun `amounts are read with a point or a comma`() {
        assertEquals(12.5, parseEur("12,50")!!, 0.0)
        assertEquals(5.0, parseEur(" €5 ")!!, 0.0)
        listOf("", "0", "-1", "abc", "NaN").forEach { assertNull(it, parseEur(it)) }
    }

    @Test fun `choose a deck and set the sound on screen`() {
        deckNamed("Elves")
        deckNamed("Atraxa, Praetors' Voice superfriends")
        compose.setContent {
            val target by vm.addTarget.collectAsState()
            val decks by vm.decks.collectAsState(emptyList())
            var settings by remember { mutableStateOf(false) }
            AppTheme {
                Surface {
                    if (settings) SettingsScreen(app.valueAlert, app.look, onBack = {})
                    else Box(Modifier.background(Color.Black).padding(16.dp)) {
                        ScanControls(
                            autoScan = true, onAutoScan = {}, target = target, decks = decks, folders = emptyList(),
                            onPickTarget = vm::setAddTarget, onNewDeck = {}, onNewFolder = {}, onOpenSettings = { settings = true },
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("To: Session").performClick()
        compose.waitUntilAtLeastOneExists(hasText("New deck…"), 10_000)
        compose.onNodeWithText("Atraxa, Praetors' Voice superfriends").performClick()
        compose.waitUntilAtLeastOneExists(hasText("To: Atraxa, Praetors' Voice superfriends"), 10_000)
        shot("6-scan")

        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitUntilAtLeastOneExists(isToggleable(), 10_000)
        compose.onNode(isToggleable()).performClick()
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), 10_000)
        compose.onNode(hasSetTextAction()).performTextReplacement("7,50")
        compose.waitUntil(10_000) { app.valueAlert.settings.value.let { it.enabled && it.minimumEur == 7.5 } }
        compose.onNodeWithText("Test").performScrollTo().performClick()
        assertEquals(1, played.size)
        shot("7-settings")
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream()
            .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
