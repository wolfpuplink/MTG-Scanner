package com.mtgscanner.app

import android.app.Application
import com.mtgscanner.app.data.SpellbookClient
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.estimateBracket
import com.mtgscanner.app.data.parseCard
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** Reading what Commander Spellbook says about a deck, as it answers since the end of 2026. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SpellbookTest {
    private val server = MockWebServer()
    private val client = SpellbookClient(server.url("/"))

    @After fun stop() = server.shutdown()

    private fun item(name: String, quantity: Int = 1, commander: Boolean = false) = DeckCardItem(
        parseCard(JSONObject("""{"id":"$name","name":"$name","set":"tst","set_name":"Test","collector_number":"1","rarity":"rare","finishes":["nonfoil"]}""")),
        false, quantity, commander,
    )

    private val deck = listOf(item("Tymna the Weaver", commander = true), item("Thassa's Oracle"), item("Demonic Consultation"), item("Armageddon"), item("Time Warp", 2))

    private fun combo(id: String, vararg cards: String, result: String) =
        """{"id":"$id","uses":[${cards.joinToString { """{"card":{"name":"$it"},"quantity":1}""" }}],"requires":[],"produces":[{"feature":{"name":"$result"}}]}"""

    private fun page(vararg combos: String, next: String? = null) =
        answer("""{"count":null,"next":${next?.let { "\"$it\"" }},"previous":null,"results":{"identity":"UB","included":[${combos.joinToString()}],"almostIncluded":[]}}""")

    private fun answer(json: String) = server.enqueue(MockResponse().setBody(json))

    private val reasons = """{"bracket":5,"verdicts":[],"reasons":[
        {"rule":"contextual_two_card_combo","notAllowed":[],"judgementCall":[1,2,3],"cards":[],"variants":["1274-3693"]},
        {"rule":"extra_turn_cards","notAllowed":[1,2,3],"judgementCall":[],"cards":["Time Warp"],"variants":[]},
        {"rule":"mass_land_denial","notAllowed":[1,2,3,4],"judgementCall":[],"cards":["Armageddon"],"variants":[]},
        {"rule":"two_card_combo","notAllowed":[1,2,3],"judgementCall":[],"cards":[],"variants":["742-1295"]}]}"""
    private val oracle = combo("742-1295", "Demonic Consultation", "Thassa's Oracle", result = "Win the game")
    private val ballista = combo("1274-3693", "Heliod, Sun-Crowned", "Walking Ballista", result = "Infinite damage")

    @Test fun `combos come with what counts for the bracket`() = runBlocking {
        answer(reasons)
        page(ballista, combo("9", "A", "B", "C", result = "Infinite mana"), oracle)
        val report = client.check(deck)
        assertEquals(listOf("742-1295", "1274-3693", "9"), report.combos.map { it.id })
        assertEquals(listOf(true to false, false to true, false to false), report.combos.map { it.twoCard to it.maybeTwoCard })
        assertEquals(listOf("Demonic Consultation", "Thassa's Oracle") to listOf("Win the game"), report.combos.first().let { it.cards to it.results })
        assertEquals(listOf("Armageddon") to listOf("Time Warp", "Time Warp"), report.massLandDenial to report.extraTurns)
        assertEquals(5, estimateBracket(deck, report).bracket.number)
        val (estimate, combos) = server.takeRequest() to server.takeRequest()
        assertEquals(listOf("/estimate-bracket", "/find-my-combos"), listOf(estimate.path, combos.path))
        val sent = JSONObject(estimate.body.readUtf8())
        assertEquals("""[{"card":"Tymna the Weaver","quantity":1}]""", sent.getJSONArray("commanders").toString())
        assertEquals(4, sent.getJSONArray("main").length())
    }

    @Test fun `looks further down a long list for the combos that count`() = runBlocking {
        answer(reasons)
        page(ballista, next = "${server.url("/")}find-my-combos?offset=1000")
        page(oracle, next = "${server.url("/")}find-my-combos?offset=2000")
        assertEquals(2, client.check(deck).combos.size)
        assertEquals("no more than it takes", 3, server.requestCount)
    }

    /** The deck check goes on without combos after an [IOException]. */
    @Test fun `an answer that can't be read counts as no answer`() {
        answer("""{"cards":[],"combos":[]}""")
        assertThrows(IOException::class.java) { runBlocking { client.check(deck) } }
        answer(reasons)
        answer("<html>Down for maintenance</html>")
        assertThrows(IOException::class.java) { runBlocking { client.check(deck) } }
        server.enqueue(MockResponse().setResponseCode(429))
        assertTrue(assertThrows(IOException::class.java) { runBlocking { client.check(deck) } }.message!!.contains("429"))
    }
}
