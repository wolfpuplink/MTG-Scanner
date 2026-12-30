package com.mtgscanner.app.ui

import com.mtgscanner.app.CountFor
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Castle
import com.mtgscanner.app.data.turnOrder
import com.mtgscanner.app.data.startTurns
import com.mtgscanner.app.data.setNight
import com.mtgscanner.app.data.setMonarch
import com.mtgscanner.app.data.setInitiative
import com.mtgscanner.app.data.passTurn
import com.mtgscanner.app.data.clock
import com.mtgscanner.app.data.LogEntry
import com.mtgscanner.app.data.GameCards
import com.mtgscanner.app.data.Turn
import androidx.compose.material3.Surface
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxScope
import com.mtgscanner.app.data.ordinal
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.lerp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.Canvas
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import com.mtgscanner.app.data.seatColours
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.foundation.border
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.AccountManager
import com.mtgscanner.app.GameViewModel
import com.mtgscanner.app.OpenTable
import com.mtgscanner.app.Shared
import com.mtgscanner.app.data.db.DeckSummary
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.commanderTax
import kotlinx.coroutines.delay

private const val GUESTS_MS = 4_000L
private const val TABLES_MS = 10_000L
private const val SHARED_MS = 3_000L
private const val IDLE_MS = 3_600_000L
/** Long enough to take back a wrong tap. */
private const val END_MS = 3_000L

/** One per seat. */
internal val SeatColors = FoilColors + listOf(
    Color(0xFFDDEB8A), Color(0xFFFF8F85), Color(0xFFFFE14D), Color(0xFF4FC4DC), Color(0xFFF1F4F4), Color(0xFFAAB8C0), Color(0xFFCB9C6E),
)

