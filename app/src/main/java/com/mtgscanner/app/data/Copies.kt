package com.mtgscanner.app.data

import com.mtgscanner.app.data.db.CopyDetail

/** How worn a copy is, on Cardmarket's scale. [others] are what other apps and shops call it. */
enum class Condition(val label: String, private vararg val others: String) {
    MINT("Mint", "m", "mt", "gemmint"),
    NEAR_MINT("Near Mint", "nm", "nearmintmint"),
    EXCELLENT("Excellent", "ex", "goodlightlyplayed", "lightlyplayed", "slightlyplayed", "sp"),
    GOOD("Good", "gd", "moderatelyplayed", "mp"),
    LIGHT_PLAYED("Light Played", "lp"),
    PLAYED("Played", "pl", "heavilyplayed", "hp"),
    POOR("Poor", "po", "damaged", "dmg", "d");

    companion object {
        fun of(key: String) = entries.find { it.name == key }
        fun read(text: String): Condition? {
            val word = text.lowercase().filter { it.isLetter() }
            return entries.find { c -> word == c.label.lowercase().filter { it.isLetter() } || word in c.others }
        }
    }
}

enum class Language(val code: String, val label: String) {
    ENGLISH("en", "English"), GERMAN("de", "German"), FRENCH("fr", "French"), ITALIAN("it", "Italian"), SPANISH("es", "Spanish"),
    PORTUGUESE("pt", "Portuguese"), JAPANESE("ja", "Japanese"), KOREAN("ko", "Korean"), RUSSIAN("ru", "Russian"),
    SIMPLIFIED_CHINESE("zhs", "Simplified Chinese"), TRADITIONAL_CHINESE("zht", "Traditional Chinese"), PHYREXIAN("ph", "Phyrexian");

    companion object {
        fun of(code: String) = entries.find { it.code == code }
        fun read(text: String): Language? {
            val word = text.trim().lowercase()
            return entries.find { word == it.code || word == it.label.lowercase() } ?: when (word) {
                "jp" -> JAPANESE
                "kr" -> KOREAN
                "sp" -> SPANISH
                "zh", "cn", "cs", "chinese", "chinese simplified" -> SIMPLIFIED_CHINESE
                "tw", "ct", "chinese traditional" -> TRADITIONAL_CHINESE
                else -> null
            }
        }
    }
}

/** Such as "Played · German". */
val CopyDetail.text get() = listOfNotNull(Condition.of(condition)?.label, Language.of(language)?.label).joinToString(" · ")

/** What the owner has noted about a card. */
data class CardExtras(val labels: List<String> = emptyList(), val details: List<CopyDetail> = emptyList()) {
    /** For under its name in a list. */
    fun line(foil: Boolean) = (labels + details.filter { it.foil == foil }.map { if (it.quantity > 1) "${it.quantity} ${it.text}" else it.text })
        .joinToString("") { " · $it" }
}

/** Labels to start with. Any others can be typed. */
val CARD_LABELS = listOf("Favourite", "Signed", "Altered", "Graded", "Promo", "Gift")
