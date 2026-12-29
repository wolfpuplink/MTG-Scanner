package com.mtgscanner.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.ScanSound
import com.mtgscanner.app.SoundLevel
import com.mtgscanner.app.ValueAlert
import com.mtgscanner.app.parseEur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private const val MAX_LEVELS = 8
private const val BEEP = "beep"
private const val NEW = "new"

@Composable
private fun soundName(sound: Uri): String {
    val context = LocalContext.current
    val own = ScanSound.of(sound)
    val name by produceState(own?.label.orEmpty(), sound) {
        value = own?.label ?: withContext(Dispatchers.IO) {
            runCatching { RingtoneManager.getRingtone(context, sound)?.getTitle(context) }.getOrNull()
        }.orEmpty().ifBlank { "Chosen sound" }
    }
    return name
}

/** What to play when a card is scanned, and when it's worth more. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoundSettings(alert: ValueAlert) {
    val settings by alert.settings.collectAsStateWithLifecycle()
    // What's open: the usual sound, a new amount, or the amount that's being changed.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    Toggle("Beep on every scan", null, settings.beep) { alert.update(settings.copy(beep = it)) }
    if (settings.beep) SoundRow("Every scan", settings.beepSound, { alert.play(settings.beepSound) }) { editing = BEEP }
    HorizontalDivider()
    Text("Valuable cards", style = MaterialTheme.typography.titleMedium)
    Text("They play their own sound instead. The highest amount a card reaches counts.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    settings.levels.forEach { level ->
        SoundRow("${formatEur(level.minimumEur)} or more", level.sound, { alert.play(level.sound) }) { editing = level.minimumEur.toString() }
    }
    if (settings.levels.size < MAX_LEVELS) OutlinedButton(onClick = { editing = NEW }) { Text("Add an amount") }
    HorizontalDivider()
    Toggle("Play when the phone is on silent", "Or on vibrate", settings.whenSilent) { alert.update(settings.copy(whenSilent = it)) }
    Text(
        "Sounds use your phone's media volume. Amounts are Cardmarket trend prices.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    editing?.let { what ->
        val old = settings.levels.find { it.minimumEur.toString() == what }
        if (what != BEEP && what != NEW && old == null) return@let
        ModalBottomSheet(onDismissRequest = { editing = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            if (what == BEEP) SoundContent(null, settings.beepSound, isNew = false, alert::play, onRemove = null) { _, sound ->
                alert.update(settings.copy(beepSound = sound)); editing = null
            } else {
                val start = old ?: SoundLevel(
                    listOf(5.0, 20.0, 50.0, 100.0).firstOrNull { e -> settings.levels.none { it.minimumEur == e } } ?: (settings.levels.last().minimumEur * 2),
                    (ScanSound.entries.drop(2) + ScanSound.DOUBLE).map { it.uri }.let { all -> all.firstOrNull { s -> settings.levels.none { it.sound == s } } ?: all.first() },
                )
                SoundContent(
                    start.minimumEur, start.sound, isNew = old == null, alert::play,
                    onRemove = if (old == null) null else ({ alert.update(settings.with(old, null)); editing = null }),
                ) { amount, sound -> alert.update(settings.with(old, SoundLevel(amount!!, sound))); editing = null }
            }
        }
    }
}

@Composable
internal fun Toggle(title: String, detail: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(on, onCheckedChange = null)
}

@Composable
private fun SoundRow(title: String, sound: Uri, onPlay: () -> Unit, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClickLabel = "Change", onClick = onClick), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
        Text(title)
        Text(soundName(sound), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
    IconButton(onClick = onPlay) { Icon(Icons.Filled.PlayArrow, contentDescription = "Play the sound for $title") }
}

/** Picks a sound, and the amount it's for unless [amount] is null. */
@Composable
internal fun SoundContent(
    amount: Double?, sound: Uri, isNew: Boolean, onPlay: (Uri) -> Unit, onRemove: (() -> Unit)?, onSave: (amount: Double?, sound: Uri) -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf(amount?.let { String.format(Locale.UK, "%.2f", it) }.orEmpty()) }
    var picked by rememberSaveable { mutableStateOf(sound) }
    // The last sound from the phone, so it can be gone back to.
    var phones by rememberSaveable { mutableStateOf(sound.takeIf { ScanSound.of(it) == null }) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.let { IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) }
        if (result.resultCode == Activity.RESULT_OK && uri != null) { picked = uri; phones = uri }
    }
    val parsed = parseEur(typed)
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 20.dp),
        Arrangement.spacedBy(8.dp),
    ) {
        Text(if (amount == null) "Sound for every scan" else if (isNew) "New amount" else "Change amount", style = MaterialTheme.typography.headlineSmall)
        if (amount != null) OutlinedTextField(
            typed, { typed = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Worth at least") }, prefix = { Text("€") }, isError = parsed == null,
            supportingText = if (parsed == null) ({ Text("Enter an amount above zero") }) else null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        Column {
            ScanSound.entries.forEach { SoundChoice(it.label, picked == it.uri) { picked = it.uri; onPlay(it.uri) } }
            phones?.let { uri -> SoundChoice(soundName(uri), picked == uri) { picked = uri; onPlay(uri) } }
        }
        OutlinedButton(onClick = {
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Scan sound")
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, phones)
            try {
                launcher.launch(intent)
            } catch (e: ActivityNotFoundException) {
                // A few phones have no sound picker. The app's own sounds still work.
            }
        }) { Text("Choose from your phone…") }
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
            if (onRemove != null) OutlinedButton(onClick = onRemove, Modifier.weight(1f)) { Text("Remove") }
            Button(onClick = { onSave(parsed, picked) }, Modifier.weight(1f), enabled = amount == null || parsed != null) { Text("Save") }
        }
    }
}

@Composable
private fun SoundChoice(label: String, on: Boolean, onPick: () -> Unit) = Row(
    Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = onPick).padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    RadioButton(on, onClick = null)
    Text(label)
}
