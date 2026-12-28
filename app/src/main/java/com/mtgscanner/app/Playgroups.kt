package com.mtgscanner.app

import android.content.SharedPreferences
import androidx.core.content.edit
import com.mtgscanner.app.data.GroupGame
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.groupSeats
import com.mtgscanner.app.data.seatsFromJson
import com.mtgscanner.app.data.seatsToJson
import com.mtgscanner.app.sync.AccountException
import com.mtgscanner.app.sync.ConflictException
import com.mtgscanner.app.sync.Document
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.sync.Kind
import com.mtgscanner.app.sync.Login
import com.mtgscanner.app.sync.NotAllowedException
import com.mtgscanner.app.sync.Write
import com.mtgscanner.app.sync.newId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

data class Playgroup(
    val id: String, val name: String, val owner: String, val users: List<String>, val code: String,
    /** Something else after every change to the games or members, which are only read again then. */
    val changed: String,
)

/** What's inside a playgroup. [members] are their names by id. */
data class GroupContent(val changed: String, val members: Map<String, String>, val games: List<GroupGame>)

/** What the user chose when a game ended: the [group] it counts for, if any, and which seat was their own. */
data class CountFor(val group: String?, val mySeat: Int?)

/** A friend asks the user to join. */
data class GroupInvite(val path: String, val from: String, val group: String, val name: String, val code: String)

