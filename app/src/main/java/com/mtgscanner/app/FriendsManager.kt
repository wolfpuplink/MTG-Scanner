package com.mtgscanner.app

import java.util.concurrent.ConcurrentHashMap
import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.Rivalry
import com.mtgscanner.app.data.rivalry
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import android.content.SharedPreferences
import androidx.core.content.edit
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.FriendOutcome
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.SEAT_COLOURS
import com.mtgscanner.app.sync.AccountException
import com.mtgscanner.app.sync.ConflictException
import com.mtgscanner.app.sync.Document
import com.mtgscanner.app.sync.FirebaseClient
import com.mtgscanner.app.sync.Kind
import com.mtgscanner.app.sync.Login
import com.mtgscanner.app.sync.NotAllowedException
import com.mtgscanner.app.sync.Share
import com.mtgscanner.app.sync.SharedCollection
import com.mtgscanner.app.sync.SharedDeck
import com.mtgscanner.app.sync.Write
import com.mtgscanner.app.sync.newId
import com.mtgscanner.app.sync.packShare
import com.mtgscanner.app.sync.readShare
import com.mtgscanner.app.sync.shareHash
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom

/** How friends see the user. */
data class Profile(val name: String, val code: String)

data class Friend(
    val uid: String, val name: String, val accepted: Boolean, /** They asked the user. */ val askedMe: Boolean,
    /** What the user lets them see. */
    val shares: Set<Share> = emptySet(),
)

/** A friend's game that can be joined. [joined] once the user has a seat, with [myDeck] if they chose one. */
data class OpenTable(
    val host: String, val id: String, val hostName: String, val joined: Boolean, val myDeck: String?,
    /** Whether the host asked the user. Versions before invitations showed a game to every friend. */
    val invited: Boolean = true,
)

/** A friend who joined the user's game. */
data class Guest(val uid: String, val name: String, val deckId: String?, val deckName: String?, val partners: Boolean, val colour: Int? = null)

/** What a friend shares, in numbers. Null for what they don't share, or haven't got. */
data class FriendTotals(val decks: Int?, val cards: Int?, val record: GameRecord?)

data class Hosting(
    val id: String,
    /** Those who joined. */
    val guests: List<Guest> = emptyList(),
    val invited: Set<String> = emptySet(),
    val declined: Set<String> = emptySet(),
)

data class FriendsState(
    /** Null until it's been looked up. */
    val profile: Profile? = null,
    val friends: List<Friend> = emptyList(),
    val tables: List<OpenTable> = emptyList(),
    /** The user's own game, while friends can join it. */
    val hosting: Hosting? = null,
    val working: Boolean = false,
    val error: String? = null,
    val message: String? = null,
) {
    val requests get() = friends.filter { !it.accepted && it.askedMe }
}

/**
 * Friends, what's shared with them, and games they join. All of it is kept online only. Reading and changing it needs
 * the user's [login], and firestore.rules decides who can see what.
 */
