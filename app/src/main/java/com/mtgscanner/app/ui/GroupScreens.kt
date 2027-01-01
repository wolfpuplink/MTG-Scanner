package com.mtgscanner.app.ui

import androidx.compose.material3.Card
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.AccountManager
import com.mtgscanner.app.Friend
import com.mtgscanner.app.GroupContent
import com.mtgscanner.app.Playgroup
import com.mtgscanner.app.Playgroups
import com.mtgscanner.app.PlaygroupsState
import com.mtgscanner.app.data.GameRecord
import com.mtgscanner.app.data.GroupGame
import com.mtgscanner.app.data.GroupPlayer
import com.mtgscanner.app.data.Period
import com.mtgscanner.app.data.RANKED_FROM
import com.mtgscanner.app.data.groupStats
import java.text.DateFormat
import java.util.Date

private const val GROUP_MS = 20_000L
private const val QR_PREFIX = "SCRYWOLF-GROUP:"
/** More decks or games than this are only shown when asked for. */
private const val FEW = 5

internal fun gameCount(n: Int) = if (n == 1) "1 game" else "$n games"
private fun shown(code: String) = code.chunked(4).joinToString("-")

@Composable
private fun Faint(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** For what's done after something online, which ends on another thread. Nothing happens if the user has gone elsewhere. */
@Composable
internal fun <T> afterwards(action: (T) -> Unit): (T) -> Unit {
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(action)
    return remember(scope) { { scope.launch { now(it) } } }
}

// ---------------- On the Friends page ----------------

/** The Playgroups part of the Friends page. [names] are the user's friends by id. */
@Composable
internal fun GroupsContent(state: PlaygroupsState, groups: Playgroups, names: Map<String, String>, onOpen: (String) -> Unit, onJoin: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    val opened = afterwards(onOpen)
    val list = state.groups.orEmpty()
    LazyColumn(Modifier.fillMaxSize().readable(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(state.invites, key = { it.path }) { invite ->
            Section("${names[invite.from] ?: "A friend"} asks you to join ${invite.name}") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { groups.accept(invite, opened) }, enabled = !state.working) { Text("Join group") }
                    TextButton(onClick = { groups.decline(invite) }, enabled = !state.working) { Text("No thanks") }
                }
            }
        }
        if (list.isEmpty()) item(key = "about") {
            Section("Play together often?") {
                Faint("Make a playgroup. Finish a game for it on the life counter, and everyone in the group sees the leaderboard, the best decks and who beats whom.")
            }
        }
        items(list, key = { it.id }) { group ->
            Card(onClick = { onOpen(group.id) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Icon(Icons.Filled.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(group.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Faint(if (group.users.size == 1) "Only you so far" else "${group.users.size} members")
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item(key = "new") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { creating = true }, Modifier.weight(1f), enabled = !state.working) { Text("New group") }
                    OutlinedButton(onClick = onJoin, Modifier.weight(1f), enabled = !state.working) { Text("Join a group") }
                }
            }
        }
    }
    if (creating) NameDialog(
        title = "New playgroup", initial = "", confirmLabel = "Create", fieldLabel = "Name, such as Friday Commander",
        onConfirm = { creating = false; groups.create(it, opened) }, onDismiss = { creating = false },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinGroupScreen(groups: Playgroups, hasCamera: Boolean, onBack: () -> Unit, onJoined: (String) -> Unit) {
    val state by groups.state.collectAsStateWithLifecycle()
    var code by rememberSaveable { mutableStateOf("") }
    var scanning by rememberSaveable { mutableStateOf(false) }
    val joined = afterwards(onJoined)
    Scaffold(topBar = { TopAppBar(title = { Text("Join a playgroup") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(
            Modifier.padding(padding).consumeWindowInsets(padding).imePadding().readable().verticalScroll(rememberScrollState()).padding(16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Faint("Ask someone in the group for its code. They'll find it on the group's Members page.")
            OutlinedTextField(
                code, { code = it.uppercase().take(12) }, singleLine = true, label = { Text("Group code") }, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            )
            Button(
                onClick = { groups.join(code, joined) }, enabled = code.isNotBlank() && !state.working, modifier = Modifier.fillMaxWidth(),
            ) { Text("Join") }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (scanning) {
                QrCamera(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium)) { text ->
                    if (scanning && text.startsWith(QR_PREFIX)) {
                        scanning = false
                        code = shown(text.removePrefix(QR_PREFIX).take(8))
                        groups.join(code, joined)
                    }
                }
                Faint("Point it at the QR code on their phone.")
                TextButton(onClick = { scanning = false }) { Text("Stop scanning") }
            } else if (hasCamera) OutlinedButton(onClick = { scanning = true }, modifier = Modifier.fillMaxWidth()) { Text("Scan their QR code") }
        }
    }
}

// ---------------- A group's own page ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupScreen(id: String, account: AccountManager, onBack: () -> Unit) {
    val groups = account.friends.groups
    val state by groups.state.collectAsStateWithLifecycle()
    val social by account.friends.state.collectAsStateWithLifecycle()
    WhileShown(id, GROUP_MS) { groups.refresh(id) }
    val group = state.groups?.find { it.id == id }
    val me = account.uid.orEmpty()
    val back = afterwards<Unit> { onBack() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var renaming by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(group?.name ?: "Playgroup", maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { BackButton(onBack) },
            actions = {
                if (group != null) MoreMenu(
                    listOf(
                        ("Rename group" to { renaming = true }).takeIf { group.owner == me },
                        ("Leave group" to { leaving = true }).takeIf { group.users.size > 1 },
                        ("Delete group" to { deleting = true }).takeIf { group.owner == me },
                    ),
                )
            },
        )
    }) { padding ->
        Column(Modifier.padding(padding)) {
            val content = state.contents[id]
            when {
                group == null && state.groups != null -> EmptyState("You're not in this playgroup", "It may have been deleted, or you were taken out of it.")
                group == null || content == null -> state.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) } ?: Loading()
                else -> {
                    Tabs(listOf("Stats", "Games", "Members"), tab) { tab = it }
                    state.error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
                    state.waiting[id]?.let { Faint("${gameCount(it)} from this phone will be added once there's a connection.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    SwipePages(tab, 3, onPick = { tab = it }) { page -> when (page) {
                        0 -> GroupStatsContent(content, me)
                        1 -> GroupGames(content, me, owner = group.owner == me, enabled = !state.working) { groups.removeGame(id, it.id) }
                        else -> GroupMembers(
                            group, content, me, social.friends.filter { it.accepted && it.uid !in group.users }, state.asked, enabled = !state.working,
                            onAsk = { groups.ask(group, it) }, onRemove = { groups.remove(id, it) },
                        )
                    } }
                }
            }
        }
    }
    if (group == null) return
    if (renaming) NameDialog(
        title = "Rename group", initial = group.name, confirmLabel = "Save", fieldLabel = "Name",
        onConfirm = { renaming = false; groups.rename(id, it) }, onDismiss = { renaming = false },
    )
    if (leaving) ConfirmDialog(
        title = "Leave ${group.name}?", body = "You'll no longer see its stats. The games you played stay with the group.",
        confirmLabel = "Leave", onConfirm = { leaving = false; groups.leave(id) { back(Unit) } }, onDismiss = { leaving = false },
    )
    if (deleting) ConfirmDialog(
        title = "Delete ${group.name}?", body = "Its games and stats go for everyone in it. This can't be undone. Your own records stay.",
        confirmLabel = "Delete", onConfirm = { deleting = false; groups.delete(id) { back(Unit) } }, onDismiss = { deleting = false },
    )
}

@Composable
private fun PeriodChips(period: Period, onPick: (Period) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
    Period.entries.forEach { FilterChip(it == period, onClick = { onPick(it) }, label = { Text(it.label) }) }
}

@Composable
internal fun GroupStatsContent(content: GroupContent, me: String) {
    var period by rememberSaveable { mutableStateOf(Period.ALL) }
    var about by rememberSaveable { mutableStateOf<String?>(null) }
    var allDecks by rememberSaveable { mutableStateOf(false) }
    val stats = remember(content, period) { period.start().let { from -> groupStats(content.games.filter { it.at >= from }, content.members) } }
    LazyColumn(Modifier.fillMaxSize().readable(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (content.games.isEmpty()) {
            item {
                Section("No games yet") {
                    Faint("When a game on the life counter ends, choose this group under “Count it for a playgroup”. Everyone in the group sees the result.")
                }
            }
            return@LazyColumn
        }
        item { PeriodChips(period) { period = it } }
        if (stats.games == 0) {
            item { Faint("No games ${period.label.lowercase()}.") }
            return@LazyColumn
        }
        item(key = "leaders") {
            Section("Leaderboard") {
                Faint("${gameCount(stats.games)} · win rate, with places from $RANKED_FROM games on")
                val ranked = stats.players.filter { it.ranked }
                if (ranked.size >= 2) Podium(ranked.take(3), me)
                stats.players.forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider()
                    PlayerRow(p, place = ranked.indexOf(p) + 1, isMe = p.person == me) { about = p.person }
                }
            }
        }
        item(key = "rivals") {
            val player = stats.players.find { it.person == about } ?: stats.players.find { it.person == me } ?: stats.players.first()
            Section("Who beats whom") {
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    stats.players.sortedBy { it.name.lowercase() }.forEach { FilterChip(it == player, onClick = { about = it.person }, label = { Text(it.name) }) }
                }
                if (player.rivals.isEmpty()) Faint("${player.name} hasn't played against anyone.")
                player.rivals.forEach { rival ->
                    val meets = "${player.name} won ${rival.won} and ${rival.name} won ${rival.lost} of ${gameCount(rival.games)} together"
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { contentDescription = meets }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${rival.won}", Modifier.width(36.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "vs ${rival.name}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            )
                            Text("${rival.lost}", Modifier.width(36.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                        }
                        Versus(rival.won, rival.lost, rival.games)
                        val others = rival.games - rival.won - rival.lost
                        Text(
                            gameCount(rival.games) + if (others > 0) ", $others won by neither" else "", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (stats.decks.isNotEmpty()) item(key = "decks") {
            Section("Best decks") {
                (if (allDecks) stats.decks else stats.decks.take(FEW)).forEach { deck ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        WinRing(deck.record, 44)
                        Column(Modifier.weight(1f)) {
                            Text(deck.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text("${deck.ownerName} · ${gameCount(deck.record.games)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(deck.record.short, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (stats.decks.size > FEW) TextButton(onClick = { allDecks = !allDecks }) { Text(if (allDecks) "Show fewer" else "Show all ${stats.decks.size}") }
            }
        }
    }
}

/** How much of the time either of two won. The gap between is everyone else's. */
@Composable
internal fun Versus(won: Int, lost: Int, games: Int) {
    val ours = MaterialTheme.colorScheme.primary
    val theirs = MaterialTheme.colorScheme.tertiary
    val rest = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Canvas(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(8.dp)) {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(rest, cornerRadius = round)
        val left = size.width * won / games
        val right = size.width * lost / games
        if (won > 0) drawRoundRect(ours, size = Size(left - if (lost > 0) 1.dp.toPx() else 0f, size.height), cornerRadius = round)
        if (lost > 0) drawRoundRect(theirs, Offset(size.width - right + 1.dp.toPx(), 0f), Size(right - 1.dp.toPx(), size.height), round)
    }
}

@Composable
internal fun WinRing(record: GameRecord, size: Int) = Ring(record.winRate / 100f, MaterialTheme.colorScheme.primary, 4.dp, Modifier.size(size.dp)) {
    Text("${record.winRate}%", style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun Podium(best: List<GroupPlayer>, me: String) = Row(
    Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.Bottom,
) {
    // The winner stands in the middle.
    listOfNotNull(best.getOrNull(1), best[0], best.getOrNull(2)).forEach { p ->
        val place = best.indexOf(p) + 1
        val size = if (place == 1) 112.dp else 84.dp
        Column(
            Modifier.weight(1f, fill = false).widthIn(max = 130.dp)
                .semantics(mergeDescendants = true) { contentDescription = "Place $place: ${p.name}, ${p.record.winRate}% wins" },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Ring(p.record.winRate / 100f, MaterialTheme.colorScheme.primary, if (place == 1) 9.dp else 7.dp, Modifier.size(size)) {
                Avatar(p.name, friendColour(p.person), if (place == 1) 72.dp else 52.dp)
            }
            Text(
                "$place. ${p.name}", Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = if (place == 1) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                color = if (p.person == me) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text("${p.record.winRate}%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlayerRow(p: GroupPlayer, place: Int, isMe: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClickLabel = "Who beats whom", onClick = onClick).padding(vertical = 8.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Text(if (place > 0) "$place" else "–", Modifier.width(20.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Avatar(p.name, friendColour(p.person), 36.dp)
    Column(Modifier.weight(1f)) {
        Text(p.name + if (isMe) " (you)" else "", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
        Text(
            gameCount(p.record.games) + p.decks.maxByOrNull { it.record.games }?.let { " · mostly ${it.name}" }.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Column(horizontalAlignment = Alignment.End) {
        Text("${p.record.winRate}%", style = MaterialTheme.typography.titleMedium)
        Text(p.record.short, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GroupGames(content: GroupContent, me: String, owner: Boolean, enabled: Boolean, onRemove: (GroupGame) -> Unit) {
    var removing by remember { mutableStateOf<GroupGame?>(null) }
    val format = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    if (content.games.isEmpty()) return EmptyState("No games yet", "Games you finish for this group are listed here.")
    LazyColumn(Modifier.fillMaxSize().readable(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(content.games, key = { it.id }) { game ->
            Section {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Members go by their name of today.
                    fun name(person: String, then: String) = content.members[person] ?: then
                    Column(Modifier.weight(1f)) {
                        Text(game.winner?.let { "${name(it.person, it.name)} won" } ?: "Draw", style = MaterialTheme.typography.titleMedium)
                        Faint(format.format(Date(game.at)))
                        game.seats.sortedBy { it != game.winner }.forEach { s ->
                            Text(name(s.person, s.name) + s.deckName?.let { " · $it" }.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (owner || game.by == me) IconButton(onClick = { removing = game }, enabled = enabled) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove this game")
                    }
                }
            }
        }
    }
    removing?.let { game ->
        ConfirmDialog(
            title = "Remove this game?", body = "It no longer counts for the group. Everyone's own records stay as they are.",
            confirmLabel = "Remove", onConfirm = { removing = null; onRemove(game) }, onDismiss = { removing = null },
        )
    }
}

@Composable
private fun GroupMembers(
    group: Playgroup, content: GroupContent, me: String, friends: List<Friend>, asked: Set<Pair<String, String>>, enabled: Boolean,
    onAsk: (String) -> Unit, onRemove: (String) -> Unit,
) {
    val context = LocalContext.current
    var qr by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }
    fun name(uid: String) = content.members[uid] ?: "Someone new"
    Column(Modifier.fillMaxSize().readable().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Section("Invite people") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SelectionContainer { Text(shown(group.code), style = MaterialTheme.typography.headlineMedium) }
                    Faint("Anyone with this code can join.")
                }
                IconButton(onClick = {
                    shareText(context, "ScryWolf playgroup", "Join my playgroup “${group.name}” on ScryWolf: open Friends, tap Join a group and enter ${shown(group.code)}")
                }) { Icon(Icons.Filled.Share, contentDescription = "Share the group's code", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (qr) Box(Modifier.fillMaxWidth(), Alignment.Center) { QrCode(QR_PREFIX + group.code, "QR code to join ${group.name}", Modifier.widthIn(max = 260.dp)) }
            TextButton(onClick = { qr = !qr }) { Text(if (qr) "Hide QR code" else "Show QR code") }
            if (friends.isNotEmpty()) {
                HorizontalDivider()
                Text("Ask a friend", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
                friends.forEach { friend ->
                    val done = (group.id to friend.uid) in asked
                    PersonRow(friend.name, friend.uid) { TextButton(onClick = { onAsk(friend.uid) }, enabled = enabled && !done) { Text(if (done) "Asked" else "Ask") } }
                }
            }
        }
        Section("Members (${group.users.size})") {
            group.users.forEach { uid ->
                PersonRow(name(uid) + if (uid == me) " (you)" else "", uid) {
                    if (uid == group.owner) Faint("Owner", Modifier.padding(horizontal = 12.dp))
                    else if (group.owner == me) TextButton(onClick = { removing = uid }, enabled = enabled) { Text("Remove") }
                }
            }
        }
        val guests = remember(content) { groupStats(content.games, content.members).players.filter { it.person !in content.members } }
        if (guests.isNotEmpty()) Section("Also played") {
            Faint("Without being in the group. Anyone who joins under the same name gets the games they played as a guest.")
            guests.forEach { PersonRow(it.name, it.person) { Faint(gameCount(it.record.games), Modifier.padding(horizontal = 12.dp)) } }
        }
    }
    removing?.let { uid ->
        ConfirmDialog(
            title = "Remove ${name(uid)}?", body = "They'll no longer see the group. Their games stay, and the group gets a new code so they can't come back with the old one.",
            confirmLabel = "Remove", onConfirm = { removing = null; onRemove(uid) }, onDismiss = { removing = null },
        )
    }
}

@Composable
private fun PersonRow(name: String, person: String, trailing: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Avatar(name, friendColour(person), 36.dp)
    Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    trailing()
}
