package com.mtgscanner.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.data.db.CardWithQuantity
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.data.totalCount
import com.mtgscanner.app.data.totalEur

/** The Folders part of the Collection tab. */
@Composable
internal fun FolderList(library: LibraryViewModel, onOpenFolder: (Long) -> Unit) {
    val folders by library.folders.collectAsStateWithLifecycle()
    val list = folders
    when {
        list == null -> Loading()
        list.isEmpty() -> EmptyState(
            "No folders yet",
            "Make one for each binder or box you keep cards in. Cards in folders still count in your collection.",
        )
        else -> LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(list, key = { it.id }) { f ->
                ArtTile(
                    f.name, "${cardCount(f.cardCount)} · ${formatEur(f.value)}", f.coverUrl, f.coverArtist,
                    onClick = { onOpenFolder(f.id) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(
    folderId: Long,
    library: LibraryViewModel,
    onBack: () -> Unit,
    onOpenCard: (String) -> Unit,
    onAddCards: () -> Unit,
) {
    val folderFlow = remember(folderId) { library.folder(folderId) }
    val cardsFlow = remember(folderId) { library.folderCards(folderId) }
    val folder by folderFlow.collectAsStateWithLifecycle(initialValue = null)
    val cards by cardsFlow.collectAsStateWithLifecycle(initialValue = null)
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(folder?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { renaming = true }) {
                        Icon(Icons.Filled.Edit, contentDescription = "Rename folder")
                    }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete folder")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddCards,
                icon = { Icon(Icons.Filled.Add, contentDescription = "Add cards") },
                text = { Text("Add cards") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            val list = cards
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState(
                    "This folder is empty",
                    "Tap “Add cards” to choose from your collection, or pick this folder under “To” on the Scan tab.",
                )
                else -> {
                    ValuePanel(totalEur(list), cardCount(totalCount(list)))
                    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                        items(list, key = { "${it.card.id} ${it.foil}" }) { item ->
                            CardRow(
                                item.card,
                                item.card.setLine(),
                                onClick = { onOpenCard(item.card.id) },
                                price = item.card.eurValue(item.foil),
                                foil = item.foil,
                            ) {
                                QuantityStepper(
                                    item.quantity,
                                    onChange = { library.changeFolder(folderId, item.card.id, item.foil, it) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (renaming) {
        NameDialog(
            title = "Rename folder",
            initial = folder?.name.orEmpty(),
            confirmLabel = "Save",
            onConfirm = { library.renameFolder(folderId, it); renaming = false },
            onDismiss = { renaming = false },
            fieldLabel = "Folder name",
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete “${folder?.name.orEmpty()}”?",
            body = "The cards stay in your collection.",
            confirmLabel = "Delete",
            onConfirm = { confirmDelete = false; library.deleteFolder(folderId); onBack() },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Picks cards from the collection that aren't in a folder yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToFolderScreen(folderId: Long, library: LibraryViewModel, onDone: () -> Unit) {
    val folderFlow = remember(folderId) { library.folder(folderId) }
    val folder by folderFlow.collectAsStateWithLifecycle(initialValue = null)
    val cards by library.outsideFolders.collectAsStateWithLifecycle(initialValue = null)
    var filter by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    fun key(item: CardWithQuantity) = "${item.card.id} ${item.foil}"
    fun toggle(item: CardWithQuantity) {
        picked = if (key(item) in picked) picked - key(item) else picked + key(item)
    }

    val list = cards
    val shown = list.orEmpty().filter {
        filter.isBlank() || it.card.name.contains(filter.trim(), ignoreCase = true) ||
            it.card.setCode.equals(filter.trim(), ignoreCase = true)
    }
    val chosen = list.orEmpty().filter { key(it) in picked }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add to ${folder?.name.orEmpty()}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (shown.isNotEmpty()) {
                        val all = shown.map(::key).toSet()
                        val every = picked.containsAll(all)
                        TextButton(onClick = { picked = if (every) picked - all else picked + all }) {
                            Text(if (every) "Select none" else "Select all")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (chosen.isNotEmpty()) Button(
                onClick = { library.addToFolder(folderId, chosen); onDone() },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) { Text("Add ${cardCount(totalCount(chosen))}") }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            when {
                list == null -> Loading()
                list.isEmpty() -> EmptyState(
                    "Nothing to add",
                    "Every card in your collection is already in a folder.",
                )
                else -> {
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        singleLine = true,
                        placeholder = { Text("Card name or set code") },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                    LazyColumn {
                        items(shown, key = ::key) { item ->
                            CardRow(
                                item.card,
                                item.card.setLine() + if (item.quantity > 1) " · ×${item.quantity}" else "",
                                onClick = { toggle(item) },
                                price = item.card.eurValue(item.foil),
                                foil = item.foil,
                            ) {
                                Checkbox(
                                    checked = key(item) in picked,
                                    onCheckedChange = { toggle(item) },
                                    modifier = Modifier.semantics { contentDescription = "Select ${item.card.name}" },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
