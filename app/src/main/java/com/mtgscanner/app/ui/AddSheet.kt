package com.mtgscanner.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal class AddWay(val icon: ImageVector, val title: String, val detail: String, val onPick: () -> Unit)

/** The ways to add something. It's the same everywhere, behind the page's big button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddSheet(title: String, ways: List<AddWay>, onDismiss: () -> Unit) = ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
        Text(title, Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.headlineSmall)
        ways.forEach { way ->
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { onDismiss(); way.onPick() }.padding(horizontal = 20.dp, vertical = 14.dp),
                Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
            ) {
                Icon(way.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(way.title, style = MaterialTheme.typography.titleMedium)
                    Text(way.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
