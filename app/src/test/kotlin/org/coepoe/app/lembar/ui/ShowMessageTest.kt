package org.coepoe.app.lembar.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.ui.common.ShowMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ShowMessageTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun `message does not show again when the screen comes back`() {
        var message by mutableStateOf<Int?>(R.string.error_generic)
        var onScreen by mutableStateOf(true)
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            controller.get().setContent {
                if (onScreen) {
                    val snackbar = remember { SnackbarHostState() }
                    ShowMessage(message, snackbar, onShown = { message = null })
                    SnackbarHost(snackbar)
                }
            }
            val snackbar = compose.onNodeWithText("Something went wrong. Try again.")
            snackbar.assertIsDisplayed()

            onScreen = false
            compose.waitForIdle()
            onScreen = true
            compose.waitForIdle()

            snackbar.assertDoesNotExist()
        }
    }
}
