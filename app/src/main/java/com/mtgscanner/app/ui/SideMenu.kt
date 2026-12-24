package com.mtgscanner.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AllInbox
import androidx.compose.material.icons.filled.Diversity3
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.AccountManager
import com.mtgscanner.app.BuildConfig
import com.mtgscanner.app.R

/** Opens the side menu. Null on screens that don't have it, which show a back arrow instead. */
val LocalOpenMenu = compositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun MenuButton(tint: Color = LocalContentColor.current) {
    val open = LocalOpenMenu.current ?: return
    IconButton(onClick = open) {
        Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = tint)
    }
}

@Composable
internal fun SideMenu(
    account: AccountManager, onAccount: () -> Unit, onFriends: () -> Unit, onPlayers: () -> Unit, onBoxes: () -> Unit, onSettings: () -> Unit, onUpdates: () -> Unit,
) {
    val friends by account.friends.state.collectAsStateWithLifecycle()
    val login by account.state.collectAsStateWithLifecycle()
    ModalDrawerSheet(Modifier.width(300.dp)) {
        Row(
            Modifier.padding(12.dp).fillMaxWidth().background(InkBrush, MaterialTheme.shapes.medium).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painterResource(R.drawable.ic_launcher_foreground), contentDescription = null,
                contentScale = ContentScale.Fit, modifier = Modifier.size(88.dp),
            )
            Text("ScryWolf", style = MaterialTheme.typography.headlineMedium, color = OnInk)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            if (account.available) Item(
                Icons.Filled.AccountCircle, "Account", onAccount,
                detail = if (login.choosing || login.error != null) "Needs a look" else login.email ?: "Log in to save online",
            )
            if (account.available) Item(
                Icons.Filled.Diversity3, "Friends", onFriends,
                detail = when {
                    friends.tables.any { !it.joined } -> "${friends.tables.first { !it.joined }.hostName} is setting up a game"
                    friends.requests.size == 1 -> "${friends.requests[0].name} wants to be friends"
                    friends.requests.isNotEmpty() -> "${friends.requests.size} people want to be friends"
                    else -> null
                },
            )
            Item(Icons.Filled.Group, "Players", onPlayers)
            Item(Icons.Filled.AllInbox, "Booster boxes", onBoxes)
            Item(Icons.Filled.Settings, "Settings", onSettings)
            Item(Icons.Filled.SystemUpdate, "Check for updates", onUpdates)
            Spacer(Modifier.height(12.dp))
            Text(
                "Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun Item(icon: ImageVector, label: String, onClick: () -> Unit, detail: String? = null) = NavigationDrawerItem(
    icon = { Icon(icon, contentDescription = null) },
    label = {
        Column {
            Text(label)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    },
    selected = false, onClick = onClick,
)
