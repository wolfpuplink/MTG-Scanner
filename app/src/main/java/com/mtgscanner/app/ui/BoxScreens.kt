package com.mtgscanner.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.background
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.BoxesViewModel
import com.mtgscanner.app.PriceStatus
import com.mtgscanner.app.data.BoxProduct
import com.mtgscanner.app.data.db.Pack
import com.mtgscanner.app.data.db.PackSummary
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.search
import kotlinx.coroutines.flow.flowOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MAX_PACKS = 200

fun Pack.label(): String = (if (topper) "Box topper " else "Pack ") + number

private fun cards(count: Int) = if (count == 1) "1 card" else "$count cards"
private fun packs(count: Int) = if (count == 1) "1 pack" else "$count packs"

@Composable
internal fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
}

// ---------------- Opened boxes ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxesScreen(vm: BoxesViewModel, onBack: () -> Unit, onNewBox: () -> Unit, onOpenBox: (Long) -> Unit) {
    val boxes by vm.boxes.collectAsStateWithLifecycle()
    val prices by vm.priceStatus.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Booster boxes") }, navigationIcon = { BackButton(onBack) }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewBox,
                icon = { Icon(Icons.Filled.Add, contentDescription = "Open a box") },
                text = { Text("Open a box") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            PriceStatusRow(prices, onUpdate = vm::updatePrices)
            val list = boxes
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState(
                    "No boxes yet",
                    "Tap “Open a box” and pick yours. You get one folder per booster pack to scan into.",
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(list, key = { it.box.id }) { b ->
                        Card(onClick = { onOpenBox(b.box.id) }, shape = MaterialTheme.shapes.large) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(b.box.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        formatEur(b.value),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.secondary,
                                    )
                                }
                                FoilProgress(b.openedCount / b.packCount.coerceAtLeast(1).toFloat())
                                Text(
                                    "${b.openedCount} of ${packs(b.packCount)} opened · ${cards(b.cardCount)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PriceStatusRow(status: PriceStatus, onUpdate: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            when {
                status.updating -> "Updating Cardmarket prices…"
                status.error != null -> "Price update failed: ${status.error}"
                status.updatedAt != null -> "Cardmarket prices from " +
                    SimpleDateFormat("d MMM, HH:mm", Locale.UK).format(Date(status.updatedAt))
                else -> "Cardmarket price guide not downloaded yet"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (status.error != null) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (status.updating) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else IconButton(onClick = onUpdate) {
                Icon(Icons.Filled.Refresh, contentDescription = "Update Cardmarket prices")
            }
        }
    }
}

// ---------------- Choosing a box ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewBoxScreen(vm: BoxesViewModel, onBack: () -> Unit, onCreated: (Long) -> Unit) {
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf<BoxProduct?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Which box?") }, navigationIcon = { BackButton(onBack) })
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Set name or code, e.g. MKM") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            val all = catalog
            if (all == null) Loading()
            else LazyColumn {
                items(all.search(query), key = { it.name }) { box ->
                    ProductRow(
                        box.name,
                        listOfNotNull(
                            packs(box.packs),
                            if (box.toppers > 0) "${box.toppers} box topper" + (if (box.toppers > 1) "s" else "") else null,
                            box.released.take(4).ifEmpty { null },
                        ).joinToString(" · "),
                    ) { chosen = box }
                }
                item {
                    ProductRow("Loose boosters", "Packs bought one at a time. Add more as you go.") {
                        chosen = BoxProduct("Loose boosters", "", "", 1, 0, null)
                    }
                }
                item {
                    ProductRow("My box isn't listed", "Type its name and number of packs.") {
                        chosen = BoxProduct("", "", "", 36, 0, null)
                    }
                }
            }
        }
    }

    chosen?.let { box ->
        ConfirmBoxDialog(
            box = box,
            onConfirm = { name, setCode, packCount ->
                chosen = null
                vm.createBox(name, setCode, box.cardmarketId, packCount, box.toppers, onCreated)
            },
            onDismiss = { chosen = null },
        )
    }
}

@Composable
private fun ProductRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HorizontalDivider()
}

