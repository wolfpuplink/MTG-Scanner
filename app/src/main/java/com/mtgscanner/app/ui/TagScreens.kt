package com.mtgscanner.app.ui

import com.mtgscanner.app.data.Language
import com.mtgscanner.app.data.Condition
import com.mtgscanner.app.data.CardExtras
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.TagStatus
import com.mtgscanner.app.data.COLOURLESS
import com.mtgscanner.app.data.CardFilter
import com.mtgscanner.app.data.CardTag
import com.mtgscanner.app.data.DECK_TAGS
import com.mtgscanner.app.data.RARITIES
import com.mtgscanner.app.data.TYPES

private val COLOURS = listOf(
    'W' to "White", 'U' to "Blue", 'B' to "Black", 'R' to "Red", 'G' to "Green", COLOURLESS to "Colourless",
)

private fun <T> Set<T>.toggle(item: T) = if (item in this) this - item else this + item

@Composable
internal fun FilterContent(
    filter: CardFilter,
    /** Copies that fit. */
    matching: Int,
    tagStatus: TagStatus,
    onChange: (CardFilter) -> Unit,
    onDownloadTags: () -> Unit,
    /** Chooses the order. */
    sort: (@Composable () -> Unit)? = null,
    onDone: (() -> Unit)? = null,
    /** What the owner noted about the cards there are to choose from. */
    extras: Collection<CardExtras> = emptyList(),
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .navigationBarsPadding().padding(bottom = 20.dp),
    ) {
        if (onDone != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (sort == null) "" else "Sort by", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Button(onClick = onDone) { Text("Done") }
        }
        sort?.invoke()
        Row(Modifier.padding(top = if (sort == null) 0.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Filter", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Text("${cardCount(matching)} fit", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { onChange(CardFilter()) }, enabled = filter.count > 0) { Text("Clear") }
        }
        Chips("Colour") {
            COLOURS.forEach { (letter, label) ->
                Chip(label, letter in filter.colours) { onChange(filter.copy(colours = filter.colours.toggle(letter))) }
            }
            Chip("Multicolour only", filter.multicolour) { onChange(filter.copy(multicolour = !filter.multicolour)) }
        }
        Chips("Mana value") {
            (0..7).forEach { value ->
                Chip(if (value == 7) "7+" else "$value", value in filter.manaValues) {
                    onChange(filter.copy(manaValues = filter.manaValues.toggle(value)))
                }
            }
        }
        Chips("Type") {
            (listOf("Legendary") + TYPES).forEach { type ->
                Chip(type, type in filter.types) { onChange(filter.copy(types = filter.types.toggle(type))) }
            }
        }
        Chips("What it does") {
            CardTag.entries.forEach { tag ->
                Chip(tag.label, tag in filter.tags) { onChange(filter.copy(tags = filter.tags.toggle(tag))) }
            }
        }
        when {
            tagStatus.updating -> Note("Downloading card tags…")
            !tagStatus.ready -> {
                Note(tagStatus.error ?: "Card tags download by themselves on Wi-Fi, about 6 MB. Until then few cards have any.")
                OutlinedButton(onClick = onDownloadTags) { Text("Download now") }
            }
        }
        Chips("Rarity and finish") {
            RARITIES.forEach { rarity ->
                Chip(rarity, rarity in filter.rarities) { onChange(filter.copy(rarities = filter.rarities.toggle(rarity))) }
            }
            Chip("Foil", filter.foil) { onChange(filter.copy(foil = !filter.foil)) }
        }
        // Only those in use, and any that are on so that they can be turned off.
        val labels = remember(extras, filter.labels) { (extras.flatMap { it.labels } + filter.labels).distinct().sortedBy { it.lowercase() } }
        if (labels.isNotEmpty()) Chips("Your labels") {
            labels.forEach { Chip(it, it in filter.labels) { onChange(filter.copy(labels = filter.labels.toggle(it))) } }
        }
        val conditions = remember(extras, filter.conditions) { (extras.flatMap { e -> e.details.map { it.condition } } + filter.conditions).toSet() }
        val languages = remember(extras, filter.languages) { (extras.flatMap { e -> e.details.map { it.language } } + filter.languages).toSet() }
        if (conditions.any { it.isNotEmpty() }) Chips("Condition") {
            Condition.entries.filter { it.name in conditions }.forEach { Chip(it.label, it.name in filter.conditions) { onChange(filter.copy(conditions = filter.conditions.toggle(it.name))) } }
        }
        if (languages.any { it.isNotEmpty() }) Chips("Language") {
            Language.entries.filter { it.code in languages }.forEach { Chip(it.label, it.code in filter.languages) { onChange(filter.copy(languages = filter.languages.toggle(it.code))) } }
        }
    }
}

@Composable
internal fun DeckTagsContent(tags: List<String>, suggested: List<String>, onChange: (List<String>) -> Unit) {
    var own by remember { mutableStateOf("") }
    fun toggle(tag: String) = onChange(if (tag in tags) tags - tag else tags + tag)
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            .navigationBarsPadding().imePadding().padding(bottom = 20.dp),
    ) {
        Text("Deck tags", style = MaterialTheme.typography.headlineSmall)
        if (suggested.isNotEmpty()) Chips("Fits this deck's cards") {
            suggested.forEach { Chip(it, it in tags) { toggle(it) } }
        }
        Chips(if (suggested.isEmpty()) "Choose any" else "All") {
            ((tags - DECK_TAGS.toSet()) + (DECK_TAGS - suggested.toSet())).forEach { Chip(it, it in tags) { toggle(it) } }
        }
        Row(
            Modifier.padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = own,
                onValueChange = { own = it },
                singleLine = true,
                label = { Text("Your own tag") },
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onChange(tags + own.trim()); own = "" }, enabled = own.isNotBlank()) { Text("Add") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Chips(title: String, chips: @Composable () -> Unit) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
}

@Composable
internal fun Chip(label: String, selected: Boolean, onClick: () -> Unit) =
    FilterChip(selected, onClick, label = { Text(label) })

@Composable
private fun Note(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(vertical = 4.dp),
)
