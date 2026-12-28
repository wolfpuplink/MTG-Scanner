package com.mtgscanner.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.AccountManager
import com.mtgscanner.app.AccountState
import com.mtgscanner.app.MAX_FRIEND_NAME
import com.mtgscanner.app.sync.FirstSync
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Firebase accepts six, which is too easy to guess. */
private const val MIN_PASSWORD = 8

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(account: AccountManager, onBack: () -> Unit) {
    val state by account.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { TopAppBar(title = { Text("Account") }, navigationIcon = { BackButton(onBack) }) },
    ) { padding ->
        Column(
            Modifier.padding(padding).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState()).readable().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.email == null) LogInContent(state, account::logIn, account::signUp, account::resetPassword)
            else LoggedInContent(state, account::choose, account::syncNow, account::logOut, account::empty, account::deleteAccount)
        }
    }
}

@Composable
private fun Messages(state: AccountState) {
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
}

@Composable
internal fun LogInContent(
    state: AccountState, onLogIn: (String, String) -> Unit, onSignUp: (String, String, String) -> Unit, onReset: (String) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var email by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    // Not saved, so that it never leaves memory.
    var password by remember { mutableStateOf("") }
    val creating = tab == 1
    Text(
        "An account keeps your collection, decks, boxes, scan sessions, players and results safe online, " +
            "and brings them along to any phone you log in on.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(Modifier.onSwipe { tab = (tab + it).coerceIn(0, 1) }, verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Tabs(listOf("Log in", "Create account"), tab, onPick = { tab = it })
    if (creating) OutlinedTextField(
        name, { name = it.take(MAX_FRIEND_NAME) }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth(),
        supportingText = { Text("What friends see. They never see your email.") }, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words),
    )
    OutlinedTextField(
        email, { email = it }, singleLine = true, label = { Text("Email") }, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email),
    )
    PasswordField(password, { password = it }, hint = if (creating) "At least $MIN_PASSWORD characters" else null)
    Messages(state)
    Button(
        onClick = { if (creating) onSignUp(email, password, name) else onLogIn(email, password) },
        enabled = !state.working && email.isNotBlank() && (!creating || name.isNotBlank()) && password.length >= if (creating) MIN_PASSWORD else 1,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (state.working) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else Text(if (creating) "Create account" else "Log in")
    }
    if (!creating) TextButton(onClick = { onReset(email) }, enabled = !state.working && email.isNotBlank()) { Text("I forgot my password") }
    }
}

@Composable
private fun PasswordField(password: String, onChange: (String) -> Unit, hint: String? = null) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        password, onChange, singleLine = true, label = { Text("Password") }, modifier = Modifier.fillMaxWidth(),
        supportingText = hint?.let { { Text(it) } },
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { shown = !shown }) {
                Icon(
                    if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (shown) "Hide password" else "Show password",
                )
            }
        },
    )
}

@Composable
internal fun LoggedInContent(
    state: AccountState, onChoose: (FirstSync) -> Unit, onSync: () -> Unit, onLogOut: () -> Unit, onEmpty: () -> Unit, onDelete: (String) -> Unit,
) {
    var deleting by remember { mutableStateOf(false) }
    var emptying by remember { mutableStateOf(false) }
    var replacing by remember { mutableStateOf(false) }
    Column {
        Text("Logged in as", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(state.email.orEmpty(), style = MaterialTheme.typography.titleLarge)
    }
    if (state.choosing) {
        Text("Your account and this phone both have cards", style = MaterialTheme.typography.titleMedium)
        Text(
            "Combine them if they're different cards. The numbers are added up, so cards that are in both would be counted twice.\n\n" +
                "If this phone only has an older copy of the same collection, use what's in your account instead.",
        )
        Button(onClick = { onChoose(FirstSync.COMBINE) }, enabled = !state.working, modifier = Modifier.fillMaxWidth()) { Text("Combine both") }
        OutlinedButton(onClick = { replacing = true }, enabled = !state.working, modifier = Modifier.fillMaxWidth()) { Text("Use my account's") }
    } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.working) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(
            when {
                state.cardsToGet > 0 -> "Getting card details, ${state.cardsToGet} to go…"
                state.working -> "Saving…"
                state.savedAt != null -> "Everything saved " + SimpleDateFormat("d MMM, HH:mm", Locale.UK).format(Date(state.savedAt))
                else -> "Nothing saved yet"
            },
        )
    }
    Messages(state)
    if (!state.choosing) {
        Text(
            "Changes are saved by themselves, shortly after you make them.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = onSync, enabled = !state.working, modifier = Modifier.fillMaxWidth()) { Text("Sync now") }
    }
    OutlinedButton(onClick = onLogOut, enabled = !state.working, modifier = Modifier.fillMaxWidth()) { Text("Log out") }
    Text(
        "Logging out leaves everything on this phone, but stops saving it to your account. If someone else logs in here, they see only their own cards, and yours are back when you log in again.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!state.choosing) TextButton(onClick = { emptying = true }, enabled = !state.working) { Text("Empty this account", color = MaterialTheme.colorScheme.error) }
    TextButton(onClick = { deleting = true }, enabled = !state.working) { Text("Delete account", color = MaterialTheme.colorScheme.error) }

    if (emptying) ConfirmDialog(
        title = "Empty this account?",
        body = "The collection, decks, boxes, scan sessions, players and results of ${state.email.orEmpty()} are deleted, online and on every phone that's logged in to it. " +
            "The account, its friends and all other accounts stay as they are. This can't be undone.",
        confirmLabel = "Empty",
        onConfirm = { emptying = false; onEmpty() },
        onDismiss = { emptying = false },
    )
    if (replacing) ConfirmDialog(
        title = "Replace what's on this phone?",
        body = "The collection, decks, players and everything else on this phone make way for what's in your account. This can't be undone.",
        confirmLabel = "Replace",
        onConfirm = { replacing = false; onChoose(FirstSync.USE_ACCOUNT) },
        onDismiss = { replacing = false },
    )
    if (deleting) {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete your account?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Your login and everything saved online are deleted for good. What's on this phone stays.")
                    PasswordField(password, { password = it })
                }
            },
            confirmButton = {
                TextButton(onClick = { deleting = false; onDelete(password) }, enabled = password.isNotEmpty()) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}