/** [deckId] is a deck to play with, when opened from its page. [onPlaying] tells when a game fills the screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameScreen(
    vm: GameViewModel, library: LibraryViewModel, account: AccountManager, deckId: Long?, onFriends: () -> Unit, onBack: () -> Unit,
    onPlaying: (Boolean) -> Unit = {},
    onPlayers: (() -> Unit)? = null,
    onHistory: (() -> Unit)? = null,
) {
    val players by library.players.collectAsStateWithLifecycle()
    val game by vm.game.collectAsStateWithLifecycle()
    val decks by library.decks.collectAsStateWithLifecycle()
    // The game being set up again, by its start. A new one, started here or elsewhere, goes straight to the board.
    var setupOf by rememberSaveable { mutableStateOf(game?.startedAt?.takeIf { deckId != null }) }
    var ending by remember { mutableStateOf(false) }
    // The game whose players still have to say where they sit, by its start.
    var placing by rememberSaveable { mutableStateOf<Long?>(null) }

    val shared by account.game.state.collectAsStateWithLifecycle()
    // Unless there's a game going on, the tab is for setting one up. With friends it may be about to start.
    remember {
        val idle = shared?.let { it.mine && System.currentTimeMillis() - it.at > IDLE_MS } ?: true
        if (idle) game?.takeIf { !it.started }?.let { setupOf = it.startedAt }
    }
    val theirs = shared?.takeIf { !it.mine }
    // Often enough that everyone sees the same, without using up the free database.
    if (shared != null) WhileShown(shared?.table, SHARED_MS, account.game::refresh)
    if (theirs != null && deckId == null) {
        JoinedGame(theirs, vm, account, decks.orEmpty(), onBack, onPlaying)
        return
    }

    val current = game
    // Someone was invited from the list of friends, so that's what the user comes here for.
    val table = remember { account.friends.state }.collectAsStateWithLifecycle().value.hosting?.id
    LaunchedEffect(table) { if (table != null) setupOf = game?.startedAt }
    val me = account.uid
    val choosing by vm.choosing.collectAsStateWithLifecycle()
    val last = current?.last
    // Once the user has seen how the last one ended.
    val choose = current != null && (choosing == current.startedAt || last?.stopped == true) && (last == null || me == null || me in last.seen)
    if (current == null || current.startedAt == setupOf || choose) {
        fun toBoard() { setupOf = null; vm.carryOn() }
        // Going back from a change of players returns to the game, unless the deck's page asked for it.
        val toGame = current != null && deckId == null
        BackHandler(toGame) { toBoard() }
        val list = decks
        val people = players
        val friends = account.friends
        val social by friends.state.collectAsStateWithLifecycle()
        val hosting = social.hosting
        if (hosting != null) WhileShown(hosting.id, GUESTS_MS, friends::updateGuests)
        else if (account.available && deckId == null) WhileShown("tables", TABLES_MS, friends::refreshTables)
        when {
            list == null || people == null -> Loading()
            else -> GameSetup(
                current, list, people, deckId, library::hasTwoCommanders, library::createPlayer,
                onBack = if (toGame) ::toBoard else onBack.takeIf { deckId != null },
                onKeep = { seats -> vm.changeSeats(seats); toBoard() },
                onStart = { seats, life ->
                    vm.start(seats, life)
                    setupOf = null
                    // Of two, the user is at the bottom.
                    placing = vm.game.value?.startedAt?.takeIf { seats.size > 2 }
                },
                friends = if (!account.available) null else FriendsInSetup(
                    friends = social.friends.filter { it.accepted }, myName = social.profile?.name, hosting = hosting, error = social.error,
                    tables = if (deckId == null) social.tables else emptyList(), working = social.working, onJoin = friends::join,
                    onDecline = friends::decline, onInvite = friends::invite, onUninvite = friends::uninvite, onFriends = onFriends,
                ),
                saveColour = { p, colour -> library.updatePlayer(p.id, p.name, colour) },
                onPlayers = onPlayers, onHistory = onHistory,
            )
        }
        return
    }

    FullScreen(onPlaying)
    BackHandler(onBack = onBack)
    LaunchedEffect(current) { vm.seen(current) }
    val log by vm.log.collectAsStateWithLifecycle()
    GameBoard(
        current, vm::change, onBack = onBack, onPlayers = { setupOf = current.startedAt }, onEnd = { ending = true },
        offline = shared?.offline == true,
        // Friends choose on their own phones. Saved players keep theirs for the next game.
        onColour = { seat, colour ->
            vm.change { setColour(seat, colour) }
            players?.find { it.id == current.seats[seat].playerId }?.let { library.updatePlayer(it.id, it.name, colour) }
        },
        mayColour = { current.seats[it].friendId == null },
        log = log.entries, onUndo = { vm.undone(it); vm.change { it.takeBack(this) } }, cards = vm.cards,
        askPlaces = placing == current.startedAt, onPlaced = { placing = null },
    )
    val withFriends = vm.withFriends(current)
    // Nobody else can win any more, so all that's left is to say so.
    val left = current.lastStanding
    LaunchedEffect(current.startedAt, left) { if (left != null && withFriends) { delay(END_MS); ending = true } }
    if (me != null && !ending) GameOver(
        current, me, host = me, hostName = null,
        onOk = { vm.change { seenLast(me, System.currentTimeMillis()) } }, onBack = onBack, onSkip = { vm.change { dontWait() } },
    )
    if (ending) ModalBottomSheet(onDismissRequest = { ending = false }) {
        val groups = account.friends.groups
        val known by groups.state.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { groups.refresh() }
        EndGameContent(
            current,
            onSave = { winner, countFor, next -> vm.finish(winner, countFor, next.again, next.staying); ending = false },
            onReset = { next -> vm.reset(next.again, next.staying); ending = false },
            groups = known.groups.orEmpty(), likely = CountFor(groups.likelyGroup(current), groups.mySeat(current)),
        )
    }
}

@Composable
private fun FullScreen(onPlaying: (Boolean) -> Unit) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onPlaying(true)
        onDispose { view.keepScreenOn = false; onPlaying(false) }
    }
}

/** A friend's game: a wait for it to start, then the same life totals as on their phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JoinedGame(joined: Shared, vm: GameViewModel, account: AccountManager, decks: List<DeckSummary>, onBack: () -> Unit, onPlaying: (Boolean) -> Unit) {
    val game = joined.game
    val me = remember { account.uid }
    var leaving by remember { mutableStateOf(false) }
    if (game != null) {
        FullScreen(onPlaying)
        BackHandler(onBack = onBack)
        LaunchedEffect(game) { vm.seen(game) }
        val log by vm.log.collectAsStateWithLifecycle()
        val mine = game.seats.indexOfFirst { it.friendId == me }.takeIf { it >= 0 }
        GameBoard(
            game, account.game::change, onBack = onBack, onPlayers = null, onEnd = { leaving = true }, offline = joined.offline, mine = mine,
            onColour = { seat, colour -> account.friends.myColour = colour; account.game.change { setColour(seat, colour) } },
            mayColour = { it == mine },
            log = log.entries, onUndo = { vm.undone(it); account.game.change { it.takeBack(this) } }, cards = vm.cards,
        )
    } else {
        var choosing by remember { mutableStateOf(false) }
        val table = OpenTable(joined.host, joined.table, joined.hostName, joined = true, joined.deckName)
        val social by account.friends.state.collectAsStateWithLifecycle()
        Scaffold(topBar = { TopAppBar(title = { Text("Game settings") }, navigationIcon = { MenuButton() }) }) { padding ->
            Column(Modifier.padding(padding).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("You're in ${joined.hostName}'s game", style = MaterialTheme.typography.headlineSmall)
                Text(joined.deckName?.let { "You're playing $it." } ?: "You haven't chosen a deck.")
                Text("The life totals show up here when ${joined.hostName} starts the game.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Your colour", style = MaterialTheme.typography.titleMedium)
                var colour by remember { mutableStateOf(account.friends.myColour) }
                ColourPicker(colour) { colour = it; account.friends.chooseColour(joined.host, joined.table, it) }
                if (joined.offline) Text("No connection. Trying again…", color = MaterialTheme.colorScheme.error)
                social.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { choosing = true }, enabled = !social.working) { Text("Change deck") }
                    TextButton(onClick = { account.friends.leave(joined.host) }) { Text("Leave") }
                }
            }
        }
        if (choosing) ModalBottomSheet(onDismissRequest = { choosing = false }) {
            JoinContent(table, decks) { deck -> choosing = false; account.friends.join(table, deck) }
        }
    }
    if (game != null && me != null && !leaving) GameOver(
        game, me, joined.host, hostName = joined.hostName,
        onOk = { account.game.change { seenLast(me, System.currentTimeMillis()) } }, onBack = onBack, onLeave = { leaving = true },
    )
    // The host went on without them, which they get to see first.
    val over = game != null && game.seats.none { it.friendId == me } && game.last?.let { l -> me in l.seen || l.game.seats.none { it.friendId == me } } != false
    LaunchedEffect(over) { if (over) account.friends.leave(joined.host) }
    if (leaving) ConfirmDialog(
        title = "Leave ${joined.hostName}'s game?",
        body = "It carries on without your phone, and your result still goes on your deck's record. You won't be in the next one, and you can't come back to it by yourself.",
        confirmLabel = "Leave", onConfirm = { leaving = false; account.friends.leave(joined.host) }, onDismiss = { leaving = false },
    )
}

/**
 * Places in rows of two, facing the sides of the phone. An odd player out sits at the bottom, and so does the first of two.
 * On a [sideways] tablet there are two rows, facing its long sides, with everyone next to the same players.
 */
internal fun placeRows(players: Int, sideways: Boolean = false): List<List<Int>> =
    if (sideways || players == 2) (0 until players).partition { it % 2 == 1 }.toList() else (0 until players).chunked(2)

