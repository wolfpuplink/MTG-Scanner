package com.mtgscanner.app.sync

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** How to bring this phone and an account together when both already hold something. */
enum class FirstSync { COMBINE, USE_ACCOUNT }

/** Both this phone and the account hold something, so the user has to say what to do. */
class ChoiceNeededException : Exception()

/** Brings the phone and the account into line. [folder] keeps saves until they're known to have arrived. */
class AccountSync(private val store: SyncStore, private val firebase: FirebaseClient, private val folder: File) {

    /** Whether there's anything the account doesn't have yet. */
    suspend fun hasChanges() = store.read().changed

    /** Forgets the account, so that the next one starts afresh. The phone's own data stays. */
    suspend fun forget() {
        store.read().synced?.let { saves(it.uid).deleteRecursively() }
        store.setBase(emptyMap(), Synced("", List(FirebaseClient.PARTS) { 0 }))
    }

    /**
     * Makes sure that what's on the phone is [login]'s. What belongs to another account is put aside with the changes
     * that account doesn't have yet, and comes back when it logs in here again. What belongs to no account stays.
     */
    suspend fun switchTo(login: Login) {
        val state = store.read()
        val owner = state.synced?.uid.orEmpty()
        if (owner.isEmpty() || owner == login.uid) return
        // Written first, so that nothing is lost if the app is closed halfway.
        aside(owner).write(state)
        val file = aside(login.uid)
        store.swap(login.uid, file.takeIf { it.exists() }?.readState(login.uid))
        file.delete()
    }

    /** Empties the account, here and online. */
    suspend fun clear(login: Login) {
        sync(login)
        store.clear()
        sync(login)
    }

    private fun saves(uid: String) = File(folder, "saves-$uid")
    private fun aside(uid: String) = File(folder, "aside-$uid")

    private fun File.write(state: SyncStore.State) {
        val json = JSONObject()
            .put("revisions", JSONArray(state.synced!!.revisions))
            .put("records", state.records.toJson())
            .put("base", state.base.mapValues { Record(it.value, 0) }.toJson())
        parentFile!!.mkdirs()
        val new = File("$path.new")
        new.writeBytes(zip(json))
        if (!new.renameTo(this)) throw IOException("Couldn't write to the phone's storage")
    }

    private fun File.readState(uid: String): SyncStore.State {
        val json = unzip(readBytes())
        val revisions = json.getJSONArray("revisions")
        return SyncStore.State(
            json.getJSONObject("records").toRecords(), json.getJSONObject("base").toRecords().mapValues { it.value.value },
            Synced(uid, List(revisions.length(), revisions::getLong)),
        )
    }

    suspend fun sync(login: Login, first: FirstSync? = null) {
        moveOldSaves()
        switchTo(login)
        // Another device may save in the middle, in which case it starts over with that device's changes.
        repeat(ATTEMPTS) {
            try {
                if (attempt(login, first)) return
            } catch (e: ConflictException) {
                // Next try.
            }
        }
        throw IOException("Other devices kept saving at the same time")
    }

