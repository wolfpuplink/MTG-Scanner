package com.mtgscanner.app

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.ArtTile
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A deck's badge has to stay clear of its name, in every look and with larger text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TileTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun `classic`() = check(LookStyle.CLASSIC)
    @Test fun `iron hall`() = check(LookStyle.IRON)
    @Test fun `moonlit wolf`() = check(LookStyle.MOON)
    @Test fun `star atlas`() = check(LookStyle.STARS)

    private fun check(style: LookStyle) {
        val scales = listOf(1f, 1.3f, 2f)
        compose.setContent {
            AppTheme(Look(style = style)) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    scales.forEach { scale ->
                        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                            ArtTile(
                                "Hope Estheim", "Commander · 100 cards · created 22 Dec 2026", null, "Somebody With A Long Name", {},
                                badge = "Bracket 4", note = "Lifegain · Mill", tall = true, colours = if (scale == 1f) "WUBRG" else if (scale == 2f) "" else "UB",
                            )
                        }
                    }
                }
            }
        }
        val badges = compose.onAllNodesWithText("Bracket 4", useUnmergedTree = true)
        val names = compose.onAllNodesWithText("Hope Estheim", useUnmergedTree = true)
        scales.indices.forEach {
            val badge = badges[it].getUnclippedBoundsInRoot().bottom
            val name = names[it].getUnclippedBoundsInRoot().top
            assertTrue("$style at ${scales[it]}: badge ends at $badge, name starts at $name", badge <= name)
        }
        // The bands stand clear of the text.
        listOf("White, Blue, Black, Red, Green", "Blue, Black", "Colourless").forEachIndexed { i, colours ->
            val bands = compose.onNodeWithContentDescription(colours, useUnmergedTree = true).getUnclippedBoundsInRoot()
            val line = compose.onAllNodesWithText("Commander · 100", substring = true, useUnmergedTree = true)[i].getUnclippedBoundsInRoot()
            assertTrue("$style: the text ends at ${line.right}, the bands start at ${bands.left}", line.right <= bands.left)
        }
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/screens").mkdirs()
        File("build/screens/look-tile-${style.name.lowercase()}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
