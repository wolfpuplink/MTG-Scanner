package com.mtgscanner.app.data

import androidx.room.Ignore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A specific printing of a card. Also stored locally as the cache behind history, collection and decks. */
@Entity(tableName = "cards", indices = [Index("setCode")])
data class Card(
    @PrimaryKey val id: String,
    val name: String,
    val manaCost: String?,
    val typeLine: String?,
    val oracleText: String?,
    val flavorText: String?,
    val power: String?,
    val toughness: String?,
    val loyalty: String?,
    val setName: String,
    val setCode: String,
    val collectorNumber: String,
    val rarity: String,
    val artist: String?,
    val imageUrls: List<String>,
    val scryfallUrl: String,
    val priceEur: String?,
    val priceEurFoil: String?,
    val priceUsd: String?,
    val priceUsdFoil: String?,
    /** Cardmarket product id, used to look the card up in Cardmarket's price guide. */
    val cardmarketId: Int? = null,
    /** True when this printing only exists in foil. */
    @ColumnInfo(defaultValue = "0") val foilOnly: Boolean = false,
    val manaValue: Double? = null,
    /** Letters from WUBRG, e.g. "WU". Empty for colourless. */
    val colorIdentity: String? = null,
    /** "format:legality" pairs. Null on cards saved before the app tracked formats. */
    val legalities: String? = null,
    @ColumnInfo(defaultValue = "0") val gameChanger: Boolean = false,
    /** Shared by every version of a card. Null on cards saved before the app tracked tags. */
    val oracleId: String? = null,
    /** Ids of the tokens and emblems it can make, with commas between them. Null on cards saved before the app tracked them. */
    val tokens: String? = null,
) {
    /** True for versions that only exist in online games. Only known on cards fresh from Scryfall. */
    @Ignore var digitalOnly: Boolean = false
}

/** Smaller image for lists. Scryfall image URLs differ only by the size folder. */
val Card.thumbUrl: String? get() = imageUrls.firstOrNull()?.replace("/normal/", "/small/")
val Card.eurValue: Double? get() = eurValue(foil = foilOnly)

/** "legal", "not_legal", "banned" or "restricted"; null when not known yet. */
fun Card.legalityIn(format: DeckFormat): String? =
    legalities?.split(",")?.firstNotNullOfOrNull { pair ->
        pair.substringAfter(":").takeIf { pair.substringBefore(":") == format.key }
    }

/** Value of one copy. Falls back to the other finish when Cardmarket has no price for this one. */
fun Card.eurValue(foil: Boolean): Double? =
    (if (foil) priceEurFoil ?: priceEur else priceEur ?: priceEurFoil)?.toDoubleOrNull()

/**
 * Thin wrapper around the public Scryfall API (https://scryfall.com/docs/api).
 * Scryfall asks clients to send a User-Agent and Accept header and to keep to
 * roughly 10 requests per second, or 2 for searches, so every call goes through a small throttle.
 */
/** Finding a scanned card. */
interface CardLookup {
    suspend fun named(fuzzyName: String, setCode: String? = null): Card?
    suspend fun printings(name: String): List<Printing>
    suspend fun bySetAndNumber(setCode: String, collectorNumber: String): Card?
}

