package com.mtgscanner.app.ui

import androidx.compose.foundation.horizontalScroll
import com.mtgscanner.app.Playgroup
import com.mtgscanner.app.CountFor
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import com.mtgscanner.app.Friend
import com.mtgscanner.app.Hosting
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material3.TextButton
import com.mtgscanner.app.Guest
import com.mtgscanner.app.OpenTable
import androidx.compose.material3.Card
import androidx.compose.material3.ModalBottomSheet
import com.mtgscanner.app.data.db.PlayerSummary
import com.mtgscanner.app.data.seatColours
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.MAX_PLAYERS
import com.mtgscanner.app.data.MIN_PLAYERS
import com.mtgscanner.app.data.STARTING_LIFE
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.data.db.PlayedGame
import com.mtgscanner.app.data.db.DeckSummary
import kotlinx.coroutines.launch
import java.util.Date

/** What the setup shows of the user's friends. */
internal class FriendsInSetup(
    /** Whom to play with. */
    val friends: List<Friend>,
    /** How friends know the user. */
    val myName: String?,
    /** Who has been invited, or null while nobody has. */
    val hosting: Hosting?,
    val error: String?,
    /** Games the user is invited to. */
    val tables: List<OpenTable>,
    val working: Boolean,
    val onJoin: (OpenTable, deckId: Long?) -> Unit,
    val onDecline: (OpenTable) -> Unit,
    val onInvite: (String) -> Unit,
    /** Takes an invitation back, or a friend out who has joined. */
    val onUninvite: (String) -> Unit,
    val onFriends: () -> Unit,
) {
    val guests get() = hosting?.guests
}

private fun Seat.taken(by: Guest) = copy(
    name = by.name, deckId = null, deckName = by.deckName, partners = by.partners, friendId = by.uid, friendDeck = by.deckId,
    playerId = playerId.takeIf { friendId == by.uid }, colour = by.colour ?: colour.takeIf { friendId == by.uid },
)

/** Puts friends in free seats, adding seats if need be. The first seat is left for whoever holds the phone. */
internal fun seatGuests(seats: List<Seat>, count: Int, guests: List<Guest>, before: List<Guest>): Pair<List<Seat>, Int> {
    val gone = before.map { it.uid } - guests.map { it.uid }.toSet()
    val result = seats.mapIndexed { i, s -> if (s.friendId in gone) Seat("Player ${i + 1}") else s }.toMutableList()
    var size = count
    guests.forEach { guest ->
        val seat = result.indexOfFirst { it.friendId == guest.uid }.takeIf { it >= 0 }
            ?: (1 until result.size).find { i -> result[i].isFree() }
            ?: return@forEach
        result[seat] = result[seat].taken(guest)
        size = maxOf(size, seat + 1)
    }
    return result to size
}

/** Friends sit right after whoever holds the phone, so that a smaller game leaves out the others first. */
internal fun friendsFirst(seats: List<Seat>): List<Seat> {
    val (friends, others) = seats.drop(1).partition { it.friendId != null }
    return (seats.take(1) + friends + others).mapIndexed { i, s -> if (s.isFree()) s.copy(name = "Player ${i + 1}") else s }
}

private fun Seat.isFree() = playerId == null && deckId == null && friendId == null && name.trim().matches(UNNAMED)

