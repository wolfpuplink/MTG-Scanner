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
import androidx.compose.material.icons.filled.AllInbox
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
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
internal fun SideMenu(onPlayers: () -> Unit, onBoxes: () -> Unit, onSettings: () -> Unit, onUpdates: () -> Unit) {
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
private fun Item(icon: ImageVector, label: String, onClick: () -> Unit) =
    NavigationDrawerItem(icon = { Icon(icon, contentDescription = null) }, label = { Text(label) }, selected = false, onClick = onClick)