    /** Returns false if the account changed while it was being read. */
    private suspend fun attempt(login: Login, first: FirstSync?): Boolean {
        val head = firebase.head(login)
        if (head != null && head.format > Kind.FORMAT) throw AccountException("This account was saved by a newer version. Update ScryWolf to carry on.")
        recoverSave(login, head)

        var local = store.read()
        val known = local.synced?.takeIf { it.uid == login.uid }
        val revisions = head?.revisions ?: List(FirebaseClient.PARTS) { 0L }
        if (head != null && known?.revisions == revisions && !local.changed) return true

        // Parts that haven't changed online are as they were.
        val base = if (known == null) emptyMap() else local.base
        val changedThere = (0 until FirebaseClient.PARTS).filter { revisions[it] != (known?.revisions?.get(it) ?: 0L) }
        val remote = HashMap<String, Record>()
        base.forEach { (key, value) -> if (part(key) !in changedThere) remote[key] = Record(value, local.records[key]?.at ?: 0) }
        if (changedThere.isNotEmpty()) {
            val (current, parts) = firebase.parts(login, changedThere)
            if (current?.updateTime != head?.updateTime) return false
            parts.forEach { remote += unpack(it) }
        }

        var seen = local.records
        val merged = when {
            known != null || remote.isEmpty() || seen.isEmpty() -> merge(base, seen, remote)
            first == null -> throw ChoiceNeededException()
            first == FirstSync.USE_ACCOUNT -> remote
            else -> {
                store.rename(matchPlayers(seen, remote))
                local = store.read()
                seen = local.records
                merge(emptyMap(), seen, remote)
            }
        }

        val dirty = (merged.keys + remote.keys).filter { merged[it]?.value != remote[it]?.value }.map(::part).toSet()
        var synced = Synced(login.uid, revisions)
        if (dirty.isNotEmpty() || head == null) {
            synced = Synced(login.uid, revisions.mapIndexed { i, r -> if (i in dirty) r + 1 else r })
            val id = newId()
            val byPart = merged.entries.groupBy { part(it.key) }
            val parts = dirty.associateWith { p -> pack(byPart[p].orEmpty().associate { it.key to it.value }) }
            if (parts.values.any { it.size > MAX_PART }) throw AccountException("There's more here than an account can hold.")
            keepSave(login, id, synced, merged)
            firebase.save(login, head, synced.revisions, (listOf(id) + head?.saves.orEmpty()).take(KEPT_SAVES), parts)
        }
        store.apply(seen, merged, synced)
        saves(login.uid).deleteRecursively()
        return true
    }

    /**
     * When the connection drops during a save, there's no telling whether it arrived. If it did, the same changes must
     * not count again, so what was sent is kept until then.
     */
    private fun keepSave(login: Login, id: String, synced: Synced, records: Records) {
        val folder = saves(login.uid)
        folder.mkdirs()
        val file = File(folder, "$id.new")
        file.writeBytes(pack(records))
        File(folder, "$id.account").writeText("${synced.uid}\n${synced.revisions.joinToString(",")}")
        if (!file.renameTo(File(folder, id))) throw IOException("Couldn't write to the phone's storage")
    }

    private suspend fun recoverSave(login: Login, head: Head?) {
        val folder = saves(login.uid)
        val id = head?.saves?.firstOrNull { File(folder, it).exists() } ?: return
        val (uid, revisions) = File(folder, "$id.account").readLines()
        if (uid == login.uid) store.setBase(unpack(File(folder, id).readBytes()), Synced(uid, revisions.split(",").map { it.toLong() }))
        folder.deleteRecursively()
    }

    /** Before v2.1.205 all accounts' saves were kept together. */
    private fun moveOldSaves() {
        folder.listFiles().orEmpty().filter { it.name.endsWith(".account") }.forEach { note ->
            val to = saves(note.readLines().first()).apply { mkdirs() }
            File(folder, note.name.removeSuffix(".account")).takeIf { it.exists() }?.let { it.renameTo(File(to, it.name)) }
            note.renameTo(File(to, note.name))
        }
    }

    companion object {
        private const val ATTEMPTS = 5
        private const val KEPT_SAVES = 20
        /** Firestore's documents hold 1 MB. */
        private const val MAX_PART = 1_000_000

        private fun part(key: String) = (CRC32().apply { update(key.toByteArray()) }.value % FirebaseClient.PARTS).toInt()

        fun pack(records: Records) = zip(records.toJson())
        fun unpack(data: ByteArray): Records = if (data.isEmpty()) emptyMap() else unzip(data).toRecords()

        private fun zip(json: JSONObject) =
            ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(json.toString().toByteArray()) } }.toByteArray()
        private fun unzip(data: ByteArray) = JSONObject(GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }.decodeToString())

        private fun Records.toJson() = JSONObject().also { json ->
            forEach { (key, record) -> json.put(key, JSONArray().put(record.at).put(record.value)) }
        }
        private fun JSONObject.toRecords(): Records = keys().asSequence().associateWith { key ->
            val record = getJSONArray(key)
            // Written again, as another version of Android may write the same thing differently.
            Record(JSONArray(record.getString(1)).toString(), record.getLong(0))
        }
    }
}
