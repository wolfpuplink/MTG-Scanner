package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.DeckCardItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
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
        if (gameChangers.size > 6) add("More than 6 Game Changers")
        if (fastMana.size > 3) add("More than 3 with fast mana")
        val denial = spellbook?.massLandDenial.orEmpty()
        if (denial.isNotEmpty()) add("Mass land denial: ${denial.joinToString()}")
        some(combos.count { it.massLandDenial }, "land denial combo")?.let(::add)
    }
    val highPower = buildList {
        if (gameChangers.size in 4..6) add("More than 3 Game Changers")
        if (fastMana.size in 1..3) add("Fast mana: ${fastMana.joinToString()}")
        some(combos.count { it.twoCard }, "two-card combo")?.let(::add)
        val turns = spellbook?.extraTurns.orEmpty()
        if (turns.size > 1) add("Extra turns: ${turns.distinct().joinToString()}")
        some(combos.count { it.extraTurns && !it.twoCard }, "extra-turns combo")?.let(::add)
    }
    val clash = buildList {
        if (gameChangers.size in 1..3) add("Has Game Changers")
    }
    val bracket = when {
        unlimited.isNotEmpty() -> Bracket.UNLIMITED
        highPower.isNotEmpty() -> Bracket.HIGH_POWER
        clash.isNotEmpty() -> Bracket.CLASH
        else -> Bracket.BATTLECRUISER
    }
    return BracketEstimate(bracket, (unlimited + highPower).ifEmpty { clash }, gameChangers, fastMana)
}

private fun some(count: Int, what: String) = if (count == 0) null else "$count $what${if (count == 1) "" else "s"}"

/** Commander Spellbook's public API: https://backend.commanderspellbook.com/schema/ */
class SpellbookClient(private val base: HttpUrl = "https://backend.commanderspellbook.com".toHttpUrl()) {
    private val http = OkHttpClient.Builder().readTimeout(40, TimeUnit.SECONDS).build()

    /** Sends the card names and quantities, and nothing else. */
    suspend fun check(cards: List<DeckCardItem>): SpellbookReport = withContext(Dispatchers.IO) {
        // Versions of a card count as the same card.
        fun copies(of: List<DeckCardItem>) = of.groupBy { it.card.name }.mapValues { (_, all) -> all.sumOf { it.quantity } }
        fun list(commander: Boolean) = JSONArray(
            copies(cards.filter { it.commander == commander }).map { (name, n) -> JSONObject().put("card", name).put("quantity", n) }
        )
        val deck = JSONObject().put("main", list(false)).put("commanders", list(true)).toString()
        try {
            val reasons = JSONObject(post(base.newBuilder().addPathSegment("estimate-bracket").build(), deck))
            val counted = reasons.getJSONArray("reasons").objects().flatMap { it.getJSONArray("variants").strings() }.toSet()
            // The list also has combos that are a card short, the best known first. One page is plenty for nearly any deck.
            val combos = mutableListOf<JSONObject>()
            var next: HttpUrl? = base.newBuilder().addPathSegment("find-my-combos").build()
            var pages = 0
            while (next != null && pages++ < MAX_PAGES) {
                val page = JSONObject(post(next, deck))
                combos += page.getJSONObject("results").getJSONArray("included").objects()
                if (combos.map { it.getString("id") }.containsAll(counted)) break
                // Only ever asks the same place again.
                next = page.optString("next").toHttpUrlOrNull()?.takeIf { it.host == base.host }
            }
            spellbookReport(reasons, combos, copies(cards))
        } catch (e: JSONException) {
            // As when it can't be reached: the rest of the deck check goes on without it.
            throw IOException("Commander Spellbook's answer can't be read", e)
        }
    }

    private fun post(url: HttpUrl, body: String): String {
        val request = Request.Builder().url(url)
            .header("User-Agent", ScryfallClient.USER_AGENT)
            .header("Accept", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Commander Spellbook returned HTTP ${response.code}")
            response.body!!.string()
        }
    }

    private companion object { const val MAX_PAGES = 3 }
}

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun JSONArray.strings() = (0 until length()).map { getString(it) }

/** [reasons] says which cards and combos matter for the bracket, [combos] what the deck's combos are, and [copies] how many of each card there are. */
fun spellbookReport(reasons: JSONObject, combos: List<JSONObject>, copies: Map<String, Int>): SpellbookReport {
    val rules = reasons.getJSONArray("reasons").objects().associateBy { it.getString("rule") }
    fun cards(rule: String) = rules[rule]?.getJSONArray("cards")?.strings().orEmpty()
    fun variants(rule: String) = rules[rule]?.getJSONArray("variants")?.strings().orEmpty().toSet()
    val twoCard = variants("two_card_combo")
    val maybeTwoCard = variants("contextual_two_card_combo")
    val landDenial = variants("mass_land_denial")
    val extraTurns = variants("infinite_extra_turns")

    return SpellbookReport(
        combos = combos.map { combo ->
            val id = combo.getString("id")
            val uses = combo.getJSONArray("uses").objects()
            val requires = combo.getJSONArray("requires").objects()
            val pieces = (uses + requires).sumOf { it.optInt("quantity", 1) }
            // The official rule counts a commander as a piece like any other.
            val two = id in twoCard && pieces <= 2
            Combo(
                id = id,
                cards = uses.map { it.getJSONObject("card").getString("name") } +
                    requires.map { it.getJSONObject("template").getString("name") },
                results = combo.getJSONArray("produces").objects().map { it.getJSONObject("feature").getString("name") },
                twoCard = two,
                maybeTwoCard = !two && id in maybeTwoCard,
                massLandDenial = id in landDenial,
                extraTurns = id in extraTurns,
            )
        }.distinctBy { it.id }.sortedByDescending { (if (it.twoCard) 2 else 0) + (if (it.maybeTwoCard) 1 else 0) },
        massLandDenial = cards("mass_land_denial").distinct(),
        extraTurns = cards("extra_turn_cards").flatMap { name -> List(copies[name] ?: 1) { name } },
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
