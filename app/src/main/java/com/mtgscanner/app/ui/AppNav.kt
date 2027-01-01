package com.mtgscanner.app.ui

import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.navigation.NavBackStackEntry
import androidx.compose.ui.platform.LocalContext
import com.mtgscanner.app.MtgApp
import com.mtgscanner.app.data.db.Board
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import com.mtgscanner.app.OpenTable
import com.mtgscanner.app.AppLook
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material.icons.filled.Diversity3
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.AccountManager
import com.mtgscanner.app.GameViewModel
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mtgscanner.app.BoxesViewModel
import com.mtgscanner.app.LibraryViewModel
import com.mtgscanner.app.ScannerViewModel
import com.mtgscanner.app.ValueAlert
import com.mtgscanner.app.News
import com.mtgscanner.app.NewsKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object Routes {
    const val SCAN = "scan"
    const val HISTORY = "history"
    const val COLLECTION = "collection"
    const val DECKS = "decks"
    const val NEW_BOX = "boxes/new"
    const val BOX = "box/{id}"
    const val PACK = "pack/{id}"
    const val SCAN_PACK = "pack/{id}/scan"
    const val CARD = "card/{id}?scan={scan}"
    const val DECK = "deck/{id}"
    const val DECK_IMPORT = "decks/import"
    const val LIFE = "life"
    const val ACCOUNT = "account"
    const val REVIEWS = "reviews/{uid}/{deck}"
    const val IMPORT = "import?box={box}"
    const val FRIENDS = "friends"
    const val FRIEND = "friend/{uid}"
    const val GROUP = "group/{id}"
    const val JOIN_GROUP = "groups/join"
    fun group(id: String) = "group/$id"
    const val PLAYERS = "players"
    const val GAMES = "games"
    const val PLAYER = "player/{id}"
    const val GAME = "game/{deck}"
    const val DECK_IDEAS = "deck/{id}/ideas"
    const val COMPARE = "compare?deck={deck}"
    fun compare(id: Long) = "compare?deck=$id"
    const val PLAYTEST = "deck/{id}/playtest"
    const val DECK_CHECK = "deck/{id}/check"
    const val DECK_TOKENS = "deck/{id}/tokens"
    const val DECK_HISTORY = "deck/{id}/history"
    const val DECK_NOTES = "deck/{id}/notes"
    const val RULES = "rules"
    const val SET = "set/{id}"
    const val PILE = "pile/{pile}"
    const val FOLDER = "folder/{id}"
    const val FOLDER_ADD = "folder/{id}/add"
    const val SESSION = "session/{id}"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val ADD = "add?deck={deck}&box={box}&board={board}"
    fun addToDeck(id: Long) = "add?deck=$id"
    fun addBeside(id: Long, board: Board) = "add?deck=$id&board=$board"
    fun addToBox(id: Long) = "add?box=$id"
    fun game(deckId: Long) = "game/$deckId"
    fun reviews(uid: String, deck: String) = "reviews/$uid/$deck"
    fun friend(uid: String) = "friend/$uid"
    fun player(id: Long) = "player/$id"
    fun box(id: Long) = "box/$id"
    fun pack(id: Long) = "pack/$id"
    fun scanPack(id: Long) = "pack/$id/scan"
    /** With [scan], the card in a session that it was opened from, choosing another version changes that one. */
    fun card(id: String, scan: Long = 0) = "card/$id?scan=$scan"
    fun deck(id: Long) = "deck/$id"
    fun set(code: String) = "set/$code"
    fun folder(id: Long) = "folder/$id"
    fun folderAdd(id: Long) = "folder/$id/add"
    fun session(id: Long) = "session/$id"
    fun playtest(id: Long) = "deck/$id/playtest"
    fun deckIdeas(id: Long) = "deck/$id/ideas"
    fun deckCheck(id: Long) = "deck/$id/check"
}

private const val SLIDE_MS = 300
/** What it is when nothing's chosen. */
private const val FADE_MS = 700

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.COLLECTION, "Collection", Icons.Filled.Inventory2),
    Tab(Routes.DECKS, "Decks", Icons.Filled.Style),
    Tab(Routes.SCAN, "Scan", Icons.Filled.CameraAlt),
    Tab(Routes.LIFE, "Game", Icons.Filled.Favorite),
    Tab(Routes.FRIENDS, "Friends", Icons.Filled.Diversity3),
)

