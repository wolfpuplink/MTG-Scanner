package com.mtgscanner.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.mtgscanner.app.ui.FriendsInSetup
import com.mtgscanner.app.data.db.PlayerSummary
import com.mtgscanner.app.data.GameRecord
import androidx.activity.ComponentActivity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.data.seatColours
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.DeepSeatColors
import com.mtgscanner.app.ui.SeatColors
import com.mtgscanner.app.ui.fantasyOf
import com.mtgscanner.app.ui.GameSetup
import com.mtgscanner.app.ui.SettingsScreen
import com.mtgscanner.app.ui.themed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The theme, and players' colours. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LookTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = compose.activity.application as MtgApp

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    @Test fun `text can be read in every colour`() {
        val seen = ArrayList<Pair<Look, ColorScheme>>()
        val looks = (0 until 360 step 10).map { Look(hue = it) } + Look() + Look(grey = true)
        compose.setContent {
            looks.forEach { l -> Brightness.entries.drop(1).forEach { b -> l.copy(brightness = b).let { AppTheme(it) { seen += it to MaterialTheme.colorScheme } } } }
        }
        compose.waitForIdle()
        assertEquals(looks.size * 2, seen.size)
        seen.forEach { (look, s) ->
            listOf(
                s.onBackground to s.background, s.onSurface to s.surfaceContainerHigh, s.onSurfaceVariant to s.surface, s.onPrimary to s.primary,
                s.primary to s.background, s.onPrimaryContainer to s.primaryContainer, s.onSecondaryContainer to s.secondaryContainer,
                s.secondary to s.background,
            ).forEachIndexed { i, (text, on) -> assertTrue("pair $i of $look: ${contrast(text, on)}", contrast(text, on) >= 4.5f) }
            val panel = Color(0xFF1D3F44).themed(look)
            assertTrue("panel of $look", contrast(Color(0xFFF2FBF9), panel) >= 7f)
        }
        assertEquals("the app's own colours are left alone", Color(0xFF0B6B5D), seen.first { it.first == Look(brightness = Brightness.LIGHT) }.second.primary)
    }

    @Test fun `the theme changes at once and is kept`() {
        var primary = Color.Unspecified
        compose.setContent {
            val look by app.look.look.collectAsState()
            AppTheme(look) { primary = MaterialTheme.colorScheme.primary; Surface { SettingsScreen(app.valueAlert, app.look, onBack = {}) } }
        }
        val own = primary
        compose.onNodeWithText("Ocean").performClick().assertIsSelected()
        compose.waitForIdle()
        assertTrue("$primary", primary.blue > primary.green && primary.blue > primary.red)
        compose.onNodeWithText("Dark").performClick()
        assertEquals(Look(hue = 245, brightness = Brightness.DARK), AppLook(app).look.value)
        compose.onNodeWithContentDescription("Theme colour").performSemanticsAction(SemanticsActions.SetProgress) { it(20f) }
        assertEquals(20, AppLook(app).look.value.hue)
        compose.onNodeWithText("Same as phone").performClick()
        compose.onNodeWithText("Wolf green").performClick()
        compose.waitForIdle()
        assertEquals(own, primary)
        assertEquals(Look(), AppLook(app).look.value)
    }

    @Test fun `fantasy looks can be read too`() {
        LookStyle.entries.minus(LookStyle.CLASSIC).forEach { style ->
            val s = fantasyOf(style)!!.scheme
            listOf(
                s.onBackground to s.background, s.onSurface to s.surfaceContainerHigh, s.onSurface to s.surfaceContainerHighest, s.onSurface to s.surfaceVariant,
                s.onSurfaceVariant to s.surface, s.onSurfaceVariant to s.surfaceVariant, s.onPrimary to s.primary, s.primary to s.background,
                s.primary to s.surfaceVariant, s.onPrimaryContainer to s.primaryContainer, s.onSecondaryContainer to s.secondaryContainer,
                s.secondary to s.background, s.error to s.background,
            ).forEachIndexed { i, (text, on) -> assertTrue("pair $i of $style: ${contrast(text, on)}", contrast(text, on) >= 4.5f) }
        }
        assertEquals("each colour has a deep one", SeatColors.size, DeepSeatColors.toSet().size)
        DeepSeatColors.forEachIndexed { i, c -> assertTrue("seat $i: ${contrast(Color(0xFFFFF3DC), c)}", contrast(Color(0xFFFFF3DC), c) >= 4.5f) }
    }

    @Test fun `a fantasy look is kept, and Classic brings back one's own colours`() {
        app.look.update(Look(hue = 245, brightness = Brightness.LIGHT))
        var primary = Color.Unspecified
        compose.setContent {
            val look by app.look.look.collectAsState()
            AppTheme(look) { primary = MaterialTheme.colorScheme.primary; Surface { SettingsScreen(app.valueAlert, app.look, onBack = {}) } }
        }
        val own = primary
        LookStyle.entries.minus(LookStyle.CLASSIC).forEach { style ->
            compose.onNodeWithText(style.label).performClick()
            compose.waitForIdle()
            assertEquals(fantasyOf(style)!!.scheme.primary, primary)
            assertEquals(style, AppLook(app).look.value.style)
            compose.onNodeWithText("Ocean").assertDoesNotExist()
        }
        compose.onNodeWithText("Classic").performClick()
        compose.waitForIdle()
        assertEquals(own, primary)
        assertEquals(Look(hue = 245, brightness = Brightness.LIGHT), AppLook(app).look.value)
        compose.onNodeWithText("Ocean").assertIsSelected()
    }

    @Test fun `players choose their colours while setting up`() {
        var started: List<Seat>? = null
        val last = LifeGame.newGame(listOf(Seat("Ann", colour = 7), Seat("Player 2", colour = 1), Seat("Bo")), 40, 1)
        compose.setContent {
            AppTheme { GameSetup(last, emptyList(), emptyList(), null, { false }, { _, _ -> 0 }, null, {}, { seats, _ -> started = seats }) }
        }
        // Ann still has the colour from last time, so Bo can't have it, but may have that of an empty seat.
        compose.onNodeWithContentDescription("Colour of Bo, Green").performClick()
        compose.onNodeWithContentDescription("Yellow, taken by Ann").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Blue").performClick()
        compose.onNodeWithContentDescription("Colour of Bo, Blue").assertExists()
        compose.onNodeWithText("Start game").performClick()
        val colours = started!!.map { it.colour }
        assertEquals(listOf(7, 1), listOf(colours[0], colours[2]))
        assertEquals("all settled and different", 3, colours.filterNotNull().toSet().size)
        assertNotEquals(1, colours[1])
    }

    @Test fun `the user is one of the players`() {
        var started: List<Seat>? = null
        var name by mutableStateOf<String?>(null)
        val last = LifeGame.newGame(listOf(Seat("Player 1", partners = true), Seat("Player 2")), 40, 1)
        compose.setContent {
            AppTheme {
                GameSetup(last, emptyList(), listOf(PlayerSummary(5, "Ann", 3, GameRecord(0, 0, 0))), null, { false }, { _, _ -> 0 }, null, {}, { seats, _ -> started = seats },
                    FriendsInSetup(emptyList(), name, null, null, emptyList(), false, { _, _ -> }, {}, {}, {}, {}))
            }
        }
        // Without an account there's no name to go by.
        compose.onNodeWithText("Player 1").performClick()
        compose.onNodeWithText("This is me").performClick()
        compose.onNodeWithText("Start game").performClick()
        assertEquals(listOf("Me", "Player 2"), started!!.map { it.name })
        compose.onNodeWithText("This is me").performClick()
        compose.onNodeWithContentDescription("Close Player 1").performClick()

        name = "Ann"
        compose.waitForIdle()
        compose.onNodeWithText("Start game").performClick()
        assertEquals("with their record and deck", Seat("Ann", playerId = 5, colour = 3, partners = true), started!![0])
        compose.onNodeWithText("You · No deck · two commanders").assertExists()
        // In another seat, which is still at the bottom of the screen.
        compose.onNodeWithText("Player 2").performClick()
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val b = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(android.graphics.Canvas(b)) }
        java.io.File("build/screens/this-is-me.png").apply { parentFile!!.mkdirs() }.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        compose.onNodeWithText("This is me").performClick()
        compose.onNodeWithText("Start game").performClick()
        assertEquals(listOf("Ann" to 5L, "Player 1" to null), started!!.map { it.name to it.playerId })
    }

    @Test fun `new colours don't trouble older versions`() {
        val game = LifeGame.newGame(listOf(Seat("Ann", colour = 11), Seat("Bo", colour = 2)), 40, 1).setColour(1, 8)
        assertEquals(game, LifeGame.fromJson(game.toJson()))
        assertEquals(listOf(11, 8), seatColours(game.seats))
        val old = LifeGame.fromJson(game.toJson().replace("newColour", "unknown"))
        assertEquals(listOf(5, 2), old.seats.map { it.colour })
        assertEquals("one that doesn't exist here", listOf(0, 8), seatColours(listOf(Seat("Ann", colour = 40), Seat("Bo", colour = 8))))
    }
}
