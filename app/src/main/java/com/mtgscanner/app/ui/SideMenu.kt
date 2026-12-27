package com.mtgscanner.app.ui

import androidx.compose.material.icons.filled.ShoppingCart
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
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.AccountManager
import com.mtgscanner.app.BuildConfig
import com.mtgscanner.app.LookStyle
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
    account: AccountManager, onAccount: () -> Unit, onHistory: () -> Unit, onPlayers: () -> Unit, onBoxes: () -> Unit, onShopping: () -> Unit, onSettings: () -> Unit, onUpdates: () -> Unit,
) {
    val login by account.state.collectAsStateWithLifecycle()
    ModalDrawerSheet(Modifier.width(300.dp)) {
        Row(
            Modifier.padding(12.dp).fillMaxWidth().clip(MaterialTheme.shapes.medium).background(InkBrush).tileArt(if (LocalFantasy.current?.style == LookStyle.STARS) 1 else 0, small = true).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painterResource(R.drawable.ic_launcher_foreground), contentDescription = null,
                contentScale = ContentScale.Fit, modifier = Modifier.padding(vertical = if (LocalFantasy.current == null) 0.dp else 12.dp)
                    .size(if (LocalFantasy.current == null) 88.dp else 64.dp),
            )
            Text("ScryWolf", style = if (LocalFantasy.current == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge.run { copy(fontSize = fontSize * 0.85f) }, color = OnInk)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            if (account.available) Item(
                Icons.Filled.AccountCircle, "Account", onAccount,
                detail = if (login.choosing || login.error != null) "Needs a look" else login.email ?: "Log in to save online",
            )
            Group("Cards")
            Item(Icons.Filled.ShoppingCart, "Shopping list", onShopping)
            Item(Icons.Filled.AllInbox, "Booster boxes", onBoxes)
            Item(Icons.Filled.History, "Scan history", onHistory)
            Group("Playing")
            Item(Icons.Filled.Group, "Players", onPlayers)
            Group("App")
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
private fun Group(title: String) = Text(
    title, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
)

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
