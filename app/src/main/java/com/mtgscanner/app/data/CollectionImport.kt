package com.mtgscanner.app.data

/** A list of cards to add to the collection, matched to real cards. */
data class CollectionImport(
    val cards: List<ImportCard>,
    val notFound: List<String>,
    /** Names that were a little off, and the card each was taken for. */
    val corrected: List<Pair<String, String>>,
)

/** Reads a CSV file from this app or another, or a plain list with a card on every line. */
fun parseCollectionText(text: String): List<DeckLine> {
    val clean = text.removePrefix("\uFEFF")
    return parseCsv(clean) ?: parseDeckText(clean, everything = true).lines.map { it.copy(board = null) }
}

private val NAME = listOf("name", "card name", "card", "product name")
private val COUNT = listOf("count", "quantity", "qty", "amount", "total quantity", "reg qty")
private val SET = listOf("set code", "edition code", "setcode", "set", "edition", "expansion")
private val NUMBER = listOf("collector number", "card number", "collector_number", "collectornumber", "number")
private val FOIL = listOf("foil", "finish", "printing", "is foil", "isfoil")
private val ID = listOf("scryfall id", "scryfallid", "scryfall_id")
private val CONDITION = listOf("condition")
private val LANGUAGE = listOf("language", "lang")
private val FOIL_WORDS = setOf("foil", "etched", "true", "yes", "1", "x", "f")
private val CODE = Regex("[A-Za-z0-9]{2,6}")
private val SCRYFALL_ID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

/** Null if it doesn't start with column titles, one of them for the card's name. */
private fun parseCsv(text: String): List<DeckLine>? {
    // Some apps first say which character separates the columns.
    val body = text.trimStart().let { if (it.startsWith("\"sep=") || it.startsWith("sep=")) it.substringAfter('\n', "") else it }
    val titles = body.lineSequence().firstOrNull().orEmpty()
    val separator = listOf(',', ';', '\t').maxBy { c -> titles.count { it == c } }
    val rows = csvRows(body, separator)
    val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return null
    fun column(names: List<String>) = names.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it >= 0 } }
    val name = column(NAME) ?: return null
    // A plain list could start with such a word too.
    if (header.size < 2) return null
    val count = column(COUNT); val set = column(SET); val number = column(NUMBER); val foil = column(FOIL); val id = column(ID)
    val condition = column(CONDITION); val language = column(LANGUAGE)
    return rows.drop(1).mapNotNull { row ->
        fun cell(i: Int?) = i?.let { row.getOrNull(it) }?.trim().orEmpty()
        val quantity = if (cell(count).isEmpty()) 1 else cell(count).toDoubleOrNull()?.toInt() ?: 1
        if (cell(name).isEmpty() || quantity <= 0) null
        else DeckLine(
            quantity.coerceAtMost(MAX_COPIES), cell(name), cell(set).takeIf { it.matches(CODE) },
            cell(number).ifEmpty { null }, foil = cell(foil).lowercase() in FOIL_WORDS,
            scryfallId = cell(id).lowercase().takeIf { it.matches(SCRYFALL_ID) },
            condition = Condition.read(cell(condition))?.name.orEmpty(), language = Language.read(cell(language))?.code.orEmpty(),
        )
    }
}

private const val MAX_COPIES = 9_999

/** Cells in quotes can hold separators, line breaks and doubled quotes. */
private fun csvRows(text: String, separator: Char): List<List<String>> {
    val rows = ArrayList<List<String>>()
    var row = ArrayList<String>()
    val cell = StringBuilder()
    var quoted = false
    fun endRow() {
        row += cell.toString()
        cell.clear()
        if (row.any { it.isNotBlank() }) rows += row
        row = ArrayList()
    }
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
            quoted && c == '"' -> quoted = false
            quoted -> cell.append(c)
            c == '"' && cell.isEmpty() -> quoted = true
            c == separator -> { row += cell.toString(); cell.clear() }
            c == '\n' -> endRow()
            c != '\r' -> cell.append(c)
        }
        i++
    }
    endRow()
    return rows
}