/** Who plays, with which deck. Names and decks can change during a game; anything else starts a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GameSetup(
    game: LifeGame?,
    decks: List<DeckSummary>,
    players: List<PlayerSummary>,
    deckId: Long?,
    hasTwoCommanders: suspend (deckId: Long) -> Boolean,
    savePlayer: suspend (name: String, colour: Int) -> Long,
    /** Null when there's nowhere to go back to. */
    onBack: (() -> Unit)?,
    onKeep: (List<Seat>) -> Unit,
    onStart: (List<Seat>, startingLife: Int) -> Unit,
    friends: FriendsInSetup? = null,
    saveColour: (player: PlayerSummary, colour: Int) -> Unit = { _, _ -> },
    /** Opens the saved players and their records. */
    onPlayers: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val inProgress = game?.started == true
    var count by remember { mutableIntStateOf(game?.players?.size ?: 4) }
    var life by remember {
        val format = decks.find { it.id == deckId }?.let { DeckFormat.of(it.format) }
        mutableIntStateOf(
            when {
                format == null || inProgress -> game?.startingLife ?: 40
                format == DeckFormat.COMMANDER -> 40
                format.hasCommander -> 25
                else -> 20
            }
        )
    }
    // All six are kept, so trying fewer players doesn't lose any names.
    var seats by remember {
        mutableStateOf(List(MAX_PLAYERS) { i ->
            val seat = game?.seats?.getOrNull(i) ?: Seat("Player ${i + 1}")
            // Decks and players may have been changed or deleted since the last game.
            val deck = decks.find { it.id == seat.deckId }
            seat.copy(deckId = deck?.id, deckName = if (seat.friendId != null) seat.deckName else deck?.name)
                .let { s -> if (s.playerId == null) s else s.with(players.find { it.id == s.playerId }) }
        })
    }
    // Until a number of players is chosen, there are as many as there are people.
    var choseCount by remember { mutableStateOf(false) }
    val people = 1 + seats.drop(1).count { it.friendId != null }
    /** Moving seats would mix up the life totals of a game that carries on. */
    fun arrange() {
        seats = friendsFirst(seats)
        val needed = maxOf(MIN_PLAYERS, 1 + seats.drop(1).count { it.friendId != null })
        count = if (choseCount) maxOf(count, needed) else needed
    }
    fun edit(i: Int, change: (Seat) -> Seat) { seats = seats.mapIndexed { n, s -> if (n == i) change(s) else s } }
    // As friends know them, or just that for someone without an account.
    val myName = friends?.myName ?: "Me"
    fun Seat.isMe() = friendId == null && name.trim().equals(myName, ignoreCase = true)
    fun Seat.asMe() = players.find { it.name.equals(myName, ignoreCase = true) }?.let { with(it) } ?: copy(name = myName, playerId = null)
    LaunchedEffect(friends?.myName) {
        // Whoever holds the phone most likely plays, unless someone else took that seat last time.
        if (friends?.myName != null && !inProgress && seats.none { it.isMe() } && seats[0].let { it.playerId == null && it.name.trim().matches(UNNAMED) }) edit(0) { it.asMe() }
    }
    val guests = friends?.guests
    var seated by remember { mutableStateOf(emptyList<Guest>()) }
    LaunchedEffect(guests) {
        if (guests != null) {
            // Without a free seat, someone from an earlier game makes way.
            val room = if (inProgress) seats else friendsFirst(seats).let { all ->
                val new = guests.count { g -> all.none { it.friendId == g.uid } }
                val free = all.drop(1).count { it.isFree() }
                all.dropLast(minOf(maxOf(new - free, 0), all.drop(1).count { !it.isFree() && it.friendId == null })).let { kept ->
                    kept + List(all.size - kept.size) { Seat("Player ${kept.size + it + 1}") }
                }
            }
            val (with, size) = seatGuests(room, count, guests, seated)
            val changed = guests.map { it.uid } != seated.map { it.uid }
            seats = with
            seated = guests
            if (inProgress) count = size
            else if (changed) arrange()
        }
    }
    fun pick(i: Int, deck: DeckSummary?) {
        edit(i) { it.copy(deckId = deck?.id, deckName = deck?.name, partners = false) }
        if (deck != null) scope.launch {
            val two = hasTwoCommanders(deck.id)
            if (seats[i].deckId == deck.id) edit(i) { it.copy(partners = two) }
        }
    }
    LaunchedEffect(Unit) {
        if (deckId != null && seats.take(count).none { it.deckId == deckId }) pick(0, decks.find { it.id == deckId })
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Game settings") }, navigationIcon = { if (onBack != null) BackButton(onBack) else MenuButton() }, actions = {
            if (onPlayers != null) TextButton(onClick = onPlayers) { Text("Saved players") }
        }) },
        bottomBar = {
            val restarts = !inProgress || count != game!!.players.size || life != game.startingLife
            val used = seats.take(count)
            val playing = used.mapIndexed { i, s ->
                val typed = s.copy(name = s.name.trim().ifEmpty { "Player ${i + 1}" })
                // Typing a saved player's name is as good as picking them.
                val saved = players.find { p -> p.name.equals(typed.name, ignoreCase = true) && used.none { it.playerId == p.id } }
                if (s.playerId == null && used.count { it.name.trim().equals(typed.name, ignoreCase = true) } == 1 && saved != null) typed.with(saved) else typed
                // Settled now, so that nobody else's changes when one of them picks another.
            }.let { all -> seatColours(all).let { colours -> all.mapIndexed { i, s -> s.copy(colour = colours[i]) } } }
            Column(Modifier.readable().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (inProgress && restarts) Text(
                    "This replaces the game in progress.", color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Button(
                    // Of two players, the first is at the bottom of the screen.
                    onClick = { if (restarts) onStart(playing.sortedByDescending { it.isMe() }, life) else onKeep(playing) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (!inProgress) "Start game" else if (restarts) "Start new game" else "Save and carry on") }
            }
        },
    ) { padding ->
        Column(
            // The keyboard covers the button at the bottom, so its room mustn't be left clear as well.
            Modifier.padding(padding).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState()).readable().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            var joining by remember { mutableStateOf<OpenTable?>(null) }
            if (guests == null) friends?.tables.orEmpty().forEach { table -> TableCard(table, enabled = !friends!!.working, onDecline = { friends.onDecline(table) }) { joining = table } }
            joining?.let { table ->
                ModalBottomSheet(onDismissRequest = { joining = null }) {
                    JoinContent(table, decks) { deck -> joining = null; friends?.onJoin?.invoke(table, deck) }
                }
            }
            friends?.let { FriendsRow(it, unseated = it.guests.orEmpty().filter { g -> seats.none { s -> s.friendId == g.uid } }) }
            Section {
                Text("Players", style = MaterialTheme.typography.titleMedium)
                Choices((MIN_PLAYERS..MAX_PLAYERS).toList(), count, enabled = { it >= people }) { n ->
                    choseCount = true
                    count = n
                    if (!inProgress || n != game!!.players.size) seats = friendsFirst(seats)
                }
                Text("Starting life", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
                Choices(STARTING_LIFE, life) { life = it }
            }
            Column(Modifier.padding(top = 4.dp)) {
                Text("Who's playing", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Tap a player to choose who they are and what they play.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val colours = seatColours(seats.take(count))
            // Whose name and deck are being changed.
            var opened by rememberSaveable { mutableStateOf<Int?>(null) }
            repeat(count) { i ->
                val seat = seats[i]
                val open = opened == i
                Card(Modifier.fillMaxWidth()) { Row(
                    (if (open) Modifier else Modifier.clickable(onClickLabel = "Change", role = Role.Button) { opened = i }).padding(start = 8.dp, top = 6.dp, end = 4.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = if (open) Alignment.Top else Alignment.CenterVertically,
                ) {
                    // Friends who chose one themselves keep it. Nobody misses the colour of an empty seat.
                    val chose = guests?.find { it.uid == seat.friendId }?.colour != null
                    SeatColour(
                        seat.name, colours[i], enabled = seat.friendId == null || !chose,
                        taken = seats.take(count).withIndex().filter { (n, s) -> n != i && s.colour == colours[n] && !s.isFree() }.associate { (n, s) -> colours[n] to s.name },
                        // Level with the name, which has its label above it.
                        modifier = Modifier.padding(top = if (open) 14.dp else 0.dp),
                    ) { c ->
                        seats = seats.mapIndexed { n, s -> if (n == i) s.copy(colour = c) else if (s.colour == c) s.copy(colour = null) else s }
                        players.find { it.id == seat.playerId }?.let { saveColour(it, c) }
                    }
                    if (!open) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                seat.name.ifBlank { "Player ${i + 1}" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                listOfNotNull(
                                    if (seat.friendId != null) "Friend" else if (seat.isMe()) "You" else null, seat.deckName ?: "No deck", if (seat.partners) "two commanders" else null,
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(Icons.Filled.ExpandMore, contentDescription = null) }
                    } else Column(Modifier.weight(1f)) {
                        OutlinedTextField(
                            seat.name, { name -> edit(i) { it.copy(name = name.take(MAX_NAME)) } }, singleLine = true,
                            readOnly = seat.playerId != null || seat.friendId != null,
                            label = { Text(if (seat.friendId != null) "Friend" else if (seat.playerId != null) "Saved player" else "Name") },
                            trailingIcon = {
                                if (seat.friendId != null) IconButton(onClick = {
                                    seated = seated.filter { it.uid != seat.friendId }
                                    if (guests?.any { it.uid == seat.friendId } == true) friends.onUninvite(seat.friendId)
                                    edit(i) { Seat("Player ${i + 1}") }
                                    if (!inProgress) arrange()
                                }) { Icon(Icons.Filled.Close, contentDescription = "Take ${seat.name} out") }
                                else PlayerPicker(
                                    seat, players, seated = seats.take(count).mapNotNull { it.playerId },
                                    onPick = { p -> edit(i) { if (p == null) it.with(null).copy(name = "") else it.with(p) } },
                                    onSave = {
                                        val name = seat.name.trim()
                                        scope.launch {
                                            val id = savePlayer(name, colours[i])
                                            edit(i) { it.copy(name = name, playerId = id, colour = colours[i]) }
                                        }
                                    },
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (seat.friendId == null) FilterChip(
                            seat.isMe(), label = { Text("This is me") },
                            leadingIcon = { Icon(if (seat.isMe()) Icons.Filled.Check else Icons.Filled.Person, contentDescription = null, Modifier.size(18.dp)) },
                            onClick = {
                                val was = seat.isMe()
                                // Nobody has two seats.
                                seats = seats.mapIndexed { n, s ->
                                    if (n == i && !was) s.asMe() else if (s.isMe()) s.with(null).copy(name = "Player ${n + 1}") else s
                                }
                            },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val taken = seats.take(count).filterIndexed { n, _ -> n != i }.mapNotNull { it.deckId }
                            if (seat.friendId != null) Text(
                                seat.deckName ?: "No deck", Modifier.weight(1f, fill = false).padding(vertical = 12.dp),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            else DeckPicker(seat.deckName, decks.filter { it.id !in taken }, Modifier.weight(1f, fill = false)) { pick(i, it) }
                            FilterChip(
                                seat.partners, onClick = { edit(i) { it.copy(partners = !it.partners) } },
                                label = { Text("Two commanders") },
                            )
                        }
                    }
                    if (open) IconButton(onClick = { opened = null }, modifier = Modifier.padding(top = 12.dp)) {
                        Icon(Icons.Filled.ExpandLess, contentDescription = "Close ${seat.name}")
                    }
                } }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

internal fun invitation(table: OpenTable) = if (table.invited) "${table.hostName} invited you to a game" else "${table.hostName} is setting up a game"

/** A friend's game that can be joined. */
@Composable
internal fun TableCard(table: OpenTable, enabled: Boolean, onDecline: () -> Unit, onJoin: () -> Unit) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(invitation(table), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onJoin, enabled = enabled) { Text("Join") }
            // An older version would take a no for a guest.
            if (table.invited) TextButton(onClick = onDecline, enabled = enabled) { Text("Decline") }
        }
    }
}

/** One number out of a few, across the whole width. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choices(numbers: List<Int>, picked: Int, enabled: (Int) -> Boolean = { true }, onPick: (Int) -> Unit) =
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        numbers.forEachIndexed { i, n ->
            SegmentedButton(
                n == picked, onClick = { onPick(n) }, shape = SegmentedButtonDefaults.itemShape(i, numbers.size), enabled = enabled(n), icon = {},
            ) { Text("$n") }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FriendsRow(friends: FriendsInSetup, unseated: List<Guest>) = Section {
    var inviting by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Play with friends", style = MaterialTheme.typography.titleMedium)
            val asked = friends.friends.filter { it.uid in friends.hosting?.invited.orEmpty() }.groupBy { friends.answer(it.uid) }
            Text(
                listOfNotNull(
                    asked[Answer.JOINED]?.let { f -> "${f.joinToString { it.name }} joined." },
                    asked[Answer.WAITING]?.let { f -> "Waiting for ${f.joinToString { it.name }}." },
                    asked[Answer.DECLINED]?.let { f -> "${f.joinToString { it.name }} declined." },
                ).joinToString(" ").ifEmpty { if (friends.friends.isEmpty()) "Add them first, and they can count along on their own phone." else "They choose their own deck and count along on their own phone." },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (friends.friends.isEmpty()) OutlinedButton(onClick = friends.onFriends) { Text("Add friends") }
        else OutlinedButton(onClick = { inviting = true }) { Text("Invite") }
    }
    if (unseated.isNotEmpty()) Text("There's no free seat for ${unseated.joinToString { it.name }}.", color = MaterialTheme.colorScheme.error)
    friends.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (inviting) ModalBottomSheet(onDismissRequest = { inviting = false }) { InviteContent(friends) }
}

private enum class Answer(val label: String) { WAITING("Invited, no answer yet"), JOINED("Joined"), DECLINED("Declined") }

private fun FriendsInSetup.answer(uid: String) = when {
    hosting == null || uid !in hosting.invited -> null
    uid in hosting.declined -> Answer.DECLINED
    hosting.guests.any { it.uid == uid } -> Answer.JOINED
    else -> Answer.WAITING
}

@Composable
private fun InviteContent(friends: FriendsInSetup) {
    LazyColumn(Modifier.navigationBarsPadding().padding(horizontal = 16.dp)) {
        item {
            Text("Invite friends", style = MaterialTheme.typography.headlineSmall)
            Text(
                "The invitation shows up in their ScryWolf while it's open.", Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            friends.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        items(friends.friends, key = { it.uid }) { friend ->
            val answer = friends.answer(friend.uid)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(friend.name, friendColour(friend.uid), 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(friend.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    answer?.let { Text(it.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                when (answer) {
                    null, Answer.DECLINED -> Button(
                        onClick = { friends.onInvite(friend.uid) }, enabled = !friends.working,
                        modifier = Modifier.semantics { contentDescription = "Invite ${friend.name}" },
                    ) { Text(if (answer == null) "Invite" else "Ask again") }
                    else -> TextButton(
                        onClick = { friends.onUninvite(friend.uid) }, enabled = !friends.working,
                    ) { Text(if (answer == Answer.JOINED) "Take out" else "Take back") }
                }
            }
        }
    }
}

/** A seat's colour. Tap to change it. */
@Composable
private fun SeatColour(name: String, colour: Int, enabled: Boolean, taken: Map<Int, String>, modifier: Modifier, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(
        modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, onClickLabel = "Change", role = Role.Button) { open = true }
            .semantics { contentDescription = "Colour of $name, ${COLOUR_NAMES[colour]}" },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(30.dp).background(SeatPalette[colour], CircleShape).border(1.dp, Ink.copy(alpha = 0.25f), CircleShape))
        DropdownMenu(open, onDismissRequest = { open = false }) {
            Box(Modifier.width(272.dp).padding(horizontal = 8.dp)) { ColourPicker(colour, taken) { open = false; onPick(it) } }
        }
    }
}

/** Seats a saved player, or with null makes the seat a guest's. */
private fun Seat.with(player: PlayerSummary?) =
    if (player == null) copy(playerId = null, colour = null) else copy(name = player.name, playerId = player.id, colour = player.colour)

private val UNNAMED = Regex("""(Player \d)?""")

@Composable
private fun PlayerPicker(
    seat: Seat, players: List<PlayerSummary>, seated: List<Long>, onPick: (PlayerSummary?) -> Unit, onSave: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.Group, contentDescription = "Choose a saved player for ${seat.name}") }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            players.filter { it.id !in seated }.forEach { p ->
                DropdownMenuItem(
                    leadingIcon = { Avatar(p.name, p.colour, 28.dp) }, text = { Text(p.name) },
                    onClick = { open = false; onPick(p) },
                )
            }
            val name = seat.name.trim()
            when {
                seat.playerId != null -> DropdownMenuItem(text = { Text("Someone else") }, onClick = { open = false; onPick(null) })
                name.matches(UNNAMED) -> DropdownMenuItem(
                    text = { Text("Type a name to save a new player") }, onClick = {}, enabled = false,
                )
                players.none { it.name.equals(name, ignoreCase = true) } ->
                    DropdownMenuItem(text = { Text("Save “$name” as a player") }, onClick = { open = false; onSave() })
            }
        }
    }
}

@Composable
private fun DeckPicker(name: String?, decks: List<DeckSummary>, modifier: Modifier, onPick: (DeckSummary?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        FilterChip(name != null, onClick = { open = true }, label = { Text(name ?: "No deck", maxLines = 1, overflow = TextOverflow.Ellipsis) })
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("No deck") }, onClick = { open = false; onPick(null) })
            decks.forEach { deck ->
                DropdownMenuItem(text = { Text(deck.name) }, onClick = { open = false; onPick(deck) })
            }
        }
    }
}

