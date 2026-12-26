package com.mtgscanner.app.ui

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Card
import com.mtgscanner.app.BuildConfig
import androidx.compose.runtime.remember
import com.mtgscanner.app.AppLook
import com.mtgscanner.app.Brightness
import com.mtgscanner.app.Look
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.ValueAlert
import com.mtgscanner.app.parseEur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.mtgscanner.app.LookStyle
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(alert: ValueAlert, look: AppLook, onBack: () -> Unit, onAbout: () -> Unit = {}) {
    val context = LocalContext.current
    val settings by alert.settings.collectAsStateWithLifecycle()
    var amount by rememberSaveable { mutableStateOf(String.format(Locale.UK, "%.2f", settings.minimumEur)) }
    val soundName by produceState("", settings.sound) {
        value = withContext(Dispatchers.IO) {
            runCatching { RingtoneManager.getRingtone(context, settings.sound)?.getTitle(context) }.getOrNull()
        }.orEmpty().ifBlank { "Chosen sound" }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val picked = result.data?.let {
            IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        }
        if (result.resultCode == Activity.RESULT_OK && picked != null) alert.update(settings.copy(sound = picked))
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).readable().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { LookSettings(look) } }
            Section { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text("Valuable card sound", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Play a sound when you scan a card worth a set amount or more.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = settings.enabled, onCheckedChange = { alert.update(settings.copy(enabled = it)) })
            }
            if (settings.enabled) {
                val invalid = parseEur(amount) == null
                OutlinedTextField(
                    value = amount,
                    onValueChange = { text ->
                        amount = text
                        parseEur(text)?.let { alert.update(settings.copy(minimumEur = it)) }
                    },
                    label = { Text("Worth at least") },
                    prefix = { Text("€") },
                    isError = invalid,
                    supportingText = if (invalid) {
                        { Text("Enter an amount above zero. Still using ${formatEur(settings.minimumEur)}.") }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Column {
                    Text("Sound", style = MaterialTheme.typography.labelLarge)
                    Text(soundName)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = {
                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Valuable card sound")
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, settings.sound)
                        try {
                            picker.launch(intent)
                        } catch (e: ActivityNotFoundException) {
                            // A few phones have no sound picker. The default sound still works.
                        }
                    }) { Text("Choose sound") }
                    OutlinedButton(onClick = alert::play) { Text("Test") }
                }
                Text(
                    "Uses the Cardmarket trend price, and your phone's notification volume. " +
                        "It stays quiet when the phone is on silent.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            } }
            Card(onClick = onAbout, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("About ScryWolf", style = MaterialTheme.typography.titleMedium)
                        Text("Version, sources and credits", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                }
            }
        }
    }
}

/** What the app is made from. The licences of the icons and fonts ask for their makers to be named. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) = Scaffold(
    topBar = { TopAppBar(title = { Text("About") }, navigationIcon = { BackButton(onBack) }) },
) { padding ->
    Column(
        Modifier.padding(padding).verticalScroll(rememberScrollState()).readable().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section("ScryWolf") { Text("Version ${BuildConfig.VERSION_NAME}") }
        Section("Cards and prices") {
            Text("Cards, pictures and Cardmarket prices come from Scryfall. Deck suggestions come from EDHREC, and combos from Commander Spellbook.")
        }
        Section("Icons") {
            Text("By Lorc, Delapouite, Caro Asercion, Faithtoken and Sbed, from game-icons.net (CC BY 3.0). Used in Iron Hall, Moonlit Wolf and Star Atlas.")
        }
        Section("Fonts") {
            Text("Grenze Gotisch, Spectral, and changed versions of Cinzel and Cinzel Decorative (SIL Open Font License).")
        }
        Text(
            "ScryWolf is made by fans and isn't connected to Wizards of the Coast. Magic: The Gathering and its cards belong to them.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The theme's colour, and light or dark. The page itself shows what it looks like. */
@Composable
private fun LookSettings(settings: AppLook) {
    val look by settings.look.collectAsStateWithLifecycle()
    val own = Color(0xFF0B8A77)
    Text("Look", style = MaterialTheme.typography.titleMedium)
    LookStyle.entries.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { style -> StyleCard(style, look.style == style, Modifier.weight(1f)) { settings.update(look.copy(style = style)) } }
        }
    }
    if (look.style != LookStyle.CLASSIC) return Text(
        "This look is always dark and has colours of its own. For your own colours, choose Classic.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text("Theme colour", style = MaterialTheme.typography.titleMedium)
    THEMES.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { (name, theme) ->
                val picked = look.hue == theme.hue && look.grey == theme.grey
                Column(
                    Modifier.weight(1f).selectable(picked, role = Role.RadioButton) { settings.update(look.copy(hue = theme.hue, grey = theme.grey)) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(48.dp)
                            .then(if (picked) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .padding(6.dp).background(own.themed(theme), CircleShape),
                    )
                    Text(name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                }
            }
        }
    }
    Column {
        Text("Or slide to any colour", style = MaterialTheme.typography.labelLarge)
        Box(contentAlignment = Alignment.Center) {
            val wheel = remember { Brush.horizontalGradient((0..360 step 20).map { own.themed(Look(hue = it % 360)) }) }
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(12.dp).background(wheel, CircleShape))
            Slider(
                (look.hue ?: OWN_HUE).toFloat(), { settings.update(look.copy(hue = it.toInt().coerceIn(0, 359), grey = false)) }, valueRange = 0f..359f,
                colors = SliderDefaults.colors(activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent),
                modifier = Modifier.semantics { contentDescription = "Theme colour" },
            )
        }
    }
    Text("Brightness", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Brightness.entries.forEach {
            FilterChip(look.brightness == it, onClick = { settings.update(look.copy(brightness = it)) }, label = { Text(it.label) })
        }
    }
}

/** A look to pick, shown as it is. */
@Composable
private fun StyleCard(style: LookStyle, picked: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val ring = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outlineVariant
    Box(modifier.border(if (picked) 3.dp else 1.dp, if (picked) ring else outline, RoundedCornerShape(16.dp)).padding(6.dp)) {
        AppTheme(Look(style = style)) {
            Box(
                Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(11.dp)).background(if (style == LookStyle.CLASSIC) FoilBrush else InkBrush).tileArt(0)
                    .selectable(picked, role = Role.RadioButton, onClick = onPick),
            ) {
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = 0.85f)))))
                Text(
                    style.label, Modifier.align(Alignment.BottomStart).padding(12.dp), style = MaterialTheme.typography.titleLarge, color = OnInk,
                    fontSize = MaterialTheme.typography.titleLarge.fontSize * 0.8f, maxLines = 1,
                )
            }
        }
    }
}
