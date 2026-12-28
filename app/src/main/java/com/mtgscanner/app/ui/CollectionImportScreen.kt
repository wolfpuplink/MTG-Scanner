package com.mtgscanner.app.ui

import com.mtgscanner.app.data.Language
import com.mtgscanner.app.data.Condition
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.CollectionImport
import com.mtgscanner.app.data.db.FolderSummary
import com.mtgscanner.app.data.eurValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private const val MAX_FILE = 5 * 1024 * 1024

/** Null if the file can't be opened or is far too big for a list of cards. */
private suspend fun readFile(context: Context, file: Uri): String? = withContext(Dispatchers.IO) {
    try {
        context.contentResolver.openInputStream(file)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (out.size() <= MAX_FILE) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            out.toString("UTF-8").takeIf { out.size() <= MAX_FILE }
        }
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) {
        null
    }
}

/** Adds a list of cards to the collection. [folderId] is the box it was opened from, if any. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionImportScreen(folderId: Long?, library: LibraryViewModel, onBack: () -> Unit, onImported: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val folders by library.folders.collectAsStateWithLifecycle()
    // Not kept when Android closes the app, as a long list is more than it would hold on to.
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var read by remember { mutableStateOf<CollectionImport?>(null) }

    fun lookUp(list: suspend () -> String?) {
        busy = true
        error = null
        scope.launch {
            val found = list()
            val result = found?.let { library.readCollection(it) }
            when {
                found == null -> error = "That file couldn't be read. Choose a CSV or text file."
                result == null -> error = "Couldn't look the cards up. Check your connection and try again."
                result.cards.isEmpty() -> error = "No cards found in that list."
                else -> read = result
            }
            busy = false
        }
    }
    // Phones don't agree on what type a CSV file is.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) lookUp { readFile(context, file) }
    }
    BackHandler(read != null && !busy) { read = null }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Import cards") }, navigationIcon = { BackButton { if (read != null) read = null else onBack() } })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            val list = read
            if (list != null) {
                ImportPreview(list, folders.orEmpty(), folderId, busy) { box, newBox ->
                    busy = true
                    scope.launch { library.importCollection(list.cards, box, newBox); onImported() }
                }
                return@Column
            }
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Choose a CSV file exported from Moxfield, Archidekt, ManaBox, Dragon Shield, Deckbox or this app, or paste a list of cards.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Choose a file") }
                OutlinedTextField(
                    text, { text = it; error = null }, placeholder = { Text("4 Llanowar Elves\n1 Sol Ring (C21) 263 *F*\n24 Forest") },
                    modifier = Modifier.fillMaxWidth().weight(1f), enabled = !busy,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) Text("Looking the cards up. A big collection can take a minute or two.")
                Button(onClick = { lookUp { text } }, enabled = text.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Read list")
                }
            }
        }
    }
}

/** Shows what was found, and asks where it goes: a box, a new one, or neither. */
@Composable
internal fun ImportPreview(
    list: CollectionImport, folders: List<FolderSummary>, folderId: Long?, busy: Boolean, onImport: (folderId: Long?, newBox: String?) -> Unit,
) {
    val count = list.cards.sumOf { it.quantity }
    var box by remember { mutableStateOf(folderId) }
    var newBox by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    val place = newBox ?: folders.find { it.id == box }?.name ?: "Unsorted"
    Column(Modifier.fillMaxSize()) {
        ValuePanel(list.cards.sumOf { (it.card.eurValue(it.foil) ?: 0.0) * it.quantity }, "${cardCount(count)} · ${list.cards.distinctBy { it.card.id }.size} different")
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Put them in", style = MaterialTheme.typography.titleMedium)
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { open = true }) {
                    Text(place, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text("Unsorted") }, onClick = { open = false; box = null; newBox = null })
                    folders.forEach { f -> DropdownMenuItem(text = { Text(f.name) }, onClick = { open = false; box = f.id; newBox = null }) }
                    DropdownMenuItem(text = { Text("New box…") }, onClick = { open = false; naming = true })
                }
            }
        }
        Text(
            "They're added to the cards you already have, so importing the same list twice counts them twice.",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyColumn(Modifier.weight(1f)) {
            if (list.notFound.isNotEmpty()) item {
                val shown = list.notFound.take(20).joinToString() + if (list.notFound.size > 20) " and ${list.notFound.size - 20} more" else ""
                Text("Not found, so left out: $shown", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error)
            }
            items(list.corrected) { (typed, card) -> Text("Read “$typed” as $card", Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            items(list.cards, key = { "${it.card.id} ${it.foil} ${it.condition} ${it.language}" }) {
                CardRow(it.card, listOfNotNull(it.card.setLine(), Condition.of(it.condition)?.label, Language.of(it.language)?.label).joinToString(" · "), onClick = {}, price = it.card.eurValue(it.foil), foil = it.foil) {
                    Text("×${it.quantity}", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Button(
            onClick = { onImport(box?.takeIf { id -> newBox == null && folders.any { it.id == id } }, newBox) }, enabled = !busy,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) { Text(if (busy) "Adding…" else "Add ${cardCount(count)}") }
    }
    if (naming) NameDialog(
        title = "New box", initial = "", confirmLabel = "OK", fieldLabel = "Box name",
        onConfirm = { naming = false; newBox = it.trim() }, onDismiss = { naming = false },
    )
}
