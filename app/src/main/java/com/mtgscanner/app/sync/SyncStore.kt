package com.mtgscanner.app.sync

import android.database.Cursor
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mtgscanner.app.data.db.MtgDatabase

/** The account whose data this phone holds, and how recent each part of it was. */
data class Synced(val uid: String, val revisions: List<Long>)

/**
 * Turns the tables into records and back. The sync_records table remembers each row's id, when it last changed,
 * and what it was when this phone last matched the account.
 */
class SyncStore(private val db: MtgDatabase) {

    private class Row(val localId: Long?, val value: String?, val base: String?, val at: Long)

    private class Local(val rows: Map<String, Row>) {
        val records: Records = rows.mapNotNull { (key, row) -> row.value?.let { key to Record(it, row.at) } }.toMap()
        val base: Map<String, String> = rows.mapNotNull { (key, row) -> row.base?.let { key to it } }.toMap()
    }

    /** What's on the phone, and what was when it last matched the account. */
    class State(val records: Records, val base: Map<String, String>, val synced: Synced?) {
        val changed get() = records.mapValues { it.value.value } != base
    }

    suspend fun read(): State = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        val local = refresh(sql)
        State(local.records, local.base, sql.synced())
    }

    /** Takes [records] as what this phone and the account last had in common. */
    suspend fun setBase(records: Records, synced: Synced) = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        save(sql, refresh(sql).rows, records.mapValues { it.value.value })
        sql.setSynced(synced)
    }

    /**
     * Puts [merged], which is what the account now holds, on the phone. [seen] is what the phone had when it was
     * worked out, so changes made since are kept, to be sent next time.
     */
    suspend fun apply(seen: Records, merged: Records, synced: Synced) = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        val now = refresh(sql)
        val target = merge(seen.mapValues { it.value.value }, now.records, merged)
        val rows = write(sql, now.rows, target)
        save(sql, rows, merged.mapValues { it.value.value }, before = now.rows)
        sql.setSynced(synced)
    }

    /**
     * Puts another account's data on the phone in place of what's there: [there] if it was here before, or else nothing.
     * Returns what was there.
     */
    suspend fun swap(uid: String, there: State?): State = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        val now = refresh(sql)
        val before = State(now.records, now.base, sql.synced())
        val rows = write(sql, now.rows, there?.records.orEmpty())
        save(sql, rows, there?.base.orEmpty(), before = now.rows)
        sql.setSynced(there?.synced ?: Synced(uid, List(FirebaseClient.PARTS) { 0 }))
        before
    }

    /** Deletes everything, which the account hears about at the next sync. */
    suspend fun clear(): Unit = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        write(sql, refresh(sql).rows, emptyMap())
    }

    /** Gives rows the ids they have in the account. */
    suspend fun rename(keys: Map<String, String>) = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        keys.forEach { (old, new) -> sql.execSQL("UPDATE sync_records SET `key` = ? WHERE `key` = ?", arrayOf<Any?>(new, old)) }
    }

    /** The id a row has in the account, whether or not it's been sent there yet. */
    suspend fun idOf(kind: Kind, localId: Long): String? = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        refresh(sql).rows.entries.find { (key, row) -> row.localId == localId && Kind.of(key) == kind }?.key?.substringAfter('|')
    }

    suspend fun localId(kind: Kind, id: String): Long? = db.withTransaction {
        refresh(db.openHelper.writableDatabase).rows["${kind.prefix}|$id"]?.localId
    }

    /** Adds a row that already has an [id], so that every phone that does this ends up with the same one. Only the first time counts. */
    suspend fun addOnce(kind: Kind, id: String, add: suspend () -> Long) = db.withTransaction {
        val sql = db.openHelper.writableDatabase
        val key = "${kind.prefix}|$id"
        if (sql.query("SELECT 1 FROM sync_records WHERE `key` = ?", arrayOf<Any?>(key)).use { it.moveToFirst() }) return@withTransaction
        val localId = add()
        sql.execSQL("INSERT INTO sync_records (`key`, localId, at) VALUES (?, ?, ?)", arrayOf<Any?>(key, localId, System.currentTimeMillis()))
    }

    /** Notes everything that changed since the last look. */
    private fun refresh(sql: SupportSQLiteDatabase): Local {
        val before = HashMap<String, Row>()
        sql.query("SELECT `key`, localId, value, base, at FROM sync_records").use { c ->
            while (c.moveToNext()) before[c.getString(0)] =
                Row(if (c.isNull(1)) null else c.getLong(1), c.getString(2), c.getString(3), c.getLong(4))
        }
        val ids = HashMap<String, HashMap<Long, String>>()
        before.forEach { (key, row) ->
            row.localId?.let { ids.getOrPut(key.substringBefore('|')) { HashMap() }[it] = key.substringAfter('|') }
        }
        val now = System.currentTimeMillis()
        val rows = HashMap<String, Row>()
        Kind.entries.forEach { kind ->
            val known = ids.getOrPut(kind.prefix) { HashMap() }
            sql.query("SELECT ${if (kind.numbered) "id" else "0"}, ${kind.columns.joinToString()} FROM ${kind.table}").use { c ->
                while (c.moveToNext()) {
                    val row = kind.columns.indices.map { i ->
                        val value = c.value(i + 1)
                        kind.refs[i]?.let { parent -> value?.let { ids[parent]?.get(it as Long) } } ?: value.takeIf { i !in kind.refs }
                    }
                    if (kind.refs.keys.any { row[it] == null && kind.columns[it] in kind.needs }) continue
                    val localId = if (kind.numbered) c.getLong(0) else null
                    val (key, value) = kind.record(row, localId?.let { known.getOrPut(it, ::newId) })
                    val old = before[key]
                    rows[key] = Row(localId, value, old?.base, if (old?.value == value) old.at else now)
                }
            }
        }
        // Deleted rows are remembered until the account knows.
        before.forEach { (key, old) ->
            if (key !in rows && old.base != null) rows[key] = Row(null, null, old.base, if (old.value == null) old.at else now)
        }
        store(sql, before, rows)
        return Local(rows)
    }

    /** Changes the tables from what's in [rows] to [target], and returns what they hold then. */
    private fun write(sql: SupportSQLiteDatabase, rows: Map<String, Row>, target: Records): Map<String, Row> {
        val result = HashMap<String, Row>()
        val localIds = HashMap<String, Long>()
        val staleDecks = HashSet<String>()
        rows.forEach { (key, row) ->
            row.localId?.let { localIds[key] = it }
            if (target[key]?.value == row.value && row.value != null) result[key] = row
            else if (row.value != null && key !in target) {
                val kind = Kind.of(key)
                val columns = if (kind.numbered) listOf("id") else kind.columns.take(kind.keyColumns)
                val values = if (kind.numbered) listOf(row.localId) else kind.row(key, row.value).take(kind.keyColumns)
                sql.execSQL(
                    "DELETE FROM ${kind.table} WHERE ${columns.joinToString(" AND ") { "$it = ?" }}",
                    kind.withLocalIds(values, localIds, rows).toTypedArray(),
                )
                if (kind == Kind.DECK_CARD) staleDecks += "${Kind.DECK.prefix}|${key.split("|")[1]}"
            }
        }
        val changes = target.filter { (key, record) -> rows[key]?.value != record.value }.entries.groupBy { Kind.of(it.key) }
        Kind.entries.forEach { kind ->
            val order = kind.columns.indexOf(kind.order)
            changes[kind].orEmpty().map { (key, record) -> Triple(key, record, kind.row(key, record.value)) }
                .sortedBy { (_, _, row) -> (row.getOrNull(order) as? Number)?.toLong() ?: 0 }
                .forEach { (key, record, row) ->
                    val values = kind.withLocalIds(row, localIds, rows)
                    val old = localIds[key]?.takeIf { rows[key]?.value != null }
                    val localId = when {
                        old != null -> old.also {
                            sql.execSQL(
                                "UPDATE ${kind.table} SET ${kind.columns.joinToString { c -> "$c = ?" }} WHERE id = ?",
                                (values + old).toTypedArray(),
                            )
                        }
                        else -> sql.insert(kind, values).takeIf { kind.numbered }
                    }
                    if (localId != null) localIds[key] = localId
                    result[key] = Row(localId, record.value, null, record.at)
                    if (kind == Kind.DECK) staleDecks += key
                    if (kind == Kind.DECK_CARD) staleDecks += "${Kind.DECK.prefix}|${row[0]}"
                }
        }
        // The bracket is an estimate from the cards, so it's worked out again.
        staleDecks.forEach { key ->
            localIds[key]?.let { sql.execSQL("UPDATE decks SET bracket = NULL, bracketAt = NULL WHERE id = ?", arrayOf<Any?>(it)) }
        }
        return result
    }

    private fun Kind.withLocalIds(row: List<Any?>, localIds: Map<String, Long>, rows: Map<String, Row>) = row.mapIndexed { i, value ->
        refs[i]?.let { parent -> value?.let { localIds["$parent|$it"] ?: rows["$parent|$it"]?.localId } } ?: value.takeIf { i !in refs }
    }

    private fun SupportSQLiteDatabase.insert(kind: Kind, values: List<Any?>): Long =
        compileStatement(
            "INSERT OR REPLACE INTO ${kind.table} (${kind.columns.joinToString()}) VALUES (${kind.columns.joinToString { "?" }})"
        ).use { statement ->
            values.forEachIndexed { i, value ->
                when (value) {
                    null -> statement.bindNull(i + 1)
                    is Number -> statement.bindLong(i + 1, value.toLong())
                    else -> statement.bindString(i + 1, value.toString())
                }
            }
            statement.executeInsert()
        }

    private fun save(sql: SupportSQLiteDatabase, rows: Map<String, Row>, base: Map<String, String>, before: Map<String, Row> = rows) {
        val after = HashMap<String, Row>()
        rows.forEach { (key, row) ->
            if (row.value != null || key in base) after[key] = Row(row.localId, row.value, base[key], row.at)
        }
        base.forEach { (key, value) -> if (key !in after) after[key] = Row(null, null, value, System.currentTimeMillis()) }
        store(sql, before, after)
    }

    private fun store(sql: SupportSQLiteDatabase, before: Map<String, Row>, after: Map<String, Row>) {
        before.keys.forEach { if (it !in after) sql.execSQL("DELETE FROM sync_records WHERE `key` = ?", arrayOf<Any?>(it)) }
        sql.compileStatement("INSERT OR REPLACE INTO sync_records (`key`, localId, value, base, at) VALUES (?, ?, ?, ?, ?)").use { s ->
            after.forEach { (key, row) ->
                val old = before[key]
                if (old != null && old.localId == row.localId && old.value == row.value && old.base == row.base && old.at == row.at) return@forEach
                s.bindString(1, key)
                row.localId?.let { s.bindLong(2, it) } ?: s.bindNull(2)
                row.value?.let { s.bindString(3, it) } ?: s.bindNull(3)
                row.base?.let { s.bindString(4, it) } ?: s.bindNull(4)
                s.bindLong(5, row.at)
                s.executeInsert()
            }
        }
    }

    private fun SupportSQLiteDatabase.synced(): Synced? = query("SELECT uid, revisions FROM sync_account").use { c ->
        if (c.moveToFirst()) Synced(c.getString(0), c.getString(1).split(",").map { it.toLong() }) else null
    }

    private fun SupportSQLiteDatabase.setSynced(synced: Synced) = execSQL(
        "INSERT OR REPLACE INTO sync_account (id, uid, revisions) VALUES (1, ?, ?)",
        arrayOf<Any?>(synced.uid, synced.revisions.joinToString(",")),
    )

    private fun Cursor.value(i: Int): Any? = when (getType(i)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> getLong(i)
        else -> getString(i)
    }
}
