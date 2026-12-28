package com.mtgscanner.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.mtgscanner.app.FriendTotals
import com.mtgscanner.app.data.Together
import com.mtgscanner.app.data.FIRST_COLOURS
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.mtgscanner.app.AccountManager
import com.mtgscanner.app.Friend
import com.mtgscanner.app.FriendsManager
import com.mtgscanner.app.FriendsState
import com.mtgscanner.app.OpenTable
import com.mtgscanner.app.data.db.DeckSummary
import com.mtgscanner.app.sync.Share
import kotlinx.coroutines.delay

private const val REFRESH_MS = 15_000L
private const val GROUPS_MS = 30_000L
/** Fewer friends than this are found at a glance. */
private const val SEARCH_FROM = 6

/** Does something now and then, for as long as the screen is in view. */
@Composable
internal fun WhileShown(key: Any?, every: Long, action: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, key) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { action(); delay(every) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsScreen(
    account: AccountManager, decks: List<DeckSummary>, onAccount: () -> Unit, onOpenFriend: (String) -> Unit,
    /** Opens the life counter. */
    onGame: () -> Unit,
    onOpenGroup: (String) -> Unit = {}, onJoinGroup: () -> Unit = {},
) {
    val login by account.state.collectAsStateWithLifecycle()
    val friends = account.friends
    val state by friends.state.collectAsStateWithLifecycle()
    WhileShown(login.email, REFRESH_MS, friends::refresh)
    WhileShown(login.email to "groups", GROUPS_MS) { friends.groups.refresh() }
    Scaffold(topBar = { TopAppBar(title = { Text("Friends") }, navigationIcon = { MenuButton() }) }) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize()) {
            when {
                login.email == null -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Log in to add friends, see each other's cards and decks, and join each other's games.")
                    Button(onClick = onAccount, modifier = Modifier.fillMaxWidth()) { Text("Log in or create an account") }
                }
                state.profile == null -> Text(
                    state.error ?: "Looking up your friends…", Modifier.padding(16.dp),
                    color = if (state.error != null) MaterialTheme.colorScheme.error else Color.Unspecified,
                )
                else -> FriendsContent(state, decks, friends, onOpenFriend, onGame, onOpenGroup, onJoinGroup)
            }
        }
    }
}

@Composable
private fun Messages(state: FriendsState) {
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
}

