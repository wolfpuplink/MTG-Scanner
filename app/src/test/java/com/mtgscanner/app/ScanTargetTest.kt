package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.content.Context
import android.media.AudioManager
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
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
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
import com.mtgscanner.app.ui.PlaceContent
import com.mtgscanner.app.ui.ScanControls
import com.mtgscanner.app.ui.SettingsScreen
import com.mtgscanner.app.ui.SoundContent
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

    private val beep = ScanSound.BEEP.uri
    private fun heard() = played.toList().also { played.clear() }

    @Test fun `every scan beeps, and dearer cards have sounds of their own`() {
        val alert = app.valueAlert
        scan(card("Bear")); scan(card("Unpriced", null)); scan(card("Mox", "500"))
        assertEquals("a beep each to begin with", listOf(beep, beep, beep), heard())

        val chime = Uri.parse("content://sounds/1")
        val low = SoundLevel(10.0, chime)
        val high = SoundLevel(50.0, ScanSound.FANFARE.uri)
        alert.update(alert.settings.value.with(null, high).with(null, low))
        listOf("9.99", "10.00", "49.99", "50.00", "500").forEach { scan(card("Card $it", it)) }
        assertEquals(listOf(beep, chime, chime, high.sound, high.sound), heard())

        // Being a foil can take it to a higher amount, but never plays the same one again.
        alert.onCorrected(2.0, 30.0); alert.onCorrected(30.0, 60.0); alert.onCorrected(10.0, 30.0); alert.onCorrected(60.0, 20.0); alert.onCorrected(1.0, 2.0)
        assertEquals(listOf(chime, high.sound), heard())

        // Typing a name isn't scanning, but a dear card is still worth hearing about.
        runBlocking { vm.handleFound(card("Bear"), null, sure = false, camera = false); vm.handleFound(card("Mox", "500"), null, sure = false, camera = false) }
        assertEquals(listOf(high.sound), heard())

        alert.update(alert.settings.value.copy(beep = false))
        scan(card("Bear")); scan(card("Gem", "12"))
        assertEquals(listOf(chime), heard())
        assertEquals("kept after a restart", alert.settings.value, ValueAlert(app).settings.value)
        assertEquals("each amount is there once", listOf(SoundLevel(10.0, beep), high), alert.settings.value.with(high, high).with(null, SoundLevel(10.0, beep)).levels)
        assertEquals(listOf(high), alert.settings.value.with(low, null).levels)
    }

    @Test fun `a phone on silent stays quiet unless told otherwise`() {
        val audio = app.getSystemService(AudioManager::class.java)
        listOf(AudioManager.RINGER_MODE_SILENT, AudioManager.RINGER_MODE_VIBRATE).forEach { audio.ringerMode = it; scan(card("Bear")) }
        assertEquals(emptyList<Uri>(), heard())
        app.valueAlert.update(AlertSettings(whenSilent = true))
        scan(card("Bear"))
        assertEquals(listOf(beep), heard())
    }

    @Test fun `the amount and sound from before are kept`() {
        val prefs = app.getSharedPreferences("alert", Context.MODE_PRIVATE)
        prefs.edit().clear().putBoolean("enabled", true).putString("minimumEur", "7.5").putString("sound", "content://sounds/1").commit()
        assertEquals(AlertSettings(levels = listOf(SoundLevel(7.5, Uri.parse("content://sounds/1")))), ValueAlert(app).settings.value)
        prefs.edit().putBoolean("enabled", false).commit()
        assertEquals(AlertSettings(), ValueAlert(app).settings.value)
    }

    @Test fun `the app's own sounds can be opened`() = ScanSound.entries.forEach { sound ->
        val bytes = app.resources.openRawResource(sound.res).use { it.readBytes() }
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals(sound, ScanSound.of(Uri.parse(sound.uri.toString())))
    }

    @Test fun `an amount gets a sound`() {
        var saved: Pair<Double?, Uri>? = null
        compose.setContent { AppTheme { Surface { SoundContent(5.0, ScanSound.CHIME.uri, isNew = true, app.valueAlert::play, onRemove = null) { amount, sound -> saved = amount to sound } } } }
        compose.onNode(hasSetTextAction()).performTextReplacement("")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("7,50")
        compose.onNodeWithText("Coins").performClick()
        assertEquals("it's heard when picked", listOf(ScanSound.COINS.uri), heard())
        shot("sound-amount")
        compose.onNodeWithText("Save").performClick()
        assertEquals(7.5 to ScanSound.COINS.uri, saved)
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
                            onPickTarget = vm::setAddTarget, onNewDeck = {}, onNewFolder = {}, onOpenSettings = { settings = true }, onChoosing = { vm.covered = it },
                        )
                    }
                }
            }
        }
        assertTrue(vm.wantsFrames())
        compose.onNodeWithText("To: Session").performClick()
        compose.waitUntilAtLeastOneExists(hasText("New deck…"), 10_000)
        assertEquals("nothing is scanned while choosing", false, vm.wantsFrames())
        compose.onNodeWithText("Atraxa, Praetors' Voice superfriends").performClick()
        compose.waitUntilAtLeastOneExists(hasText("To: Atraxa, Praetors' Voice superfriends"), 10_000)
        assertTrue(vm.wantsFrames())
        shot("6-scan")
        compose.onNodeWithText("To: Atraxa, Praetors' Voice superfriends").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Sort later"), 10_000)
        shot("place-sheet")
        compose.onNodeWithText("Just look up").performClick()
        compose.waitUntilDoesNotExist(hasText("Sort later"), 10_000)
        assertEquals(AddTarget.None, vm.addTarget.value)

        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitUntilAtLeastOneExists(isToggleable(), 10_000)
        app.valueAlert.update(AlertSettings().with(null, SoundLevel(5.0, ScanSound.CHIME.uri)).with(null, SoundLevel(50.0, ScanSound.FANFARE.uri)))
        compose.onNodeWithContentDescription("Play the sound for €50.00 or more").performScrollTo().performClick()
        assertEquals(listOf(ScanSound.FANFARE.uri), heard())
        compose.onNodeWithText("Play when the phone is on silent").performScrollTo().performClick()
        assertTrue(app.valueAlert.settings.value.whenSilent)
        shot("7-settings")
        // The usual sound has no amount to type.
        compose.onNodeWithText("Every scan").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Sound for every scan"), 10_000)
        compose.onNodeWithText("Double beep").performClick()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        compose.waitUntil(10_000) { app.valueAlert.settings.value.beepSound == ScanSound.DOUBLE.uri }
        compose.waitUntilDoesNotExist(hasText("Sound for every scan"), 10_000)
        compose.onNodeWithText("Beep on every scan").performScrollTo().performClick()
        assertEquals(false, app.valueAlert.settings.value.beep)
    }

    @Test fun `many boxes and decks are searched, and those used lately come first`() {
        val boxes = listOf("Bulk", "Trades", "Red folder", "Black binder")
        val names = listOf("Dragons", "Walls", "Superfriends", "Swamp things", "Warriors", "Sea & Sky", "Zombies", "Artifacts", "Aristocrats", "Landfall", "Lifegain", "Goblins")
        runBlocking { boxes.forEach { repo.createFolder(it) }; names.forEach { repo.createDeck(it) } }
        val folders = runBlocking { repo.folders.first() }
        val decks = runBlocking { repo.decks.first() }
        fun deck(name: String) = AddTarget.InDeck(decks.first { it.name == name }.id, name)
        val bulk = folders.first { it.name == "Bulk" }.let { AddTarget.InFolder(it.id, it.name) }
        listOf(deck("Walls"), bulk, deck("Zombies"), AddTarget.Collection, deck("Walls")).forEach(vm::setAddTarget)
        // The tab it opens at depends on these, and they come from the database.
        waitFor { vm.addTarget.value == deck("Walls") && vm.recent.value.size == 3 }
        var asked: String? = null
        compose.setContent {
            val target by vm.addTarget.collectAsState()
            val recent by vm.recent.collectAsState()
            AppTheme {
                Surface {
                    PlaceContent(
                        "Where should scans go?", listOf("Sort later" to AddTarget.Session, "Collection" to AddTarget.Collection, "Just look up" to AddTarget.None),
                        folders, decks, onPick = vm::setAddTarget, onNew = { asked = it }, target, recent,
                    )
                }
            }
        }
        assertEquals(listOf(deck("Walls"), deck("Zombies"), bulk), vm.recent.value)
        compose.onNodeWithText("Decks (12)").assertIsSelected()
        shot("place-decks")
        compose.onNodeWithText("Zombies").performClick()
        compose.waitUntil(10_000) { vm.addTarget.value == deck("Zombies") }
        compose.onNodeWithText("Boxes (4)").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Black binder"), 10_000)
        compose.onNodeWithText("New box…").performClick()
        assertEquals("box", asked)

        compose.onNode(hasSetTextAction()).performTextReplacement("sw")
        compose.waitUntilDoesNotExist(hasText("Black binder"), 10_000)
        compose.onNodeWithText("Used lately").assertDoesNotExist()
        compose.onNodeWithText("Swamp things").performClick()
        compose.waitUntil(10_000) { vm.addTarget.value == deck("Swamp things") }
        compose.onNode(hasSetTextAction()).performTextReplacement("red")
        compose.onNodeWithText("Red folder").assertExists()
        shot("place-search")
        compose.onNode(hasSetTextAction()).performTextReplacement("nope")
        compose.onNodeWithText("Nothing is called “nope”.").assertExists()

        // A deleted deck is no longer among those used lately, and they're kept when the app closes.
        runBlocking { repo.deleteDeck(deck("Walls").id) }
        val next = ScannerViewModel(app)
        compose.waitUntil(10_000) { shadowOf(Looper.getMainLooper()).idle(); next.recent.value == listOf(deck("Swamp things"), deck("Zombies"), bulk) }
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
