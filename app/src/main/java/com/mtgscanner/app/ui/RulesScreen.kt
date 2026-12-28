package com.mtgscanner.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.RulesStore
import com.mtgscanner.app.data.Rule
import com.mtgscanner.app.data.RuleBook
import com.mtgscanner.app.data.RuleHit
import com.mtgscanner.app.data.RuleSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(rules: RulesStore, onBack: () -> Unit) =
    Scaffold(topBar = { TopAppBar(title = { Text("Rules") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) { RulesContent(rules) }
    }

/** Searches Magic's rules, or looks through them by chapter. */
@Composable
internal fun RulesContent(rules: RulesStore) {
    val state by rules.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { rules.open() }
    val scope = rememberCoroutineScope()
    val book = state.book
    if (book != null) return Book(book)
    if (!state.failed) return Loading()
    Column(Modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Text("Couldn't download the rules. You need a connection the first time, and after that they work without one.")
        Button(onClick = { scope.launch { rules.open() } }) { Text("Try again") }
    }
}

@Composable
private fun Book(book: RuleBook) {
    var text by rememberSaveable { mutableStateOf("") }
    // The rule or section that's open, by its number.
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // What was found, with what it was found for.
    val hits by produceState<Pair<String, List<RuleHit>>?>(null, text) {
        if (text.trim().length < 2) { value = null; return@produceState }
        delay(150)
        value = text to withContext(Dispatchers.Default) { book.search(text) }
    }
    // Kept while a section is open, so going back finds the same place.
    val place = rememberLazyListState()
    LaunchedEffect(hits?.first) { if (open == null) place.scrollToItem(0) }
    val section = open?.let(book::section)
    if (section != null) {
        BackHandler { open = null }
        return SectionPage(section, open!!) { open = null }
    }
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize().readable()) {
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), singleLine = true,
            placeholder = { Text("A word or number, such as trample") }, leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = if (text.isEmpty()) null else ({ IconButton(onClick = { text = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear") } }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        val found = hits
        when {
            text.trim().length < 2 -> Chapters(book) { open = it }
            found == null -> Loading()
            found.second.isEmpty() -> if (found.first == text) EmptyState("Nothing found", "Try fewer words, or how the rules would put it.") else Loading()
            else -> LazyColumn(state = place, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(found.second) { hit -> Hit(hit, onOpen = { focus.clearFocus(); open = it }) }
            }
        }
    }
}

@Composable
private fun Hit(hit: RuleHit, onOpen: (String) -> Unit) = when (hit) {
    is RuleHit.Glossary -> Section {
        Text(hit.term.name, style = MaterialTheme.typography.titleMedium)
        ManaText(hit.term.text, MaterialTheme.typography.bodyMedium)
        hit.term.rule?.let { TextButton(onClick = { onOpen(it) }) { Text("Read rule $it") } }
        Unit
    }
    is RuleHit.InRules -> Section(modifier = Modifier.clickable(onClickLabel = "Read the section") { onOpen(hit.rule.number) }) {
        Text("${hit.rule.number} · ${hit.section.title}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        ManaText(hit.rule.text, MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Chapters(book: RuleBook, onOpen: (String) -> Unit) {
    var unfolded by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        book.chapters.forEach { chapter ->
            val shown = unfolded == chapter.number
            item(chapter.number) {
                Row(Modifier.fillMaxWidth().clickable { unfolded = if (shown) null else chapter.number }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${chapter.number}. ${chapter.title}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Icon(if (shown) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
                }
                HorizontalDivider()
            }
            if (shown) items(chapter.sections, key = { it.number }) {
                Text("${it.number}. ${it.title}", Modifier.fillMaxWidth().clickable { onOpen(it.number) }.padding(start = 32.dp, end = 16.dp, top = 12.dp, bottom = 12.dp))
            }
        }
        item("source") {
            Text(
                "Magic's Comprehensive Rules" + book.effective?.let { ", effective $it" }.orEmpty() + ". © Wizards of the Coast.",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** One section, at the rule numbered [at]. */
@Composable
private fun SectionPage(section: RuleSection, at: String, onClose: () -> Unit) = Column(Modifier.fillMaxSize().readable()) {
    TextButton(onClick = onClose, Modifier.padding(horizontal = 4.dp)) { Text("Back to the search") }
    Text(
        "${section.number}. ${section.title}", Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp), style = MaterialTheme.typography.headlineSmall,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    val start = section.rules.indexOfFirst { it.number == at }.coerceAtLeast(0)
    LazyColumn(state = rememberLazyListState(start), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items(section.rules, key = { it.number }) { RuleText(it, marked = it.number == at) }
    }
}

@Composable
private fun RuleText(rule: Rule, marked: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(rule.number, style = MaterialTheme.typography.labelLarge, fontWeight = if (marked) FontWeight.Bold else null, color = MaterialTheme.colorScheme.primary)
    ManaText(rule.text, if (marked) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
    rule.examples.forEach { ManaText("Example: $it", MaterialTheme.typography.bodySmall) }
}
