package com.mtgscanner.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mtgscanner.app.data.*
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.scan.ParsedCard
import com.mtgscanner.app.scan.pickPrinting
import com.mtgscanner.app.ui.AddedBanner
import com.mtgscanner.app.ui.VersionList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Telling versions of a card apart, and correcting a copy's version or finish. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VersionTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(), MtgDatabase::class.java,
    ).build()
    private val repo = Repository(db, ScryfallClient())

    @After fun close() = db.close()

    private fun version(
        set: String, number: String, year: Int, artist: String = "Micah Epstein",
        finishes: String = "\"nonfoil\",\"foil\"", extra: String = "",
    ) = parsePrinting(
        JSONObject(
            """{"id":"$set-$number","name":"Expedited Inheritance","set":"$set","set_name":"Set $set","rarity":"mythic",
            "collector_number":"$number","released_at":"$year-02-09","artist":"$artist","finishes":[$finishes],
            "prices":{"eur":"1.00","eur_foil":"3.00"}$extra}"""
        )
    )

    private val versions = listOf(
        version("pmkm", "123p", 2024, extra = ""","promo":true,"promo_types":["promopack"]"""),
        version("mkm", "404", 2024, extra = ""","frame_effects":["extendedart"]"""),
        version("mkm", "123", 2024),
        version("ice", "88", 1995, artist = "Anson Maddocks"),
        version("5ed", "101", 1997, artist = "Anson Maddocks"),
    )

    private fun pick(vararg info: String, set: String? = null) =
        pickPrinting(versions, info.toList(), set, fallbackId = "mkm-404")!!.let { it.printing.card.id to it.sure }

    @Test fun `set code and number decide`() {
        assertEquals("mkm-123" to true, pick("R 0123", "MKM • EN MICAH EPSTEIN"))
        assertEquals("mkm-404" to true, pick("M 0404", "MKM EN"))
        assertEquals("dot lost and glued together", "mkm-123" to true, pick("0123 M", "MKMEN"))
        assertEquals("O read for 0", "mkm-123" to true, pick("M O123", "MKM"))
    }

    @Test fun `partial small print still helps, and doubt is admitted`() {
        assertEquals("number alone", "mkm-404" to true, pick("M 0404"))
        assertEquals("set alone fits two", "mkm-404" to false, pick("MKM • EN"))
        assertEquals("nothing read", "mkm-404" to false, pick())
        assertEquals("the box's set helps", "mkm-123" to true, pick("0123", set = "MKM"))
    }

    @Test fun `old cards go by artist and year`() {
        assertEquals("5ed-101" to true, pick("ILLUS. ANSON MADDOCKS", "© 1993-1997 WIZARDS OF THE COAST"))
        assertEquals("ice-88" to true, pick("ILLUS. © ANSOM MADDOCKS", "™ & © 1995 WIZARDS OF THE COAST"))
        assertEquals("the set's size isn't a number", "mkm-404" to true, pick("404/123"))
    }

    @Test fun `power and toughness isn't a collector number`() {
        val creature = ParsedCard(listOf("Bear"), listOf("3/3", "123/286 R", "MKM ★ EN"))
        assertEquals("123" to "MKM", creature.collectorNumber to creature.setCode)
        assertNull(ParsedCard(listOf("Bear"), listOf("3/3")).collectorNumber)
        val later = ParsedCard(listOf("Bear"), listOf("MKM • EN")).withInfo(listOf("R 0123"))
        assertEquals("frames add up", "123" to "MKM", later.collectorNumber to later.setCode)
    }

    @Test fun `versions are described`() {
        assertEquals(listOf(listOf("Promo pack"), listOf("Extended art"), emptyList<String>()), versions.take(3).map { it.details })
        val foilOnly = version("slc", "114", 2026, finishes = "\"foil\"", extra = ""","promo_types":["surgefoil"]""")
        assertEquals(listOf("Surge foil", "Foil only"), foilOnly.details)
        assertTrue(foilOnly.finish(foil = false))
        assertFalse(version("x", "1", 2020, finishes = "\"nonfoil\"").finish(foil = true))
    }

    // ---------- Correcting copies ----------

    private suspend fun owned(id: String) = repo.observeOwned(id).first().map { it.foil to it.quantity }

    @Test fun `one copy changes version or finish and the rest stay`() = runBlocking {
        val wrong = repo.recordScan(versions[1].card)
        val right = repo.saveVersion(versions[2].card)

        repo.changeCollection(wrong.id, false, 3)
        repo.replaceCopy(Place.Collection, wrong.id, false, wrong.id, true)
        assertEquals(listOf(false to 2, true to 1), owned(wrong.id))
        assertEquals("foils are worth their own price", 5.0, totalEur(repo.collection.first()), 0.001)
        repo.replaceCopy(Place.Collection, wrong.id, true, right.id, true)
        assertEquals(listOf(true to 1), owned(right.id))
        repo.replaceCopy(Place.Collection, "nothing", false, right.id, true)
        assertEquals("a copy that's gone isn't made up", listOf(true to 1), owned(right.id))

        val deck = repo.createDeck("Deck")
        repo.changeDeck(deck, wrong.id, false, 1)
        repo.toggleCommander(deck, wrong.id, false)
        repo.replaceCopy(Place.InDeck(deck), wrong.id, false, right.id, true)
        val inDeck = repo.observeDeckCards(deck).first().single()
        assertEquals(listOf(right.id, true, true), listOf(inDeck.card.id, inDeck.foil, inDeck.commander))
    }

    @Test fun `copies in packs are listed once and move together`() = runBlocking {
        val wrong = repo.recordScan(versions[1].card)
        val right = repo.saveVersion(versions[2].card)
        val box = repo.createBox("Karlov", "MKM", null, 1, 0)
        val pack = repo.observePacks(box).first().single().pack.id
        val filed = repo.addToPack(pack, wrong)
        repo.changeCollection(wrong.id, false, 1)
        assertEquals(listOf("Pack 1, Karlov", "Collection"), repo.copies(wrong.id).map { it.label })

        repo.replaceCopy(Place.InPack(filed), wrong.id, false, right.id, false)
        assertEquals(right.id, repo.observePackCards(pack).first().single().card.id)
        assertEquals(listOf(false to 1) to listOf(false to 1), owned(wrong.id) to owned(right.id))
        repo.correctHistory(wrong.id, right.id)
        assertEquals(right.id, repo.history.first().single().card.id)
    }

    // ---------- Screens ----------

    @Test fun `banner and version list`() {
        val tapped = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                Surface {
                    Column {
                        Column(Modifier.padding(16.dp)) {
                            AddedBanner(
                                UiState.Added(versions[1].card, Place.InDeck(1), "Elves", 1, foil = true, sure = false),
                                onFoil = { tapped += "foil $it" }, onVersion = { tapped += "version" }, onUndo = {}, onView = {},
                            )
                        }
                        VersionList(versions[1].card, versions, onPick = { tapped += it.card.id })
                    }
                }
            }
        }
        compose.onNodeWithText("Foil").performClick()
        compose.onNodeWithText("Version").performClick()
        compose.onNodeWithText("MKM #123 · 2024").performClick()
        assertEquals(listOf("foil false", "version", "mkm-123"), tapped)
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens/8-versions.png").apply { parentFile!!.mkdirs() }.outputStream()
            .use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
