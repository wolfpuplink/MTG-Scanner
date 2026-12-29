package com.mtgscanner.app.ui

import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import java.util.concurrent.atomic.AtomicInteger
import androidx.compose.ui.draw.clip
import com.mtgscanner.app.data.db.FolderSummary
import com.mtgscanner.app.data.db.SessionSummary
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mtgscanner.app.AddTarget
import com.mtgscanner.app.BoxesViewModel
import com.mtgscanner.app.ScannerViewModel
import com.mtgscanner.app.UiState
import com.mtgscanner.app.data.db.DeckSummary
import com.mtgscanner.app.data.eurValue
import com.mtgscanner.app.scan.CameraTurn
import com.mtgscanner.app.scan.CardGuide
import com.mtgscanner.app.scan.toCardBitmap
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/** The sizes to try, best first: the longest that isn't slow to read, whatever its shape. The card fills the height. */
internal fun sharpEnough(sizes: List<android.util.Size>): List<android.util.Size> =
    sizes.filter { it.width * it.height <= 3_200_000 }.sortedByDescending { maxOf(it.width, it.height) }.ifEmpty { sizes }

@Composable
fun ScannerScreen(
    vm: ScannerViewModel,
    onOpenCard: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSession: (Long) -> Unit = {},
    /** Pack to file cards in, or null for ordinary scanning. */
    packId: Long? = null,
    /** Shown at the top in pack mode, in place of the “Add to” menu. */
    packHeader: @Composable () -> Unit = {},
) {
    // Must come before the camera starts, so no card is filed in the wrong place.
    DisposableEffect(packId) {
        vm.setPack(packId)
        onDispose { }
    }

    val state by vm.state.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val addTarget by vm.addTarget.collectAsStateWithLifecycle()
    val decks by vm.decks.collectAsStateWithLifecycle(initialValue = emptyList())
    val folders by vm.folders.collectAsStateWithLifecycle(initialValue = emptyList())
    val session by vm.session.collectAsStateWithLifecycle(initialValue = null)
    val autoScan by vm.autoScan.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            setImageCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            // Higher-resolution frames than the default 640×480, so the name text is legible.
            setImageAnalysisResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            android.util.Size(1920, 1080),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        )
                    )
                    // Pictures are 4:3 unless told otherwise, and on some phones that's either huge or too small for the small print.
                    .setResolutionFilter { sizes, _ -> sharpEnough(sizes) }
                    .build()
            )
            setImageAnalysisOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            setImageAnalysisBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        }
    }

    // The analyser runs on the camera thread, so it reads the preview size from here.
    val viewSizeRef = remember { AtomicReference(IntSize.Zero) }

    DisposableEffect(lifecycleOwner) {
        controller.bindToLifecycle(lifecycleOwner)
        onDispose { controller.unbind() }
    }
    // Both kinds of picture are turned alike, so what's found out from a frame goes for the photo too.
    val turn = remember { AtomicInteger(0) }
    val cameraTurn = remember(controller) { CameraTurn { controller.cameraInfo } }
    val view = LocalView.current
    DisposableEffect(controller) {
        var lastFrameAt = 0L
        controller.setImageAnalysisAnalyzer(cameraExecutor) { image ->
            try {
                val now = SystemClock.elapsedRealtime()
                val size = viewSizeRef.get()
                val screen = view.display?.rotation ?: android.view.Surface.ROTATION_0
                val held = image.imageInfo.rotationDegrees
                turn.set(cameraTurn.of(screen, held))
                if (vm.wantsFrames() && now - lastFrameAt >= vm.frameGapMs && size.width > 0) {
                    val bitmap = image.toCardBitmap(size.width, size.height, turn.get())
                    vm.onFrame(vm.readFrame(bitmap, "${image.width}×${image.height}", now))
                    // The gap is a rest between frames, however long reading one takes.
                    lastFrameAt = SystemClock.elapsedRealtime()
                }
            } catch (e: Exception) {
                // One bad frame doesn't matter, but if they all fail, auto scan is dead. The log is the only sign of it.
                Log.w("ScannerScreen", "Couldn't read a frame", e)
            } finally {
                image.close()
            }
        }
        onDispose { controller.clearImageAnalysisAnalyzer() }
    }
    DisposableEffect(Unit) { onDispose { cameraExecutor.shutdown() } }

    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var torchOn by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf<String?>(null) } // null = dialog hidden
    val busy = state is UiState.Working
    val choosing by vm.choosing.collectAsStateWithLifecycle()

    // A finished lookup opens the card page; an “Added” banner fades after a moment.
    LaunchedEffect(state, choosing) {
        if (choosing != null) return@LaunchedEffect
        when (val s = state) {
            is UiState.Result -> {
                vm.reset()
                onOpenCard(s.card.id)
            }
            is UiState.Added, is UiState.Hint -> {
                delay(if (s is UiState.Added) 8_000 else 3_000)
                vm.dismiss(s)
            }
            else -> Unit
        }
    }

    fun capture() {
        if (!vm.startCapture()) return
        val size = viewSize
        controller.takePicture(cameraExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bitmap = try {
                    image.toCardBitmap(size.width, size.height, turn.get())
                } catch (e: Exception) {
                    vm.onCaptureFailed("Couldn't process the photo: ${e.message}")
                    return
                } finally {
                    image.close()
                }
                vm.onCaptured(bitmap)
            }

            override fun onError(exception: ImageCaptureException) {
                vm.onCaptureFailed(exception.message ?: "Camera error")
            }
        })
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        // On a tablet held sideways, everything goes beside the card. Above and below there's no room.
        val sideways = isSideways()
        val beside = with(LocalDensity.current) { ((constraints.maxWidth - CardGuide.rectInView(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()).width()) / 2).toDp() }
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    this.controller = controller
                }
            },
            modifier = Modifier.fillMaxSize().onSizeChanged {
                viewSize = it
                viewSizeRef.set(it)
            },
        )

        CardGuideOverlay(Modifier.fillMaxSize())

        Column(
            Modifier
                .align(if (sideways) Alignment.TopStart else Alignment.TopCenter)
                .then(if (sideways) Modifier.width(beside) else Modifier)
                .statusBarsPadding()
                .padding(top = 12.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            packHeader()
            Text(
                if (autoScan) "Hold the card in the frame, name at the top"
                else "Fit the card in the frame and tap the button",
                color = Color.White,
            )
            ScanControls(
                autoScan = autoScan,
                onAutoScan = vm::setAutoScan,
                // A pack's cards always go in the pack.
                target = addTarget.takeIf { packId == null },
                decks = decks,
                folders = folders,
                onPickTarget = vm::setAddTarget,
                onNewDeck = vm::addToNewDeck,
                onNewFolder = vm::addToNewFolder,
                onOpenSettings = onOpenSettings,
                recent = recent,
                // A card in view would still go to the old place.
                onChoosing = { vm.covered = it },
            )
            (state as? UiState.Hint)?.let { hint ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Text(hint.message, modifier = Modifier.padding(12.dp))
                }
            }
            val times by vm.times.collectAsStateWithLifecycle()
            times?.let { Text(it, Modifier.padding(top = 8.dp).background(Ink.copy(alpha = 0.72f), RoundedCornerShape(8.dp)).padding(8.dp), color = Color.White, style = MaterialTheme.typography.bodySmall) }
            (state as? UiState.Added)?.let { added ->
                AddedBanner(
                    added,
                    onFoil = { vm.setFoil(added, it) },
                    onVersion = { vm.chooseVersion(added) },
                    onUndo = { vm.undoAdd(added) },
                    onView = {
                        vm.reset()
                        onOpenCard(added.card.id)
                    }.takeIf { packId == null },
                )
            }
        }

        Column(
            if (sideways) Modifier.align(Alignment.CenterEnd).width(beside) else Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            session?.takeIf { packId == null }?.let { SessionStrip(it, onClick = { onOpenSession(it.session.id) }) }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    torchOn = !torchOn
                    controller.enableTorch(torchOn)
                }) {
                    Icon(
                        if (torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = "Torch",
                        tint = Color.White,
                    )
                }

                Box(
                    Modifier
                        .size(76.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(8.dp)
                        .background(if (busy) SolidColor(Color.Gray) else AccentBrush, CircleShape)
                        .clickable(enabled = !busy) { capture() },
                )

                IconButton(onClick = { searchText = "" }) {
                    Icon(Icons.Filled.Search, contentDescription = "Search by name", tint = Color.White)
                }
        }
        }

        if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
    }

    when (val s = state) {
        is UiState.NotFound -> AlertDialog(
            onDismissRequest = vm::reset,
            title = { Text("Card not recognised") },
            text = {
                Text(
                    if (s.readText.isEmpty()) "No readable text found. Try better light, or hold the phone steadier."
                    else "Read: ${s.readText.first()}\nNo match on Scryfall."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    searchText = s.readText.firstOrNull().orEmpty()
                    vm.reset()
                }) { Text("Search by name") }
            },
            dismissButton = { TextButton(onClick = vm::reset) { Text("Try again") } },
        )

        is UiState.Error -> AlertDialog(
            onDismissRequest = vm::reset,
            title = { Text("Something went wrong") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = vm::reset) { Text("OK") } },
        )

        else -> Unit
    }

    choosing?.let {
        VersionPicker(it.card, load = vm::versions, onPick = vm::setVersion, onDismiss = vm::cancelVersion)
    }

    searchText?.let { current ->
        AlertDialog(
            onDismissRequest = { searchText = null },
            title = { Text("Search Scryfall") },
            text = {
                OutlinedTextField(
                    value = current,
                    onValueChange = { searchText = it },
                    singleLine = true,
                    label = { Text("Card name") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        vm.search(current); searchText = null
                    }),
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.search(current); searchText = null }) { Text("Search") }
            },
            dismissButton = { TextButton(onClick = { searchText = null }) { Text("Cancel") } },
        )
    }
}