@Composable
private fun TabIcon(tab: Tab, news: Int) = BadgedBox(badge = { if (tab.route == Routes.FRIENDS && news > 0) Badge { Text("$news") } }) {
    Icon(LocalFantasy.current?.tabs?.get(tabs.indexOf(tab)) ?: tab.icon, contentDescription = null, modifier = Modifier.size(24.dp))
}

/** Scanning is what the app is for, so its button stands out. */
@Composable
private fun ScanButton(selected: Boolean, modifier: Modifier = Modifier) {
    val look = LocalFantasy.current
    val colours = MaterialTheme.colorScheme
    Box(
        modifier.size(SCAN_SIZE).shadow(6.dp, CircleShape).background(look?.button ?: SolidColor(colours.primary), CircleShape)
            .border(3.dp, if (selected) colours.onSurface else look?.frame ?: colours.surfaceContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            look?.tabs?.get(tabs.indexOfFirst { it.route == Routes.SCAN }) ?: Icons.Filled.CameraAlt, contentDescription = null,
            tint = if (look == null) colours.onPrimary else colours.onPrimaryContainer, modifier = Modifier.size(28.dp),
        )
    }
}

private val SCAN_SIZE = 56.dp

private const val INVITATIONS_MS = 20_000L
private const val NEWS_MS = 60_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNav(
    scanner: ScannerViewModel,
    library: LibraryViewModel,
    boxes: BoxesViewModel,
    game: GameViewModel,
    account: AccountManager,
    valueAlert: ValueAlert,
    look: AppLook,
    onCheckUpdates: () -> Unit,
    hasCamera: Boolean,
    /** Comes from a notification, see [News]. */
    open: String? = null,
    onOpened: () -> Unit = {},
    cameraPermissionScreen: @Composable () -> Unit,
) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val openCard: (String) -> Unit = { nav.navigate(Routes.card(it)) }
    val openSettings: () -> Unit = { nav.navigate(Routes.SETTINGS) }
    val openDeck: (Long) -> Unit = { nav.navigate(Routes.deck(it)) }

    val openFolder: (Long) -> Unit = { nav.navigate(Routes.folder(it)) }
    val openReviews: (String, String) -> Unit = { uid, deck -> nav.navigate(Routes.reviews(uid, deck)) }
    val openSession: (Long) -> Unit = { nav.navigate(Routes.session(it)) }

    // Without a database there are no friends to be had.
    val tabs = remember { if (account.available) tabs else tabs.filter { it.route != Routes.FRIENDS } }
    val social by account.friends.state.collectAsStateWithLifecycle()
    val groups by account.friends.groups.state.collectAsStateWithLifecycle()
    val news = social.requests.size + social.tables.count { !it.joined } + groups.invites.size
    val onTab = tabs.any { it.route == route }
    // A game in progress gets the whole screen.
    var playing by remember { mutableStateOf(false) }
    val showTabs = onTab && !(route == Routes.LIFE && playing)
    var lastTab by rememberSaveable { mutableStateOf(Routes.SCAN) }
    LaunchedEffect(route) { if (onTab && route != Routes.LIFE) lastTab = route!! }
    val openTab: (String) -> Unit = {
        nav.navigate(it) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // The life counter and the list of friends look for themselves, and show invitations on the page.
    val elsewhere = account.available && route != Routes.LIFE && route != Routes.FRIENDS
    if (elsewhere) WhileShown("invitations", INVITATIONS_MS, account.friends::refreshTables)
    if (account.available) WhileShown("news", NEWS_MS, account::checkNews)
    // What's in view needs no notification.
    LaunchedEffect(social.tables) { account.news.markSeen(NewsKind.GAMES, social.tables.map { it.id }) }
    LaunchedEffect(social.requests, route) { if (route == Routes.FRIENDS) account.news.markSeen(NewsKind.REQUESTS, social.requests.map { it.uid }) }
    LaunchedEffect(open, route != null) {
        if (open == null || route == null) return@LaunchedEffect
        val deck = open.removePrefix(News.OPEN_DECK).takeIf { it != open && library.localDeck(it) != null }
        withContext(Dispatchers.Main) {
            onOpened()
            val uid = account.uid
            if (deck != null && uid != null) nav.navigate(Routes.reviews(uid, deck)) else if (account.available) openTab(Routes.FRIENDS)
        }
    }
    var seen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var joining by remember { mutableStateOf<OpenTable?>(null) }
    val shared by account.game.state.collectAsStateWithLifecycle()
    social.tables.find { elsewhere && it.invited && !it.joined && it.id !in seen && shared?.mine != false }?.let { table ->
        AlertDialog(
            onDismissRequest = { seen = seen + table.id },
            title = { Text(invitation(table)) },
            text = { Text("You can also answer later, under Friends or Game.") },
            confirmButton = { TextButton(onClick = { seen = seen + table.id; joining = table }) { Text("Join") } },
            dismissButton = { TextButton(onClick = { account.friends.decline(table) }) { Text("Decline") } },
        )
    }
    joining?.let { table ->
        val decks by library.decks.collectAsStateWithLifecycle()
        ModalBottomSheet(onDismissRequest = { joining = null }) {
            JoinContent(table, decks.orEmpty()) { deck -> joining = null; account.friends.join(table, deck); openTab(Routes.LIFE) }
        }
    }

    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // Added as the menu starts to open, so it comes before the screens' own handling of back.
    if (drawer.targetValue == DrawerValue.Open) BackHandler { scope.launch { drawer.close() } }
    fun fromMenu(action: () -> Unit): () -> Unit = { scope.launch { drawer.close() }; action() }
    ModalNavigationDrawer(
        drawerState = drawer,
        // Swiping goes from tab to tab. Before the first one comes the menu.
        gesturesEnabled = drawer.isOpen,
        drawerContent = {
            SideMenu(
                account = account,
                onAccount = fromMenu { nav.navigate(Routes.ACCOUNT) },
                onHistory = fromMenu { nav.navigate(Routes.HISTORY) },
                onGames = fromMenu { nav.navigate(Routes.GAMES) },
                onPlayers = fromMenu { nav.navigate(Routes.PLAYERS) },
                onRules = fromMenu { nav.navigate(Routes.RULES) },
                onSettings = fromMenu(openSettings),
                onUpdates = fromMenu(onCheckUpdates),
            )
        },
    ) {
        CompositionLocalProvider(LocalOpenMenu provides if (onTab) ({ scope.launch { drawer.open() }; Unit }) else null) {
            val sideways = isSideways()
            Row(Modifier.fillMaxSize()) {
            // At the side there's no height lost.
            if (showTabs && sideways) NavigationRail {
                Spacer(Modifier.weight(1f))
                tabs.forEach { tab ->
                    val scan = tab.route == Routes.SCAN
                    if (scan) Column(
                        Modifier.padding(vertical = 10.dp).selectable(route == tab.route, role = Role.Tab, interactionSource = null, indication = null) { openTab(tab.route) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ScanButton(route == tab.route)
                        Text(tab.label, style = MaterialTheme.typography.labelMedium)
                    } else NavigationRailItem(
                        selected = route == tab.route, onClick = { openTab(tab.route) }, icon = { TabIcon(tab, news) }, label = { Text(tab.label) },
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                // Each screen handles the status bar itself; the bottom bar handles the navigation bar.
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    if (showTabs && !sideways) Box {
                        NavigationBar {
                            tabs.forEach { tab ->
                                val scan = tab.route == Routes.SCAN
                                NavigationBarItem(
                                    selected = route == tab.route,
                                    onClick = { openTab(tab.route) },
                                    icon = { if (scan) Spacer(Modifier.size(24.dp)) else TabIcon(tab, news) },
                                    label = { Text(tab.label) },
                                    colors = if (scan) NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent) else NavigationBarItemDefaults.colors(),
                                )
                            }
                        }
                        // On top, as the bar would cut off what sticks out of it. The item below it has the label.
                        Row(Modifier.fillMaxWidth()) {
                            tabs.forEach { tab ->
                                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                                    if (tab.route == Routes.SCAN) ScanButton(
                                        route == tab.route,
                                        Modifier.offset(y = (-10).dp).clip(CircleShape).clickable { openTab(tab.route) }.clearAndSetSemantics {},
                                    )
                                }
                            }
                        }
                    }
                },
            ) { padding ->
                // Tabs come in from the side they're on.
                fun side(from: NavBackStackEntry, to: NavBackStackEntry): Int {
                    val (a, b) = listOf(from, to).map { entry -> tabs.indexOfFirst { it.route == entry.destination.route } }
                    return if (a < 0 || b < 0) 0 else b.compareTo(a)
                }
                NavHost(
                    nav, startDestination = Routes.SCAN,
                    modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).onSwipe(showTabs) { by ->
                        val next = tabs.indexOfFirst { it.route == route } + by
                        if (next < 0) scope.launch { drawer.open() } else tabs.getOrNull(next)?.let { openTab(it.route) }
                    },
                    enterTransition = {
                        when (side(initialState, targetState)) {
                            0 -> fadeIn(tween(FADE_MS))
                            1 -> slideIntoContainer(SlideDirection.Left, tween(SLIDE_MS))
                            else -> slideIntoContainer(SlideDirection.Right, tween(SLIDE_MS))
                        }
                    },
                    exitTransition = {
                        when (side(initialState, targetState)) {
                            0 -> fadeOut(tween(FADE_MS))
                            1 -> slideOutOfContainer(SlideDirection.Left, tween(SLIDE_MS))
                            else -> slideOutOfContainer(SlideDirection.Right, tween(SLIDE_MS))
                        }
                    },
                ) {
                    composable(Routes.SCAN) {
                        if (hasCamera) ScannerScreen(scanner, openCard, openSettings, openSession)
                        else cameraPermissionScreen()
                    }
                    composable(Routes.NEW_BOX) {
                        NewBoxScreen(
                            boxes,
                            onBack = { nav.popBackStack() },
                            onCreated = { nav.navigate(Routes.box(it)) { popUpTo(Routes.COLLECTION) } },
                        )
                    }
                    composable(Routes.BOX, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        BoxDetailScreen(
                            boxId = entry.arguments?.getLong("id") ?: 0L,
                            vm = boxes,
                            onBack = { nav.popBackStack() },
                            onOpenPack = { nav.navigate(Routes.pack(it)) },
                        )
                    }
                    composable(Routes.PACK, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val packId = entry.arguments?.getLong("id") ?: 0L
                        PackDetailScreen(
                            packId = packId,
                            vm = boxes,
                            onBack = { nav.popBackStack() },
                            onScan = { nav.navigate(Routes.scanPack(packId)) },
                            onOpenCard = openCard,
                        )
                    }
                    composable(Routes.SCAN_PACK, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        if (hasCamera) {
                            PackScannerScreen(
                                firstPackId = entry.arguments?.getLong("id") ?: 0L,
                                scanner = scanner,
                                boxes = boxes,
                                onOpenSettings = openSettings,
                                // Back to the box, since scanning may have moved on to a later pack.
                                onDone = { nav.popBackStack(Routes.BOX, inclusive = false) },
                            )
                        } else cameraPermissionScreen()
                    }
                    composable(Routes.SETTINGS) { SettingsScreen(valueAlert, look, account.takeIf { it.available }, onBack = { nav.popBackStack() }, onAbout = { nav.navigate(Routes.ABOUT) }) }
                    composable(Routes.ABOUT) { AboutScreen(onBack = { nav.popBackStack() }) }
                    composable(Routes.HISTORY) { HistoryScreen(library, onBack = { nav.popBackStack() }, openCard, openSession) }
                    composable(Routes.COLLECTION) {
                        CollectionScreen(library, openCard, onOpenSet = { nav.navigate(Routes.set(it)) }, onOpenFolder = openFolder, onOpenPile = { nav.navigate("pile/${it.name}") }, onImport = { nav.navigate("import") }, onAddCards = { nav.navigate("add") }) {
                            BoostersContent(boxes, onNewBox = { nav.navigate(Routes.NEW_BOX) }, onOpenBox = { nav.navigate(Routes.box(it)) })
                        }
                    }
                    composable(
                        Routes.ADD, arguments = listOf("deck", "box").map { navArgument(it) { type = NavType.LongType; defaultValue = 0L } } + navArgument("board") { nullable = true },
                    ) { entry ->
                        fun id(name: String) = entry.arguments?.getLong(name)?.takeIf { it > 0 }
                        AddCardsScreen(id("deck"), id("box"), library, onBack = { nav.popBackStack() }, beside = entry.arguments?.getString("board")?.let(Board::valueOf))
                    }
                    composable(Routes.IMPORT, arguments = listOf(navArgument("box") { type = NavType.LongType; defaultValue = 0L })) { entry ->
                        val box = entry.arguments?.getLong("box")?.takeIf { it > 0 }
                        CollectionImportScreen(box, library, onBack = { nav.popBackStack() }, onImported = { nav.popBackStack() })
                    }
                    composable(Routes.REVIEWS) { entry ->
                        LaunchedEffect(Unit) { if (entry.arguments?.getString("uid") == account.uid) account.news.deckOpened(entry.arguments?.getString("deck").orEmpty()) }
                        ReviewsScreen(
                            entry.arguments?.getString("uid").orEmpty(), entry.arguments?.getString("deck").orEmpty(), account.uid,
                            account.friends.reviews, library, openCard, onBack = { nav.popBackStack() },
                        )
                    }
                    composable(Routes.PILE) { entry ->
                        PileScreen(Pile.valueOf(entry.arguments?.getString("pile") ?: Pile.ALL.name), library, onBack = { nav.popBackStack() }, openCard, onAddCards = { nav.navigate("add") })
                    }
                    composable(Routes.SET, arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
                        SetScreen(entry.arguments?.getString("id").orEmpty(), library, onBack = { nav.popBackStack() }, openCard)
                    }
                    composable(Routes.FOLDER, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val folderId = entry.arguments?.getLong("id") ?: 0L
                        FolderScreen(
                            folderId, library,
                            onBack = { nav.popBackStack() },
                            onOpenCard = openCard,
                            onAddCards = { nav.navigate(Routes.folderAdd(folderId)) },
                            onAddNew = { nav.navigate(Routes.addToBox(folderId)) },
                            onImport = { nav.navigate("import?box=$folderId") },
                        )
                    }
                    composable(Routes.FOLDER_ADD, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val folderId = entry.arguments?.getLong("id") ?: 0L
                        AddToFolderScreen(folderId, library, onDone = { nav.popBackStack() }, onAddNew = { nav.navigate(Routes.addToBox(folderId)) })
                    }
                    composable(Routes.SESSION, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        SessionScreen(entry.arguments?.getLong("id") ?: 0L, library, onBack = { nav.popBackStack() }, onOpenCard = { nav.navigate(Routes.card(it.card.id, it.sessionCardId)) })
                    }
                    composable(Routes.DECKS) { 
                        DecksScreen(
                            library, onOpenDeck = openDeck, onImport = { nav.navigate(Routes.DECK_IMPORT) },
                            onOpenCard = openCard,
                            onCompare = { nav.navigate("compare") },
                        )
                    }
                    composable(Routes.LIFE) {
                        GameScreen(game, library, account, deckId = null, onFriends = { openTab(Routes.FRIENDS) }, onBack = { openTab(lastTab) }, onPlaying = { playing = it }, onPlayers = { nav.navigate(Routes.PLAYERS) }, onHistory = { nav.navigate(Routes.GAMES) })
                    }
                    composable(Routes.GAME, arguments = listOf(navArgument("deck") { type = NavType.LongType })) { entry ->
                        GameScreen(game, library, account, entry.arguments?.getLong("deck"), onFriends = { openTab(Routes.FRIENDS) }, onBack = { nav.popBackStack() })
                    }
                    composable(Routes.ACCOUNT) { AccountScreen(account, onBack = { nav.popBackStack() }) }
                    composable(Routes.FRIENDS) {
                        val decks by library.decks.collectAsStateWithLifecycle()
                        FriendsScreen(
                            account, decks.orEmpty(), onAccount = { nav.navigate(Routes.ACCOUNT) },
                            onOpenFriend = { nav.navigate(Routes.friend(it)) }, onGame = { openTab(Routes.LIFE) },
                            onOpenGroup = { nav.navigate(Routes.group(it)) }, onJoinGroup = { nav.navigate(Routes.JOIN_GROUP) },
                        )
                    }
                    composable(Routes.GROUP) { entry -> GroupScreen(entry.arguments?.getString("id").orEmpty(), account, onBack = { nav.popBackStack(Routes.GROUP, inclusive = true) }) }
                    composable(Routes.JOIN_GROUP) {
                        JoinGroupScreen(
                            account.friends.groups, hasCamera, onBack = { nav.popBackStack() },
                            onJoined = { nav.navigate(Routes.group(it)) { popUpTo(Routes.JOIN_GROUP) { inclusive = true } } },
                        )
                    }
                    composable(Routes.FRIEND) { entry ->
                        FriendScreen(entry.arguments?.getString("uid").orEmpty(), account.friends, library, onBack = { nav.popBackStack() }, openCard, onReviews = openReviews)
                    }
                    composable(Routes.GAMES) { GameHistoryScreen(library, onBack = { nav.popBackStack() }) }
                    composable(Routes.PLAYERS) {
                        PlayersScreen(library, onBack = { nav.popBackStack() }, onOpenPlayer = { nav.navigate(Routes.player(it)) })
                    }
                    composable(Routes.PLAYER, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        PlayerScreen(entry.arguments?.getLong("id") ?: 0L, library, onBack = { nav.popBackStack() })
                    }
                    composable(Routes.DECK_IMPORT) {
                        DeckImportScreen(
                            library,
                            onBack = { nav.popBackStack() },
                            onImported = { nav.navigate(Routes.deck(it)) { popUpTo(Routes.DECKS) } },
                        )
                    }
                    composable(
                        Routes.CARD,
                        arguments = listOf(navArgument("id") { type = NavType.StringType }, navArgument("scan") { type = NavType.LongType; defaultValue = 0L }),
                    ) { entry ->
                        val scan = entry.arguments?.getLong("scan") ?: 0L
                        CardDetailScreen(
                            cardId = entry.arguments?.getString("id").orEmpty(),
                            library = library,
                            onBack = { nav.popBackStack() },
                            onOpenDeck = openDeck,
                            onOpenFolder = openFolder,
                            onShowVersion = { nav.navigate(Routes.card(it, scan)) { popUpTo(Routes.CARD) { inclusive = true } } },
                            scan = scan.takeIf { it > 0 },
                        )
                    }
                    composable(Routes.DECK, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val deckId = entry.arguments?.getLong("id") ?: 0L
                        DeckDetailScreen(
                            deckId = deckId,
                            library = library,
                            onBack = { nav.popBackStack() },
                            onOpenCard = openCard,
                            onCheck = { nav.navigate(Routes.deckCheck(deckId)) },
                            onIdeas = { nav.navigate(Routes.deckIdeas(deckId)) },
                            onAddCards = { nav.navigate(Routes.addToDeck(deckId)) },
                            onPlay = { nav.navigate(Routes.game(deckId)) },
                            onPlaytest = { nav.navigate(Routes.playtest(deckId)) },
                            onCompare = { nav.navigate(Routes.compare(deckId)) },
                            onTokens = { nav.navigate("deck/$deckId/tokens") },
                            onHistory = { nav.navigate("deck/$deckId/history") },
                            onNotes = { nav.navigate("deck/$deckId/notes") },
                            onAddBeside = { nav.navigate(Routes.addBeside(deckId, it)) },
                            onCopied = openDeck,
                            reviews = { DeckSharing(deckId, library, account); OwnDeckReviews(deckId, library, account, openReviews) },
                        )
                    }
                    val deckPage = listOf(navArgument("id") { type = NavType.LongType })
                    composable(Routes.DECK_TOKENS, arguments = deckPage) { DeckTokensScreen(it.arguments?.getLong("id") ?: 0L, library, onBack = { nav.popBackStack() }, openCard) }
                    composable(Routes.DECK_HISTORY, arguments = deckPage) { DeckHistoryScreen(it.arguments?.getLong("id") ?: 0L, library, onBack = { nav.popBackStack() }, openCard) }
                    composable(Routes.DECK_NOTES, arguments = deckPage) { DeckNotesScreen(it.arguments?.getLong("id") ?: 0L, library, onBack = { nav.popBackStack() }) }
                    composable(Routes.RULES) { RulesScreen((LocalContext.current.applicationContext as MtgApp).rules, onBack = { nav.popBackStack() }) }
                    composable(Routes.COMPARE, arguments = listOf(navArgument("deck") { type = NavType.LongType; defaultValue = 0L })) { entry ->
                        CompareScreen(entry.arguments?.getLong("deck")?.takeIf { it > 0 }, library, onBack = { nav.popBackStack() }, openCard)
                    }
                    composable(Routes.PLAYTEST, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        PlaytestScreen(entry.arguments?.getLong("id") ?: 0L, library, onBack = { nav.popBackStack() })
                    }
                    composable(Routes.DECK_IDEAS, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        DeckIdeasScreen(entry.arguments?.getLong("id") ?: 0L, library, onBack = { nav.popBackStack() }, openCard)
                    }
                    composable(Routes.DECK_CHECK, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        DeckCheckScreen(
                            deckId = entry.arguments?.getLong("id") ?: 0L,
                            library = library,
                            onBack = { nav.popBackStack() },
                        )
                    }
                }
            }
            }
        }
    }
}
