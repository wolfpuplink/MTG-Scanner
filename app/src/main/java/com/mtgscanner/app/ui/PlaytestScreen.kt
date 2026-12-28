package com.mtgscanner.app.ui

import com.mtgscanner.app.data.DeckToken
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.DeckFormat
import com.mtgscanner.app.data.HAND_SIZE
import com.mtgscanner.app.data.HandOdds
import com.mtgscanner.app.data.PlayCard
import com.mtgscanner.app.data.Playtest
import com.mtgscanner.app.data.Zone
import com.mtgscanner.app.data.db.DeckCardItem
import com.mtgscanner.app.data.handOdds
import kotlin.math.roundToInt
import kotlin.random.Random

/** Keeps a playtest going while the screen turns. Nothing of it is saved. */
class PlaytestViewModel : ViewModel() {
    var random: Random = Random
    var game by mutableStateOf<Playtest?>(null)
        private set
    private var before by mutableStateOf(emptyList<Playtest>())
    val canUndo get() = before.isNotEmpty()

    fun start(deck: List<DeckCardItem>, multiplayer: Boolean) {
        game = Playtest.start(deck, multiplayer, game?.goingFirst ?: true, random)
        before = emptyList()
    }

    fun change(step: Playtest.() -> Playtest) {
        val now = game ?: return
        before = (before + now).takeLast(200)
        game = now.step()
    }

    fun undo() {
        game = before.lastOrNull() ?: return
        before = before.dropLast(1)
    }
}

/** Shuffles a deck and plays it alone, to see how it runs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaytestScreen(deckId: Long, library: LibraryViewModel, onBack: () -> Unit, vm: PlaytestViewModel = viewModel()) {
    val deck by remember(deckId) { library.deck(deckId) }.collectAsStateWithLifecycle(null)
    val cards by remember(deckId) { library.deckCards(deckId) }.collectAsStateWithLifecycle(null)
    val list = cards
    val multiplayer = DeckFormat.of(deck?.format)?.hasCommander == true
    val enough = list.orEmpty().filter { !it.commander }.sumOf { it.quantity } >= HAND_SIZE
    LaunchedEffect(deck != null, list != null) { if (vm.game == null && deck != null && list != null && enough) vm.start(list, multiplayer) }

    val game = vm.game
    var opened by remember { mutableStateOf<Int?>(null) }
    var looking by remember { mutableStateOf<Zone?>(null) }
    var making by remember { mutableStateOf(false) }
    // Only what this deck makes. Without a connection there may be none.
    var tokens by remember { mutableStateOf(emptyList<DeckToken>()) }
    LaunchedEffect(deckId, list != null) { if (list != null) tokens = library.deckTokens(deckId).orEmpty() }
    var showOdds by remember { mutableStateOf(false) }
    var inOrder by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (game == null) "Playtest" else if (game.turn == 0) "Opening hand" else "Turn ${game.turn}") },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (game != null) {
                        IconButton(onClick = vm::undo, enabled = vm.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo") }
                        MoreMenu(
                            *listOfNotNull(
                                if (game.turn == 0 || tokens.isEmpty()) null else "Make a token" to { making = true },
                                "Start again" to { vm.start(list.orEmpty(), multiplayer) },
                                if (game.turn == 0) null else "Shuffle library" to { vm.change { shuffled(vm.random) } },
                                if (game.turn == 0) null else "Opening hand odds" to { showOdds = true },
                            ).toTypedArray(),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            when {
                list == null || deck == null -> Loading()
                game == null -> if (enough) Loading() else EmptyState("Not enough cards yet", "Add at least $HAND_SIZE cards to this deck, not counting commanders, and you can draw a hand.")
                game.turn == 0 -> OpeningHand(
                    game, handOdds(list, game.multiplayer, game.goingFirst), onGoingFirst = { vm.change { copy(goingFirst = it) } },
                    onMulligan = { vm.change { mulligan(vm.random) } }, onKeep = { vm.change { keep(it) } }, onOpen = { opened = it },
                )
                else -> Table(game, vm::change, onOpen = { opened = it }, onLook = { inOrder = false; looking = it })
            }
        }
    }

    looking?.let { zone ->
        if (game != null) ModalBottomSheet(onDismissRequest = { looking = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            ZoneContent(zone, game[zone], inOrder, onInOrder = { inOrder = it }, onShuffle = { vm.change { shuffled(vm.random) }; looking = null }, onOpen = { opened = it })
        }
    }
    val openCard = game?.zones?.entries?.firstNotNullOfOrNull { (zone, held) -> held.find { it.id == opened }?.let { zone to it } }
    if (game != null && openCard != null) {
        val (zone, card) = openCard
        ModalBottomSheet(onDismissRequest = { opened = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            CardOptions(card, zone, choosing = game.turn == 0) { step ->
                // Whoever looks for a card in their library shuffles it afterwards.
                val searched = zone == Zone.LIBRARY && looking == Zone.LIBRARY && !inOrder
                vm.change { step().let { if (searched) it.withTopKept(card.id, vm.random) else it } }
                opened = null
                // Several cards are often moved while looking at the top ones.
                if (!inOrder) looking = null
            }
        }
    }
    if (making) ModalBottomSheet(onDismissRequest = { making = false }) {
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Text("Make a token", Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.headlineSmall) }
            items(tokens, key = { it.card.id }) { token -> TokenRow(token) { vm.change { make(token.card) }; making = false } }
        }
    }
    if (showOdds) ModalBottomSheet(onDismissRequest = { showOdds = false }) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 20.dp)) {
            handOdds(list.orEmpty(), multiplayer, game?.goingFirst ?: true)?.let { Odds(it) }
        }
    }
}

/** Shuffles the library, but leaves the card that was just put on its top or bottom where it is. */
internal fun Playtest.withTopKept(id: Int, random: Random): Playtest {
    val cards = this[Zone.LIBRARY]
    val card = cards.find { it.id == id } ?: return shuffled(random)
    val rest = (cards - card).shuffled(random)
    return copy(zones = zones + (Zone.LIBRARY to if (cards.first() == card) listOf(card) + rest else rest + card))
}