/** How far the panel at a place is turned so its player can read it. */
internal fun placeRotation(players: Int, place: Int, sideways: Boolean = false): Int = when {
    sideways || players == 2 -> if (place % 2 == 1) 180 else 0
    players % 2 == 1 && place == players - 1 -> 0
    place % 2 == 0 -> 90
    else -> 270
}

/** On a player's own phone they're at the bottom, with the others around them as they sit at the table. */
internal fun rowsFrom(mine: Int, clockwise: List<Int>, sideways: Boolean = false): List<List<Int>> {
    val at = clockwise.indexOf(mine)
    // From their left hand to their right.
    var others = clockwise.drop(at + 1) + clockwise.take(at)
    val rows = mutableListOf(listOf(mine))
    val across = if (sideways) 3 else 2
    while (others.size > across || !sideways && others.size == 2) {
        rows.add(0, listOf(others.first(), others.last()))
        others = others.drop(1).dropLast(1)
    }
    if (others.isNotEmpty()) rows.add(0, others)
    return rows
}

/** Lays content out as if the space were turned by [degrees], so turned text still fits. */
private fun Modifier.turned(degrees: Int) = layout { measurable, space ->
    val sideways = degrees % 180 != 0
    val width = if (sideways) space.maxHeight else space.maxWidth
    val height = if (sideways) space.maxWidth else space.maxHeight
    val content = measurable.measure(Constraints.fixed(width, height))
    layout(space.maxWidth, space.maxHeight) {
        content.placeWithLayer((space.maxWidth - width) / 2, (space.maxHeight - height) / 2) { rotationZ = degrees.toFloat() }
    }
}

