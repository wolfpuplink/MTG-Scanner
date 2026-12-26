package com.mtgscanner.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExtendedFloatingActionButton as MaterialButton
import androidx.compose.material3.NavigationBar as MaterialBar
import androidx.compose.material3.NavigationRail as MaterialRail
import androidx.compose.material3.PrimaryTabRow as MaterialTabs
import androidx.compose.material3.Scaffold as MaterialScaffold
import androidx.compose.material3.TopAppBar as MaterialTopBar

// The parts every page is made of, as Material has them, but with the look's background showing through.

/** A page. */
@Composable
internal fun Scaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    content: @Composable (PaddingValues) -> Unit,
) = MaterialScaffold(
    modifier.backdrop(), topBar, bottomBar, snackbarHost, floatingActionButton, containerColor = Color.Transparent,
    contentColor = MaterialTheme.colorScheme.onBackground, contentWindowInsets = contentWindowInsets, content = content,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TopAppBar(
    title: @Composable () -> Unit, modifier: Modifier = Modifier, navigationIcon: @Composable () -> Unit = {}, actions: @Composable RowScope.() -> Unit = {},
) = MaterialTopBar(
    title, modifier, navigationIcon, actions,
    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrimaryTabRow(selected: Int, tabs: @Composable () -> Unit) =
    MaterialTabs(selected, containerColor = if (LocalFantasy.current == null) TabRowDefaults.primaryContainerColor else Color.Transparent, tabs = tabs)

@Composable
internal fun NavigationBar(content: @Composable RowScope.() -> Unit) {
    val look = LocalFantasy.current ?: return MaterialBar(content = content)
    MaterialBar(
        Modifier.drawWithContent {
            drawContent()
            drawLine(look.frame, Offset.Zero, Offset(size.width, 0f), 3.dp.toPx())
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, tonalElevation = NavigationBarDefaults.Elevation, content = content,
    )
}

@Composable
internal fun NavigationRail(content: @Composable ColumnScope.() -> Unit) {
    val look = LocalFantasy.current ?: return MaterialRail(content = content)
    MaterialRail(
        Modifier.drawWithContent {
            drawContent()
            drawLine(look.frame, Offset(size.width, 0f), Offset(size.width, size.height), 3.dp.toPx())
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, windowInsets = NavigationRailDefaults.windowInsets, content = content,
    )
}

/** The main thing to do on a page. */
@Composable
internal fun ExtendedFloatingActionButton(text: @Composable () -> Unit, icon: @Composable () -> Unit, onClick: () -> Unit) {
    val look = LocalFantasy.current ?: return MaterialButton(text, icon, onClick)
    MaterialButton(
        text, icon, onClick, Modifier.shadow(6.dp, look.buttonShape).background(look.button, look.buttonShape), shape = look.buttonShape,
        containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
    )
}