private fun lands(count: Int) = if (count == 1) "1 land" else "$count lands"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpeningHand(
    game: Playtest, odds: HandOdds?, onGoingFirst: (Boolean) -> Unit, onMulligan: () -> Unit, onKeep: (Set<Int>) -> Unit, onOpen: (Int) -> Unit,
) {
    val hand = game[Zone.HAND]
    var bottom by remember(hand) { mutableStateOf(emptySet<Int>()) }
    val left = game.toBottom - bottom.size
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).readable().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val inHand = hand.count { it.isLand }
            Text("${lands(inHand)} · ${hand.size - inHand} other", style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    game.toBottom > 0 && left > 0 -> "Tap ${cardCount(left)} to put on the bottom, then keep the hand. Hold a card to read it."
                    game.toBottom > 0 -> "The marked cards go to the bottom of your library."
                    game.multiplayer && game.mulligans == 0 -> "Your first mulligan is free. Tap a card to read it."
                    else -> "Tap a card to read it."
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                hand.forEach { c ->
                    val marked = c.id in bottom
                    Face(
                        c, 86.dp, label = if (marked) "Bottom" else null, state = if (marked) "Goes to the bottom" else null, onHold = { onOpen(c.id) },
                        onClick = {
                            if (game.toBottom == 0) onOpen(c.id) else if (marked) bottom -= c.id else if (left > 0) bottom += c.id
                        },
                    )
                }
            }
            if (!game.multiplayer) FilterChip(game.goingFirst, onClick = { onGoingFirst(!game.goingFirst) }, label = { Text("I go first, so no draw on turn 1") })
            if (odds != null) Section { Odds(odds) }
        }
        Row(Modifier.fillMaxWidth().readable().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onMulligan, enabled = game.toBottom < HAND_SIZE, modifier = Modifier.weight(1f)) { Text("Mulligan") }
            Button(onClick = { onKeep(bottom) }, enabled = left == 0, modifier = Modifier.weight(1f)) { Text("Keep") }
        }
    }
}

@Composable
private fun Odds(odds: HandOdds) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text("Opening hand odds", style = MaterialTheme.typography.titleMedium)
    Text("On average ${"%.1f".format(odds.lands)} lands in $HAND_SIZE cards", style = MaterialTheme.typography.bodyMedium)
    Chance("0 or 1 land", odds.fewLands)
    Chance("2 to 4 lands", odds.goodLands)
    Chance("5 or more lands", odds.manyLands)
    Chance("A spell for 2 mana or less", odds.earlyPlay)
    Chance("3 lands by turn 3", odds.thirdLand)
    Text(
        "Before mulligans, and without looking at colours.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Chance(label: String, chance: Double) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("${(chance * 100).roundToInt()}%", style = MaterialTheme.typography.titleMedium)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Table(game: Playtest, change: (Playtest.() -> Playtest) -> Unit, onOpen: (Int) -> Unit, onLook: (Zone) -> Unit) = Column(Modifier.fillMaxSize()) {
    val field = game[Zone.FIELD]
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (field.isEmpty()) Text(
            "Tap a card in your hand to play it. Once it's here, tap it to turn it sideways, or hold it for more.",
            Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val (lands, others) = field.partition { it.isLand }
        listOf("In play" to others, "Lands" to lands).forEach { (title, cards) ->
            if (cards.isEmpty()) return@forEach
            val ready = cards.count { !it.tapped }
            Text(if (ready == cards.size) "$title (${cards.size})" else "$title (${cards.size}, $ready untapped)", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                cards.forEach { c ->
                    Face(c, 68.dp, state = if (c.tapped) "Tapped" else null, onHold = { onOpen(c.id) }, onClick = { change { tap(c.id) } })
                }
            }
        }
    }
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Zone.COMMAND, Zone.LIBRARY, Zone.GRAVEYARD, Zone.EXILE).forEach { zone ->
            val count = game[zone].size
            if (zone == Zone.LIBRARY || count > 0) FilterChip(false, onClick = { onLook(zone) }, label = { Text("${zone.label} $count") })
        }
    }
    val hand = game[Zone.HAND]
    Text(
        "Hand (${hand.size}) · ${lands(hand.count { it.isLand })}", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.titleSmall,
    )
    // Shows a card that was just drawn.
    val row = rememberLazyListState()
    var held by remember { mutableIntStateOf(hand.size) }
    LaunchedEffect(hand.size) {
        if (hand.size > held) row.animateScrollToItem(hand.lastIndex)
        held = hand.size
    }
    LazyRow(state = row, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(hand, key = { it.id }) { c -> Face(c, 92.dp, onHold = { onOpen(c.id) }, onClick = { onOpen(c.id) }) }
    }
    Row(Modifier.fillMaxWidth().readable().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val canDraw = game[Zone.LIBRARY].isNotEmpty()
        OutlinedButton(onClick = { change { draw() } }, enabled = canDraw, modifier = Modifier.weight(1f)) { Text("Draw") }
        Button(onClick = { change { nextTurn() } }, modifier = Modifier.weight(1f)) { Text("Next turn") }
    }
}

