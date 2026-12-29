package com.mtgscanner.app.ui

import com.mtgscanner.app.data.CardExtras
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.mtgscanner.app.data.cardTags
import com.mtgscanner.app.AddTarget
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.CardmarketClient
import com.mtgscanner.app.data.Copy
import com.mtgscanner.app.data.Place
import com.mtgscanner.app.data.Printing
import com.mtgscanner.app.data.db.DeckSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.util.Locale
import androidx.compose.material3.Card as M3Card

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CardDetailScreen(
    cardId: String,
    library: LibraryViewModel,
    onBack: () -> Unit,
    onOpenDeck: (Long) -> Unit,
    onOpenFolder: (Long) -> Unit,
    /** Shows another version of the card in place of this one. */
    onShowVersion: (String) -> Unit,
    /** The card in a session that this was opened from. It's the one that changes when another version is chosen. */
    scan: Long? = null,
) {
    val context = LocalContext.current
    val cardFlow = remember(cardId) { library.card(cardId) }
    val ownedFlow = remember(cardId) { library.owned(cardId) }
    val inDecksFlow = remember(cardId) { library.decksForCard(cardId) }

    val inFoldersFlow = remember(cardId) { library.foldersForCard(cardId) }

    val card by cardFlow.collectAsStateWithLifecycle(initialValue = null)
    val owned by ownedFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val inDecks by inDecksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val inFolders by inFoldersFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val tagsFlow = remember(cardId) { library.tagsFor(cardId) }
    val storedTags by tagsFlow.collectAsStateWithLifecycle(initialValue = null)
    val extras by library.extras.collectAsStateWithLifecycle()
    val allFolders by library.folders.collectAsStateWithLifecycle()
    val cardmarketId = card?.cardmarketId
    val guideFlow = remember(cardmarketId) { cardmarketId?.let(library::price) ?: flowOf(null) }
    val guide by guideFlow.collectAsStateWithLifecycle(initialValue = null)
    val allDecks by library.decks.collectAsStateWithLifecycle()

    var refreshing by remember { mutableStateOf(false) }
    var showAddToDeck by remember { mutableStateOf(false) }
    var showAddToFolder by remember { mutableStateOf(false) }
    var choosingVersion by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<Pair<Printing, List<Copy>>?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(card?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (refreshing) {
                        CircularProgressIndicator(Modifier.size(24.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                    } else {
                        IconButton(onClick = {
                            refreshing = true
                            library.refreshCard(cardId) { ok ->
                                refreshing = false
                                Toast.makeText(
                                    context,
                                    if (ok) "Prices updated" else "Couldn't reach Scryfall",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }) { Icon(Icons.Filled.Refresh, contentDescription = "Update prices") }
                    }
                },
            )
        },
    ) { padding ->
        val c = card
        if (c == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        val picture = @Composable {
            CardImage(c)
            OutlinedButton(onClick = { choosingVersion = true }, modifier = Modifier.fillMaxWidth()) {
                Text("${c.setCode} #${c.collectorNumber} · Change version")
            }
        }
        val details = @Composable {
            CardText(c)
            val tags = cardTags(c, storedTags)
            if (tags.isNotEmpty()) FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { tags.forEach { TagPill(it.label) } }

            M3Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Prices", style = MaterialTheme.typography.titleMedium)
                    InfoRow("Cardmarket", price("€", c.priceEur, c.priceEurFoil))
                    guide?.let { g ->
                        InfoRow("Lowest", price("€", g.low?.let(::twoDecimals), g.foilLow?.let(::twoDecimals)))
                        InfoRow("30-day avg", price("€", g.avg30?.let(::twoDecimals), g.foilAvg30?.let(::twoDecimals)))
                    }
                    InfoRow("USD", price("$", c.priceUsd, c.priceUsdFoil))
                    c.cardmarketId?.let { id ->
                        Button(
                            onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CardmarketClient.productUrl(id))))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Open on Cardmarket") }
                    }
                }
            }

            // Your copies
            M3Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Your copies", style = MaterialTheme.typography.titleMedium)
                    if (owned.isEmpty()) {
                        Button(
                            onClick = { library.changeCollection(cardId, c.foilOnly, 1) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Add to collection") }
                    }
                    owned.forEach { o ->
                        CopiesRow(
                            "Collection", o.foil, o.quantity, c.foilOnly,
                            onFoil = { library.setFoil(Place.Collection, cardId, it) },
                            onChange = { library.changeCollection(cardId, o.foil, it) },
                        )
                    }
                    inFolders.forEach { f ->
                        CopiesRow(
                            "Box: ${f.name}", f.foil, f.quantity, c.foilOnly,
                            onFoil = { library.setFoil(Place.InFolder(f.folderId), cardId, it) },
                            onChange = { library.changeFolder(f.folderId, cardId, f.foil, it) },
                            onOpen = { onOpenFolder(f.folderId) },
                        )
                    }
                    inDecks.forEach { d ->
                        CopiesRow(
                            "Deck: ${d.name}" + if (d.wanted > 0) " (${d.wanted} missing)" else "", d.foil, d.quantity, c.foilOnly,
                            onFoil = { library.setFoil(Place.InDeck(d.deckId), cardId, it) },
                            onChange = { library.changeDeck(d.deckId, cardId, d.foil, it) },
                            onOpen = { onOpenDeck(d.deckId) },
                        )
                    }
                    if ((owned.map { it.quantity } + inDecks.map { it.quantity }).any { it > 1 }) {
                        Text(
                            "Foil changes one copy at a time.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = { showAddToFolder = true }, modifier = Modifier.weight(1f)) { Text("Add to box…") }
                        OutlinedButton(onClick = { showAddToDeck = true }, modifier = Modifier.weight(1f)) { Text("Add to deck…") }
                    }
                }
            }

            CopyNotes(
                cardId, owned, extras[cardId] ?: CardExtras(), remember(extras) { extras.values.flatMap { it.labels }.distinct().sorted() },
                onDetail = library::setDetail, onLabel = { label, on -> library.setLabel(cardId, label, on) },
            )

            Text("Details", style = MaterialTheme.typography.titleMedium)
            InfoRow("Set", "${c.setName} (${c.setCode}) #${c.collectorNumber}")
            InfoRow("Rarity", c.rarity)
            c.artist?.let { InfoRow("Artist", it) }

            OutlinedButton(
                onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.scryfallUrl))) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open on Scryfall") }
        }
        // Sideways, the card stays in view beside what there is to say about it.
        if (isSideways()) Row(Modifier.fillMaxSize().padding(padding), horizontalArrangement = Arrangement.Center) {
            Column(
                Modifier.weight(1f, fill = false).widthIn(max = 480.dp).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { picture() }
            Column(
                Modifier.weight(1f, fill = false).widthIn(max = 720.dp).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { details() }
        } else Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).readable().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { picture(); details() }
    }

    val current = card
    if (choosingVersion && current != null) {
        VersionPicker(
            current,
            load = library::versions,
            onPick = { version ->
                choosingVersion = false
                if (version.card.id != cardId) scope.launch(Dispatchers.Main) {
                    if (scan != null && library.setScanVersion(scan, version)) {
                        Toast.makeText(context, "Changed to ${version.card.setCode} #${version.card.collectorNumber}", Toast.LENGTH_SHORT).show()
                        onShowVersion(version.card.id)
                        return@launch
                    }
                    val copies = library.prepareVersion(cardId, version)
                    if (copies.isEmpty()) onShowVersion(version.card.id) else moving = version to copies
                }
            },
            onDismiss = { choosingVersion = false },
        )
    }
    moving?.let { (version, copies) ->
        MoveCopyDialog(
            version, copies,
            onMove = { copy ->
                moving = null
                scope.launch {
                    library.replaceVersion(copy, cardId, version)
                    onShowVersion(version.card.id)
                }
            },
            onJustShow = { moving = null; onShowVersion(version.card.id) },
            onDismiss = { moving = null },
        )
    }

    // Uses a copy that's already owned if there is one, foil only when that's all there is.
    val foil = card?.foilOnly == true || (owned.isNotEmpty() && owned.all { it.foil })
    if (showAddToFolder) {
        fun done() {
            showAddToFolder = false
            Toast.makeText(context, "Added to box", Toast.LENGTH_SHORT).show()
        }
        DestinationDialog(
            title = "Add to box",
            collection = false,
            folders = allFolders.orEmpty(),
            decks = null,
            onPick = { (it as? AddTarget.InFolder)?.let { f -> library.changeFolder(f.id, cardId, foil, 1) }; done() },
            onNewFolder = { library.addToNewFolder(it, cardId, foil); done() },
            onDismiss = { showAddToFolder = false },
        )
    }
    if (showAddToDeck) {
        AddToDeckDialog(
            decks = allDecks.orEmpty(),
            onPick = { deckId, qty ->
                library.changeDeck(deckId, cardId, foil, qty)
                showAddToDeck = false
                Toast.makeText(context, "Added to deck", Toast.LENGTH_SHORT).show()
            },
            onCreate = { name, qty ->
                library.addToNewDeck(name, cardId, foil, qty)
                showAddToDeck = false
                Toast.makeText(context, "Deck created", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showAddToDeck = false },
        )
    }
}