@Composable
internal fun GameBoard(
    game: LifeGame,
    change: (LifeGame.() -> LifeGame) -> Unit,
    onBack: () -> Unit,
    /** Null in a friend's game, which only they can set up and end. */
    onPlayers: (() -> Unit)?,
    onEnd: () -> Unit,
    offline: Boolean = false,
    /** The seat of whoever holds the phone. It's at the bottom, and all of the others face the same way. */
    mine: Int? = null,
    onColour: (seat: Int, colour: Int) -> Unit = { _, _ -> },
    /** Whether a seat's colour can be changed from this phone. */
    mayColour: (seat: Int) -> Boolean = { false },
    log: List<LogEntry> = emptyList(),
    onUndo: (LogEntry) -> Unit = {},
    cards: GameCards? = null,
    /** Everyone picks their place first. */
    askPlaces: Boolean = false,
    onPlaced: () -> Unit = {},
) {
    var changing by rememberSaveable { mutableStateOf(false) }
    val placing = askPlaces || changing
    var moving by remember(placing) { mutableStateOf<Int?>(null) }
    val count = game.players.size
    var counting by rememberSaveable { mutableStateOf<Int?>(null) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var tool by rememberSaveable { mutableStateOf<GameTool?>(null) }
    var naming by rememberSaveable { mutableStateOf<Int?>(null) }
    // For each player. It's gone before anyone else needs to know, so it stays on this phone.
    var mana by rememberSaveable(game.startedAt) { mutableStateOf(List(count) { NO_MANA }) }
    var pick by remember(game.startedAt) { mutableStateOf<Pick?>(null) }
    val colours = seatColours(game.seats).map { SeatPalette[it] }
    BoxWithConstraints(Modifier.fillMaxSize().then(if (LocalFantasy.current == null) Modifier.background(Ink) else Modifier.backdrop()).safeDrawingPadding()) {
        val sideways = maxWidth > maxHeight
        fun turn(players: Int, seat: Int) = if (mine != null) 0 else placeRotation(players, game.table.indexOf(seat), sideways)
        val rows = if (mine != null) rowsFrom(mine, game.turnOrder(), sideways) else placeRows(count, sideways).map { row -> row.map { game.table[it] } }
        // Between two rows, where it covers no one's buttons.
        val gap = maxHeight * (if (mine != null) rows.lastIndex else 1) / rows.size
        Column(Modifier.fillMaxSize().padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { seat ->
                        // A new game starts without the last one's running totals.
                        key(game.startedAt, seat) {
                            Box(Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.medium).turned(turn(count, seat))) {
                                // On their own phone someone is always at the bottom.
                                if (placing) PlacePanel(game.seats[seat].name, colours[seat], chosen = moving == seat, waiting = moving != null, fixed = seat == mine) {
                                    val first = moving
                                    if (first != null && first != seat) change { swapPlaces(first, seat) }
                                    moving = if (first == null) seat else null
                                } else LifePanel(
                                    game, seat, colours, change, onTracker = { counting = seat }, onName = { naming = seat },
                                )
                                if (pick != null && pick?.seat != seat) Box(Modifier.fillMaxSize().background(Ink.copy(alpha = 0.7f)))
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.align(Alignment.TopStart).offset(y = gap - 16.dp).height(32.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            val night = game.extras?.night
            if (night != null) Box(
                Modifier.size(32.dp).clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { change { setNight(!night) } }
                    .semantics { contentDescription = if (night) "Night. Tap for day" else "Day. Tap for night" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (night) Icons.Filled.DarkMode else Icons.Filled.LightMode, contentDescription = null, tint = if (night) OnInk else SunYellow,
                    modifier = Modifier.background(Ink, CircleShape).padding(3.dp).size(16.dp),
                )
            }
            if (offline) Icon(
                Icons.Filled.CloudOff, contentDescription = "No connection, so other phones may be behind", tint = OnInk,
                modifier = Modifier.background(Ink, CircleShape).padding(4.dp).size(14.dp),
            )
        }
        if (placing) {
            val done = { changing = false; onPlaced() }
            BackHandler(onBack = done)
            Surface(Modifier.align(Alignment.Center).widthIn(max = 232.dp), shape = RoundedCornerShape(20.dp), shadowElevation = 8.dp) {
                Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Where's everyone sitting?", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Text(
                        moving?.let { "Tap where ${game.seats[it].name} sits." } ?: "Tap two names to swap them.", Modifier.padding(top = 2.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                    Button(onClick = done) { Text("Done") }
                }
            }
        } else MenuHandle(Modifier.align(Alignment.TopEnd).offset(y = gap - HANDLE / 2), onOpen = { menu = true })
        counting?.takeIf { it < count }?.let { seat ->
            BackHandler { counting = null }
            Box(Modifier.fillMaxSize().turned(turn(count, seat))) {
                TrackerPanel(game, seat, colours, change, onColour = if (mayColour(seat)) ({ c -> onColour(seat, c) }) else null, onDone = { counting = null })
            }
        }
        naming?.takeIf { it < count }?.let { seat ->
            BackHandler { naming = null }
            Box(Modifier.fillMaxSize().turned(turn(count, seat))) {
                PlayerPanel(
                    game, seat, colours, change, mana[seat], onMana = { new -> mana = mana.mapIndexed { i, m -> if (i == seat) new else m } },
                    onDone = { naming = null },
                )
            }
        }
        tool?.let {
            ToolPage(
                it, game, colours, change, log, onUndo, cards, onClose = { tool = null },
            )
        }
        pick?.let { p ->
            FirstPick(
                game, p, onPick = { pick = it },
                onTimer = { change { startTurns(p.seat, System.currentTimeMillis()) }; pick = null },
                onDone = { pick = null },
            )
        }
        GameMenu(
            menu, onClose = { menu = false }, onBack, onPlayers, onEnd, onPlaces = if (count > 2 || mine == null) ({ changing = true }) else null, game.extras?.night, onNight = { change { setNight(it) } }, tools = GameTool.entries.filter { cards != null || it != GameTool.CARDS && it != GameTool.PLANES },
            onTool = { if (it == GameTool.FIRST) pick = Pick(0) else tool = it },
        )
    }
}

/** Stands in for a player's panel while they choose their place. */
@Composable
private fun PlacePanel(name: String, colour: Color, chosen: Boolean, waiting: Boolean, fixed: Boolean, onTap: () -> Unit) = Column(
    Modifier.fillMaxSize().background(colour).then(if (chosen) Modifier.border(6.dp, PanelInk, MaterialTheme.shapes.medium) else Modifier)
        .clickable(enabled = !fixed, onClickLabel = if (waiting) "Swap" else "Move", role = Role.Button, onClick = onTap).padding(16.dp),
    // At the player's side, clear of the box in the middle of the table.
    verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(name, style = MaterialTheme.typography.headlineSmall, color = PanelInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(if (fixed) "You" else if (chosen) "Moving" else if (waiting) "Sit here" else "Tap to move", style = MaterialTheme.typography.bodyMedium, color = PanelInk)
}

private val SunYellow = Color(0xFFFFD54F)

/** Whose panel is lit while someone is drawn to go first, and whether that's settled. */
private data class Pick(val seat: Int, val settled: Boolean = false)

/** The light goes round the table, slower and slower, and stops at someone at random. */
@Composable
private fun BoxScope.FirstPick(game: LifeGame, pick: Pick, onPick: (Pick) -> Unit, onTimer: () -> Unit, onDone: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    BackHandler(onBack = onDone)
    LaunchedEffect(attempt) {
        val inOrder = game.turnOrder().filter { game.players[it].outBecause == null }.ifEmpty { game.players.indices.toList() }
        val steps = inOrder.size * 2 + inOrder.indices.random()
        for (i in 0..steps) {
            onPick(Pick(inOrder[i % inOrder.size]))
            delay(70L + 230L * i * i / (steps * steps))
        }
        onPick(Pick(inOrder[steps % inOrder.size], settled = true))
    }
    // Nothing underneath can be tapped by mistake.
    Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, indication = null) { if (pick.settled) onDone() })
    if (pick.settled) Surface(Modifier.align(Alignment.Center).padding(24.dp), shape = RoundedCornerShape(20.dp), shadowElevation = 8.dp) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${game.seats[pick.seat].name} goes first", style = MaterialTheme.typography.titleLarge)
            Button(onClick = onTimer, Modifier.padding(top = 8.dp)) { Text("Start turn timer") }
            Row {
                TextButton(onClick = { attempt++ }) { Text("Pick again") }
                TextButton(onClick = onDone) { Text("Done") }
            }
        }
    }
}

private val HANDLE = 52.dp

/** At the right edge. Tap it or pull it out for the game's menu. */
@Composable
private fun MenuHandle(modifier: Modifier, onOpen: () -> Unit) = Box(
    // Easier to hit than it looks. Pulling it isn't Android's swipe to go back.
    modifier.size(26.dp, HANDLE).systemGestureExclusion()
        .draggable(rememberDraggableState { if (it < 0) onOpen() }, Orientation.Horizontal)
        .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Open", role = Role.Button, onClick = onOpen)
        .semantics { contentDescription = "Game menu" },
    contentAlignment = Alignment.CenterEnd,
) {
    Box(
        Modifier.size(16.dp, HANDLE).background(LocalFantasy.current?.button ?: SolidColor(Ink), RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, tint = if (LocalFantasy.current == null) OnInk else Ink, modifier = Modifier.requiredSize(20.dp))
    }
}

/** Slides in from the right, over the board. */
@Composable
private fun BoxScope.GameMenu(
    open: Boolean, onClose: () -> Unit, onBack: () -> Unit, onPlayers: (() -> Unit)?, onEnd: () -> Unit, onPlaces: (() -> Unit)?,
    night: Boolean?, onNight: (Boolean?) -> Unit, tools: List<GameTool>, onTool: (GameTool) -> Unit,
) {
    if (open) BackHandler(onBack = onClose)
    AnimatedVisibility(open, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close the menu", onClick = onClose),
        )
    }
    AnimatedVisibility(
        open, Modifier.align(Alignment.CenterEnd), enter = slideInHorizontally { it }, exit = slideOutHorizontally { it },
    ) {
        Surface(
            Modifier.fillMaxHeight().width(if (LocalFantasy.current == null) 280.dp else 304.dp).draggable(rememberDraggableState { if (it > 0) onClose() }, Orientation.Horizontal),
            shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
        ) {
            Column {
                Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Game", Modifier.weight(1f).padding(start = 16.dp), style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close the menu") }
                }
                Button(
                    onClick = { onClose(); onEnd() }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed, contentColor = Color.White),
                ) {
                    Icon(
                        if (onPlayers != null) Icons.Filled.RestartAlt else Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null,
                        modifier = Modifier.padding(end = 8.dp).size(20.dp),
                    )
                    Text(if (onPlayers != null) "End or reset game" else "Leave game")
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                    @Composable
                    fun Item(icon: ImageVector, label: String, action: () -> Unit) = NavigationDrawerItem(
                        label = { Text(label) }, selected = false, onClick = { onClose(); action() }, icon = { Icon(icon, contentDescription = null) },
                    )
                    if (onPlayers != null) Item(Icons.Filled.Group, "Players and decks", onPlayers)
                    if (onPlaces != null) Item(Icons.Filled.SwapHoriz, "Change places", onPlaces)
                    Text("Day and night", Modifier.padding(start = 16.dp, top = 16.dp), style = MaterialTheme.typography.titleLarge)
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Neither" to null, "Day" to false, "Night" to true).forEach { (label, value) ->
                            FilterChip(night == value, onClick = { onNight(value) }, label = { Text(label) })
                        }
                    }
                    Text("Tools", Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleLarge)
                    tools.forEach { Item(it.icon, it.label) { onTool(it) } }
                }
                // Always in reach, however much is above it.
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Button(onClick = { onClose(); onBack() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(20.dp))
                        Text("Back to the app")
                    }
                    Text(
                        "The game is kept while you're away.", Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LifePanel(game: LifeGame, seat: Int, colours: List<Color>, change: (LifeGame.() -> LifeGame) -> Unit, onTracker: () -> Unit, onName: () -> Unit) {
    val player = game.players[seat]
    val place = game.placeOf(seat)
    val name = player.seat.name
    fun onLife(by: Int) = change { changeLife(seat, by) }
    // The running total of taps, until they stop for a moment.
    var settled by remember { mutableIntStateOf(player.life) }
    LaunchedEffect(player.life) { delay(2_000); settled = player.life }
    val recent = player.life - settled
    val out = player.outBecause
    val danger = player.danger

    val shade by animateColorAsState(if (out == null) colours[seat] else lerp(colours[seat], OutGrey, 0.75f), label = "shade")
    val look = LocalFantasy.current
    BoxWithConstraints(Modifier.fillMaxSize().seatPanel(shade, out != null)) {
        val height = min(maxHeight * 0.44f, maxWidth * 0.3f)
        val size = with(LocalDensity.current) { height.toSp() }
        if (danger != null) RedGlow()
        Row(Modifier.fillMaxSize()) {
            listOf(-1, 1).forEach { sign ->
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .combinedClickable(
                            onClickLabel = "Change life by 1", onLongClickLabel = "Change life by 10",
                            onLongClick = { onLife(sign * 10) }, onClick = { onLife(sign) },
                        )
                        .semantics { contentDescription = "${player.seat.name}, ${if (sign < 0) "lose" else "gain"} life" }
                        .padding(horizontal = 12.dp),
                    contentAlignment = if (sign < 0) Alignment.CenterStart else Alignment.CenterEnd,
                ) {
                    Icon(if (sign < 0) Icons.Filled.Remove else Icons.Filled.Add, contentDescription = null, tint = PanelInk.copy(alpha = 0.6f))
                }
            }
        }
        Column(
            Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Between the buttons in the corners. On a narrow panel, what's below the name goes below those too.
            val narrow = this@BoxWithConstraints.maxWidth < 240.dp
            val corner = if (player.seat.partners) 80.dp else CORNER + 10.dp
            val deckOnly = danger == null && out == null && !player.cantLose
            val turn = game.extras?.turn?.takeIf { it.seat == seat }
            val monarch = game.extras?.monarch == seat
            val initiative = game.extras?.initiative == seat
            // With the clock beside the name, they go on the line below, if that's free.
            val below = turn != null && deckOnly
            Row(
                Modifier.padding(horizontal = corner).heightIn(min = if (narrow && !deckOnly) CORNER + 4.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    Modifier.weight(1f, fill = false).heightIn(min = 32.dp).clip(CircleShape).background(PanelInk.copy(alpha = 0.12f))
                        .clickable(onClickLabel = "Monarch, mana and storm", role = Role.Button, onClick = onName).padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (monarch && !below) Marker(Crown, "$name is the monarch")
                    Text(
                        name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, color = PanelInk,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (initiative && !below) Marker(Icons.Filled.Castle, "$name has the initiative")
                }
                if (turn != null) TurnPill(turn, name) { change { passTurn(System.currentTimeMillis()) } }
            }
            val beside = Modifier.padding(horizontal = if (narrow && !deckOnly) 8.dp else corner)
            val safe = if (player.cantLose) "Can't lose" + player.lethal?.let { " · $it" }.orEmpty() else null
            if (danger != null) Row(
                beside.padding(top = 2.dp).background(DangerRed, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Filled.Warning, contentDescription = "Warning", tint = Color.White, modifier = Modifier.size(14.dp))
                Text(danger, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else if (below) Row(beside.padding(top = 1.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (monarch) Marker(Crown, "$name is the monarch")
                Text("Turn ${turn!!.number}", style = MaterialTheme.typography.labelMedium, color = PanelInk, maxLines = 1)
                if (initiative) Marker(Icons.Filled.Castle, "$name has the initiative")
            } else (out?.let { if (player.life < 0) "$it · ${player.life} life" else it } ?: safe ?: player.seat.deckName)?.let {
                Text(
                    it, beside, style = MaterialTheme.typography.labelMedium, color = PanelInk, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (out != null || safe != null) FontWeight.Bold else null,
                )
            }
        }
        if (place != null) Column(
            Modifier.align(Alignment.Center).semantics(mergeDescendants = true) { contentDescription = "${player.seat.name}, out, came ${ordinal(place)}" },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(if (look == null) Skull else FantasyIcons.DeathSkull, contentDescription = null, tint = PanelInk, modifier = Modifier.size(height * 0.72f))
            Text("Came ${ordinal(place)}", color = PanelInk, fontFamily = look?.numbers ?: HeadingFont, fontWeight = FontWeight.Bold, fontSize = size * 0.28f, lineHeight = size * 0.34f, maxLines = 1)
        } else Box(Modifier.align(Alignment.Center)) {
            Text(
                "${player.life}", color = PanelInk, fontFamily = look?.numbers ?: HeadingFont, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size, style = LocalTextStyle.current.copy(shadow = look?.glow),
                modifier = Modifier.offset(y = height * -(look?.numbersLow ?: 0f)).semantics { contentDescription = "${player.seat.name}, ${player.life} life" },
            )
        }
        if (recent != 0) Text(
            if (recent > 0) "+$recent" else "−${-recent}",
            style = MaterialTheme.typography.titleLarge, color = PanelInk,
            modifier = Modifier.align(Alignment.Center).padding(start = maxWidth * 0.6f),
        )
        Corners(game, seat, colours, change, onTracker)
    }
}

private val CORNER = 44.dp

/** What's tracked besides life, around the edge of a player's panel. Tap to add one, hold to take one back. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BoxScope.Corners(game: LifeGame, seat: Int, colours: List<Color>, change: (LifeGame.() -> LifeGame) -> Unit, onTracker: () -> Unit) {
    val player = game.players[seat]
    val name = player.seat.name
    val shade = PanelInk.copy(alpha = 0.12f)
    val look = LocalFantasy.current

    Box(
        Modifier.align(Alignment.TopStart).padding(8.dp).size(CORNER).clip(CircleShape).background(if (player.cantLose) PanelInk else shade).then(if (player.cantLose) Modifier else Modifier.studded(50))
            .toggleable(player.cantLose, role = Role.Switch) { on -> change { setCantLose(seat, on) } }
            .semantics { contentDescription = "$name can't lose" },
        contentAlignment = Alignment.Center,
    ) { Icon(if (look == null) Icons.Filled.Shield else FantasyIcons.BorderedShield, contentDescription = null, tint = if (player.cantLose) PanelBack else PanelInk, modifier = Modifier.size(24.dp)) }

    val tax = player.casts.map(::commanderTax)
    Tally(
        if (look == null) Icons.Filled.Paid else FantasyIcons.CrownCoin, if (player.seat.partners) tax.joinToString("/") { "+$it" }.takeIf { tax.any { t -> t > 0 } } else tax[0].takeIf { it > 0 }?.let { "+$it" },
        "$name, commander tax", Modifier.align(Alignment.TopEnd).padding(8.dp),
        // Which of two commanders it was is asked in the tracker.
        onChange = if (player.seat.partners) null else ({ by -> change { changeCasts(seat, 0, by) } }), onTracker = onTracker,
    )

    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Tally(Icons.Filled.Tune, null, "$name, tracker", onChange = null, onTracker = onTracker)
        Tally(if (look == null) Icons.Filled.Science else FantasyIcons.PoisonBottle, player.poison.takeIf { it > 0 }?.toString(), "$name, poison", onChange = { by -> change { changePoison(seat, by) } })
        // Few decks use it, so it only takes up room once it's counted.
        if (player.experience > 0) Tally(
            Icons.Filled.AutoAwesome, "${player.experience}", "$name, experience", onChange = { by -> change { changeExperience(seat, by) } },
        )
        CommanderDamage(game, seat, colours, change, onTracker, Modifier.weight(1f))
    }
}

/** A round button with a number, once there is one. Without [onChange] it opens the tracker. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tally(
    icon: ImageVector, value: String?, label: String, modifier: Modifier = Modifier, onChange: ((Int) -> Unit)?, onTracker: () -> Unit = {},
) = Column(
    modifier.height(CORNER).widthIn(min = CORNER).clip(CircleShape).background(PanelInk.copy(alpha = 0.12f)).studded(50).counting(onChange, onTracker)
        .semantics(mergeDescendants = true) { contentDescription = label + value?.let { ", $it" }.orEmpty() }.padding(horizontal = 6.dp),
    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(icon, contentDescription = null, tint = PanelInk, modifier = Modifier.size(if (value == null) 24.dp else 16.dp))
    if (value != null) Text(value, style = MaterialTheme.typography.titleSmall, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = PanelInk, maxLines = 1)
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.counting(onChange: ((Int) -> Unit)?, onTracker: () -> Unit) =
    if (onChange == null) clickable(onClickLabel = "Open the tracker", onClick = onTracker)
    else combinedClickable(onClickLabel = "Add 1", onLongClickLabel = "Take 1 back", onLongClick = { onChange(-1) }, onClick = { onChange(1) })

/** Damage from each opponent's commander, in that player's colour. */
@Composable
private fun CommanderDamage(
    game: LifeGame, seat: Int, colours: List<Color>, change: (LifeGame.() -> LifeGame) -> Unit, onTracker: () -> Unit, modifier: Modifier,
) {
    val player = game.players[seat]
    // Your own commander only hits you if someone takes it.
    val from = game.players.indices.flatMap { other -> (0..1).map { other to it } }.filter { (other, which) ->
        if (other == seat) player.damageFrom(other, which) > 0 else which == 0 || game.seats[other].partners
    }
    val look = LocalFantasy.current
    val box = RoundedCornerShape(8.dp)
    // Boxes with an edge of their own are rounded one by one, as rounding the whole strip cuts through the outer ones.
    BoxWithConstraints(modifier.height(CORNER).then(if (look == null) Modifier.clip(RoundedCornerShape(14.dp)) else Modifier)) {
        val each = maxWidth / from.size
        if (each < 22.dp) {
            val worst = player.damage.max()
            Box(Modifier.fillMaxWidth()) {
                Tally(Sword, worst.takeIf { it > 0 }?.toString(), "${player.seat.name}, most commander damage", Modifier.fillMaxWidth(), onChange = null, onTracker = onTracker)
            }
            return@BoxWithConstraints
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            from.forEach { (other, which) ->
                val damage = player.damageFrom(other, which)
                val source = game.seats[other].name + if (game.seats[other].partners) " ${which + 1}" else ""
                Row(
                    Modifier.weight(1f).fillMaxHeight().then(if (look == null) Modifier else Modifier.clip(box)).background(damageShade(colours[other]))
                        .then(if (look == null) Modifier else Modifier.border(1.dp, look.frame, box))
                        // Too small to hit the right one, so that's done in the tracker.
                        .counting(if (each < 32.dp) null else ({ by -> change { changeDamage(seat, other, which, by) } }), onTracker)
                        .semantics(mergeDescendants = true) { contentDescription = "${player.seat.name}, commander damage from $source, $damage" },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (each >= 52.dp) Icon(if (LocalFantasy.current == null) Sword else FantasyIcons.Dagger, contentDescription = null, tint = PanelInk, modifier = Modifier.padding(end = 3.dp).size(16.dp))
                    if (each >= 120.dp) Text(
                        source, Modifier.weight(1f, fill = false).padding(end = 6.dp), style = MaterialTheme.typography.labelLarge, color = PanelInk,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text("$damage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = PanelInk, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun Marker(icon: ImageVector, label: String) = Icon(icon, contentDescription = label, tint = PanelInk, modifier = Modifier.size(18.dp))

/** Beside a player's name while it's their turn. */
@Composable
private fun TurnPill(turn: Turn, name: String, onPass: () -> Unit) {
    val now = ticking(turn.since != null)
    Row(
        Modifier.height(32.dp).clip(CircleShape).background(PanelInk).clickable(onClickLabel = "Pass the turn", role = Role.Button, onClick = onPass)
            .semantics(mergeDescendants = true) { contentDescription = "$name's turn, pass it on" }.padding(start = 10.dp, end = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(clock(turn.current(now)), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = PanelBack, maxLines = 1, softWrap = false)
        Icon(if (turn.since == null) Icons.Filled.Pause else Icons.Filled.SkipNext, contentDescription = null, tint = PanelBack, modifier = Modifier.size(18.dp))
    }
}

private val OutGrey = Color(0xFF858B8E)

private val Skull = ImageVector.Builder("Skull", 24.dp, 24.dp, 24f, 24f).addPath(
    addPathNodes(
        "M12,2C7,2 3.5,5.4 3.5,10C3.5,12.9 5,15 7,16.3V19.5C7,20.3 7.7,21 8.5,21H9.8V18.6H10.8V21H13.2V18.6H14.2V21H15.5C16.3,21 17,20.3 17,19.5V16.3" +
            "C19,15 20.5,12.9 20.5,10C20.5,5.4 17,2 12,2Z" +
            "M8.6,8.4A2.1,2.1 0 1,0 8.6,12.6A2.1,2.1 0 1,0 8.6,8.4Z M15.4,8.4A2.1,2.1 0 1,0 15.4,12.6A2.1,2.1 0 1,0 15.4,8.4Z M12,13L10.7,15.6H13.3Z",
    ),
    pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black),
).build()

/** Points up to the right. */
private val Sword = ImageVector.Builder("Sword", 24.dp, 24.dp, 24f, 24f).addPath(
    addPathNodes("M21.5,2.5L16.5,3.2L8,11.7L12.3,16L20.8,7.5Z M5.6,11.2L4.2,12.6L7,15.4L2.9,19.5L4.5,21.1L8.6,17L11.4,19.8L12.8,18.4Z"),
    fill = SolidColor(Color.Black),
).build()

private val DangerRed = Color(0xFFC40018)

/** Red light from the edges that comes and goes. */
@Composable
private fun RedGlow() {
    val strength by rememberInfiniteTransition(label = "danger").animateFloat(
        1f, 0.35f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "glow",
    )
    val red = if (LocalFantasy.current == null) DangerRed.copy(alpha = 0.6f) else Color(0xE6FF3A2A)
    Canvas(Modifier.fillMaxSize()) {
        val reach = size.minDimension * 0.24f
        val glow = listOf(red, Color.Transparent)
        drawRect(Brush.verticalGradient(glow, 0f, reach), alpha = strength)
        drawRect(Brush.verticalGradient(glow, size.height, size.height - reach), alpha = strength)
        drawRect(Brush.horizontalGradient(glow, 0f, reach), alpha = strength)
        drawRect(Brush.horizontalGradient(glow, size.width, size.width - reach), alpha = strength)
    }
}

/** Every counter of one player, facing them. */
@Composable
private fun TrackerPanel(
    game: LifeGame, seat: Int, colours: List<Color>, change: (LifeGame.() -> LifeGame) -> Unit,
    onColour: ((Int) -> Unit)?, onDone: () -> Unit,
) {
    val player = game.players[seat]
    val fantasy = LocalFantasy.current != null
    Column(Modifier.fillMaxSize().seatPanel(colours[seat], out = false, plain = true).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${player.seat.name} · ${player.life} life", style = MaterialTheme.typography.titleLarge, color = PanelInk,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = { change { setLeft(seat, !player.left) } },
                colors = ButtonDefaults.textButtonColors(contentColor = PanelInk),
            ) { Text(if (player.left) "Back in the game" else "Out of the game") }
            Button(onClick = onDone, colors = ButtonDefaults.buttonColors(containerColor = PanelInk, contentColor = PanelBack)) { Text("Done") }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(320.dp), Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                SwitchRow(if (fantasy) FantasyIcons.BorderedShield else Icons.Filled.Shield, "Can't lose the game", "For cards like Platinum Angel", player.cantLose) { on -> change { setCantLose(seat, on) } }
            }
            item { Counter(if (fantasy) FantasyIcons.PoisonBottle else Icons.Filled.Science, "Poison", "Out at 10", "${player.poison}") { change { changePoison(seat, it) } } }
            item { Counter(Icons.Filled.AutoAwesome, "Experience", null, "${player.experience}") { change { changeExperience(seat, it) } } }
            repeat(if (player.seat.partners) 2 else 1) { which ->
                item {
                    val casts = player.casts[which]
                    Counter(
                        if (fantasy) FantasyIcons.CrownCoin else Icons.Filled.Paid, "Commander tax" + if (player.seat.partners) " ${which + 1}" else "",
                        if (casts == 0) "Tap + after each cast" else if (casts == 1) "Cast once" else "Cast $casts times",
                        "+${commanderTax(casts)}",
                    ) { change { changeCasts(seat, which, it) } }
                }
            }
            // Opponents first. Your own commander can hit you too, if someone takes it.
            (game.players.indices - seat + seat).forEach { from ->
                val other = game.seats[from]
                repeat(if (other.partners) 2 else 1) { which ->
                    item {
                        Counter(
                            if (fantasy) FantasyIcons.Dagger else Sword,
                            (if (from == seat) "Own commander" else other.name) + if (other.partners) " ${which + 1}" else "",
                            if (from == seat) "Commander damage" else "Commander damage, out at 21",
                            "${player.damageFrom(from, which)}", colours[from],
                        ) { change { changeDamage(seat, from, which, it) } }
                    }
                }
            }
            if (onColour != null) item {
                val shown = seatColours(game.seats)
                Column(Modifier.fillMaxWidth().background(PanelBack.copy(alpha = 0.55f), RoundedCornerShape(12.dp)).rowEdge().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("Your colour", style = MaterialTheme.typography.titleSmall, color = PanelInk)
                    ColourPicker(
                        shown[seat], taken = game.seats.indices.minus(seat).associate { shown[it] to game.seats[it].name }, ring = PanelInk, onPick = onColour,
                    )
                }
            }
        }
    }
}

private val MANA = listOf("W" to "White", "U" to "Blue", "B" to "Black", "R" to "Red", "G" to "Green", "C" to "Colourless")

/** Mana of each colour, then the spells cast. */
internal val NO_MANA = List(MANA.size + 1) { 0 }

/** What opens from a player's name, facing them. */
@Composable
private fun PlayerPanel(
    game: LifeGame, seat: Int, colours: List<Color>, change: (LifeGame.() -> LifeGame) -> Unit,
    mana: List<Int>, onMana: (List<Int>) -> Unit, onDone: () -> Unit,
) {
    fun count(i: Int, by: Int) = onMana(mana.mapIndexed { at, n -> if (at == i) (n + by).coerceAtLeast(0) else n })
    Column(Modifier.fillMaxSize().seatPanel(colours[seat], out = false, plain = true).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                game.seats[seat].name, style = MaterialTheme.typography.titleLarge, color = PanelInk,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = { onMana(NO_MANA) }, enabled = mana != NO_MANA, colors = ButtonDefaults.textButtonColors(contentColor = PanelInk),
            ) { Text("Clear counts") }
            Button(onClick = onDone, colors = ButtonDefaults.buttonColors(containerColor = PanelInk, contentColor = PanelBack)) { Text("Done") }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(320.dp), Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                SwitchRow(Crown, "Monarch", "Draws a card at the end of their turn", game.extras?.monarch == seat) { on -> change { setMonarch(seat.takeIf { on }) } }
            }
            item {
                SwitchRow(Icons.Filled.Castle, "Initiative", "Ventures into the Undercity", game.extras?.initiative == seat) { on ->
                    change { setInitiative(seat.takeIf { on }) }
                }
            }
            item { Counter(Icons.Filled.LocalFireDepartment, "Storm", "Spells cast this turn", "${mana.last()}") { count(MANA.size, it) } }
            MANA.forEachIndexed { i, (code, colour) ->
                item { Counter(null, "$colour mana", null, "${mana[i]}", pip = code) { count(i, it) } }
            }
        }
    }
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(12.dp)).background(PanelBack.copy(alpha = 0.55f)).rowEdge()
        .toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = PanelInk, modifier = Modifier.size(20.dp))
    }
    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = PanelInk)
        Text(detail, style = MaterialTheme.typography.labelSmall, color = PanelInk)
    }
    Switch(
        on, onCheckedChange = null,
        colors = SwitchDefaults.colors(
            checkedTrackColor = PanelInk, checkedThumbColor = PanelBack, checkedBorderColor = PanelInk,
            uncheckedTrackColor = Color.Transparent, uncheckedThumbColor = PanelInk, uncheckedBorderColor = PanelInk,
        ),
    )
}

@Composable
private fun Counter(
    icon: ImageVector?, title: String, detail: String?, value: String, color: Color? = null, pip: String? = null, onChange: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).background(PanelBack.copy(alpha = 0.55f), RoundedCornerShape(12.dp)).rowEdge().padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp).background(color ?: Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, contentDescription = null, tint = PanelInk, modifier = Modifier.size(20.dp))
            if (pip != null) ManaText("{$pip}", MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = PanelInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = PanelInk, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        IconButton(onClick = { onChange(-1) }) { Icon(Icons.Filled.Remove, contentDescription = "$title, one fewer", tint = PanelInk) }
        Text(value, style = MaterialTheme.typography.titleLarge, color = PanelInk, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.width(40.dp))
        IconButton(onClick = { onChange(1) }) { Icon(Icons.Filled.Add, contentDescription = "$title, one more", tint = PanelInk) }
    }
}