/** The scanner filling one pack folder, with a button to carry on with the next pack in the box. */
@Composable
fun PackScannerScreen(
    firstPackId: Long,
    scanner: ScannerViewModel,
    boxes: BoxesViewModel,
    onOpenSettings: () -> Unit,
    onDone: () -> Unit,
) {
    var packId by rememberSaveable { mutableStateOf(firstPackId) }
    val packFlow = remember(packId) { boxes.pack(packId) }
    val nextFlow = remember(packId) { boxes.nextPackId(packId) }
    val pack by packFlow.collectAsStateWithLifecycle(initialValue = null)
    val nextPackId by nextFlow.collectAsStateWithLifecycle(initialValue = null)

    ScannerScreen(scanner, onOpenCard = {}, onOpenSettings = onOpenSettings, packId = packId) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(pack?.pack?.label() ?: "", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text(
                    pack?.let { "${it.cardCount} scanned · ${formatEur(it.value)}" } ?: "",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            TextButton(onClick = onDone) { Text("Done", color = Color.White) }
            nextPackId?.let { next -> Button(onClick = { packId = next }) { Text("Next pack") } }
        }
    }
}

@Composable
internal fun CardGuideOverlay(modifier: Modifier) {
    Canvas(modifier) {
        val g = CardGuide.rectInView(size.width, size.height)
        val radius = CornerRadius(16.dp.toPx())
        val scrim = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
            addRoundRect(RoundRect(g.left, g.top, g.right, g.bottom, radius))
        }
        drawPath(scrim, Color.Black.copy(alpha = 0.55f))
        // Shimmering corners mark where to hold the card.
        val arm = g.width() * 0.16f
        val r = radius.x
        val corners = Path().apply {
            for ((x, y, dx, dy) in listOf(
                listOf(g.left, g.top, 1f, 1f), listOf(g.right, g.top, -1f, 1f),
                listOf(g.right, g.bottom, -1f, -1f), listOf(g.left, g.bottom, 1f, -1f),
            )) {
                moveTo(x, y + dy * arm)
                lineTo(x, y + dy * r)
                quadraticTo(x, y, x + dx * r, y)
                lineTo(x + dx * arm, y)
            }
        }
        drawPath(
            corners,
            Brush.linearGradient(FoilColors, Offset(g.left, g.top), Offset(g.right, g.bottom)),
            style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
        )
        // Faint line under where the card name should sit.
        val bandBottom = g.top + g.height() * 0.12f
        drawLine(
            color = Color.White.copy(alpha = 0.5f),
            start = Offset(g.left + 12.dp.toPx(), bandBottom),
            end = Offset(g.right - 12.dp.toPx(), bandBottom),
            strokeWidth = 1.dp.toPx(),
        )
    }
}