/** Copies of one finish in one place. */
@Composable
private fun CopiesRow(
    label: String,
    foil: Boolean,
    quantity: Int,
    foilOnly: Boolean,
    onFoil: (Boolean) -> Unit,
    onChange: (Int) -> Unit,
    onOpen: (() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            color = if (onOpen != null) MaterialTheme.colorScheme.primary else Color.Unspecified,
            modifier = Modifier.weight(1f).clickable(enabled = onOpen != null) { onOpen?.invoke() },
        )
        FilterChip(selected = foil, onClick = { onFoil(!foil) }, enabled = !foilOnly, label = { Text("Foil") })
        QuantityStepper(quantity, onChange)
    }
}

/** Asks which copy was filed as the wrong version. */
@Composable
internal fun MoveCopyDialog(
    version: Printing,
    copies: List<Copy>,
    onMove: (Copy) -> Unit,
    onJustShow: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Which copy is ${version.card.setCode} #${version.card.collectorNumber}?") },
        text = {
            LazyColumn {
                items(copies) { copy ->
                    Text(
                        copy.label + if (copy.foil) " · Foil" else "",
                        modifier = Modifier.fillMaxWidth().clickable { onMove(copy) }.padding(vertical = 14.dp),
                    )
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onJustShow) { Text("None, just show it") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CardImage(card: Card) {
    if (card.imageUrls.isEmpty()) return
    var face by remember(card.id) { mutableIntStateOf(0) }
    var attempt by remember(card.id) { mutableIntStateOf(0) }
    var loadState by remember(card.id) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    val url = card.imageUrls[face % card.imageUrls.size]

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth(0.8f)
                .aspectRatio(63f / 88f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(enabled = card.imageUrls.size > 1) { face++ },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                // The attempt counter forces a fresh request when Retry is tapped.
                model = ImageRequest.Builder(LocalContext.current)
                    .data(url)
                    .setParameter("attempt", attempt)
                    .build(),
                contentDescription = card.name,
                onState = { loadState = it },
                modifier = Modifier.fillMaxSize(),
            )
            when (val s = loadState) {
                is AsyncImagePainter.State.Loading -> CircularProgressIndicator()
                is AsyncImagePainter.State.Error -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(16.dp),
                ) {
                    Text("Image didn't load", style = MaterialTheme.typography.titleSmall)
                    Text(
                        s.result.throwable.message ?: s.result.throwable.javaClass.simpleName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { attempt++ }) { Text("Retry") }
                }
                else -> Unit
            }
        }
        if (card.imageUrls.size > 1) {
            Text("Tap the image to flip", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun CardText(c: Card) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(c.name, style = MaterialTheme.typography.headlineMedium)
        c.manaCost?.let { ManaText(it, MaterialTheme.typography.titleLarge) }
        c.typeLine?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
        c.oracleText?.let { ManaText(it, MaterialTheme.typography.bodyLarge) }
        c.flavorText?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic) }
        statsLine(c)?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun AddToDeckDialog(
    decks: List<DeckSummary>,
    onPick: (deckId: Long, quantity: Int) -> Unit,
    onCreate: (name: String, quantity: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var quantity by remember { mutableIntStateOf(1) }
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to deck") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Copies", modifier = Modifier.weight(1f))
                    QuantityStepper(quantity, onChange = { quantity = (quantity + it).coerceIn(1, 99) }, minimum = 1)
                }
                if (decks.isNotEmpty()) {
                    Text("Choose a deck", style = MaterialTheme.typography.labelLarge)
                    LazyColumn(Modifier.heightIn(max = 220.dp)) {
                        items(decks, key = { it.id }) { d ->
                            Text(
                                "${d.name}  (${d.cardCount})",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(d.id, quantity) }
                                    .padding(vertical = 12.dp),
                            )
                        }
                    }
                    HorizontalDivider()
                }
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text("…or new deck name") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(newName, quantity) }, enabled = newName.isNotBlank()) {
                Text("Create & add")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(0.3f))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.7f))
    }
}

private fun statsLine(card: Card): String? = when {
    card.power != null && card.toughness != null -> "${card.power}/${card.toughness}"
    card.loyalty != null -> "Loyalty ${card.loyalty}"
    else -> null
}

private fun twoDecimals(value: Double) = String.format(Locale.UK, "%.2f", value)

private fun price(symbol: String, normal: String?, foil: String?): String {
    val parts = listOfNotNull(
        normal?.let { "$symbol$it" },
        foil?.let { "$symbol$it foil" },
    )
    return parts.joinToString("  ·  ").ifEmpty { "No price listed" }
}