@Composable
private fun ConfirmBoxDialog(
    box: BoxProduct,
    onConfirm: (name: String, setCode: String?, packs: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(box.name) }
    var setCode by remember { mutableStateOf(box.setCode) }
    var packText by remember { mutableStateOf(box.packs.toString()) }
    val packCount = packText.toIntOrNull()?.takeIf { it in 1..MAX_PACKS }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create pack folders") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") })
                // Known boxes already have their set; it only needs typing for the others.
                if (box.setCode.isEmpty()) {
                    OutlinedTextField(
                        setCode,
                        { setCode = it.trim().uppercase() },
                        singleLine = true,
                        label = { Text("Set code (optional)") },
                        supportingText = { Text("Helps the scanner find the right printing") },
                    )
                }
                OutlinedTextField(
                    packText,
                    { packText = it },
                    singleLine = true,
                    label = { Text("Booster packs") },
                    isError = packCount == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (box.toppers > 0) Text("Plus a folder for each box topper (${box.toppers}).")
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, setCode.ifEmpty { null }, packCount ?: 1) },
                enabled = name.isNotBlank() && packCount != null,
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------------- One box: its pack folders ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxDetailScreen(boxId: Long, vm: BoxesViewModel, onBack: () -> Unit, onOpenPack: (Long) -> Unit) {
    val boxFlow = remember(boxId) { vm.box(boxId) }
    val packsFlow = remember(boxId) { vm.packs(boxId) }
    val summary by boxFlow.collectAsStateWithLifecycle(initialValue = null)
    val packList by packsFlow.collectAsStateWithLifecycle(initialValue = null)
    val sealedId = summary?.box?.cardmarketId
    val sealedFlow = remember(sealedId) { sealedId?.let(vm::price) ?: flowOf(null) }
    val sealed by sealedFlow.collectAsStateWithLifecycle(initialValue = null)
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(summary?.box?.name ?: "", maxLines = 2, style = MaterialTheme.typography.titleMedium) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = { vm.addPack(boxId) }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add a pack")
                    }
                    IconButton(onClick = { renaming = true }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Rename box")
                    }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete box")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            summary?.let { s ->
                ValuePanel(
                    s.value,
                    "${s.openedCount} of ${packs(s.packCount)} opened · ${cards(s.cardCount)}",
                    note = (sealed?.trend ?: sealed?.avg30 ?: sealed?.low)
                        ?.let { "Sealed box on Cardmarket: ${formatEur(it)}" },
                    progress = s.openedCount / s.packCount.coerceAtLeast(1).toFloat(),
                )
            }
            val list = packList
            if (list == null) Loading()
            else LazyVerticalGrid(
                columns = GridCells.Adaptive(96.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(list, key = { it.pack.id }) { PackFolder(it, onClick = { onOpenPack(it.pack.id) }) }
            }
        }
    }

    if (renaming) {
        NameDialog(
            title = "Rename box",
            initial = summary?.box?.name.orEmpty(),
            confirmLabel = "Save",
            fieldLabel = "Box name",
            onConfirm = { vm.renameBox(boxId, it); renaming = false },
            onDismiss = { renaming = false },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete “${summary?.box?.name.orEmpty()}”?",
            body = "Its pack folders are deleted. The cards stay in your collection.",
            confirmLabel = "Delete",
            onConfirm = {
                confirmDelete = false
                vm.deleteBox(boxId)
                onBack()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Shaped like a booster: sealed in foil until something has been scanned into it. */
@Composable
private fun PackFolder(pack: PackSummary, onClick: () -> Unit) {
    val opened = pack.cardCount > 0
    val label = pack.pack.label()
    Column(
        Modifier
            .fillMaxWidth()
            .aspectRatio(0.74f)
            .clip(if (opened) OpenedPackShape else SealedPackShape)
            .background(if (opened) SolidColor(MaterialTheme.colorScheme.surfaceContainerHighest) else FoilBrush)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val colour = if (opened) MaterialTheme.colorScheme.onSurface else Ink
        if (pack.pack.topper) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = colour, textAlign = TextAlign.Center)
        } else {
            Text("Pack", style = MaterialTheme.typography.labelMedium, color = colour)
            Text(
                "${pack.pack.number}",
                style = MaterialTheme.typography.displaySmall,
                color = colour,
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
        if (opened) {
            Text(
                formatEur(pack.value),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.secondary,
            )
            Text(cards(pack.cardCount), style = MaterialTheme.typography.bodySmall, color = colour)
        } else {
            Text("Unopened", style = MaterialTheme.typography.bodySmall, color = colour)
        }
    }
}

/** A wrapper with crimped, zigzag ends. An opened one has lost its top crimp and curls at the tear. */
private fun packShape(opened: Boolean) = GenericShape { size, _ ->
    val teeth = 12
    val step = size.width / teeth
    val depth = step * 0.55f
    if (opened) {
        moveTo(0f, depth * 3)
        cubicTo(size.width * 0.3f, depth * 0.2f, size.width * 0.6f, depth * 4.5f, size.width, depth * 1.2f)
    } else {
        moveTo(0f, depth)
        repeat(teeth) {
            lineTo(step * (it + 0.5f), 0f)
            lineTo(step * (it + 1), depth)
        }
    }
    lineTo(size.width, size.height - depth)
    repeat(teeth) {
        lineTo(size.width - step * (it + 0.5f), size.height)
        lineTo(size.width - step * (it + 1), size.height - depth)
    }
    close()
}
private val SealedPackShape = packShape(opened = false)
private val OpenedPackShape = packShape(opened = true)

// ---------------- One pack: its cards ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackDetailScreen(
    packId: Long,
    vm: BoxesViewModel,
    onBack: () -> Unit,
    onScan: () -> Unit,
    onOpenCard: (String) -> Unit,
) {
    val packFlow = remember(packId) { vm.pack(packId) }
    val cardsFlow = remember(packId) { vm.packCards(packId) }
    val summary by packFlow.collectAsStateWithLifecycle(initialValue = null)
    val pulled by cardsFlow.collectAsStateWithLifecycle(initialValue = null)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(summary?.pack?.label() ?: "")
                        Text(summary?.boxName ?: "", maxLines = 1, style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = { BackButton(onBack) },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onScan,
                icon = { Icon(Icons.Filled.CameraAlt, contentDescription = "Scan cards") },
                text = { Text("Scan cards") },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val list = pulled
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState("Nothing scanned yet", "Tap “Scan cards” and show each card to the camera.")
                else -> {
                    summary?.let { ValuePanel(it.value, cards(it.cardCount)) }
                    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                        items(list, key = { it.packCardId }) { item ->
                            val c = item.card
                            CardRow(
                                c,
                                c.setLine(),
                                onClick = { onOpenCard(c.id) },
                                price = c.eurValue(item.foil),
                                // The Foil chip already says so.
                            ) {
                                FilterChip(
                                    selected = item.foil,
                                    onClick = { vm.setFoil(item.packCardId, !item.foil) },
                                    label = { Text("Foil") },
                                )
                                IconButton(onClick = { vm.removeFromPack(item.packCardId) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove ${c.name}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
