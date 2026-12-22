package com.mtgscanner.app.data

import org.json.JSONArray

/** A booster box you can buy, with what is inside it. */
data class BoxProduct(
    val name: String,
    val setCode: String,
    /** ISO date, or empty when unknown (mostly older sets). */
    val released: String,
    val packs: Int,
    /** Bonus box-topper packs, on top of [packs]. */
    val toppers: Int,
    /** Cardmarket product id of the sealed box. */
    val cardmarketId: Int?,
)

/** Parses assets/booster_boxes.json, which tools/build_box_catalog.py generates. */
fun parseBoxCatalog(json: String): List<BoxProduct> {
    val array = JSONArray(json)
    return (0 until array.length()).map { i ->
        val o = array.getJSONObject(i)
        BoxProduct(
            name = o.getString("name"),
            setCode = o.getString("set"),
            released = o.getString("released"),
            packs = o.getInt("packs"),
            toppers = o.getInt("toppers"),
            cardmarketId = if (o.isNull("mcmId")) null else o.getInt("mcmId"),
        )
    }
}

/** Every word of the query must appear in the box name or be its set code. */
fun List<BoxProduct>.search(query: String): List<BoxProduct> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return filter { box ->
        words.all { box.name.contains(it, ignoreCase = true) || box.setCode.equals(it, ignoreCase = true) }
    }
}