private fun sharedWith(friend: Friend) = when {
    friend.shares.isEmpty() -> "You share nothing yet"
    friend.shares.size == Share.entries.size -> "You share your collection and decks"
    else -> "You share your ${friend.shares.single().path}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FriendsContent(
    state: FriendsState, decks: List<DeckSummary>, friends: FriendsManager, onOpenFriend: (String) -> Unit, onGame: () -> Unit,
    onOpenGroup: (String) -> Unit, onJoinGroup: () -> Unit,
) {
    val joined = afterwards(onOpenGroup)
    val groups by friends.groups.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val profile = state.profile!!
    var joining by remember { mutableStateOf<OpenTable?>(null) }
    var removing by remember { mutableStateOf<Friend?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    val shownCode = profile.code.chunked(4).joinToString("-")

    val (accepted, waiting) = state.friends.partition { it.accepted }
    val together by remember(friends) { friends.together }.collectAsStateWithLifecycle(emptyMap())
    val playing by friends.game.state.collectAsStateWithLifecycle()
    var search by rememberSaveable { mutableStateOf("") }
    val found = accepted.filter { it.name.contains(search.trim(), ignoreCase = true) }

    LazyColumn(Modifier.fillMaxSize().readable(), contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // What needs an answer comes first. It's always there, as a list stays where it is when something is put on top.
        item(key = "answers") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.tables.forEach { table ->
                    if (!table.joined) TableCard(table, enabled = !state.working, onDecline = { friends.decline(table) }) { joining = table }
                    else Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("You're in ${table.hostName}'s game" + table.myDeck?.let { ", with $it" }.orEmpty(), style = MaterialTheme.typography.titleMedium)
                            Button(onClick = onGame) { Text("Go to the game") }
                        }
                    }
                }
                groups.invites.forEach { invite ->
                    val from = state.friends.find { it.uid == invite.from }?.name ?: "A friend"
                    Section("$from asks you to join ${invite.name}") {
                        Text("A playgroup, where games you play together are counted for everyone.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { friends.groups.accept(invite, joined) }, enabled = !groups.working) { Text("Join group") }
                            TextButton(onClick = { friends.groups.decline(invite) }, enabled = !groups.working) { Text("No thanks") }
                        }
                    }
                }
                state.requests.forEach { friend ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${friend.name} wants to be friends", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { friends.accept(friend.uid) }, enabled = !state.working) { Text("Accept") }
                            TextButton(onClick = { friends.remove(friend.uid) }, enabled = !state.working) { Text("Decline") }
                        }
                    }
                }
            }
        }
        item(key = "code") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 16.dp)) {
                    Text("Add a friend", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            code, { code = it.uppercase().take(12) }, singleLine = true, label = { Text("Their friend code") }, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                        )
                        Button(onClick = { friends.add(code); code = "" }, enabled = code.isNotBlank() && !state.working) { Text("Add") }
                    }
                    Messages(state)
                    Text("Your friend code", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SelectionContainer(Modifier.weight(1f)) { Text(shownCode, style = MaterialTheme.typography.headlineMedium) }
                        IconButton(onClick = { shareText(context, "ScryWolf friend code", "Add me on ScryWolf. My friend code is $shownCode") }) {
                            Icon(Icons.Filled.Share, contentDescription = "Share your code")
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Friends see you as ${profile.name}", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        IconButton(onClick = { renaming = true }) { Icon(Icons.Filled.Edit, contentDescription = "Change your name") }
                    }
                }
            }
        }
        // Nothing to see until they've been looked up, or when the database doesn't have them yet.
        if (groups.groups != null) item(key = "groups") { GroupsSection(groups, friends.groups, onOpenGroup, onJoinGroup) }
        items(waiting.filter { !it.askedMe }, key = { it.uid }) { friend ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${friend.name} hasn't answered yet", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { friends.remove(friend.uid) }, enabled = !state.working) { Text("Take back") }
            }
        }
        item(key = "heading") {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (accepted.isEmpty()) "Your friends" else "Your friends (${accepted.size})", style = MaterialTheme.typography.titleLarge)
                if (accepted.isEmpty()) Text(
                    "No friends yet. Give someone your friend code, or enter theirs above.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (accepted.size >= SEARCH_FROM || search.isNotEmpty()) OutlinedTextField(
                    search, { search = it }, singleLine = true, placeholder = { Text("Search your friends") }, modifier = Modifier.fillMaxWidth(),
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = if (search.isEmpty()) null else ({
                        IconButton(onClick = { search = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") }
                    }),
                )
                if (accepted.isNotEmpty() && found.isEmpty()) Text("No friend is called “${search.trim()}”.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(found, key = { it.uid }) { friend ->
            val totals by produceState<FriendTotals?>(null, friend.uid) { value = friends.totalsOf(friend.uid) }
            FriendCard(
                friend, together[friend.uid], totals, onOpen = { onOpenFriend(friend.uid) },
                // Someone in a friend's game has none of their own to ask others to.
                onInvite = if (playing?.mine == false) null else ({ friends.invite(friend.uid); onGame() }), onRemove = { removing = friend },
            )
        }
    }

    joining?.let { table ->
        ModalBottomSheet(onDismissRequest = { joining = null }) {
            JoinContent(table, decks) { deckId -> joining = null; friends.join(table, deckId); onGame() }
        }
    }
    removing?.let { friend ->
        ConfirmDialog(
            title = "Remove ${friend.name}?", body = "You'll no longer see each other's cards and decks, or be able to join each other's games.",
            confirmLabel = "Remove", onConfirm = { removing = null; friends.remove(friend.uid) }, onDismiss = { removing = null },
        )
    }
    if (renaming) NameDialog(
        title = "Your name", initial = profile.name, confirmLabel = "Save", fieldLabel = "Name",
        onConfirm = { renaming = false; friends.setName(it) }, onDismiss = { renaming = false },
    )
}

@Composable
private fun FriendCard(
    friend: Friend, together: Together?, totals: FriendTotals?, onOpen: () -> Unit, onInvite: (() -> Unit)?, onRemove: () -> Unit,
) = Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(friend.name, friendColour(friend.uid), 40.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(friend.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sharedWith(friend) + if (together?.games == 0) " · No games yet" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FriendMenu(friend.name, onInvite, onRemove)
        }
        val stats = listOfNotNull(
            together?.takeIf { it.games > 0 }?.let { "Games together" to "${it.games}" },
            together?.record?.takeIf { it.games > 0 }?.let { "Your record" to it.short },
            totals?.record?.let { "Their record" to it.short },
            totals?.decks?.let { "Their decks" to "$it" },
            totals?.cards?.let { "Their cards" to "%,d".format(it) },
        )
        if (stats.isNotEmpty()) Row(Modifier.padding(top = 12.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            stats.forEach { (label, value) ->
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(
                        label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Always the same for the same friend. */
internal fun friendColour(uid: String) = Math.floorMod(uid.hashCode(), FIRST_COLOURS)

@Composable
private fun FriendMenu(name: String, onInvite: (() -> Unit)?, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Filled.MoreVert, contentDescription = "Options for $name")
        DropdownMenu(open, onDismissRequest = { open = false }) {
            if (onInvite != null) DropdownMenuItem(text = { Text("Invite to a game") }, onClick = { open = false; onInvite() })
            DropdownMenuItem(text = { Text("Remove friend") }, onClick = { open = false; onRemove() })
        }
    }
}

@Composable
internal fun JoinContent(table: OpenTable, decks: List<DeckSummary>, onPick: (Long?) -> Unit) {
    LazyColumn(Modifier.navigationBarsPadding()) {
        item {
            Text("Which deck are you playing?", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
            Text(
                "The result goes on its record when the game ends.", Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(decks, key = { it.id }) { deck ->
            Column(Modifier.fillMaxWidth().clickable { onPick(deck.id) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(deck.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    cardCount(deck.cardCount) + if (deck.record.games > 0) " · ${deck.record.short}" else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Text("Join without a deck", Modifier.fillMaxWidth().clickable { onPick(null) }.padding(16.dp), color = MaterialTheme.colorScheme.primary)
        }
    }
}
