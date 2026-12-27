package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.DeckCardItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/** Commander brackets as of 14 December 2026. */
enum class Bracket(val number: Int, val label: String) {
    BATTLECRUISER(2, "Battlecruiser"),
    CLASH(3, "Clash"),
    HIGH_POWER(4, "High-Power"),
    UNLIMITED(5, "Unlimited"),
}

data class Combo(
    val id: String,
    val cards: List<String>,
    val results: List<String>,
    /** Two cards that do something decisive with little else needed. */
    val twoCard: Boolean,
    /** Might count as a two-card combo; a person has to judge. */
    val maybeTwoCard: Boolean,
    val massLandDenial: Boolean,
    val extraTurns: Boolean,
) {
    val url get() = "https://commanderspellbook.com/combo/$id/"
}

/** What Commander Spellbook found in a deck. */
data class SpellbookReport(
    val combos: List<Combo>,
    val massLandDenial: List<String>,
    /** One entry per copy. */
    val extraTurns: List<String>,
)

data class BracketEstimate(
    val bracket: Bracket,
    /** Why it isn't lower. Empty for the lowest bracket. */
    val reasons: List<String>,
    val gameChangers: List<String>,
    val fastMana: List<String>,
)

/** Game Changers in the official "Permanent Fast Mana" category, which Bracket 3 doesn't allow. */
private val PERMANENT_FAST_MANA = setOf(
    "Ancient Tomb", "Chrome Mox", "Gaea's Cradle", "Gemstone Caverns", "Grim Monolith", "Lion's Eye Diamond",
    "Mana Vault", "Mishra's Workshop", "Mox Amber", "Mox Diamond", "Mox Opal", "Serra's Sanctum",
)

/**
 * The lowest bracket whose card limits the deck fits, following
 * https://magic.wizards.com/en/news/announcements/commander-brackets-beta-update-december-14-2026
 *
 * Brackets 1 and 2 share the same limits, so 2 is the lowest given. [spellbook] is null when it
 * couldn't be reached, in which case only Game Changers are counted.
 */
fun estimateBracket(cards: List<DeckCardItem>, spellbook: SpellbookReport?): BracketEstimate {
    val gameChangers = cards.filter { it.card.gameChanger }.map { it.card.name }.distinct()
    val fastMana = gameChangers.filter { it in PERMANENT_FAST_MANA }
    val combos = spellbook?.combos.orEmpty()

    val unlimited = buildList {
        if (gameChangers.size > 6) add("${gameChangers.size} Game Changers; Bracket 4 allows six")
        if (fastMana.size > 3) add("${fastMana.size} fast-mana Game Changers; Bracket 4 allows three")
        val denial = spellbook?.massLandDenial.orEmpty()
        if (denial.isNotEmpty()) add("Mass land denial: ${denial.joinToString()}")
        combos.filter { it.massLandDenial }.forEach { add("Combo that denies lands: ${it.cards.joinToString(" + ")}") }
    }
    val highPower = buildList {
        if (gameChangers.size in 4..6) add("${gameChangers.size} Game Changers; Bracket 3 allows three")
        if (fastMana.size in 1..3) add("Fast-mana Game Changers: ${fastMana.joinToString()}")
        combos.filter { it.twoCard }.forEach { add("Two-card combo: ${it.cards.joinToString(" + ")}") }
        val turns = spellbook?.extraTurns.orEmpty()
        if (turns.size > 1) add("More than one extra-turn card: ${turns.distinct().joinToString()}")
        combos.filter { it.extraTurns && !it.twoCard }
            .forEach { add("Combo that repeats extra turns: ${it.cards.joinToString(" + ")}") }
    }
    val clash = buildList {
        if (gameChangers.size in 1..3) add("Has Game Changers; Bracket 2 allows none")
    }
    val bracket = when {
        unlimited.isNotEmpty() -> Bracket.UNLIMITED
        highPower.isNotEmpty() -> Bracket.HIGH_POWER
        clash.isNotEmpty() -> Bracket.CLASH
        else -> Bracket.BATTLECRUISER
    }
    return BracketEstimate(bracket, (unlimited + highPower).ifEmpty { clash }, gameChangers, fastMana)
}