class ScryfallClient : GameCards, CardLookup {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
            )
        }
        .build()

    private val throttle = Mutex()
    private var nextRequestAt = Long.MIN_VALUE
    private var nextSearchAt = Long.MIN_VALUE

    /** Fuzzy name lookup, optionally limited to one set. Returns null if nothing matches. */
    override suspend fun named(fuzzyName: String, setCode: String?): Card? {
        val url = BASE.newBuilder()
            .addPathSegment("cards")
            .addPathSegment("named")
            .addQueryParameter("fuzzy", fuzzyName)
            .apply { if (setCode != null) addQueryParameter("set", setCode.lowercase()) }
            .build()
        return get(url)?.let(::parseCard)
    }

    private val recentPrintings = object : LinkedHashMap<String, List<Printing>>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, List<Printing>>) = size > 40
    }

    /** Every paper version of a card, newest first. [name] must be the exact name. */
    override suspend fun printings(name: String): List<Printing> {
        synchronized(recentPrintings) { recentPrintings[name] }?.let { return it }
        val found = mutableListOf<Printing>()
        for (page in 1..MAX_PAGES) {
            val url = BASE.newBuilder()
                .addPathSegments("cards/search")
                .addQueryParameter("q", "!\"$name\" game:paper")
                .addQueryParameter("unique", "prints")
                .addQueryParameter("order", "released")
                .addQueryParameter("page", "$page")
                .build()
            val result = get(url) ?: break
            val data = result.getJSONArray("data")
            (0 until data.length()).mapTo(found) { parsePrinting(data.getJSONObject(it)) }
            if (!result.optBoolean("has_more")) break
        }
        if (found.isNotEmpty()) synchronized(recentPrintings) { recentPrintings[name] = found }
        return found
    }

    /** Every paper card in a set, all versions included. Empty if Scryfall doesn't know the set. */
    suspend fun setCards(setCode: String): List<Printing> {
        val found = mutableListOf<Printing>()
        var page = 1
        while (true) {
            val url = BASE.newBuilder()
                .addPathSegments("cards/search")
                .addQueryParameter("q", "e:${setCode.lowercase()} game:paper")
                .addQueryParameter("unique", "prints")
                .addQueryParameter("order", "set")
                .addQueryParameter("page", "${page++}")
                .build()
            val result = get(url) ?: return found
            val data = result.getJSONArray("data")
            (0 until data.length()).mapTo(found) { parsePrinting(data.getJSONObject(it)) }
            if (!result.optBoolean("has_more")) return found
        }
    }

    /** Looks for [query], or for the card with the name nearest to [text] if that finds nothing. */
    suspend fun search(text: String, query: String): FoundCards {
        val url = BASE.newBuilder().addPathSegments("cards/search").addQueryParameter("q", query).addQueryParameter("order", "edhrec").build()
        val result = get(url)
        val data = result?.optJSONArray("data")
        if (data == null || data.length() == 0) {
            val near = if (text.trim().length < 3) null else named(text.trim())
            return listOfNotNull(near).let { FoundCards(it, it.size) }
        }
        val cards = (0 until data.length()).map { parseCard(data.getJSONObject(it)) }
        return FoundCards(cards.nearestFirst(text), result.optInt("total_cards", cards.size))
    }

    /** The first page of cards matching a search, most played on EDHREC first. */
    suspend fun mostPlayed(query: String): List<Card> {
        val url = BASE.newBuilder()
            .addPathSegments("cards/search")
            .addQueryParameter("q", query)
            .addQueryParameter("order", "edhrec")
            .build()
        val data = get(url)?.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).map { parseCard(data.getJSONObject(it)) }
    }

    /** Cards with all of the words in their name, or else the one with the nearest name. */
    override suspend fun find(name: String): List<Card> {
        val words = name.replace("\"", " ").split(" ").filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return mostPlayed(words.joinToString(" ") { "name:\"$it\"" }).ifEmpty { listOfNotNull(named(name)) }
    }

    override suspend fun rulings(card: Card): List<Ruling> {
        val data = get(BASE.newBuilder().addPathSegments("cards/${card.id}/rulings").build())?.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).map { i -> data.getJSONObject(i).let { Ruling(it.getString("published_at"), it.getString("comment")) } }
    }

    @Volatile private var planes: List<Card> = emptyList()

    /** Every plane and phenomenon for Planechase. They fit on one page. */
    override suspend fun planes(): List<Card> =
        planes.ifEmpty { mostPlayed("(t:plane or t:phenomenon) layout:planar -is:funny").also { planes = it } }

    /** Exact printing lookup by set code + collector number. */
    override suspend fun bySetAndNumber(setCode: String, collectorNumber: String): Card? {
        val url = BASE.newBuilder()
            .addPathSegment("cards")
            .addPathSegment(setCode.lowercase())
            .addPathSegment(collectorNumber)
            .build()
        return get(url)?.let(::parseCard)
    }

    /** Fresh copy of a card (e.g. to update prices). */
    suspend fun byId(id: String): Card? {
        val url = BASE.newBuilder().addPathSegment("cards").addPathSegment(id).build()
        return get(url)?.let(::parseCard)
    }

    /** Fetches many cards at once. Cards Scryfall no longer knows are left out. */
    suspend fun byIds(ids: List<String>): List<Card> = lookUp(ids.map { JSONObject().put("id", it) })

    /** Exact names, or the front half of a double card's. Unknown names are left out. */
    suspend fun byNames(names: List<String>): List<Card> = lookUp(names.map { JSONObject().put("name", it) })

    /** Set codes with collector numbers. */
    suspend fun byNumbers(numbers: List<Pair<String, String>>): List<Card> =
        lookUp(numbers.map { (set, number) -> JSONObject().put("set", set.lowercase()).put("collector_number", number) })

    private suspend fun lookUp(wanted: List<JSONObject>): List<Card> = wanted.chunked(MAX_BATCH).flatMap { batch ->
        val identifiers = JSONArray(batch)
        val body = JSONObject().put("identifiers", identifiers).toString()
            .toRequestBody("application/json".toMediaType())
        val url = BASE.newBuilder().addPathSegments("cards/collection").build()
        val data = fetch(Request.Builder().url(url).post(body).build())?.optJSONArray("data")
        (0 until (data?.length() ?: 0)).map { parseCard(data!!.getJSONObject(it)) }
    }

    /** Downloads the community's tags for every card, as gzipped JSON lines. */
    suspend fun downloadTags(target: File) {
        val url = BASE.newBuilder().addPathSegments("bulk-data/oracle-tags").build()
        val file = get(url)?.str("jsonl_download_uri") ?: throw IOException("Scryfall has no tag file")
        withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(file).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Scryfall returned HTTP ${response.code}")
                val body = response.body ?: throw IOException("Scryfall sent an empty file")
                target.outputStream().use { body.byteStream().copyTo(it) }
            }
        }
    }

    private suspend fun get(url: HttpUrl): JSONObject? = fetch(Request.Builder().url(url).build())

    /** Returns parsed JSON, or null if not found or a bad query. Throws on network errors, 5xx and when rate limited. */
    private suspend fun fetch(request: Request): JSONObject? = withContext(Dispatchers.IO) {
        throttle.withLock {
            // Searches have a stricter limit than looking a card up directly.
            val isSearch = request.url.pathSegments.getOrNull(1) in setOf("named", "search", "collection")
            val now = System.nanoTime() / 1_000_000
            val start = maxOf(now, nextRequestAt, if (isSearch) nextSearchAt else now)
            delay(start - now)
            nextRequestAt = start + MIN_GAP_MS
            if (isSearch) nextSearchAt = start + MIN_SEARCH_GAP_MS
        }
        http.newCall(request).execute().use { resp ->
            when {
                resp.code == 429 -> throw IOException("Scryfall is busy. Wait half a minute, then try again.")
                resp.code in 400..499 -> null
                !resp.isSuccessful -> throw IOException("Scryfall returned HTTP ${resp.code}")
                else -> JSONObject(resp.body?.string() ?: throw IOException("Empty response"))
            }
        }
    }

    companion object {
        const val USER_AGENT = "ScryWolf/2.1 (Android)"
        private val BASE = "https://api.scryfall.com".toHttpUrl()
        private const val MIN_GAP_MS = 100L
        private const val MIN_SEARCH_GAP_MS = 500L
        /** Pages hold 175 cards. Only basic lands need more than one or two. */
        private const val MAX_PAGES = 6
        /** Scryfall accepts at most 75 cards per batch. */
        private const val MAX_BATCH = 75
    }
}

