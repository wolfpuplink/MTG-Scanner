package com.mtgscanner.app.sync

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** What friends can be shown. */
enum class Share(val path: String) {
    COLLECTION("collection") {
        // Three entries a card: its id, whether it's foil, and how many.
        override fun content(records: Records) = JSONArray().also { list ->
            records.of(Kind.COLLECTION).forEach { row -> row.forEach { list.put(it.toString()) } }
        }.toString()
    },
    DECKS("decks") {
        override fun content(records: Records): String {
            val cards = records.of(Kind.DECK_CARD).groupBy { it[0] }
            val decks = records.filterKeys { Kind.of(it) == Kind.DECK }.toSortedMap()
            return JSONArray(decks.map { (key, record) ->
                val row = Kind.DECK.row(key, record.value)
                val id = key.substringAfter('|')
                JSONObject().put("id", id).put("name", row[0]).put("format", row[2]).put(
                    "cards",
                    JSONArray(cards[id].orEmpty().map { c -> JSONArray(listOf(c[1], c[2], c[3], c[5]).map { it.toString() }) }),
                )
            }).toString()
        }
    };

    /** The same on every phone that has the same [records]. */
    abstract fun content(records: Records): String

    protected fun Records.of(kind: Kind) = filterKeys { Kind.of(it) == kind }.toSortedMap().map { (key, record) -> kind.row(key, record.value) }
}

data class SharedCard(val id: String, val foil: Boolean, val quantity: Int, val commander: Boolean = false) {
    companion object {
        fun list(json: String): List<SharedCard> = readable {
            val a = JSONArray(json)
            (0 until a.length() / 3).map { SharedCard(a.getString(it * 3), a.getString(it * 3 + 1) == "1", a.getInt(it * 3 + 2)) }
        }
    }
}

data class SharedDeck(val id: String, val name: String, val format: String?, val cards: List<SharedCard>) {
    companion object {
        fun list(json: String): List<SharedDeck> = readable {
            val a = JSONArray(json)
            (0 until a.length()).map { i ->
                val deck = a.getJSONObject(i)
                val cards = deck.getJSONArray("cards")
                SharedDeck(
                    deck.getString("id"), deck.getString("name"), if (deck.has("format")) deck.getString("format") else null,
                    (0 until cards.length()).map {
                        val c = cards.getJSONArray(it)
                        SharedCard(c.getString(0), c.getString(1) == "1", c.getInt(2), c.getString(3) == "1")
                    },
                )
            }
        }
    }
}

private fun <T> readable(read: () -> T): T = try {
    read()
} catch (e: JSONException) {
    throw IOException("What was shared can't be read", e)
}

fun shareHash(content: String) = MessageDigest.getInstance("SHA-256").digest(content.toByteArray()).joinToString("") { "%02x".format(it) }

fun packShare(content: String): ByteArray =
    ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(content.toByteArray()) } }.toByteArray()

/** It comes from someone else's phone, so there's a limit to what it may unpack to. */
fun readShare(data: ByteArray): String = GZIPInputStream(data.inputStream()).use { input ->
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        out.write(buffer, 0, n)
        if (out.size() > MAX_UNPACKED) throw IOException("What was shared is too big")
    }
    out.toString("UTF-8")
}

private const val MAX_UNPACKED = 16 * 1024 * 1024