data class PlaygroupsState(
    /** Null until they've been looked up. */
    val groups: List<Playgroup>? = null,
    val contents: Map<String, GroupContent> = emptyMap(),
    val invites: List<GroupInvite> = emptyList(),
    /** Friends asked since the app was opened, by group. */
    val asked: Set<Pair<String, String>> = emptySet(),
    /** Games that are still to be sent, by group. */
    val waiting: Map<String, Int> = emptyMap(),
    /** The database's rules don't know about playgroups yet. */
    val unavailable: Boolean = false,
    val working: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

/**
 * People who play together, and the games they've played. Everyone in a group sees all of it, and firestore.rules keeps
 * everyone else out. People join with the group's code, which changes when someone is removed.
 */
class Playgroups(
    private val repo: Repository,
    private val firebase: FirebaseClient,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val login: () -> Login?,
    /** The user's name, as friends see it. */
    private val myName: () -> String?,
) {
    private val _state = MutableStateFlow(PlaygroupsState())
    val state = _state.asStateFlow()
    private val lock = Mutex()
    private var quietError: String? = null

    /** Looks which groups there are. With [open], also at what's in that one, if it has changed. */
    fun refresh(open: String? = null) = act(quiet = true) { load(it, open) }

    private suspend fun load(login: Login, open: String? = null) {
        val me = login.uid
        val groups = try {
            firebase.find(login, "groups", member = me)
        } catch (e: NotAllowedException) {
            return show(login) { it.copy(unavailable = true) }
        }.map(::group).sortedBy { it.name.lowercase() }
        val invites = firebase.find(login, "inbox/$me/results").filter { it.text("kind") == GROUP_INVITE }
            .map { GroupInvite(it.path, it.text("from"), it.text("group"), it.text("name").take(MAX_GROUP_NAME), it.text("code")) }
        // Someone may have used the code in the meantime.
        val (old, new) = invites.partition { i -> groups.any { it.id == i.group } }
        if (old.isNotEmpty()) firebase.write(login, old.map { Write(it.path, null) })
        show(login) { s ->
            s.copy(groups = groups, invites = new, contents = s.contents.filterKeys { id -> groups.any { it.id == id } }, unavailable = false, waiting = waiting(me))
        }
        prefs.edit { putString("grouplist $me", JSONArray(groups.map { JSONObject().put("id", it.id).put("name", it.name).put("users", JSONArray(it.users)) }).toString()) }
        groups.find { it.id == open }?.let { loadContent(login, it) }
    }

    /** The groups from last time, so that games can be counted for them without a connection. */
    private fun remembered(uid: String): List<Playgroup>? = prefs.getString("grouplist $uid", null)?.let { saved ->
        val list = JSONArray(saved)
        List(list.length()) { i ->
            val group = list.getJSONObject(i)
            val users = group.getJSONArray("users")
            Playgroup(group.getString("id"), group.getString("name"), "", List(users.length(), users::getString), "", "")
        }
    }

    private suspend fun loadContent(login: Login, group: Playgroup) {
        val known = _state.value.contents[group.id]
        if (known?.changed == group.changed) return
        val members = firebase.find(login, "groups/${group.id}/members").associate { it.name to it.text("name").take(MAX_FRIEND_NAME) }
            .filterKeys { it in group.users }
        val games = firebase.find(login, "groups/${group.id}/games").mapNotNull(::game).sortedByDescending { it.at }
        show(login) { it.copy(contents = it.contents + (group.id to GroupContent(group.changed, members, games))) }
        // Others see the user's new name once they've looked at the group.
        val name = myName()
        if (name != null && members[login.uid] != name) {
            firebase.write(login, listOf(member(login, group.id, name), changed(group.id)))
        }
    }

    private fun group(d: Document) = Playgroup(
        d.name, d.text("name"), d.text("owner"), (d.fields["users"] as? List<*>).orEmpty().filterIsInstance<String>(), d.text("code"), d.text("changed"),
    )
    private fun game(d: Document) = seatsFromJson(d.text("seats"))?.let { GroupGame(d.name, d.text("at").toLongOrNull() ?: 0, d.text("by"), it) }
    private fun member(login: Login, group: String, name: String) = Write("groups/$group/members/${login.uid}", mapOf("name" to name))
    private fun changed(group: String) = Write("groups/$group", mapOf("changed" to newId()), exists = true, partly = true)
    private fun invite(code: String, group: String, name: String) = Write("invites/$code", mapOf("group" to group, "name" to name))
    private fun name() = myName() ?: throw AccountException("Couldn't look up your name. Try again.")

    // ---------- Members ----------

    fun create(name: String, onDone: (String) -> Unit = {}) = act {
        val id = newId()
        val clean = name.trim().take(MAX_GROUP_NAME)
        val code = newCode()
        firebase.write(
            it,
            listOf(
                Write("groups/$id", mapOf("name" to clean, "owner" to it.uid, "users" to listOf(it.uid), "code" to code, "changed" to newId()), exists = false),
                member(it, id, name()), invite(code, id, clean),
            ),
        )
        load(it, id)
        onDone(id)
    }

    fun join(typed: String, onDone: (String) -> Unit = {}) = act { onDone(join(it, typed)) }

    private suspend fun join(login: Login, typed: String): String {
        val code = typed.uppercase().filter { c -> c.isLetterOrDigit() }
        val found = if (code.length == CODE_LENGTH) firebase.read(login, listOf("invites/$code")).single() else null
        val id = found?.text("group") ?: throw AccountException("No playgroup has that code. Check it with whoever sent it.")
        load(login)
        if (_state.value.groups.orEmpty().none { it.id == id }) try {
            firebase.write(
                login,
                listOf(
                    Write("groups/$id", mapOf("proof" to code, "changed" to newId()), exists = true, partly = true, append = mapOf("users" to login.uid)),
                    member(login, id, name()),
                ),
            )
        } catch (e: NotAllowedException) {
            throw AccountException("You can't join ${found.text("name")}. It's full, or its code has changed.")
        }
        load(login, id)
        return id
    }

    fun accept(invite: GroupInvite, onDone: (String) -> Unit = {}) = act {
        val id = join(it, invite.code)
        onDone(id)
    }

    fun decline(invite: GroupInvite) = act {
        firebase.write(it, listOf(Write(invite.path, null)))
        load(it)
    }

    /** Puts an invitation on a friend's Friends page. */
    fun ask(group: Playgroup, friend: String) = act {
        try {
            firebase.write(
                it,
                listOf(
                    Write(
                        "inbox/$friend/results/group_${group.id}_${it.uid}",
                        mapOf("kind" to GROUP_INVITE, "from" to it.uid, "group" to group.id, "name" to group.name, "code" to group.code), exists = false,
                    ),
                ),
            )
        } catch (e: ConflictException) {
            // They were asked before and haven't answered yet.
        } catch (e: NotAllowedException) {
            // The same, as asking again would change what's there.
        }
        show(it) { s -> s.copy(asked = s.asked + (group.id to friend)) }
    }

    fun rename(id: String, name: String) = act {
        load(it)
        val group = find(id)
        val clean = name.trim().take(MAX_GROUP_NAME)
        firebase.write(it, listOf(Write("groups/$id", mapOf("name" to clean), exists = true, partly = true), invite(group.code, id, clean)))
        load(it, id)
    }

    /** They can't come back with the old code. Their games stay. */
    fun remove(id: String, uid: String) = act {
        val document = firebase.find(it, "groups", member = it.uid).find { d -> d.name == id } ?: throw GONE
        val group = group(document)
        val code = newCode()
        firebase.write(
            it,
            listOf(
                Write(
                    "groups/$id", mapOf("users" to group.users - uid, "code" to code, "changed" to newId()), partly = true,
                    // Someone who joins right now mustn't be left out.
                    unchangedSince = document.updateTime,
                ),
                Write("groups/$id/members/$uid", null), Write("invites/${group.code}", null), invite(code, id, group.name),
            ),
        )
        load(it, id)
    }

    /** The last one out takes the group along. If the owner goes, the one who has been there longest takes over. */
    fun leave(id: String, onDone: () -> Unit = {}) = act {
        load(it)
        leave(it, find(id))
        load(it)
        onDone()
    }

    private suspend fun leave(login: Login, group: Playgroup) {
        val next = group.users.firstOrNull { it != login.uid } ?: return delete(login, group)
        firebase.write(
            login,
            listOf(
                Write("groups/${group.id}/members/${login.uid}", null),
                Write(
                    "groups/${group.id}", mapOf("changed" to newId()) + if (group.owner == login.uid) mapOf("owner" to next) else emptyMap(),
                    exists = true, partly = true, drop = mapOf("users" to login.uid),
                ),
            ),
        )
    }

    fun delete(id: String, onDone: () -> Unit = {}) = act {
        load(it)
        delete(it, find(id))
        load(it)
        onDone()
    }

    private suspend fun delete(login: Login, group: Playgroup) {
        val inside = (firebase.find(login, "groups/${group.id}/games") + firebase.find(login, "groups/${group.id}/members")).map { Write(it.path, null) }
        inside.chunked(400).forEach { firebase.write(login, it) }
        firebase.write(login, listOf(Write("invites/${group.code}", null), Write("groups/${group.id}", null)))
    }

    private fun find(id: String) = _state.value.groups?.find { it.id == id } ?: throw GONE

    // ---------- Games ----------

    /** The group a game most likely counts for: the last one, if all friends in the game are in it. */
    fun likelyGroup(game: LifeGame): String? {
        val groups = _state.value.groups.orEmpty()
        val last = login()?.let { prefs.getString("group ${it.uid}", null) }
        // Empty if the last game was for none.
        val group = if (last == null) groups.singleOrNull() else groups.find { it.id == last }
        return group?.takeIf { g -> game.seats.all { it.friendId == null || it.friendId in g.users } }?.id
    }

    /** Which of the players on this phone is the user: the one with their name, or the one they said it was before. */
    fun mySeat(game: LifeGame): Int? {
        val names = listOfNotNull(login()?.let { prefs.getString("seat ${it.uid}", null) }, myName())
        return names.firstNotNullOfOrNull { name ->
            game.seats.indices.firstOrNull { game.seats[it].friendId == null && game.seats[it].name.trim().equals(name.trim(), ignoreCase = true) }
        }
    }

    /** Adds a finished game to its group, as soon as there's a connection. */
    fun count(choice: CountFor, game: LifeGame, winner: Int?) {
        val uid = login()?.uid ?: return
        val id = choice.group
        val mySeat = choice.mySeat
        val now = System.currentTimeMillis()
        prefs.edit { putString("group $uid", id.orEmpty()); if (mySeat != null) putString("seat $uid", game.seats[mySeat].name) }
        if (id == null) return
        scope.launch {
            val decks = game.seats.mapNotNull { it.deckId }.distinct().mapNotNull { d -> repo.syncStore.idOf(Kind.DECK, d)?.let { d to it } }.toMap()
            val seats = seatsToJson(groupSeats(game, winner, uid, mySeat, decks))
            changeOutbox(uid) { it + JSONObject().put("group", id).put("id", newId()).put("at", now.toString()).put("seats", seats) }
            act(quiet = true) { flush(it); load(it) }
        }
    }

    fun removeGame(id: String, game: String) = act {
        firebase.write(it, listOf(Write("groups/$id/games/$game", null), changed(id)))
        load(it, id)
    }

    @Synchronized
    private fun changeOutbox(uid: String, change: (List<JSONObject>) -> List<JSONObject>) {
        prefs.edit { putString("groupbox $uid", JSONArray(change(outbox(uid))).toString()) }
        _state.update { it.copy(waiting = waiting(uid)) }
    }

    private fun outbox(uid: String): List<JSONObject> =
        JSONArray(prefs.getString("groupbox $uid", null) ?: "[]").let { a -> List(a.length(), a::getJSONObject) }
    private fun waiting(uid: String) = outbox(uid).groupingBy { it.getString("group") }.eachCount()

    private suspend fun flush(login: Login) = outbox(login.uid).forEach { game ->
        val group = game.getString("group")
        try {
            firebase.write(
                login,
                listOf(
                    Write("groups/$group/games/${game.getString("id")}", mapOf("by" to login.uid, "at" to game.getString("at"), "seats" to game.getString("seats")), exists = false),
                    changed(group),
                ),
            )
        } catch (e: ConflictException) {
            // It had arrived already, or the group is gone.
        } catch (e: NotAllowedException) {
            // No longer in the group.
        }
        changeOutbox(login.uid) { waiting -> waiting.filter { it.getString("id") != game.getString("id") } }
    }

    // ---------- Along with the account ----------

    fun afterSync() = act(quiet = true) { flush(it); load(it) }

    fun forget() { _state.value = PlaygroupsState() }

    /** For an account that's being deleted. */
    suspend fun leaveAll(login: Login) = lock.withLock {
        try {
            firebase.find(login, "groups", member = login.uid).map(::group).forEach { leave(login, it) }
        } catch (e: NotAllowedException) {
            // Without the rules for them, there are none.
        }
        prefs.edit { listOf("group", "seat", "groupbox", "grouplist").forEach { remove("$it ${login.uid}") } }
        forget()
    }

    private fun show(login: Login, change: (PlaygroupsState) -> PlaygroupsState) {
        if (this.login()?.uid == login.uid) _state.update(change)
    }

    private fun act(quiet: Boolean = false, block: suspend (Login) -> Unit) {
        if (!quiet) login()?.let { show(it) { s -> s.copy(working = true, error = null, message = null) } }
        scope.launch { run(quiet, block) }
    }

    private suspend fun run(quiet: Boolean, block: suspend (Login) -> Unit): Unit = lock.withLock {
        val login = login() ?: return@withLock
        if (_state.value.groups == null) show(login) { it.copy(groups = remembered(login.uid), waiting = waiting(login.uid)) }
        try {
            block(login)
            if (quiet) show(login) { if (it.error == quietError) it.copy(error = null) else it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            val error = when (e) {
                is AccountException -> e.message
                is ConflictException -> "Something changed in the meantime. Try again."
                else -> "Couldn't connect. Check your connection and try again."
            }
            if (quiet) quietError = error
            show(login) { it.copy(error = error) }
        } finally {
            if (!quiet) show(login) { it.copy(working = false) }
        }
    }

    private companion object {
        val GONE get() = AccountException("You're no longer in this playgroup.")
    }
}

const val MAX_GROUP_NAME = 30
/** Marks an invitation in a friend's inbox, among the results of games. */
internal const val GROUP_INVITE = "group"