/** Commander Spellbook's public API: https://backend.commanderspellbook.com/schema/ */
class SpellbookClient {
    private val http = OkHttpClient.Builder().readTimeout(40, TimeUnit.SECONDS).build()

    /** Sends the card names and quantities, and nothing else. */
    suspend fun check(cards: List<DeckCardItem>): SpellbookReport = withContext(Dispatchers.IO) {
        fun list(commander: Boolean) = JSONArray(
            // Versions of a card count as the same card.
            cards.filter { it.commander == commander }.groupBy { it.card.name }
                .map { (name, copies) -> JSONObject().put("card", name).put("quantity", copies.sumOf { it.quantity }) }
        )
        val body = JSONObject().put("main", list(false)).put("commanders", list(true)).toString()
        val request = Request.Builder()
            .url("https://backend.commanderspellbook.com/estimate-bracket")
            .header("User-Agent", ScryfallClient.USER_AGENT)
            .header("Accept", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Commander Spellbook returned HTTP ${response.code}")
            parseSpellbook(response.body!!.string())
        }
    }
}

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

fun parseSpellbook(json: String): SpellbookReport {
    val root = JSONObject(json)
    val cards = root.getJSONArray("cards").objects()
    fun flagged(flag: String) = cards.filter { it.getBoolean(flag) }
        .flatMap { c -> List(c.getInt("quantity")) { c.getJSONObject("card").getString("name") } }

    val combos = root.getJSONArray("combos").objects().map { c ->
        val combo = c.getJSONObject("combo")
        val uses = combo.getJSONArray("uses").objects()
        val requires = combo.getJSONArray("requires").objects()
        val pieces = (uses + requires).sumOf { it.optInt("quantity", 1) }
        // Spellbook doesn't count your commander as a piece. The official rule makes no such exception.
        val twoCard = pieces <= 2 && c.getBoolean("relevant") && c.getBoolean("definitelyTwoCard")
        Combo(
            id = combo.getString("id"),
            cards = uses.map { it.getJSONObject("card").getString("name") } +
                requires.map { it.getJSONObject("template").getString("name") },
            results = combo.getJSONArray("produces").objects().map { it.getJSONObject("feature").getString("name") },
            twoCard = twoCard,
            maybeTwoCard = !twoCard && c.getBoolean("borderlineRelevant") && c.getBoolean("arguablyTwoCard"),
            massLandDenial = c.getBoolean("massLandDenial"),
            extraTurns = c.getBoolean("extraTurn"),
        )
    }
    return SpellbookReport(
        combos = combos.sortedByDescending { (if (it.twoCard) 2 else 0) + (if (it.maybeTwoCard) 1 else 0) },
        massLandDenial = flagged("massLandDenial").distinct(),
        extraTurns = flagged("extraTurn"),
    )
}

/** EDHREC's page for a commander or a pair. EDHREC has no API for apps, so the app only links to it. */
fun edhrecUrl(commanders: List<Card>): String? {
    if (commanders.isEmpty()) return null
    val slugs = commanders.map { card ->
        Normalizer.normalize(card.name.substringBefore(" // "), Normalizer.Form.NFD)
            .lowercase()
            .replace(Regex("[^a-z0-9\\s-]"), "")
            .trim()
            .replace(Regex("[\\s-]+"), "-")
    }
    return "https://edhrec.com/commanders/" + slugs.sorted().joinToString("-")
}

/** The result of checking a deck. */
data class DeckCheck(
    val format: DeckFormat,
    val cards: List<DeckCardItem>,
    val problems: List<String>,
    val stats: DeckStats,
    /** Null for formats other than Commander. */
    val bracket: BracketEstimate?,
    /** Null when it wasn't needed or couldn't be reached. */
    val spellbook: SpellbookReport?,
    val scores: List<DeckScore> = emptyList(),
    /** False until the list of what cards do has been downloaded, without which only mana can be scored. */
    val tagsKnown: Boolean = true,
)
