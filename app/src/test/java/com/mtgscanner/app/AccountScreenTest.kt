package com.mtgscanner.app

import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.ScryfallClient
import com.mtgscanner.app.data.db.MtgDatabase
import com.mtgscanner.app.data.parseCard
import com.mtgscanner.app.ui.AccountScreen
import com.mtgscanner.app.ui.AppTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Making an account on one phone and logging in on another, through the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class AccountScreenTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val firebase = FakeFirebase()
    private val databases = ArrayList<MtgDatabase>()

    @After fun close() { databases.forEach { it.close() }; firebase.close() }

    private fun phone(name: String): Pair<Repository, AccountManager> {
        val db = Room.inMemoryDatabaseBuilder(compose.activity, MtgDatabase::class.java).allowMainThreadQueries().build().also { databases += it }
        val repo = Repository(db, ScryfallClient())
        runBlocking {
            repo.saveVersion(
                parseCard(JSONObject("""{"id":"a","name":"A","set":"mkm","set_name":"Karlov","collector_number":"1","rarity":"rare","finishes":["nonfoil"]}"""))
            )
        }
        // Each phone has its own preferences.
        val context = object : android.content.ContextWrapper(compose.activity) {
            override fun getSharedPreferences(file: String, mode: Int) = super.getSharedPreferences("$name-$file", mode)
        }
        return repo to AccountManager(context, repo, File(compose.activity.cacheDir, name), firebase.project)
    }

    private fun fill(email: String, password: String) {
        listOf("Email" to email, "Password" to password).forEach { (label, text) ->
            val field = compose.onNode(hasSetTextAction() and hasText(label))
            field.performTextClearance()
            field.performTextInput(text)
        }
    }

    private fun wait(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 10_000)

    @Test fun `an account made on one phone fills another`() {
        val (repoA, a) = phone("a")
        val (repoB, b) = phone("b")
        runBlocking { repoA.changeCollection("a", false, 3) }
        var shown by mutableStateOf(a)
        compose.setContent { AppTheme { Surface { key(shown) { AccountScreen(shown, onBack = {}) } } } }

        compose.onNodeWithText("Create account").performClick()
        fill("me@example.com", "short")
        val button = compose.onAllNodes(hasText("Create account") and hasClickAction()).onLast()
        button.assertIsNotEnabled()
        fill("me@example.com", "long enough")
        button.assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextInput("Wolfie")
        button.performClick()
        wait("Everything saved")
        compose.waitUntil("a friend code by registering", 10_000) { a.friends.state.value.profile?.name == "Wolfie" }
        assertEquals(8, a.friends.state.value.profile!!.code.length)

        shown = b
        fill("me@example.com", "wrong")
        compose.onAllNodes(hasText("Log in") and hasClickAction()).onLast().performClick()
        wait("isn't right")
        fill("me@example.com", "long enough")
        compose.onAllNodes(hasText("Log in") and hasClickAction()).onLast().performClick()
        wait("Everything saved")
        assertEquals(3, runBlocking { repoB.ownedCount("a") })

        // As when the app is left on one phone and opened on the other.
        runBlocking { repoB.changeCollection("a", false, 1) }
        b.syncNow()
        compose.waitUntil(10_000) { firebase.saves == 2 }
        a.syncNow()
        compose.waitUntil(10_000) { runBlocking { repoA.ownedCount("a") } == 4 }

        compose.waitUntil(10_000) { !a.state.value.working }
        compose.onNodeWithText("Log out").performScrollTo().performClick()
        wait("I forgot my password")
        assertEquals(4, runBlocking { repoB.ownedCount("a") })
        assertEquals("logging out is for one phone", "me@example.com" to null, a.state.value.email to b.state.value.email)
    }

    @Test fun `leaving right after a change saves it at once`() {
        val (repo, account) = phone("a")
        account.signUp("me@example.com", "long enough")
        compose.waitUntil(10_000) { account.state.value.savedAt != null }
        // Noticing the change, at whatever moment that happens, mustn't put the save off.
        repeat(60) {
            val saves = firebase.saves
            runBlocking { repo.changeCollection("a", false, 1) }
            Thread.sleep(it / 20L, it % 20 * 50_000)
            account.syncNow()
            compose.waitUntil("change $it is saved", 5_000) { firebase.saves > saves }
        }
    }

    @Test fun `someone else logging in on the same phone gets only their own cards`() {
        val (repo, account) = phone("a")
        val (_, other) = phone("b")
        fun owned() = runBlocking { repo.ownedCount("a") }
        fun saved() = compose.waitUntil(10_000) { account.state.value.run { savedAt != null && !working } }
        runBlocking { repo.changeCollection("a", false, 3) }
        account.signUp("me@example.com", "long enough")
        saved()
        compose.setContent { AppTheme { Surface { AccountScreen(account, onBack = {}) } } }
        wait("Everything saved")
        // Changed just before logging out, so it's sent then.
        runBlocking { repo.changeCollection("a", false, 1) }
        compose.onNodeWithText("Log out").performScrollTo().performClick()
        wait("I forgot my password")
        assertEquals(4, owned())
        other.logIn("me@example.com", "long enough")
        compose.waitUntil(10_000) { other.state.value.savedAt != null }

        account.signUp("friend@example.com", "long enough")
        saved()
        assertEquals("nothing of the first person's", 0, owned())
        runBlocking { repo.changeCollection("a", false, 9) }
        compose.waitUntil(10_000) { !account.state.value.working }
        compose.onNodeWithText("Empty this account").performScrollTo().performClick()
        wait("friend@example.com are deleted")
        compose.onNodeWithText("Empty").performClick()
        wait("This account is empty now")
        assertEquals(0, owned())

        compose.onNodeWithText("Log out").performScrollTo().performClick()
        wait("I forgot my password")
        account.logIn("me@example.com", "long enough")
        saved()
        assertEquals("theirs again, without being asked", 4 to false, owned() to account.state.value.choosing)
    }

    @Test fun `a phone with its own cards waits for an answer`() {
        val (repoA, a) = phone("a")
        val (repoB, b) = phone("b")
        runBlocking { repoA.changeCollection("a", false, 3); repoB.changeCollection("a", false, 1) }
        a.signUp("me@example.com", "long enough")
        compose.waitUntil(10_000) { a.state.value.savedAt != null }
        compose.setContent { AppTheme { Surface { AccountScreen(b, onBack = {}) } } }
        b.logIn("me@example.com", "long enough")
        wait("both have cards")
        b.syncNow()
        compose.waitForIdle()
        assertEquals(1, runBlocking { repoB.ownedCount("a") })
        compose.onNodeWithText("Use my account's").performClick()
        compose.onNodeWithText("Replace").performClick()
        wait("Everything saved")
        assertEquals(3, runBlocking { repoB.ownedCount("a") })
        assertFalse(b.state.value.choosing)

        b.deleteAccount("long enough")
        wait("has been deleted")
        assertEquals(0, firebase.documentCount())
        assertEquals(3, runBlocking { repoB.ownedCount("a") })
    }
}
