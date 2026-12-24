package com.mtgscanner.app.ui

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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.semantics.Role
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
import com.mtgscanner.app.MAX_FRIEND_NAME
import com.mtgscanner.app.OpenTable
import com.mtgscanner.app.data.db.DeckSummary
import com.mtgscanner.app.sync.Share
import kotlinx.coroutines.delay

private const val REFRESH_MS = 15_000L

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
    account: AccountManager, decks: List<DeckSummary>, onBack: () -> Unit, onAccount: () -> Unit, onOpenFriend: (String) -> Unit,
) {
    val login by account.state.collectAsStateWithLifecycle()
    val friends = account.friends
    val state by friends.state.collectAsStateWithLifecycle()
    WhileShown(login.email, REFRESH_MS, friends::refresh)
    Scaffold(topBar = { TopAppBar(title = { Text("Friends") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(
            Modifier.padding(padding).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when {
                login.email == null -> {
                    Text("Log in to add friends, see each other's cards and decks, and join each other's games.")
                    Button(onClick = onAccount, modifier = Modifier.fillMaxWidth()) { Text("Log in or create an account") }
                }
                !state.loaded -> state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) } ?: Text("Looking up your friends…")
                state.profile == null -> NewProfile(state, friends::saveProfile)
                else -> FriendsContent(state, decks, friends, onOpenFriend)
            }
        }
    }
}

@Composable
private fun Messages(state: FriendsState) {
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun NewProfile(state: FriendsState, onSave: (String, Set<Share>) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var cards by rememberSaveable { mutableStateOf(true) }
    var decks by rememberSaveable { mutableStateOf(true) }
    Text("Choose the name your friends will see. They never see your email address.")
    OutlinedTextField(
        name, { name = it.take(MAX_FRIEND_NAME) }, singleLine = true, label = { Text("Your name") }, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words),
    )
    SharingSwitch("Friends can see my collection", cards) { cards = it }
    SharingSwitch("Friends can see my decks", decks) { decks = it }
    Text("Only friends you've accepted can see them, and you can change this at any time.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Messages(state)
    Button(
        onClick = { onSave(name, setOfNotNull(Share.COLLECTION.takeIf { cards }, Share.DECKS.takeIf { decks })) },
        enabled = name.isNotBlank() && !state.working, modifier = Modifier.fillMaxWidth(),
    ) { Text("Continue") }
}

@Composable
private fun SharingSwitch(label: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically,
) {
    Text(label, Modifier.weight(1f))
    Switch(on, onCheckedChange = null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FriendsContent(state: FriendsState, decks: List<DeckSummary>, friends: FriendsManager, onOpenFriend: (String) -> Unit) {
    val context = LocalContext.current
    val profile = state.profile!!
    var joining by remember { mutableStateOf<OpenTable?>(null) }
    var removing by remember { mutableStateOf<Friend?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    val shownCode = profile.code.chunked(4).joinToString("-")

    state.tables.forEach { table ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${table.hostName} is setting up a game", style = MaterialTheme.typography.titleMedium)
                if (table.joined) {
                    Text(
                        table.myDeck?.let { "You're in, with $it. When the game ends, the result is added to its record by itself." }
                            ?: "You're in, without a deck. Choose one to keep a record of the result.",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { joining = table }, enabled = !state.working) { Text("Change deck") }
                        TextButton(onClick = { friends.leave(table) }, enabled = !state.working) { Text("Leave") }
                    }
                } else Button(onClick = { joining = table }, enabled = !state.working) { Text("Join with a deck") }
            }
        }
    }
    val (accepted, waiting) = state.friends.partition { it.accepted }
    state.requests.forEach { friend ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${friend.name} wants to be friends", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { friends.accept(friend.uid) }, enabled = !state.working) { Text("Accept") }
                TextButton(onClick = { friends.remove(friend.uid) }, enabled = !state.working) { Text("Decline") }
            }
        }
    }
    if (accepted.isEmpty()) Text("No friends yet. Give someone your code, or enter theirs below.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    accepted.forEach { friend ->
        Row(Modifier.fillMaxWidth().clickable { onOpenFriend(friend.uid) }, verticalAlignment = Alignment.CenterVertically) {
            Avatar(friend.name, friendColour(friend.uid), 40.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(friend.name, style = MaterialTheme.typography.titleMedium)
                Text("See collection and decks", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FriendMenu(friend.name) { removing = friend }
        }
    }
    waiting.filter { !it.askedMe }.forEach { friend ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${friend.name} hasn't answered yet", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { friends.remove(friend.uid) }, enabled = !state.working) { Text("Take back") }
        }
    }

    Text("Add a friend", style = MaterialTheme.typography.titleMedium)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            code, { code = it.uppercase().take(12) }, singleLine = true, label = { Text("Their code") }, modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
        Button(onClick = { friends.add(code); code = "" }, enabled = code.isNotBlank() && !state.working) { Text("Add") }
    }
    Messages(state)
    Text("Your code", style = MaterialTheme.typography.titleMedium)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(shownCode, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        IconButton(onClick = { shareText(context, "ScryWolf friend code", "Add me on ScryWolf. My friend code is $shownCode") }) {
            Icon(Icons.Filled.Share, contentDescription = "Share your code")
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Friends see you as ${profile.name}", Modifier.weight(1f))
        IconButton(onClick = { renaming = true }) { Icon(Icons.Filled.Edit, contentDescription = "Change your name") }
    }
    SharingSwitch("Friends can see my collection", Share.COLLECTION in profile.shares) { if (!state.working) friends.setSharing(Share.COLLECTION, it) }
    SharingSwitch("Friends can see my decks", Share.DECKS in profile.shares) { if (!state.working) friends.setSharing(Share.DECKS, it) }

    joining?.let { table ->
        ModalBottomSheet(onDismissRequest = { joining = null }) {
            JoinContent(table, decks) { deckId -> joining = null; friends.join(table, deckId) }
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
        onConfirm = { renaming = false; friends.saveProfile(it, profile.shares) }, onDismiss = { renaming = false },
    )
}

/** Always the same for the same friend. */
internal fun friendColour(uid: String) = Math.floorMod(uid.hashCode(), SeatColors.size)

@Composable
private fun FriendMenu(name: String, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Filled.MoreVert, contentDescription = "Options for $name")
        DropdownMenu(open, onDismissRequest = { open = false }) {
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
                "${table.hostName} counts the game on their phone.", Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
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
