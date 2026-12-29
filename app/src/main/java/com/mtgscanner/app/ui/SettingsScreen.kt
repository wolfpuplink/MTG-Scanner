package com.mtgscanner.app.ui

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Card
import com.mtgscanner.app.BuildConfig
import androidx.compose.runtime.remember
import com.mtgscanner.app.AppLook
import com.mtgscanner.app.AccountManager
import com.mtgscanner.app.NewsKind
import android.content.Intent
import android.provider.Settings
import androidx.compose.material3.Button
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mtgscanner.app.ScanTimes
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.ValueAlert
import com.mtgscanner.app.LookStyle
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(alert: ValueAlert, look: AppLook, account: AccountManager? = null, onBack: () -> Unit, onAbout: () -> Unit = {}) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).readable().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { LookSettings(look) } }
            Section("Scan sounds") { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { SoundSettings(alert) } }
            if (account != null) NotificationSettings(account)
            Section("Scan speed") {
                val context = LocalContext.current
                var on by remember { mutableStateOf(ScanTimes.shown(context)) }
                Toggle("Show scan times", "Under the scan buttons, for finding out what's slow", on) { on = it; ScanTimes.show(context, it) }
            }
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

/** Which news from friends to be told about. */
@Composable
private fun NotificationSettings(account: AccountManager) {
    val login by account.state.collectAsStateWithLifecycle()
    if (login.email == null) return
    val context = LocalContext.current
    val on by account.news.on.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(account.news.allowed()) }
    // They may have been turned on in Android's settings.
    LifecycleResumeEffect(Unit) { allowed = account.news.allowed(); onPauseOrDispose { } }
    Section("Notifications") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (allowed) {
                NewsKind.entries.forEach { kind -> Toggle(kind.label, null, kind in on) { account.news.set(kind, it) } }
                if (!account.news.pushed) Text(
                    "While ScryWolf is closed, your phone checks about every 15 minutes, so they can come a little late.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text("Find out about friend requests, game invitations, and ratings and comments on your decks.")
                Button(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Turn on notifications") }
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