class FriendsManager(
    private val repo: Repository,
    private val firebase: FirebaseClient,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val login: () -> Login?,
) {
    private val _state = MutableStateFlow(FriendsState())
    val state = _state.asStateFlow()
    private val lock = Mutex()
    /** The last thing that went wrong without the user having done anything. */
    private var quietError: String? = null
    /** An account on its way out, which isn't to get a new profile. */
    private var deleted: String? = null

    val game = SharedGame(firebase, prefs, scope, login)
    val reviews = DeckReviews(firebase, login)
    val groups = Playgroups(repo, firebase, prefs, scope, login) { _state.value.profile?.name }

    // ---------- Friends ----------

    fun refresh() = act(quiet = true) { load(it) }

    fun setName(name: String) = act {
        load(it)
        val code = _state.value.profile?.code ?: return@act
        val clean = name.trim().take(MAX_FRIEND_NAME)
        firebase.write(
            it,
            listOf(
                Write("profiles/${it.uid}", mapOf("name" to clean), exists = true, partly = true),
                Write("codes/$code", mapOf("name" to clean), exists = true, partly = true),
            ),
        )
        load(it)
    }

    /** The name given when registering, for the profile that is made after it. */
    fun setFirstName(uid: String, name: String) = prefs.edit { putString("name $uid", name.trim().take(MAX_FRIEND_NAME)) }

    /** Everyone has a friend code. New accounts get theirs right away, and older ones the next time the app is opened. */
    private suspend fun createProfile(login: Login): Document? {
        if (login.uid == deleted) return null
        repeat(CODE_TRIES) {
            val code = newCode()
            val name = prefs.getString("name ${login.uid}", null)?.ifEmpty { null } ?: "Player ${code.takeLast(4)}"
            try {
                firebase.write(
                    login,
                    listOf(
                        Write("codes/$code", mapOf("uid" to login.uid, "name" to name), exists = false),
                        Write("profiles/${login.uid}", mapOf("name" to name, "code" to code, PER_FRIEND to true), exists = false),
                    ),
                )
            } catch (e: ConflictException) {
                // The code is taken, or another phone was first.
            }
            firebase.read(login, listOf("profiles/${login.uid}")).single()?.let { return it }
        }
        throw IOException("No code was free")
    }

    /** Lets one friend see something, or no longer. */
    fun setSharing(uid: String, share: Share, on: Boolean) = act {
        load(it)
        val shares = _state.value.friends.find { f -> f.uid == uid && f.accepted }?.shares ?: return@act
        firebase.write(it, listOf(sharing(it, uid, if (on) shares + share else shares - share)))
        load(it)
        publish(it)
    }

    fun add(typed: String) = act {
        val code = typed.uppercase().filter { c -> c.isLetterOrDigit() }
        val found = if (code.length == CODE_LENGTH) firebase.read(it, listOf("codes/$code")).single() else null
        val uid = found?.text("uid") ?: throw AccountException("Nobody has that code. Check it with your friend.")
        if (uid == it.uid) throw AccountException("That's your own code. Your friend needs it to add you.")
        load(it)
        val known = _state.value.friends.find { f -> f.uid == uid }
        val name = found.text("name")
        when {
            known == null -> firebase.write(
                it,
                listOf(Write(pair(it.uid, uid), mapOf("users" to listOf(it.uid, uid).sorted(), "from" to it.uid, "accepted" to false), exists = false)),
            )
            known.accepted -> throw AccountException("You and $name are already friends.")
            known.askedMe -> firebase.write(it, listOf(acceptance(it, uid)))
        }
        load(it)
        _state.update { s -> s.copy(message = if (known?.askedMe == true) "You and $name are now friends." else "$name has been asked.") }
    }

    fun accept(uid: String) = act {
        firebase.write(it, listOf(acceptance(it, uid)))
        load(it)
    }

    /** Ends a friendship, or turns down or takes back a request. */
    fun remove(uid: String) = act {
        val written = reviews.paths(it, uid, author = it.uid) + reviews.paths(it, it.uid, author = uid)
        firebase.write(
            it,
            listOf(Write(pair(it.uid, uid), null), Write("shares/${it.uid}/with/$uid", null), Write("shares/$uid/with/${it.uid}", null), Write("tables/$uid/seats/${it.uid}", null), Write("tables/${it.uid}/seats/$uid", null)) +
                written.map { path -> Write(path, null) },
        )
        load(it)
        publish(it)
    }

    private fun sharing(login: Login, uid: String, shares: Set<Share>) =
        Write("shares/${login.uid}/with/$uid", Share.entries.associate { it.path to (it in shares) })

    private fun acceptance(login: Login, uid: String) = Write(pair(login.uid, uid), mapOf("accepted" to true), exists = true, partly = true)
    private fun pair(a: String, b: String) = "friends/" + listOf(a, b).sorted().joinToString("_")

    private suspend fun load(login: Login) {
        val me = login.uid
        val profile = firebase.read(login, listOf("profiles/$me")).single() ?: createProfile(login)
        if (profile == null) {
            show(login) { it.copy(profile = null, friends = emptyList(), tables = emptyList()) }
            return
        }
        val pairs = firebase.find(login, "friends", member = me)
        fun Document.other() = (fields["users"] as? List<*>).orEmpty().first { it != me } as String
        // The rules look up each friendship, and allow only so many at a time.
        val names = pairs.chunked(AT_ONCE).flatMap { some -> firebase.read(login, some.map { "profiles/${it.other()}" }) }
            .mapNotNull { p -> p?.let { it.name to it.text("name") } }.toMap()
        val shares = firebase.find(login, "shares/$me/with")
            .associate { it.name to Share.entries.filter { s -> it.fields[s.path] == true }.toSet() }.toMutableMap()
        if (profile.fields[PER_FRIEND] != true) {
            // Everyone used to see the same, so those who are friends already carry on seeing it.
            val before = profile.text("shares").split(",").mapNotNull { s -> Share.entries.find { it.path == s } }.toSet()
            val old = pairs.filter { it.fields["accepted"] == true && it.other() !in shares }.map { it.other() }
            firebase.write(
                login, old.map { sharing(login, it, before) } + Write("profiles/$me", mapOf(PER_FRIEND to true), exists = true, partly = true),
            )
            old.forEach { shares[it] = before }
        }
        val friends = pairs.map { p ->
            Friend(
                p.other(), names[p.other()] ?: "Someone", p.fields["accepted"] == true, askedMe = p.text("from") != me,
                shares[p.other()].orEmpty(),
            )
        }.sortedBy { it.name.lowercase() }
        val tables = openTables(login, friends)
        show(login) { it.copy(profile = Profile(profile.text("name"), profile.text("code")), friends = friends, tables = tables) }
    }

    /** Looks only for games to join, which is quicker than [refresh]. */
    fun refreshTables() = act(quiet = true) {
        if (_state.value.profile == null) return@act load(it)
        val tables = openTables(it, _state.value.friends)
        show(it) { s -> s.copy(tables = tables) }
    }

    private suspend fun openTables(login: Login, friends: List<Friend>): List<OpenTable> =
        friends.filter { it.accepted }.chunked(AT_ONCE).flatMap { some ->
            val open = some.zip(firebase.read(login, some.map { "tables/${it.uid}" })).mapNotNull { (f, t) ->
                t?.takeIf { !it.expired() && it.invited()?.contains(login.uid) != false }?.let { f to it }
            }
            val seats = firebase.read(login, open.map { (friend, _) -> "tables/${friend.uid}/seats/${login.uid}" })
            open.zip(seats).mapNotNull { (at, seat) ->
                val (friend, table) = at
                val mine = seat?.takeIf { it.text("table") == table.text("id") }
                if (mine?.fields?.get("declined") == true) return@mapNotNull null
                OpenTable(friend.uid, table.text("id"), friend.name, mine != null, mine?.text("deckName")?.ifEmpty { null }, table.invited() != null)
            }
        }

    /** Requests and invitations that wait for an answer, with as little reading as possible. */
    internal suspend fun waiting(login: Login, games: Boolean): Pair<List<Friend>, List<OpenTable>> {
        val all = firebase.find(login, "friends", member = login.uid).map { p ->
            val other = (p.fields["users"] as? List<*>).orEmpty().first { it != login.uid } as String
            Friend(other, "", p.fields["accepted"] == true, askedMe = p.text("from") != login.uid)
        }
        val requests = all.filter { !it.accepted && it.askedMe }
        val tables = if (games) openTables(login, all).filter { it.invited && !it.joined } else emptyList()
        val names = (requests.map { it.uid } + tables.map { it.host }).distinct().chunked(AT_ONCE)
            .flatMap { some -> firebase.read(login, some.map { "profiles/$it" }) }.mapNotNull { p -> p?.let { it.name to it.text("name") } }.toMap()
        fun name(uid: String) = names[uid]?.take(MAX_FRIEND_NAME)?.ifBlank { null } ?: "Someone"
        return requests.map { it.copy(name = name(it.uid)) } to tables.map { it.copy(hostName = name(it.host)) }
    }

    /** Unless the user has logged out in the meantime. */
    private fun show(login: Login, change: (FriendsState) -> FriendsState) {
        if (this.login()?.uid == login.uid) _state.update(change)
    }

    // ---------- Sharing ----------

    /** Brings the shared copies up to date. The profile remembers what they hold, whichever phone sent them. */
    private suspend fun publish(login: Login) {
        val profile = firebase.read(login, listOf("profiles/${login.uid}")).single() ?: return
        val shares = _state.value.friends.filter { it.accepted }.flatMap { it.shares }.toSet()
        val records = if (shares.isEmpty()) emptyMap() else repo.syncStore.read().records
        Share.entries.forEach { share ->
            val field = "${share.path}Hash"
            val path = "shares/${login.uid}/kinds/${share.path}"
            val content = if (share in shares) share.content(records) else null
            val hash = content?.let(::shareHash).orEmpty()
            if (hash == profile.text(field)) return@forEach
            val data = content?.let(::packShare)
            if (data != null && data.size > MAX_SHARE) throw AccountException("Your ${share.path} is too big to share.")
            firebase.write(
                login,
                listOf(
                    Write(path, data?.let { mapOf("data" to it) }),
                    Write("profiles/${login.uid}", mapOf(field to hash), exists = true, partly = true),
                ),
            )
        }
    }

    /** Null when the friend doesn't share it, or is no longer a friend. */
    private suspend fun shared(uid: String, share: Share): String? {
        val login = login() ?: return null
        return try {
            (firebase.read(login, listOf("shares/$uid/kinds/${share.path}")).single()?.fields?.get("data") as? ByteArray)?.let(::readShare)
        } catch (e: NotAllowedException) {
            null
        }
    }

    suspend fun collectionOf(uid: String): SharedCollection? = shared(uid, Share.COLLECTION)?.let(SharedCollection::read)
    suspend fun decksOf(uid: String): List<SharedDeck>? = shared(uid, Share.DECKS)?.let(SharedDeck::list)

    private val totals = ConcurrentHashMap<String, Pair<Long, FriendTotals>>()

    /** Remembered for a while, as it takes all that they share to count it. Null without a connection. */
    suspend fun totalsOf(uid: String): FriendTotals? {
        val now = System.currentTimeMillis()
        totals[uid]?.let { (at, known) -> if (now - at < TOTALS_MS) return known }
        return try {
            val decks = decksOf(uid)
            val games = decks?.mapNotNull { it.record }?.ifEmpty { null }
            FriendTotals(
                decks?.size, collectionOf(uid)?.cards?.sumOf { it.quantity },
                games?.reduce { a, b -> GameRecord(a.wins + b.wins, a.losses + b.losses, a.draws + b.draws) },
            ).also { totals[uid] = now to it }
        } catch (e: IOException) {
            null
        }
    }

    /** The games played with each friend, by their id. */
    val rivalries: Flow<Map<String, Rivalry>> = combine(
        _state.map { s -> s.friends.filter { it.accepted }.map { it.uid to it.name } to s.profile?.name.orEmpty() }.distinctUntilChanged(),
        repo.gameHistory, repo.players.map { all -> all.associate { it.id to it.name } }.distinctUntilChanged(),
    ) { (friends, myName), games, players -> friends.associate { (uid, name) -> uid to rivalry(uid, name, myName, games, players) } }
        .distinctUntilChanged().flowOn(Dispatchers.Default)

    fun cardDetails(ids: Collection<String>): Flow<Map<String, Card>> = repo.cardDetails(ids)
    suspend fun tagsOf(cards: Collection<Card>) = repo.tagsOf(cards)

    // ---------- Joining a friend's game ----------

    fun join(table: OpenTable, deckId: Long?) = act {
        val deck = deckId?.let { id -> repo.decks.first().find { d -> d.id == id } }
        val partners = deck != null && repo.observeDeckCards(deck.id).first().count { c -> c.commander } == 2
        firebase.write(
            it,
            listOf(
                Write(
                    "tables/${table.host}/seats/${it.uid}",
                    mapOf(
                        "table" to table.id, "name" to _state.value.profile?.name.orEmpty(), "deckName" to deck?.name.orEmpty(),
                        "deck" to deck?.let { d -> repo.syncStore.idOf(Kind.DECK, d.id) }.orEmpty(), "partners" to partners,
                        "colour" to myColour?.toString().orEmpty(),
                    ),
                ),
            ),
        )
        game.join(table.host, table.hostName, table.id, deck?.name)
        load(it)
    }

    /** The user's colour in friends' games, kept for the next one. Null until they choose. */
    var myColour: Int?
        get() = prefs.getInt("colour", -1).takeIf { it in 0 until SEAT_COLOURS }
        set(value) = prefs.edit { putInt("colour", value ?: -1) }

    /** For a game that hasn't started yet. */
    fun chooseColour(host: String, table: String, colour: Int) {
        myColour = colour
        act(quiet = true) {
            val path = "tables/$host/seats/${it.uid}"
            // Only a seat that's still there, as the game may be starting.
            if (firebase.read(it, listOf(path)).single()?.text("table") == table) {
                firebase.write(it, listOf(Write(path, mapOf("colour" to colour.toString()), exists = true, partly = true)))
            }
        }
    }

    /** Tells the host, who can still ask again. */
    fun decline(table: OpenTable) {
        _state.update { it.copy(tables = it.tables - table) }
        act {
            val seat = mapOf("table" to table.id, "name" to _state.value.profile?.name.orEmpty(), "declined" to true)
            firebase.write(it, listOf(Write("tables/${table.host}/seats/${it.uid}", seat)))
        }
    }

    fun leave(host: String) = act {
        if (game.state.value?.let { g -> !g.mine && g.host == host } == true) {
            // The others go on without them, but only in the next game.
            val seat = game.state.value?.game?.seats?.indexOfFirst { s -> s.friendId == it.uid } ?: -1
            if (seat >= 0) { game.change { setGone(seat) }; game.sync() }
            game.leave()
        }
        firebase.write(it, listOf(Write("tables/$host/seats/${it.uid}", null)))
        load(it)
    }

    // ---------- The user's own game ----------

    /** Asks a friend to the game being set up, also after they declined. */
    fun invite(uid: String) = act {
        val before = _state.value.hosting ?: Hosting(newId())
        val table = before.copy(invited = before.invited + uid, declined = before.declined - uid)
        firebase.write(it, listOf(tableOf(it, table)) + if (uid in before.declined) listOf(Write("tables/${it.uid}/seats/$uid", null)) else emptyList())
        show(it) { s -> s.copy(hosting = table) }
    }

    /** Takes back an invitation, also from someone who has joined. */
    fun uninvite(uid: String) = act {
        val before = _state.value.hosting ?: return@act
        val table = Hosting(before.id, before.guests.filter { g -> g.uid != uid }, before.invited - uid, before.declined - uid)
        if (table.invited.isEmpty()) return@act closeTable()
        firebase.write(it, listOf(tableOf(it, table), Write("tables/${it.uid}/seats/$uid", null)))
        show(it) { s -> s.copy(hosting = table) }
    }

    private fun tableOf(login: Login, table: Hosting) = Write(
        "tables/${login.uid}", mapOf("id" to table.id, "openedAt" to System.currentTimeMillis().toString(), "invited" to table.invited.toList()),
    )

    /** Looks who has joined. */
    fun updateGuests() = act(quiet = true) {
        val id = _state.value.hosting?.id ?: return@act
        val invited = _state.value.hosting?.invited.orEmpty()
        // Older versions let friends sit down without an invitation.
        val (declined, joined) = firebase.find(it, "tables/${it.uid}/seats").filter { s -> s.text("table") == id && s.name in invited }
            .partition { s -> s.fields["declined"] == true }
        val guests = joined.map { s ->
            Guest(
                s.name, s.text("name").take(MAX_FRIEND_NAME).ifBlank { "Friend" }, s.text("deck").ifEmpty { null },
                s.text("deckName").take(MAX_DECK_NAME).ifEmpty { null }, s.fields["partners"] == true, s.text("colour").toIntOrNull()?.takeIf { c -> c in 0 until SEAT_COLOURS },
            )
        }
        show(it) { s -> if (s.hosting?.id == id) s.copy(hosting = s.hosting.copy(guests = guests, declined = declined.map { d -> d.name }.toSet())) else s }
    }

    /** The game appears on the phones of the friends in it, and nobody else can join any more. */
    fun startGame(started: LifeGame) {
        if (started.seats.any { it.friendId != null }) game.host(started, _state.value.hosting?.id) else if (game.state.value?.mine == true) game.leave()
        closeTable()
    }

    /** Nobody can join any more. Those who did stay in the game. */
    fun closeTable() {
        if (_state.value.hosting == null) return
        _state.update { it.copy(hosting = null) }
        act(quiet = true) {
            // Friends look for the game once the table is gone, so it has to be there first.
            game.sync()
            // Without a connection the table stays, and friends still find the game once it gets there.
            if (game.state.value?.let { g -> g.mine && g.offline } == true) return@act
            if (_state.value.hosting != null) return@act
            val seats = firebase.find(it, "tables/${it.uid}/seats")
            firebase.write(it, seats.map { s -> Write(s.path, null) } + Write("tables/${it.uid}", null))
        }
    }

    // ---------- Results ----------

    /** Puts a friend's game that's over in this phone's history too. Only once, so that it stays away when it's removed there. */
    suspend fun keepGame(shared: Shared) {
        val uid = login()?.uid ?: return
        val last = shared.game?.last?.takeIf { !shared.mine } ?: return
        val me = last.game.seats.indexOfFirst { it.friendId == uid }
        if (me < 0 || prefs.getLong("kept $uid", 0) == last.ended) return
        repo.keepGame(last, me)
        prefs.edit { putLong("kept $uid", last.ended) }
    }

    /** Puts results in the friends' inboxes, or keeps them until there's a connection. */
    fun sendResults(outcomes: List<FriendOutcome>, now: Long = System.currentTimeMillis()) {
        val uid = login()?.uid
        if (outcomes.isEmpty() || uid == null) return
        changeOutbox(uid) { waiting ->
            waiting + outcomes.map {
                JSONObject().put("to", it.friendId).put("id", newId()).put("deck", it.deckId.orEmpty())
                    .put("result", it.result.name).put("opponents", it.opponents).put("playedAt", now.toString())
            }
        }
        act(quiet = true) { flush(it) }
    }

    @Synchronized
    private fun changeOutbox(uid: String, change: (List<JSONObject>) -> List<JSONObject>) =
        prefs.edit { putString("outbox $uid", JSONArray(change(outbox(uid))).toString()) }

    private fun outbox(uid: String): List<JSONObject> =
        JSONArray(prefs.getString("outbox $uid", null) ?: "[]").let { a -> List(a.length(), a::getJSONObject) }

    private suspend fun flush(login: Login) = outbox(login.uid).forEach { result ->
        val fields = listOf("deck", "result", "opponents", "playedAt").associateWith { result.getString(it) as Any }
        try {
            firebase.write(login, listOf(Write("inbox/${result.getString("to")}/results/${result.getString("id")}", fields + ("from" to login.uid))))
        } catch (e: NotAllowedException) {
            // No longer a friend, or it had arrived already.
        }
        changeOutbox(login.uid) { waiting -> waiting.filter { it.getString("id") != result.getString("id") } }
    }

    private suspend fun collectResults(login: Login) {
        val name = _state.value.profile?.name.orEmpty()
        firebase.find(login, "inbox/${login.uid}/results").filter { it.text("kind").isEmpty() }.forEach { r ->
            val result = GameResult.entries.find { it.name == r.text("result") }
            if (result != null) repo.addFriendResult(
                r.name, r.text("deck").ifEmpty { null }, name, result, r.text("opponents").take(MAX_OPPONENTS),
                (r.text("playedAt").toLongOrNull() ?: 0).coerceIn(0, System.currentTimeMillis()),
            )
            firebase.write(login, listOf(Write(r.path, null)))
        }
    }

    // ---------- Along with the account ----------

    /** Saving is over by now, so this neither holds it up nor has a say in whether it went well. */
    fun afterSync() = act(quiet = true) {
        load(it)
        if (_state.value.profile == null) return@act
        // These need the profile, and go their own way from here.
        groups.afterSync()
        collectResults(it)
        flush(it)
        publish(it)
    }

    fun forget() { _state.value = FriendsState(); groups.forget(); totals.clear(); game.forget() }

    suspend fun deleteData(login: Login) = lock.withLock {
        deleted = login.uid
        groups.leaveAll(login)
        try {
            val me = login.uid
            val code = firebase.read(login, listOf("profiles/$me")).single()?.text("code")
            val pairs = firebase.find(login, "friends", member = me)
            val others = pairs.flatMap { (it.fields["users"] as? List<*>).orEmpty().filterIsInstance<String>() }.filter { it != me }
            val paths = pairs.map { it.path } + others.map { "tables/$it/seats/$me" } + listOfNotNull(code?.let { "codes/$it" }) +
                (firebase.find(login, "inbox/$me/results") + firebase.find(login, "tables/$me/seats")).map { it.path } +
                phones(login) + Share.entries.map { "shares/$me/kinds/${it.path}" } +
                (others + firebase.find(login, "shares/$me/with").map { it.name }).distinct().map { "shares/$me/with/$it" } +
                others.map { "shares/$it/with/$me" } + others.flatMap { reviews.paths(login, it, author = me) } + reviews.paths(login, me) + "games/$me" + "tables/$me" + "profiles/$me"
            paths.chunked(400).forEach { some -> firebase.write(login, some.map { Write(it, null) }) }
        } catch (e: NotAllowedException) {
            // Without the rules for friends, nothing of the kind has been saved.
        }
        prefs.edit { remove("outbox ${login.uid}"); remove("name ${login.uid}") }
        forget()
    }

    private suspend fun phones(login: Login) =
        try { firebase.find(login, "devices/${login.uid}/phones").map { it.path } } catch (e: NotAllowedException) { emptyList() }

    private fun act(quiet: Boolean = false, block: suspend (Login) -> Unit) {
        // Shown at once, though it may have to wait its turn.
        if (!quiet) login()?.let { show(it) { s -> s.copy(working = true, error = null, message = null) } }
        scope.launch { run(quiet, block) }
    }

    private suspend fun run(quiet: Boolean, block: suspend (Login) -> Unit): Unit = lock.withLock {
        val login = login() ?: return@withLock
        try {
            block(login)
            // What the user did wrong stays until they do something else.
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
        /** Marks a profile whose owner chooses what to share with each friend. */
        const val PER_FRIEND = "perFriend"
        const val CODE_TRIES = 3
        const val AT_ONCE = 10
        /** Firestore's documents hold a mebibyte. */
        const val MAX_SHARE = 1_000_000
        const val MAX_DECK_NAME = 60
        const val MAX_OPPONENTS = 400
    }
}

const val MAX_FRIEND_NAME = 20

/** Leaves out letters and digits that look alike. */
private const val CODE_LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
internal const val CODE_LENGTH = 8
private val random = SecureRandom()
internal fun newCode() = String(CharArray(CODE_LENGTH) { CODE_LETTERS[random.nextInt(CODE_LETTERS.length)] })

/** A game nobody started is no longer shown after this. */
private const val TOTALS_MS = 5 * 60 * 1000L
private const val TABLE_MS = 2 * 60 * 60 * 1000L
/** Null for a game that every friend may join, as in older versions. */
private fun Document.invited() = fields["invited"] as? List<*>
internal fun Document.expired() = System.currentTimeMillis() - (text("openedAt").toLongOrNull() ?: 0) >= TABLE_MS
