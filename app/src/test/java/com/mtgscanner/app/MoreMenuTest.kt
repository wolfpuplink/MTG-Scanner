package com.mtgscanner.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mtgscanner.app.ui.AppTheme
import com.mtgscanner.app.ui.MoreMenu
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MoreMenuTest {
    @get:Rule val compose = screenRule()

    @Test fun `the menu stays open when it gets another option`() {
        var loaded by mutableStateOf(false)
        var made = false
        compose.setContent {
            AppTheme {
                var again by remember { mutableStateOf(false) }
                MoreMenu(listOf(if (loaded) "Make a token" to { made = true } else null, "Start again" to { again = !again }))
            }
        }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Start again").assertIsDisplayed()
        loaded = true
        compose.onNodeWithText("Make a token").performClick()
        assertTrue(made)
    }
}
