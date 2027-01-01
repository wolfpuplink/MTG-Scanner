package com.mtgscanner.app.sync

import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.HIDDEN_DECK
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
        // Three entries a card: its id, whether it's foil, and how many. The last entry says where they are, and
        // apps from before that leave it be, as it's no whole card.
        override fun content(records: Records): String {
            fun list(rows: List<List<Any?>>) = JSONArray().also { list -> rows.forEach { row -> row.forEach { list.put(it.toString()) } } }
            val cards = records.of(Kind.COLLECTION)
            val used = HashMap<List<Any?>, Long>()
            records.of(Kind.DECK_CARD).forEach { used.merge(it.subList(1, 3), (it[3] as Number).toLong() - (it[4] as Number).toLong(), Long::plus) }
            val inDecks = cards.mapNotNull { (id, foil, quantity) ->
                minOf(used[listOf(id, foil)] ?: 0, (quantity as Number).toLong()).takeIf { it > 0 }?.let { listOf(id, foil, it) }
            }
            val filed = records.of(Kind.FOLDER_CARD).groupBy({ it[0] }, { it.drop(1) })
            val boxes = records.filterKeys { Kind.of(it) == Kind.FOLDER }.toSortedMap().map { (key, record) ->
                JSONObject().put("name", Kind.FOLDER.row(key, record.value)[0]).put("cards", list(filed[key.substringAfter('|')].orEmpty()))
            }
            return list(cards).put(JSONObject().put("decks", list(inDecks)).put("boxes", JSONArray(boxes))).toString()
        }
    },
    DECKS("decks") {
        override fun content(records: Records): String {
            val cards = records.of(Kind.DECK_CARD).groupBy { it[0] }
            val results = records.of(Kind.GAME).groupBy({ it[0] }, { it[4] })
            val decks = records.filterKeys { Kind.of(it) == Kind.DECK }
                .filter { (key, record) -> HIDDEN_DECK !in Kind.DECK.row(key, record.value)[3]?.toString().orEmpty().split("\n") }.toSortedMap()
            return JSONArray(decks.map { (key, record) ->
                val row = Kind.DECK.row(key, record.value)
                val id = key.substringAfter('|')
                JSONObject().put("id", id).put("name", row[0]).put("format", row[2]).put(
                    "cards",
                    JSONArray(cards[id].orEmpty().map { c -> JSONArray(listOf(c[1], c[2], c[3], c[5]).map { it.toString() }) }),
                ).also { deck ->
                    results[id]?.let { all -> deck.put("record", JSONArray(GameResult.entries.map { r -> all.count { it == r.name } })) }
                }
            }).toString()
        }
    };

    /** The same on every phone that has the same [records]. */
    abstract fun content(records: Records): String

    protected fun Records.of(kind: Kind) = filterKeys { Kind.of(it) == kind }.toSortedMap().map { (key, record) -> kind.row(key, record.value) }
}

data class SharedCard(val id: String, val foil: Boolean, val quantity: Int, val commander: Boolean = false) {
    companion object {
        internal fun list(a: JSONArray): List<SharedCard> =
            (0 until a.length() / 3).map { SharedCard(a.getString(it * 3), a.getString(it * 3 + 1) == "1", a.getInt(it * 3 + 2)) }
    }
}

data class SharedBox(val name: String, val cards: List<SharedCard>)

/** A friend's collection. Without [inDecks] and [boxes] it was shared by an older version of the app. */
data class SharedCollection(val cards: List<SharedCard>, val inDecks: List<SharedCard>?, val boxes: List<SharedBox>?) {
    /** What's in neither a box nor a deck. */
    val unsorted: List<SharedCard> by lazy {
        val sorted = (inDecks.orEmpty() + boxes.orEmpty().flatMap { it.cards }).groupBy { it.id to it.foil }.mapValues { (_, c) -> c.sumOf { it.quantity } }
        cards.map { it.copy(quantity = it.quantity - (sorted[it.id to it.foil] ?: 0)) }.filter { it.quantity > 0 }
    }

    companion object {
        fun read(json: String): SharedCollection = readable {
            val a = JSONArray(json)
            val places = a.optJSONObject(a.length() - 1)
            val boxes = places?.getJSONArray("boxes")
            SharedCollection(
                SharedCard.list(a), places?.getJSONArray("decks")?.let(SharedCard::list),
                boxes?.let { List(it.length(), it::getJSONObject).map { b -> SharedBox(b.getString("name"), SharedCard.list(b.getJSONArray("cards"))) } },
            )
        }
    }
}

data class SharedDeck(
    val id: String, val name: String, val format: String?, val cards: List<SharedCard>,
    /** Null without games, or from an older version of the app. */
    val record: GameRecord? = null,
) {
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
                    deck.optJSONArray("record")?.let { r -> GameRecord(r.getInt(0), r.getInt(1), r.getInt(2)) },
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