private fun JSONObject.str(key: String): String? =
    if (has(key) && !isNull(key)) getString(key).takeIf { it.isNotBlank() } else null

internal fun parseCard(o: JSONObject): Card {
    val facesJson = o.optJSONArray("card_faces")
    val faces = (0 until (facesJson?.length() ?: 0)).map { facesJson!!.getJSONObject(it) }

    // Double-faced / split cards keep some fields on each face instead of the top level.
    fun field(key: String, separator: String): String? =
        o.str(key) ?: faces.mapNotNull { it.str(key) }.takeIf { it.isNotEmpty() }?.joinToString(separator)

    val images = o.optJSONObject("image_uris")?.str("normal")?.let { listOf(it) }
        ?: faces.mapNotNull { it.optJSONObject("image_uris")?.str("normal") }

    val prices = o.optJSONObject("prices")
    val finishes = o.optJSONArray("finishes")
    val finishNames = (0 until (finishes?.length() ?: 0)).map { finishes!!.getString(it) }

    return Card(
        id = o.getString("id"),
        name = o.getString("name"),
        manaCost = field("mana_cost", " // "),
        typeLine = field("type_line", " // "),
        oracleText = field("oracle_text", "\n\n—\n\n"),
        flavorText = field("flavor_text", "\n\n"),
        power = field("power", " // "),
        toughness = field("toughness", " // "),
        loyalty = field("loyalty", " // "),
        setName = o.optString("set_name"),
        setCode = o.optString("set").uppercase(),
        collectorNumber = o.optString("collector_number"),
        rarity = o.optString("rarity").replaceFirstChar { it.uppercase() },
        artist = o.str("artist"),
        imageUrls = images,
        scryfallUrl = o.optString("scryfall_uri"),
        priceEur = prices?.str("eur"),
        priceEurFoil = prices?.str("eur_foil"),
        priceUsd = prices?.str("usd"),
        priceUsdFoil = prices?.str("usd_foil"),
        cardmarketId = o.optInt("cardmarket_id").takeIf { it > 0 },
        foilOnly = finishNames.isNotEmpty() && "nonfoil" !in finishNames,
        manaValue = o.optDouble("cmc").takeIf { !it.isNaN() },
        colorIdentity = o.optJSONArray("color_identity")?.let { a -> (0 until a.length()).joinToString("") { a.getString(it) } },
        legalities = o.optJSONObject("legalities")?.let { l -> l.keys().asSequence().joinToString(",") { "$it:${l.getString(it)}" } },
        gameChanger = o.optBoolean("game_changer"),
        oracleId = field("oracle_id", "\n")?.substringBefore("\n"),
        tokens = o.optJSONArray("all_parts").let { a -> (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) } }
            .filter { (it.optString("component") == "token" || it.optString("type_line").startsWith("Emblem")) && it.optString("id") != o.getString("id") }
            .joinToString(",") { it.getString("id") },
    ).apply { digitalOnly = o.optBoolean("digital") }
}