/** A card on the table. Tapped ones lie sideways. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Face(c: PlayCard, width: Dp, label: String? = null, state: String? = null, onHold: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(width / 14)
    val height = width * 88f / 63f
    Box(
        Modifier.size(if (c.tapped) height else width, height).combinedClickable(onLongClickLabel = "Options", onLongClick = onHold, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = c.card.name; if (state != null) stateDescription = state },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width, height).rotate(if (c.tapped) 90f else 0f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        ) {
            // Covered by the picture once that loads.
            Text(c.card.name, Modifier.padding(6.dp), style = MaterialTheme.typography.labelSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
            AsyncImage(c.card.imageUrls.firstOrNull(), contentDescription = null, Modifier.fillMaxSize(), alpha = if (label != null) 0.4f else 1f)
            if (label != null) Text(
                label, Modifier.align(Alignment.Center).background(Ink, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelMedium, color = OnInk,
            )
        }
    }
}

@Composable
private fun ZoneContent(
    zone: Zone, cards: List<PlayCard>, inOrder: Boolean, onInOrder: (Boolean) -> Unit, onShuffle: () -> Unit, onOpen: (Int) -> Unit,
) = LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
    item {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
            Text("${zone.label} (${cards.size})", style = MaterialTheme.typography.headlineSmall)
            if (zone == Zone.LIBRARY) {
                Text(
                    if (inOrder) "The top card comes first." else "By name, so the order stays hidden. Taking a card out shuffles the rest.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(inOrder, onClick = { onInOrder(!inOrder) }, label = { Text("Show the real order") })
                    OutlinedButton(onClick = onShuffle) { Text("Shuffle") }
                }
            }
        }
    }
    val shown = if (zone == Zone.LIBRARY && !inOrder) cards.sortedBy { it.card.name } else if (zone == Zone.LIBRARY) cards else cards.asReversed()
    items(shown, key = { it.id }) { c ->
        CardRow(c.card, listOfNotNull(c.card.typeLine, if (c.tax > 0) "costs ${c.tax} more" else null).joinToString(" · "), onClick = { onOpen(c.id) }, price = null, foil = c.foil)
    }
}

/** A closer look at a card, and everywhere it can go. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardOptions(c: PlayCard, zone: Zone, choosing: Boolean, onStep: (Playtest.() -> Playtest) -> Unit) = Column(
    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    AsyncImage(c.card.imageUrls.firstOrNull(), contentDescription = null, Modifier.width(230.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(11.dp)))
    Text(c.card.name, style = MaterialTheme.typography.headlineSmall)
    c.card.oracleText?.let { ManaText(it, MaterialTheme.typography.bodyMedium) }
    if (zone == Zone.COMMAND && c.tax > 0) Text("Costs ${c.tax} more than printed, for the times it was cast before.")
    // A hand that isn't kept yet can only be read.
    if (choosing) return@Column
    if (zone != Zone.FIELD) Button(onClick = { onStep { play(c.id) } }, modifier = Modifier.fillMaxWidth()) {
        Text(if (c.isLand) "Play land" else if (c.stays) "Play" else "Cast, then to the graveyard")
    }
    if (c.token) return@Column FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        OutlinedButton(onClick = { onStep { make(c.card) } }) { Text("Make another") }
        OutlinedButton(onClick = { onStep { move(c.id, Zone.GRAVEYARD) } }) { Text("Remove") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        @Composable fun option(label: String, step: Playtest.() -> Playtest) = OutlinedButton(onClick = { onStep(step) }) { Text(label) }
        if (c.commander && zone != Zone.COMMAND) option("To command zone") { move(c.id, Zone.COMMAND) }
        if (zone != Zone.HAND) option("To hand") { move(c.id, Zone.HAND) }
        if (zone != Zone.GRAVEYARD) option(if (zone == Zone.HAND) "Discard" else "To graveyard") { move(c.id, Zone.GRAVEYARD) }
        if (zone != Zone.EXILE) option("Exile") { move(c.id, Zone.EXILE) }
        option("Top of library") { move(c.id, Zone.LIBRARY, onTop = true) }
        option("Bottom of library") { move(c.id, Zone.LIBRARY) }
    }
}