private const val DRAW = -1

/** What comes after a game: another one straight away or not, and the seats that are in it. */
internal data class NextGame(val again: Boolean, val staying: List<Int>)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EndGameContent(
    game: LifeGame, onSave: (winner: Int?, CountFor?, NextGame) -> Unit, onReset: (NextGame) -> Unit,
    /** The user's playgroups, and what they'd most likely choose. */
    groups: List<Playgroup> = emptyList(), likely: CountFor = CountFor(null, null),
) {
    // Until they say otherwise, as the groups can turn up a moment later.
    var pickedGroup by remember { mutableStateOf<CountFor?>(null) }
    val countFor = pickedGroup ?: likely
    var saidSeat by remember { mutableStateOf(false) }
    val knowsSeat = saidSeat || countFor.mySeat != null
    var choice by remember { mutableStateOf(game.lastStanding) }
    // Those who left are out already, whenever that was.
    var changed by remember { mutableStateOf(emptySet<Int>()) }
    val staying = game.players.indices.filter { !game.players[it].gone != it in changed }
    val enough = staying.size >= MIN_PLAYERS
    val saves = groups.isNotEmpty() || game.seats.any { it.playerId != null || it.friendId != null || it.deckName != null }
    val recorded = game.seats.flatMap { listOfNotNull(it.name.takeIf { _ -> it.playerId != null || it.friendId != null }, it.deckName) }
    Column(
        Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
    ) {
        Text("Who won?", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (recorded.isEmpty()) "Nobody is a saved player or using one of your decks, so there's no record to add this to" + (if (saves) " besides a playgroup's." else ".")
            else "Goes on the record of ${recorded.joinToString()}.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        if (saves) {
            (game.players.indices + DRAW).forEach { i ->
                Row(
                    Modifier.fillMaxWidth().selectable(choice == i, role = Role.RadioButton) { choice = i }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(choice == i, onClick = null)
                    if (i == DRAW) Text("It was a draw")
                    else Text(game.seats[i].name + game.seats[i].deckName?.let { " · $it" }.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (groups.isNotEmpty()) {
                Text("Count it for a playgroup", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
                Choices(listOf(null to "None") + groups.map { it.id to it.name }, countFor.group) { pickedGroup = countFor.copy(group = it) }
                if (countFor.group != null) {
                    // Friends play from their own phones, so the user is one of the others.
                    val here = game.seats.withIndex().filter { it.value.friendId == null }
                    Text("Which player are you?", style = MaterialTheme.typography.titleSmall)
                    Choices(here.map { it.index to it.value.name } + (null to "I didn't play"), if (knowsSeat) countFor.mySeat else -1) {
                        pickedGroup = countFor.copy(mySeat = it)
                        saidSeat = true
                    }
                }
            }
        }
        if (game.players.size > MIN_PLAYERS || staying.size < game.players.size) {
            Text("Who's in the next game?", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                game.seats.forEachIndexed { i, s ->
                    FilterChip(
                        i in staying, onClick = { changed = if (i in changed) changed - i else changed + i },
                        label = { Text(s.name + if (game.players[i].gone) " (left)" else "") },
                        leadingIcon = if (i in staying) ({ Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(18.dp)) }) else null,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val ready = !saves || choice != null && if (countFor.group == null) recorded.isNotEmpty() else knowsSeat
        fun go(again: Boolean) = NextGame(again, staying).let { if (saves) onSave(choice?.takeIf { c -> c != DRAW }, countFor.takeIf { groups.isNotEmpty() }, it) else onReset(it) }
        Button(onClick = { go(true) }, Modifier.fillMaxWidth(), enabled = ready && enough) { Text(if (saves) "Save and reset" else "Reset") }
        OutlinedButton(onClick = { go(false) }, Modifier.fillMaxWidth(), enabled = ready) { Text(if (saves) "Save and return to players" else "Return to players") }
        if (saves) TextButton(onClick = { onReset(NextGame(enough, staying)) }, Modifier.fillMaxWidth()) {
            Text(if (enough) "Reset without saving" else "Return to players without saving")
        }
    }
}

internal fun List<PlayedGame>.record() = GameRecord(
    count { it.result == GameResult.WIN }, count { it.result == GameResult.LOSS }, count { it.result == GameResult.DRAW },
)

/** A deck's games, newest first. */
@Composable
internal fun RecordContent(results: List<PlayedGame>, onAdd: (GameResult) -> Unit, onDelete: (Long) -> Unit) {
    LazyColumn(Modifier.navigationBarsPadding()) {
        item { RecordSummary(results.record(), onAdd) }
        gameRows(results, showDeck = false, onDelete)
    }
}

@Composable
internal fun RecordSummary(record: GameRecord, onAdd: (GameResult) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (record.games == 0) "No games yet" else "${record.wins} won, ${record.losses} lost" +
                if (record.draws > 0) ", ${record.draws} drawn" else "",
            style = MaterialTheme.typography.headlineSmall,
        )
        if (record.games > 0) {
            Text("${record.winRate}% wins")
            FoilProgress(record.wins.toFloat() / record.games)
        }
        Text(
            "Games played with the life counter are added when you end them. Add others here.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GameResult.entries.forEach {
                OutlinedButton(onClick = { onAdd(it) }, modifier = Modifier.weight(1f)) { Text("Add ${it.label.lowercase()}", maxLines = 1) }
            }
        }
    }
}

internal fun LazyListScope.gameRows(results: List<PlayedGame>, showDeck: Boolean, onDelete: (Long) -> Unit) =
    items(results, key = { it.id }) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${it.result.label} · ${dateFormat.format(Date(it.playedAt))}", style = MaterialTheme.typography.titleMedium)
                val detail = listOfNotNull(
                    it.deckName?.takeIf { showDeck }?.let { deck -> "With $deck" },
                    it.opponents.ifEmpty { null }?.let { others -> "Against $others" },
                )
                if (detail.isNotEmpty()) Text(
                    detail.joinToString("\n"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { onDelete(it.id) }) { Icon(Icons.Filled.Delete, contentDescription = "Remove this game") }
        }
    }

@Composable
private fun <T> Choices(options: List<Pair<T, String>>, chosen: T, onPick: (T) -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) -> FilterChip(value == chosen, onClick = { onPick(value) }, label = { Text(label, maxLines = 1) }) }
    }
