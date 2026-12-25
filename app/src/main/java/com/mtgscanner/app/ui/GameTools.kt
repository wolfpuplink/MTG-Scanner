package com.mtgscanner.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.Extras
import com.mtgscanner.app.data.GameCards
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.LogEntry
import com.mtgscanner.app.data.LogKind
import com.mtgscanner.app.data.PlanarRoll
import com.mtgscanner.app.data.Ruling
import com.mtgscanner.app.data.clock
import com.mtgscanner.app.data.giveTurn
import com.mtgscanner.app.data.passTurn
import com.mtgscanner.app.data.pauseTurn
import com.mtgscanner.app.data.planarRoll
import com.mtgscanner.app.data.planeOrder
import com.mtgscanner.app.data.resumeTurn
import com.mtgscanner.app.data.reverseTurns
import com.mtgscanner.app.data.setInitiative
import com.mtgscanner.app.data.setMonarch
import com.mtgscanner.app.data.setNight
import com.mtgscanner.app.data.setPlane
import com.mtgscanner.app.data.startTurns
import com.mtgscanner.app.data.stopTurns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlin.random.Random

internal val Crown = ImageVector.Builder("Crown", 24.dp, 24.dp, 24f, 24f).addPath(
    addPathNodes("M3,7L7.5,11L12,4L16.5,11L21,7L19.3,16.5H4.7Z M4.7,18H19.3V20.5H4.7Z"), fill = SolidColor(Color.Black),
).build()

/** What the game's menu offers besides the game itself. */
internal enum class GameTool(val label: String, val icon: ImageVector) {
    FIRST("Who goes first", Icons.Filled.Shuffle),
    TIMER("Turn timer", Icons.Filled.Timer),
    DICE("Dice and coin", Icons.Filled.Casino),
    MANA("Mana and storm", Icons.Filled.LocalFireDepartment),
    MARKERS("Monarch and day/night", Crown),
    LOG("Game log", Icons.Filled.History),
    CARDS("Card lookup", Icons.Filled.Search),
    PLANES("Planechase", Icons.Filled.Public),
}

/** One of the tools, over the whole board. */
@Composable
internal fun ToolPage(
    tool: GameTool, game: LifeGame, colours: List<Color>, change: (LifeGame.() -> LifeGame) -> Unit, sideways: Boolean,
    mana: List<Int>, onMana: (List<Int>) -> Unit, log: List<LogEntry>, onUndo: (LogEntry) -> Unit, cards: GameCards?, onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize()) {
        Column {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to the game") }
                Text(tool.label, style = MaterialTheme.typography.titleLarge)
            }
            when (tool) {
                GameTool.FIRST -> Unit
                GameTool.TIMER -> Page { TurnTimer(game, colours, change, sideways) }
                GameTool.DICE -> Page { Dice() }
                GameTool.MANA -> Page { ManaAndStorm(mana, onMana) }
                GameTool.MARKERS -> Page { Markers(game, change) }
                GameTool.LOG -> Log(game, colours, log, onUndo)
                GameTool.CARDS -> if (cards != null) CardLookup(cards)
                GameTool.PLANES -> if (cards != null) Page { Planechase(game, change, cards) }
            }
        }
    }
}

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).readable().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
)

