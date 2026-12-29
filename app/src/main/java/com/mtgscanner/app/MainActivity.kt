package com.mtgscanner.app

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import androidx.activity.SystemBarStyle
import com.mtgscanner.app.ui.isDark
import android.widget.Toast
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mtgscanner.app.ui.AppNav
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.UpdateDialog

class MainActivity : ComponentActivity() {
    /** What a notification that was tapped is about. */
    private var open by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open = intent.getStringExtra(News.EXTRA_OPEN)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) open = intent.getStringExtra(News.EXTRA_OPEN)
        limitTurning()
        enableEdgeToEdge()
        (application as MtgApp).priceUpdater.updateIfStale()
        (application as MtgApp).tagUpdater.updateIfStale()
        (application as MtgApp).updater.check()
        setContent {
            val look by (application as MtgApp).look.look.collectAsStateWithLifecycle()
            val dark = look.isDark()
            // The clock and battery have to stand out too.
            LaunchedEffect(dark) {
                enableEdgeToEdge(
                    SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    SystemBarStyle.auto(Color.argb(0xe6, 0xff, 0xff, 0xff), Color.argb(0x80, 0x1b, 0x1b, 0x1b)) { dark },
                )
            }
            AppTheme(look) {
                Surface(Modifier.fillMaxSize()) { App(open, onOpened = { open = null }) }
            }
        }
    }

    // Turning doesn't start the app's page anew, so nothing that's open or being typed is lost.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        limitTurning()
    }

    /** Tablets can be turned. On its side, a phone has too little height for most pages. */
    private fun limitTurning() {
        requestedOrientation =
            if (resources.configuration.smallestScreenWidthDp >= 600) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    // Fetches what other devices saved, and sends what's new here before the app is left.
    override fun onStart() {
        super.onStart()
        val account = (application as MtgApp).account
        account.news.appShown = true
        account.syncNow()
    }

    override fun onStop() {
        val account = (application as MtgApp).account
        account.syncNow()
        account.news.appShown = false
        NewsJob.start(this, account.available && account.news.wanted(), account.news.pushed)
        super.onStop()
    }
}

@Composable
private fun App(
    open: String?,
    onOpened: () -> Unit,
    scanner: ScannerViewModel = viewModel(),
    library: LibraryViewModel = viewModel(),
    boxes: BoxesViewModel = viewModel(),
    game: GameViewModel = viewModel(),
) {
    val context = LocalContext.current
    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { hasCamera = it }

    LaunchedEffect(Unit) {
        if (!hasCamera) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    // Once there's an account there may be news. Android asks only twice, and Settings has a way to turn them on later.
    val login by (context.applicationContext as MtgApp).account.state.collectAsStateWithLifecycle()
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(login.email != null, hasCamera) {
        val prefs = context.getSharedPreferences("news", Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT < 33 || login.email == null || !hasCamera || prefs.getBoolean("asked", false)) return@LaunchedEffect
        prefs.edit { putBoolean("asked", true) }
        if (!(context.applicationContext as MtgApp).account.news.allowed()) notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val updater = (context.applicationContext as MtgApp).updater
    val update by updater.state.collectAsStateWithLifecycle()
    update?.let { UpdateDialog(it, onUpdate = updater::downloadAndInstall, onLater = updater::dismiss) }

    AppNav(
        scanner = scanner,
        library = library,
        boxes = boxes,
        game = game,
        account = (context.applicationContext as MtgApp).account,
        valueAlert = (context.applicationContext as MtgApp).valueAlert,
        look = (context.applicationContext as MtgApp).look,
        onCheckUpdates = { updater.checkNow { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } },
        hasCamera = hasCamera,
        open = open,
        onOpened = onOpened,
        cameraPermissionScreen = {
            PermissionScreen { permissionLauncher.launch(Manifest.permission.CAMERA) }
        },
    )
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "The camera is needed to scan cards.",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRequest) { Text("Allow camera") }
    }
}
