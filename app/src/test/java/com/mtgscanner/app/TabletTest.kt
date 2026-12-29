package com.mtgscanner.app

import androidx.lifecycle.ViewModelProvider
import android.os.Bundle
import android.app.Application
import android.app.Activity
import org.robolectric.shadows.ShadowNetworkInfo
import org.robolectric.Shadows.shadowOf
import android.net.NetworkInfo
import android.net.ConnectivityManager
import android.content.Context
import org.junit.Assert.assertSame
import androidx.test.core.app.ApplicationProvider
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import com.mtgscanner.app.scan.turnToScreen
import com.mtgscanner.app.ui.AppNav
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.data.turnOrder
import com.mtgscanner.app.ui.placeRotation
import com.mtgscanner.app.ui.placeRows
import com.mtgscanner.app.ui.rowsFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The app doesn't fetch prices and tags then. Filing those keeps the database busy, and a test shouldn't need the internet. */
private fun onMobileData() {
    val network = ApplicationProvider.getApplicationContext<Context>().getSystemService(ConnectivityManager::class.java)
    shadowOf(network).setActiveNetworkInfo(
        ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_MOBILE, 0, true, NetworkInfo.State.CONNECTED),
    )
    assertTrue(network.isActiveNetworkMetered)
}

/** A tablet can be turned, and the pages make use of its width. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "sw924dp-w1480dp-h924dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class TabletTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = compose.activity.application as MtgApp

    private fun open() {
        startMlKit(app)
        val models = viewModels(compose.activity)
        compose.setContent {
            AppTheme {
                Surface {
                    AppNav(
                        models[ScannerViewModel::class.java], models[LibraryViewModel::class.java], models[BoxesViewModel::class.java],
                        models[GameViewModel::class.java], app.account, app.valueAlert, app.look, onCheckUpdates = {}, hasCamera = false,
                        cameraPermissionScreen = { Text("Camera needed") },
                    )
                }
            }
        }
    }

    private fun box(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    @Test fun `tabs are at the side, and a game faces the long sides`() {
        open()
        assertTrue(box("Friends").left.value < 100 && box("Scan").left.value < 100)
        compose.onNodeWithText("Game").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Start game"), 10_000)
        compose.onNodeWithText("Player 1").performClick()
        compose.onNodeWithText("Player 1").performTextReplacement("Ann")
        assertTrue("${box("Start game")}", box("Ann").let { it.left.value > 300 && it.right.value < 1200 })
        compose.onNodeWithText("Start game").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Where's everyone sitting?"), 10_000)
        compose.onNodeWithText("Done").performClick()
        fun top(player: String) = compose.onNodeWithContentDescription("$player, 40 life").getUnclippedBoundsInRoot().top.value < 462
        assertEquals(listOf(false, true, false, true), listOf("Ann", "Player 2", "Player 3", "Player 4").map(::top))
    }

    @Test fun `everyone has the same neighbours whichever way the tablet is held`() {
        assertEquals(listOf(listOf(1, 3), listOf(0, 2, 4)), placeRows(5, sideways = true))
        // Of two, the first is at the bottom.
        listOf(true, false).forEach { assertEquals(listOf(listOf(1), listOf(0)), placeRows(2, it)); assertEquals(listOf(0, 180), (0..1).map { p -> placeRotation(2, p, it) }) }
        assertEquals(listOf(0, 180, 0, 180), (0..3).map { placeRotation(4, it, sideways = true) })
        assertEquals(listOf(90, 270, 90, 270), (0..3).map { placeRotation(4, it) })
        // The table clockwise from the top left, whichever way it's held.
        for (n in 3..6) for (sideways in listOf(true, false)) {
            val rows = placeRows(n, sideways)
            val around = if (sideways) rows[0] + rows[1].reversed() else rows.mapNotNull { it.getOrNull(1) } + rows.map { it[0] }.reversed()
            assertEquals("$n $sideways", turnOrder(n), around)
        }
    }

    @Test fun `on your own phone the others sit around you`() {
        fun rows(n: Int, sideways: Boolean = false) = rowsFrom(0, (0 until n).toList(), sideways)
        assertEquals(listOf(listOf(1), listOf(0)), rows(2))
        assertEquals(listOf(listOf(1, 2), listOf(0)), rows(3))
        assertEquals(listOf(listOf(2), listOf(1, 3), listOf(0)), rows(4))
        assertEquals(listOf(listOf(2, 3), listOf(1, 4), listOf(0)), rows(5))
        assertEquals(listOf(listOf(3), listOf(2, 4), listOf(1, 5), listOf(0)), rows(6))
        assertEquals(listOf(listOf(1, 2, 3), listOf(0)), rows(4, true))
        assertEquals(listOf(listOf(2, 3, 4), listOf(1, 5), listOf(0)), rows(6, true))
        assertEquals("from the middle", listOf(listOf(3), listOf(2, 0), listOf(1)), rowsFrom(1, listOf(0, 1, 2, 3)))
    }

    @Test fun `pictures are turned to match the screen`() {
        assertEquals("held as the screen is", 0, turnToScreen(forScreen = 90, byCameraX = 90))
        assertEquals("on its side with the screen locked upright", 90, turnToScreen(forScreen = 90, byCameraX = 0))
        assertEquals(270, turnToScreen(forScreen = 0, byCameraX = 90))
    }

    @Test fun `only tablets turn`() {
        startMlKit(app)
        onMobileData()
        fun wanted() = Robolectric.buildActivity(MainActivity::class.java).create().use { it.get().requestedOrientation }
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, wanted())
        RuntimeEnvironment.setQualifiers("sw411dp-w411dp-h891dp-port-xhdpi")
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, wanted())
    }
}

/** Through the app's real activity, as it's the one that says that it handles turning. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "sw924dp-w1480dp-h924dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class TurningTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun `turning it keeps the page and what was typed`() {
        startMlKit(ApplicationProvider.getApplicationContext())
        onMobileData()
        // Made before the page asks for them, which would get those of an earlier test's application, see [viewModels].
        val app = ApplicationProvider.getApplicationContext<MtgApp>()
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) = viewModels(activity as ComponentActivity).let { models ->
                listOf(ScannerViewModel::class, LibraryViewModel::class, BoxesViewModel::class, GameViewModel::class).forEach { models[it.java] }
            }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var first: MainActivity? = null
            scenario.onActivity { first = it }
            scenario.onActivity { assertSame(app, ViewModelProvider(it)[LibraryViewModel::class.java].getApplication<MtgApp>()) }
            fun top(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot().top.value
            compose.onNodeWithText("Game").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Start game"), 10_000)
            compose.onNodeWithText("Player 1").performClick()
        compose.onNodeWithText("Player 1").performTextReplacement("Ann")
            assertTrue("the tabs are at the side", top("Scan") < top("Start game"))
            RuntimeEnvironment.setQualifiers("sw924dp-w924dp-h1480dp-port-mdpi")
            compose.waitForIdle()
            scenario.onActivity { assertSame(first, it) }
            assertTrue("the tabs are at the bottom", top("Scan") > top("Start game"))
            compose.onNodeWithText("Ann").assertExists()
            compose.onNodeWithText("Start game").performClick()
            compose.waitUntilAtLeastOneExists(hasText("Done"), 10_000)
            compose.onNodeWithText("Done").performClick()
            compose.waitUntilAtLeastOneExists(hasContentDescription("Ann, 40 life"), 10_000)
            // Not back to the game settings, though nothing has been counted yet.
            RuntimeEnvironment.setQualifiers("sw924dp-w1480dp-h924dp-land-mdpi")
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Ann, 40 life").assertExists()
        }
    }
}