/** The time, kept up to date while [running]. */
@Composable
internal fun ticking(running: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) {
        do { now = System.currentTimeMillis(); delay(500) } while (running)
    }
    return now
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TurnTimer(game: LifeGame, colours: List<Color>, change: (LifeGame.() -> LifeGame) -> Unit, sideways: Boolean) {
    val turn = game.extras?.turn
    if (turn == null) {
        var first by rememberSaveable { mutableIntStateOf(0) }
        Text("Who takes the first turn?", style = MaterialTheme.typography.titleMedium)
        Choices(game.seats.map { it.name }, first) { first = it }
        Button(onClick = { change { startTurns(first, System.currentTimeMillis(), reversed = sideways) } }) { Text("Start turn 1") }
        Quiet("The name of whoever's turn it is turns into a clock. Tap it to pass the turn, clockwise around the phone. Players who are out are skipped.")
        return
    }
    val now = ticking(turn.since != null)
    Text("Turn ${turn.number}", style = MaterialTheme.typography.headlineMedium)
    Text(
        "${game.seats[turn.seat].name}: ${clock(turn.current(now))}" + if (turn.since == null) ", paused" else "",
        style = MaterialTheme.typography.titleLarge,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { change { passTurn(System.currentTimeMillis()) } }) { Text("Pass the turn") }
        if (turn.since != null) OutlinedButton(onClick = { change { pauseTurn(System.currentTimeMillis()) } }) { Text("Pause") }
        else OutlinedButton(onClick = { change { resumeTurn(System.currentTimeMillis()) } }) { Text("Carry on") }
    }
    HorizontalDivider()
    Text("Time taken", style = MaterialTheme.typography.titleMedium)
    game.players.forEachIndexed { i, p ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(colours[i])
                .clickable(onClickLabel = "Give them the turn") { change { giveTurn(i, System.currentTimeMillis()) } }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val weight = if (i == turn.seat) FontWeight.Bold else null
            Text(
                p.seat.name + if (p.outBecause != null) " (out)" else "", Modifier.weight(1f), color = Ink, fontWeight = weight,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(clock(turn.total(i, now)), color = Ink, fontWeight = weight)
        }
    }
    Quiet("Tap a player if it's really their turn.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { change { reverseTurns() } }) { Text(if (turn.reversed != sideways) "Go clockwise" else "Go anticlockwise") }
        TextButton(onClick = { change { stopTurns() } }) { Text("Stop the timer") }
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(options: List<String>, chosen: Int, onChoose: (Int) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    options.forEachIndexed { i, label -> FilterChip(i == chosen, onClick = { onChoose(i) }, label = { Text(label) }) }
}

private data class Roll(val sides: Int, val results: List<Int>) {
    val title get() = (if (results.size > 1) "${results.size} × " else "") + if (sides == 2) "coin" else "D$sides"
    fun text(shown: List<Int> = results) = when {
        sides != 2 -> shown.joinToString("  ")
        shown.size == 1 -> if (shown[0] == 1) "Heads" else "Tails"
        else -> shown.count { it == 1 }.let { "$it heads, ${shown.size - it} tails" }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.Dice() {
    var count by rememberSaveable { mutableIntStateOf(1) }
    var rolls by remember { mutableStateOf(emptyList<Roll>()) }
    var throws by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf<List<Int>?>(null) }
    // Tumbles for a moment before it settles.
    LaunchedEffect(throws) {
        val roll = rolls.firstOrNull() ?: return@LaunchedEffect
        repeat(8) { shown = roll.results.map { Random.nextInt(1, roll.sides + 1) }; delay(60) }
        shown = null
    }
    Column(
        Modifier.fillMaxWidth().heightIn(min = 160.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val roll = rolls.firstOrNull()
        if (roll == null) Quiet("Tap a die or the coin")
        else {
            Text(roll.title, style = MaterialTheme.typography.labelLarge)
            Text(
                roll.text(shown ?: roll.results), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold,
                style = if (roll.results.size == 1) MaterialTheme.typography.displayLarge else MaterialTheme.typography.headlineMedium,
            )
            if (roll.results.size > 1 && roll.sides != 2) Text(
                if (shown == null) "Total ${roll.results.sum()}" else "…", style = MaterialTheme.typography.titleMedium,
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("How many", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        QuantityStepper(count, { count = (count + it).coerceIn(1, 10) }, minimum = 1)
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 4) {
        (listOf(4, 6, 8, 10, 12, 20, 100, 2)).forEach { sides ->
            Button(
                onClick = { rolls = (listOf(Roll(sides, List(count) { Random.nextInt(1, sides + 1) })) + rolls).take(11); throws++ },
                Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(4.dp),
            ) { Text(if (sides == 2) "Coin" else "D$sides", maxLines = 1) }
        }
    }
    if (rolls.size > 1) {
        Text("Before that", style = MaterialTheme.typography.titleMedium)
        rolls.drop(1).forEach { r -> Quiet("${r.title}: ${r.text()}" + if (r.results.size > 1 && r.sides != 2) "  (total ${r.results.sum()})" else "") }
    }
}

internal val NO_MANA = List(7) { 0 }
private val MANA = listOf("W" to "White", "U" to "Blue", "B" to "Black", "R" to "Red", "G" to "Green", "C" to "Colourless")

@Composable
private fun ColumnScope.ManaAndStorm(counts: List<Int>, onCounts: (List<Int>) -> Unit) {
    fun change(i: Int, by: Int) = onCounts(counts.mapIndexed { at, n -> if (at == i) (n + by).coerceAtLeast(0) else n })
    MANA.forEachIndexed { i, (code, name) ->
        CountRow({ ManaText("{$code}", MaterialTheme.typography.headlineSmall) }, name, counts[i]) { change(i, it) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${counts.take(6).sum()} mana in all", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { onCounts(List(6) { 0 } + counts[6]) }) { Text("Empty mana") }
    }
    HorizontalDivider()
    CountRow({ Icon(Icons.Filled.LocalFireDepartment, contentDescription = null) }, "Spells cast (storm)", counts[6]) { change(6, it) }
    TextButton(onClick = { onCounts(NO_MANA) }, Modifier.align(Alignment.End)) { Text("New turn: clear everything") }
}

@Composable
private fun CountRow(icon: @Composable () -> Unit, name: String, count: Int, onChange: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { icon() }
        Text(name, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = { onChange(-1) }, enabled = count > 0) { Icon(Icons.Filled.Remove, contentDescription = "$name, one fewer") }
        Text("$count", Modifier.widthIn(min = 40.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
        IconButton(onClick = { onChange(1) }) { Icon(Icons.Filled.Add, contentDescription = "$name, one more") }
    }

@Composable
private fun Markers(game: LifeGame, change: (LifeGame.() -> LifeGame) -> Unit) {
    val extras = game.extras ?: Extras()
    val names = listOf("Nobody") + game.seats.map { it.name }
    fun seat(choice: Int) = (choice - 1).takeIf { it >= 0 }
    Text("Monarch", style = MaterialTheme.typography.titleMedium)
    Choices(names, (extras.monarch ?: -1) + 1) { change { setMonarch(seat(it)) } }
    Text("Initiative", style = MaterialTheme.typography.titleMedium)
    Choices(names, (extras.initiative ?: -1) + 1) { change { setInitiative(seat(it)) } }
    Text("Day and night", style = MaterialTheme.typography.titleMedium)
    val times = listOf(null, false, true)
    Choices(listOf("Neither", "Day", "Night"), times.indexOf(extras.night)) { change { setNight(times[it]) } }
    Quiet("The crown and the castle show next to a player's name, and the sun or moon between the players. Tap the sun or moon to switch. A player can also take the crown or the initiative in their own tracker.")
}

@Composable
private fun Log(game: LifeGame, colours: List<Color>, log: List<LogEntry>, onUndo: (LogEntry) -> Unit) {
    if (log.isEmpty()) return EmptyState("Nothing yet", "Every change of life, poison, commander damage and so on is listed here.")
    val time = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    LazyColumn(Modifier.fillMaxSize().readable()) {
        items(log, key = { it.id }) { entry ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).background(colours.getOrNull(entry.seat) ?: Color.Transparent, CircleShape))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Text(
                        entry.text(game.seats), fontWeight = if (entry.kind == LogKind.TURN) FontWeight.Bold else null,
                        textDecoration = if (entry.undone) TextDecoration.LineThrough else null,
                    )
                    Text(
                        time.format(Date(entry.at)) + if (entry.undone) " · undone" else "",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (entry.canUndo) TextButton(
                    onClick = { onUndo(entry) }, Modifier.semantics { contentDescription = "Undo ${entry.text(game.seats)}" },
                ) { Text("Undo") }
            }
        }
    }
}

private const val NO_CONNECTION = "Couldn't reach Scryfall. Check your connection and try again."

@Composable
private fun CardLookup(cards: GameCards) {
    var text by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Card>?>(null) }
    var open by remember { mutableStateOf<Card?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    fun search() {
        if (text.isBlank() || searching) return
        focus.clearFocus()
        searching = true; error = null; open = null
        scope.launch {
            try {
                found = cards.find(text).also { open = it.singleOrNull() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                error = NO_CONNECTION
            }
            searching = false
        }
    }
    val card = open
    if (card != null && (found?.size ?: 0) > 1) BackHandler { open = null }
    Column(Modifier.fillMaxSize().readable().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Card name") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
            trailingIcon = { IconButton(onClick = ::search) { Icon(Icons.Filled.Search, contentDescription = "Search") } },
        )
        when {
            searching -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null -> Text(error!!, Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.error)
            card != null -> CardFacts(card, cards, onBack = if (found!!.size > 1) ({ open = null }) else null)
            found?.isEmpty() == true -> Text("No card with that name.", Modifier.padding(vertical = 16.dp))
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(found.orEmpty(), key = { it.id }) { c ->
                    Row(Modifier.fillMaxWidth().clickable { open = c }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CardThumb(c, 44.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(c.name, style = MaterialTheme.typography.titleMedium)
                            c.typeLine?.let { Quiet(it) }
                        }
                        c.manaCost?.let { ManaText(it, MaterialTheme.typography.titleMedium) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardFacts(card: Card, cards: GameCards, onBack: (() -> Unit)?) {
    var rulings by remember(card.id) { mutableStateOf<List<Ruling>?>(null) }
    var failed by remember(card.id) { mutableStateOf(false) }
    LaunchedEffect(card.id) {
        try { rulings = cards.rulings(card) } catch (e: IOException) { failed = true }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onBack != null) TextButton(onClick = onBack) { Text("Back to the results") }
        card.imageUrls.firstOrNull()?.let {
            AsyncImage(it, contentDescription = null, modifier = Modifier.align(Alignment.CenterHorizontally).height(340.dp).clip(RoundedCornerShape(14.dp)))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(card.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            card.manaCost?.let { ManaText(it, MaterialTheme.typography.titleLarge) }
        }
        card.typeLine?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
        card.oracleText?.let { ManaText(it, MaterialTheme.typography.bodyLarge) }
        if (card.power != null && card.toughness != null) Text("${card.power}/${card.toughness}", style = MaterialTheme.typography.titleMedium)
        card.loyalty?.let { Text("Loyalty $it", style = MaterialTheme.typography.titleMedium) }
        HorizontalDivider()
        Text("Rulings", style = MaterialTheme.typography.titleMedium)
        val list = rulings
        when {
            failed -> Text(NO_CONNECTION, color = MaterialTheme.colorScheme.error)
            list == null -> CircularProgressIndicator()
            list.isEmpty() -> Quiet("There are none for this card.")
            else -> list.forEach { r ->
                Column {
                    ManaText(r.text, MaterialTheme.typography.bodyMedium)
                    Text(r.date, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Planechase(game: LifeGame, change: (LifeGame.() -> LifeGame) -> Unit, cards: GameCards) {
    var all by remember { mutableStateOf<List<Card>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var rolled by remember { mutableStateOf<PlanarRoll?>(null) }
    LaunchedEffect(attempt) {
        failed = false
        try { all = cards.planes().ifEmpty { throw IOException() } } catch (e: IOException) { failed = true }
    }
    val planes = all
    if (failed) {
        Text(NO_CONNECTION, color = MaterialTheme.colorScheme.error)
        Button(onClick = { attempt++ }) { Text("Try again") }
        return
    }
    if (planes == null) return CircularProgressIndicator()
    val at = game.extras?.plane
    if (at == null) {
        Text("Shuffles a deck of ${planes.size} planes and phenomena, for everyone in the game.")
        Button(onClick = { rolled = null; change { setPlane(0) } }) { Text("Turn over the first plane") }
        return
    }
    val deck = remember(planes, game.startedAt) { planeOrder(planes, game) }
    val card = deck[at % deck.size]
    fun walk() = change { setPlane((extras?.plane ?: 0) + 1) }
    PlaneImage(card)
    Text(card.name, style = MaterialTheme.typography.headlineSmall)
    card.typeLine?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
    card.oracleText?.let { ManaText(it, MaterialTheme.typography.bodyLarge) }
    rolled?.let {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp)) {
            Text("The planar die: ${it.label.replaceFirstChar(Char::lowercase)}", Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.titleMedium)
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { rolled = planarRoll(Random.nextInt(6)) }) { Text("Roll the planar die") }
        OutlinedButton(onClick = { rolled = null; walk() }) { Text("Next plane") }
        TextButton(onClick = { rolled = null; change { setPlane(null) } }) { Text("Stop") }
    }
}

/** These cards are printed sideways, but their pictures come upright. */
@Composable
private fun PlaneImage(card: Card) = BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    val width = minOf(maxWidth, 480.dp)
    Box(Modifier.size(width, width * 0.716f), contentAlignment = Alignment.Center) {
        card.imageUrls.firstOrNull()?.let {
            AsyncImage(it, contentDescription = null, modifier = Modifier.requiredSize(width * 0.716f, width).graphicsLayer { rotationZ = 90f }.clip(RoundedCornerShape(12.dp)))
        }
    }
}


