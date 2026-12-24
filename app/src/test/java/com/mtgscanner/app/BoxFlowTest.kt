package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import com.mtgscanner.app.ui.AppTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.AppNav
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Taps through opening a box. Screenshots land in app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class BoxFlowTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) {
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `open a box and file a card in a pack`() {
        val app = compose.activity.application as MtgApp
        startMlKit(app)
        val models = viewModels(compose.activity)
        compose.setContent {
            AppTheme {
                Surface {
                    AppNav(
                        scanner = models[ScannerViewModel::class.java],
                        library = models[LibraryViewModel::class.java],
                        boxes = models[BoxesViewModel::class.java],
                        game = models[GameViewModel::class.java],
                        account = app.account,
                        valueAlert = app.valueAlert,
                        look = app.look,
                        onCheckUpdates = {},
                        hasCamera = false,
                        cameraPermissionScreen = { Text("Camera needed") },
                    )
                }
            }
        }

        compose.onNodeWithText("Collection").performClick()
        compose.onNodeWithContentDescription("Menu").performClick()
        compose.onNodeWithText("Booster boxes").performClick()
        compose.waitUntilAtLeastOneExists(hasText("No boxes yet"), 10_000)
        compose.onNodeWithText("Open a box", useUnmergedTree = true).performClick()
        compose.waitUntilAtLeastOneExists(hasSetTextAction(), 10_000)
        compose.onNode(hasSetTextAction()).performTextInput("karlov")
        val product = "Murders at Karlov Manor Collector Booster Box"
        compose.waitUntilAtLeastOneExists(hasText(product), 10_000)
        shot("1-choose-box")
        // Robolectric hangs on any text field inside a dialog, so make the call the dialog would.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnUiThread { models[BoxesViewModel::class.java].createBox(product, "MKM", 748053, 12, 0) {} }
        compose.waitUntilAtLeastOneExists(hasText(product), 10_000)
        compose.onNodeWithText(product).performClick()

        compose.waitUntilAtLeastOneExists(hasText("0 of 12 packs opened · 0 cards"), 10_000)
        compose.waitUntilAtLeastOneExists(hasContentDescription("Pack 12"), 10_000)

        // Stand in for the camera: file a card the way the scanner does.
        runBlocking {
            val boxId = app.repository.boxes.first().single().box.id
            val packId = app.repository.observePacks(boxId).first().first().pack.id
            val card = parseCard(
                JSONObject(
                    """{"id":"x","name":"Expedited Inheritance","set":"mkm","set_name":"Murders at Karlov Manor",
                    "collector_number":"123","rarity":"mythic","finishes":["nonfoil","foil"],
                    "prices":{"eur":"0.38","eur_foil":"0.43"}}"""
                )
            )
            app.repository.addToPack(packId, app.repository.recordScan(card))
        }
        compose.waitUntilAtLeastOneExists(hasText("1 of 12 packs opened · 1 card"), 10_000)
        shot("2-pack-folders")

        compose.onNodeWithContentDescription("Pack 1").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Expedited Inheritance"), 10_000)
        compose.onNodeWithText("Foil").performClick()
        compose.waitUntilAtLeastOneExists(hasText("€0.43"), 10_000)
        shot("3-pack")

        compose.onNodeWithContentDescription("Remove Expedited Inheritance").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Nothing scanned yet"), 10_000)
        compose.onNodeWithText("Scan cards", useUnmergedTree = true).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Camera needed"), 10_000)
    }
}
