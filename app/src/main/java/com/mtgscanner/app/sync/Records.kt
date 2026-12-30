package com.mtgscanner.app.sync

import org.json.JSONArray
import java.security.SecureRandom

/**
 * A table that is saved to the account, parents before the tables that refer to them.
 *
 * Each row becomes a record with a key that is the same on every device. Rows that Android numbers get a random id,
 * as those numbers differ between devices. Others are known by their first [keyColumns] columns.
 * Changing the columns changes what is stored online, so raise [FORMAT] with them.
 */
enum class Kind(
    val prefix: String,
    val table: String,
    val columns: List<String>,
    val keyColumns: Int = 0,
    /** Columns that hold another row's number. */
    private val parents: Map<String, String> = emptyMap(),
    /** Of [parents], those a row can't do without. */
    val needs: Set<String> = emptySet(),
    /** Added up when two devices both change them. A row goes when the first one reaches zero. */
    val counts: List<String> = emptyList(),
    /** Rows are shown in the order they were added, so new ones are added in the order of this column. */
    val order: String? = null,
) {
    PLAYER("player", "players", listOf("name", "colour", "createdAt")),
    DECK("deck", "decks", listOf("name", "createdAt", "format", "tags"), order = "createdAt"),
    FOLDER("folder", "folders", listOf("name", "createdAt")),
    BOX("box", "boxes", listOf("name", "setCode", "cardmarketId", "createdAt")),
    SESSION("session", "sessions", listOf("startedAt", "finished"), order = "startedAt"),
    PACK("pack", "packs", listOf("boxId", "number", "topper"), parents = mapOf("boxId" to "box"), needs = setOf("boxId"), order = "number"),
    COLLECTION("own", "collection", listOf("cardId", "foil", "quantity"), keyColumns = 2, counts = listOf("quantity")),
    DECK_CARD(
        "deckcard", "deck_cards", listOf("deckId", "cardId", "foil", "quantity", "wanted", "commander"), keyColumns = 3,
        parents = mapOf("deckId" to "deck"), needs = setOf("deckId"), counts = listOf("quantity", "wanted"),
    ),
    FOLDER_CARD(
        "foldercard", "folder_cards", listOf("folderId", "cardId", "foil", "quantity"), keyColumns = 3,
        parents = mapOf("folderId" to "folder"), needs = setOf("folderId"), counts = listOf("quantity"),
    ),
    PACK_CARD(
        "packcard", "pack_cards", listOf("packId", "cardId", "foil", "addedAt"),
        parents = mapOf("packId" to "pack"), needs = setOf("packId"), order = "addedAt",
    ),
    SESSION_CARD(
        "scan", "session_cards",
        listOf("sessionId", "cardId", "foil", "scannedAt", "owned", "folderId", "deckId", "filled_cardId", "filled_foil"),
        parents = mapOf("sessionId" to "session", "folderId" to "folder", "deckId" to "deck"), needs = setOf("sessionId"),
        order = "scannedAt",
    ),
    GAME(
        "game", "played_games", listOf("deckId", "playerId", "deckName", "playedAt", "result", "opponents"),
        parents = mapOf("deckId" to "deck", "playerId" to "player"), order = "playedAt",
    ),
    HISTORY("history", "history", listOf("cardId", "scannedAt"), order = "scannedAt"),
    SIDE_CARD(
        "side", "side_cards", listOf("deckId", "cardId", "board", "quantity"), keyColumns = 3,
        parents = mapOf("deckId" to "deck"), needs = setOf("deckId"), counts = listOf("quantity"),
    ),
    NOTE("note", "deck_notes", listOf("deckId", "text"), keyColumns = 1, parents = mapOf("deckId" to "deck"), needs = setOf("deckId")),
    DECK_CHANGE(
        "change", "deck_changes", listOf("deckId", "cardId", "foil", "delta", "commander", "at"),
        parents = mapOf("deckId" to "deck"), needs = setOf("deckId"), order = "at",
    ),
    COPY_DETAIL("copy", "copy_details", listOf("cardId", "foil", "condition", "language", "quantity"), keyColumns = 4, counts = listOf("quantity")),
    LABEL("label", "card_labels", listOf("cardId", "label", "addedAt"), keyColumns = 2),
    PAST_GAME("past", "past_games", listOf("endedAt", "me", "game"), keyColumns = 1);

    val numbered get() = keyColumns == 0

    /** The kind a column refers to, by index. */
    val refs: Map<Int, String> = parents.mapKeys { columns.indexOf(it.key) }

    /** Splits a whole row into its key and the rest. Numbered rows need an [id]. */
    fun record(row: List<Any?>, id: String? = null): Pair<String, String> =
        (listOf(prefix) + if (numbered) listOf(id) else row.take(keyColumns)).joinToString("|") to
            JSONArray(row.drop(keyColumns)).toString()

    /** The opposite of [record]. */
    fun row(key: String, value: String): List<Any?> {
        val rest = JSONArray(value)
        return (if (numbered) emptyList() else key.split("|").drop(1)) +
            List(columns.size - keyColumns) { rest.opt(it).takeIf { v -> v != org.json.JSONObject.NULL } }
    }

    companion object {
        /** What the app understands. Data saved by a newer version is left alone. 2 added what's from [SIDE_CARD] on, 3 [PAST_GAME]. */
        const val FORMAT = 3
        private val byPrefix = entries.associateBy { it.prefix }
        fun of(key: String) = byPrefix.getValue(key.substringBefore('|'))
    }
}

