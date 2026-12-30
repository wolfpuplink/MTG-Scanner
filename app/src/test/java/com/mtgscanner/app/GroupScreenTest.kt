package com.mtgscanner.app

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.mtgscanner.app.data.GameResult
import com.mtgscanner.app.data.GroupSeat
import com.mtgscanner.app.data.LifeGame
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.ScryfallClient
import com.mtgscanner.app.data.Seat
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.guest
import com.mtgscanner.app.data.seatsToJson
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.EndGameContent
import com.mtgscanner.app.ui.FriendsScreen
import com.mtgscanner.app.ui.GroupScreen
import com.mtgscanner.app.ui.JoinGroupScreen
import com.mtgscanner.app.Look
import com.mtgscanner.app.LookStyle
import com.mtgscanner.app.ui.QrCode
import com.mtgscanner.app.ui.readQr
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Playgroups through the screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1500dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class GroupScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val firebase = FakeFirebase()
    private val databases = ArrayList<MtgDatabase>()

    @After fun close() { databases.forEach { it.close() }; firebase.close() }

    private fun phone(name: String): AccountManager {
        val db = Room.inMemoryDatabaseBuilder(compose.activity, MtgDatabase::class.java).allowMainThreadQueries().build().also { databases += it }
        val context = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(file: String, mode: Int) = super.getSharedPreferences("groups-$name-$file", mode)
        }
        val account = AccountManager(context, Repository(db, ScryfallClient()), File(compose.activity.cacheDir, "groups-$name"), firebase.project)
        account.signUp("$name@example.com", "long enough", name)
        compose.waitUntil(10_000) { account.friends.state.value.profile != null && account.friends.groups.state.value.groups != null }
        return account
    }

    private fun wait(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 30_000)
    private fun press(text: String) {
        compose.waitUntilAtLeastOneExists(hasText(text) and isEnabled(), 10_000)
        compose.onAllNodesWithText(text).onFirst().performClick()
    }
    private fun picture(): Bitmap {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { compose.runOnUiThread { view.draw(Canvas(it)) } }
    }
    private fun save(name: String) {
        compose.mainClock.advanceTimeBy(1_000)
        val bitmap = picture()
        File("build/screens/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `from an invitation to the stats`() {
        val ann = phone("Ann")
        val bo = phone("Bo")
        bo.friends.groups.create("Friday Commander")
        compose.waitUntil(10_000) { bo.friends.groups.state.value.groups!!.isNotEmpty() }
        val group = bo.friends.groups.state.value.groups!!.single()

        var shown by mutableStateOf("friends")
        var style by mutableStateOf(LookStyle.CLASSIC)
        compose.setContent {
            AppTheme(Look(style = style)) {
                Surface {
                    when (shown) {
                        "friends" -> FriendsScreen(ann, emptyList(), {}, {}, {}, onOpenGroup = { shown = it }, onJoinGroup = { shown = "join" })
                        "join" -> JoinGroupScreen(ann.friends.groups, true, { shown = "friends" }) { shown = it }
                        else -> GroupScreen(shown, ann) { shown = "friends" }
                    }
                }
            }
        }
        press("Playgroups")
        wait("Play together often?")
        press("Join a group")
        compose.onNode(hasSetTextAction()).performTextInput("ABCDEFGH")
        press("Join")
        wait("No playgroup has that code")
        compose.onNodeWithContentDescription("Back").performClick()
        press("Playgroups")
        press("Join a group")
        compose.onNode(hasSetTextAction()).performTextInput(group.code.lowercase())
        press("Join")
        wait("No games yet")
        compose.onNodeWithText("Friday Commander").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        press("Playgroups")
        wait("2 members")
        save("layout-groups")
        press("Friday Commander")
        wait("No games yet")

        // A few weeks later. Dee and Cy have no account.
        val (a, b) = ann.uid!! to bo.uid!!
        fun seat(who: String, name: String, deck: String, won: Boolean) = GroupSeat(who, name, deck, deck, if (won) GameResult.WIN else GameResult.LOSS)
        val games = listOf(0, 0, 1, 2, 0, 1, 0, 3, 2, 0, 1)
        games.forEachIndexed { i, winner ->
            val seats = listOf(
                seat(a, "Ann", if (i % 3 == 0) "Dragon Hoard" else "Elf Parade", winner == 0), seat(b, "Bo", "Burn Everything", winner == 1),
                seat(guest("Cy"), "Cy", "Zombie Walk", winner == 2), seat(guest("Dee"), "Dee", "Pillow Fort", winner == 3),
            ).filterIndexed { n, _ -> n < 3 || i == 7 }
            firebase.put("groups/${group.id}/games/g$i", mapOf("by" to b, "at" to "${System.currentTimeMillis() - i * 86_400_000L * 40}", "seats" to seatsToJson(seats)))
        }
        // Any change there makes the page look again.
        ann.friends.groups.removeGame(group.id, "none")
        wait("Leaderboard")
        compose.onNodeWithContentDescription("Place 1: Ann, 45% wins").assertExists()
        compose.onNodeWithText("Dragon Hoard").assertExists()
        save("group-stats")
        press("This month")
        wait("1 game ·")
        compose.waitUntilDoesNotExist(hasContentDescription("Place 1", substring = true))
        press("All time")
        press("Bo")
        compose.waitUntilAtLeastOneExists(hasContentDescription("Bo won 3 and Ann won 5 of 11 games together"), 5_000)
        compose.runOnIdle { style = LookStyle.MOON }
        save("group-stats-moon")
        compose.runOnIdle { style = LookStyle.CLASSIC }

        press("Games")
        wait("Zombie Walk")
        save("group-games")
        press("Members")
        press("Show QR code")
        compose.onNodeWithContentDescription("QR code to join Friday Commander").assertExists()
        compose.onNodeWithText("Dee").assertExists()
        save("group-members")

        compose.onNodeWithContentDescription("More options").performClick()
        press("Leave group")
        wait("Leave Friday Commander?")
        press("Leave")
        // Back on the page of friends.
        press("Playgroups")
        wait("Play together often?")
        assertTrue(ann.friends.groups.state.value.groups!!.isEmpty())
    }

    @Test fun `the end of a game asks what it counts for`() {
        val game = LifeGame.newGame(listOf(Seat("Ann"), Seat("Bo", friendId = "b"), Seat("Cy")), 40, 1)
        val groups = listOf("g1" to "Friday", "g2" to "Work").map { (id, name) -> Playgroup(id, name, "a", listOf("a", "b"), "", "") }
        val saved = ArrayList<Pair<Int?, CountFor?>>()
        var likely by mutableStateOf(CountFor("g1", null))
        compose.setContent { AppTheme { Surface { EndGameContent(game, { w, c, _ -> saved += w to c }, {}, groups, likely) } } }
        press("Cy")
        compose.onNodeWithText("Save and reset").assertIsNotEnabled()
        press("I didn't play")
        press("Save and reset")
        press("Ann")
        compose.waitForIdle()
        save("group-end")
        compose.onAllNodesWithText("Ann")[1].performScrollTo().performClick()
        press("Work")
        press("Save and reset")
        press("None")
        press("Save and reset")
        assertEquals(listOf(2 to CountFor("g1", null), 0 to CountFor("g2", 0), 0 to CountFor(null, 0)), saved)
    }

    @Test fun `a game without saved players goes in the history`() {
        val game = LifeGame.newGame(listOf(Seat("Ann"), Seat("Cy")), 40, 1)
        val saved = ArrayList<Int?>()
        var groups by mutableStateOf(emptyList<Playgroup>())
        compose.setContent { AppTheme { Surface { EndGameContent(game, { w, _, _ -> saved += w }, {}, groups) } } }
        compose.onNodeWithText("Goes in the game history.").assertExists()
        compose.onNodeWithText("Save and reset").assertIsNotEnabled()
        press("Cy")
        press("Save and reset")
        assertEquals(listOf<Int?>(1), saved)
        // A playgroup needs to know who's who.
        compose.runOnIdle { groups = listOf(Playgroup("g", "Friday", "a", listOf("a"), "", "")) }
        press("Friday")
        compose.onNodeWithText("Save and reset").assertIsNotEnabled()
        press("I didn't play")
        compose.waitUntilAtLeastOneExists(hasText("Save and reset") and isEnabled())
    }

    @Test fun `the QR code can be read`() {
        compose.setContent { AppTheme(Look(style = LookStyle.STARS)) { Box { QrCode("SCRYWOLF-GROUP:ABCD2345", "code", Modifier.size(260.dp)) } } }
        val picture = this.picture()
        val place = compose.onNodeWithContentDescription("code").fetchSemanticsNode().boundsInWindow
        val (w, h) = place.width.toInt() to place.height.toInt()
        val pixels = IntArray(w * h).also { picture.getPixels(it, 0, w, place.left.toInt(), place.top.toInt(), w, h) }
        // As the camera gives it: turned, and with some room at the end of each row.
        val stride = h + 16
        val luma = ByteArray(stride * w)
        for (y in 0 until h) for (x in 0 until w) luma[x * stride + (h - 1 - y)] = (pixels[y * w + x] and 0xFF).toByte()
        assertEquals("SCRYWOLF-GROUP:ABCD2345", readQr(luma, stride, h, w))
        assertNull(readQr(ByteArray(10_000), 100, 100, 100))
    }
}
