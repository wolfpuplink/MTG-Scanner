package com.mtgscanner.app.data

import org.json.JSONObject

/** One version of a card, with what's needed to tell it from the others. */
data class Printing(
    val card: Card,
    /** ISO date, e.g. "2024-02-09". */
    val released: String,
    /** What makes it special, e.g. "Extended art". Empty for the ordinary version. */
    val details: List<String>,
    val hasFoil: Boolean,
) {
    val year: Int? get() = released.take(4).toIntOrNull()

    /** The finish a copy has once it's known to be this version. */
    fun finish(foil: Boolean) = card.foilOnly || (foil && hasFoil)
}

internal fun parsePrinting(o: JSONObject): Printing {
    fun list(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
    val finishes = list("finishes")
    val effects = list("frame_effects")
    val promos = list("promo_types")
    val details = buildList {
        if (o.optString("border_color") == "borderless") add("Borderless")
        if ("showcase" in effects) add("Showcase")
        if ("extendedart" in effects) add("Extended art")
        if (o.optBoolean("full_art")) add("Full art")
        if (o.optString("frame") in setOf("1993", "1997") && o.optString("released_at") >= "2015") add("Retro frame")
        if ("prerelease" in promos) add("Prerelease")
        if ("promopack" in promos) add("Promo pack")
        promos.filter { it.endsWith("foil") }.forEach {
            add(it.removeSuffix("foil").replaceFirstChar(Char::uppercase) + " foil")
        }
        if (o.optBoolean("promo") && "prerelease" !in promos && "promopack" !in promos) add("Promo")
        if ("etched" in finishes) add("Etched")
        when (finishes) {
            listOf("foil") -> add("Foil only")
            listOf("nonfoil") -> add("No foil")
        }
    }
    return Printing(parseCard(o), o.optString("released_at"), details, finishes.any { it != "nonfoil" })
}