/** Says what was just added, with buttons to put it right. */
@Composable
internal fun AddedBanner(
    added: UiState.Added,
    onFoil: (Boolean) -> Unit,
    onVersion: () -> Unit,
    onUndo: () -> Unit,
    onView: (() -> Unit)?,
) {
    val card = added.card
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp)) {
            Text(
                added.into?.let { "${card.name} → $it" } ?: card.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(
                    "${card.setCode} #${card.collectorNumber}",
                    card.eurValue(added.foil)?.let(::formatEur) ?: "no price",
                    added.tally,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!added.sure) {
                Text(
                    "Couldn't tell which version this is. Tap Version to check.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = added.foil,
                    onClick = { onFoil(!added.foil) },
                    enabled = !card.foilOnly,
                    label = { Text("Foil") },
                    leadingIcon = if (added.foil) {
                        { Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(18.dp)) }
                    } else null,
                )
                TextButton(onClick = onVersion) { Text("Version") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onUndo) { Text("Undo") }
                onView?.let { TextButton(onClick = it) { Text("View") } }
            }
        }
    }
}

/** The cards scanned so far, and the way to put them somewhere. */
@Composable
internal fun SessionStrip(session: SessionSummary, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(Ink.copy(alpha = 0.8f))
            .clickable(onClick = onClick)
            .padding(start = 18.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Session: ${cardCount(session.cardCount)} · ${formatEur(session.value)}",
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
        )
        Text("Review", color = FoilColors.first(), style = MaterialTheme.typography.labelLarge)
    }
}