/** A row's contents, and when they last changed. */
data class Record(val value: String, val at: Long)

typealias Records = Map<String, Record>

private val random = SecureRandom()
private const val ID_LETTERS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
fun newId() = String(CharArray(12) { ID_LETTERS[random.nextInt(ID_LETTERS.length)] })

/**
 * Brings together what two devices did since they both had [base]. Copies of cards are added up. For anything else
 * changed on both, the newest change wins, except that what one of them deleted stays deleted.
 */
fun merge(base: Map<String, String>, local: Records, remote: Records): Records {
    val merged = HashMap<String, Record>()
    for (key in local.keys + remote.keys) {
        val b = base[key]
        val l = local[key]
        val r = remote[key]
        val kind = Kind.of(key)
        val result = when {
            l?.value == b -> r
            r?.value == b -> l
            kind.counts.isNotEmpty() -> addUp(kind, key, b, l, r)
            l == null || r == null -> null
            else -> maxOf(l, r, compareBy<Record> { it.at }.thenBy { it.value })
        }
        if (result != null) merged[key] = result
    }
    return tidy(merged)
}

private fun addUp(kind: Kind, key: String, base: String?, local: Record?, remote: Record?): Record? {
    val newest = listOfNotNull(local, remote).maxWith(compareBy<Record> { it.at }.thenBy { it.value })
    val row = kind.row(key, newest.value).toMutableList()
    fun count(value: String?, column: Int) = value?.let { (kind.row(key, it)[column] as Number).toLong() } ?: 0
    kind.counts.forEach { name ->
        val i = kind.columns.indexOf(name)
        row[i] = (count(local?.value, i) + count(remote?.value, i) - count(base, i)).coerceAtLeast(0)
    }
    val total = row[kind.columns.indexOf(kind.counts.first())] as Long
    if (total == 0L) return null
    kind.counts.drop(1).forEach { name ->
        val i = kind.columns.indexOf(name)
        row[i] = (row[i] as Long).coerceAtMost(total)
    }
    return Record(kind.record(row).second, newest.at)
}

/** Drops what's left of things that are gone, and copies in folders beyond those owned and not in a deck. */
private fun tidy(records: HashMap<String, Record>): Records {
    Kind.entries.filter { it.refs.isNotEmpty() }.forEach { kind ->
        // Collected first, as records change along the way.
        for ((key, record) in records.filterKeys { Kind.of(it) == kind }) {
            val row = kind.row(key, record.value).toMutableList()
            var changed = false
            var orphan = false
            kind.refs.forEach { (column, parent) ->
                val id = row[column] ?: return@forEach
                if ("$parent|$id" !in records) {
                    if (kind.columns[column] in kind.needs) orphan = true
                    row[column] = null
                    changed = true
                }
            }
            // A game belongs to a deck, a player or both.
            if (kind == Kind.GAME && row[0] == null && row[1] == null) orphan = true
            if (orphan) records.remove(key)
            else if (changed) records[key] = record.copy(value = kind.record(row).second)
        }
    }
    // Copies in a deck aren't in a folder too.
    val used = HashMap<List<String>, Long>()
    records.filterKeys { Kind.of(it) == Kind.DECK_CARD }.forEach { (key, record) ->
        val row = Kind.DECK_CARD.row(key, record.value)
        used.merge(key.split("|").drop(2), (row[3] as Number).toLong() - (row[4] as Number).toLong(), Long::plus)
    }
    records.filterKeys { Kind.of(it) == Kind.FOLDER_CARD }.entries.groupBy { it.key.split("|").drop(2) }.forEach { (card, held) ->
        fun quantity(kind: Kind, key: String, value: String) = (kind.row(key, value).last() as Number).toLong()
        val ownKey = "${Kind.COLLECTION.prefix}|${card.joinToString("|")}"
        val owned = records[ownKey]?.let { quantity(Kind.COLLECTION, ownKey, it.value) } ?: 0
        var free = (owned - (used[card] ?: 0)).coerceAtLeast(0)
        held.sortedBy { it.key }.forEach { (key, record) ->
            val here = quantity(Kind.FOLDER_CARD, key, record.value)
            val kept = minOf(here, free)
            free -= kept
            if (kept == 0L) records.remove(key)
            else if (kept < here) records[key] = record.copy(value = JSONArray(listOf(kept)).toString())
        }
    }
    return records
}

/** The same players are likely to be on both devices the first time they meet, so they're matched by name. */
fun matchPlayers(local: Records, remote: Records): Map<String, String> {
    fun names(records: Records) = records.filterKeys { Kind.of(it) == Kind.PLAYER }
        .map { (key, record) -> (Kind.PLAYER.row(key, record.value)[0] as String).trim().lowercase() to key }.toMap()
    val there = names(remote)
    return names(local).mapNotNull { (name, key) -> there[name]?.takeIf { it != key }?.let { key to it } }.toMap()
}