/** [target] is null when there's nothing to choose. */
@Composable
internal fun ScanControls(
    autoScan: Boolean,
    onAutoScan: (Boolean) -> Unit,
    target: AddTarget?,
    decks: List<DeckSummary>,
    folders: List<FolderSummary>,
    onPickTarget: (AddTarget) -> Unit,
    onNewDeck: (String) -> Unit,
    onNewFolder: (String) -> Unit,
    onOpenSettings: () -> Unit,
    /** Boxes and decks that scans went to before, the last one first. */
    recent: List<AddTarget> = emptyList(),
    /** Hears whether the choice of where scans go is open. */
    onChoosing: (Boolean) -> Unit = {},
) {
    // The menu has the settings too, so they only need their own button without it.
    val menu = LocalOpenMenu.current != null
    Row(
        Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .background(Ink.copy(alpha = 0.72f), CircleShape)
            .padding(start = if (menu) 4.dp else 18.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MenuButton(Color.White)
        Text("Auto scan", color = Color.White, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(8.dp))
        Switch(checked = autoScan, onCheckedChange = onAutoScan)
        Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterEnd) {
            if (target != null) {
                AddToMenu(target, decks, folders, recent, onPick = onPickTarget, onNewDeck = onNewDeck, onNewFolder = onNewFolder, onChoosing = onChoosing)
            }
        }
        if (!menu) IconButton(onClick = onOpenSettings) {
            Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = Color.White)
        }
    }
}

/** Chooses where scanned cards go. */
@Composable
private fun AddToMenu(
    target: AddTarget,
    decks: List<DeckSummary>,
    folders: List<FolderSummary>,
    recent: List<AddTarget>,
    onPick: (AddTarget) -> Unit,
    onNewDeck: (String) -> Unit,
    onNewFolder: (String) -> Unit,
    onChoosing: (Boolean) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(
                when (target) {
                    AddTarget.Session -> "To: Session"
                    AddTarget.None -> "Just look up"
                    AddTarget.Collection -> "To: Collection"
                    is AddTarget.InFolder -> "To: ${target.name}"
                    is AddTarget.InDeck -> "To: ${target.name}"
                },
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = Color.White)
        }
    }
    if (open) DisposableEffect(Unit) {
        onChoosing(true)
        onDispose { onChoosing(false) }
    }
    if (open) PlaceSheet(
        "Where should scans go?",
        listOf("Sort later" to AddTarget.Session, "Collection" to AddTarget.Collection, "Just look up" to AddTarget.None),
        folders, decks,
        onPick = { open = false; onPick(it) },
        onNewFolder = { open = false; onNewFolder(it) },
        onNewDeck = { open = false; onNewDeck(it) },
        selected = target, recent = recent, onDismiss = { open = false },
    )
}
