package org.coepoe.app.lembar.ui.reader

import android.os.Looper
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.coepoe.app.lembar.dictionary.Dictionary
import org.coepoe.app.lembar.dictionary.FakeConnection
import org.coepoe.app.lembar.dictionary.Lookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.Semaphore

private const val TIMEOUT_MS = 10_000L

@RunWith(RobolectricTestRunner::class)
class DefineViewModelTest {
    private var status = -1

    // Held back: an answer before define() suspends would skip Loading.
    private val answers = Semaphore(0)
    private val viewModel =
        DefineViewModel(
            Dictionary {
                answers.acquire()
                FakeConnection(it, status)
            },
        )

    private fun awaitLookup(expected: Lookup) =
        runBlocking {
            withTimeout(TIMEOUT_MS) {
                while (viewModel.state.value?.lookup != expected) {
                    shadowOf(Looper.getMainLooper()).idle()
                    delay(10)
                }
            }
        }

    @Test
    fun `loads, fails, and can be tried again`() {
        viewModel.define("kata,")
        assertEquals(DefineState("kata,", Lookup.Loading), viewModel.state.value)
        answers.release()
        awaitLookup(Lookup.Failed)

        status = 404
        viewModel.define("kata,")
        assertEquals(DefineState("kata,", Lookup.Loading), viewModel.state.value)
        answers.release()
        awaitLookup(Lookup.NotFound)
    }

    @Test
    fun `an answer after closing does not open the sheet again`() {
        viewModel.define("kata")
        viewModel.close()
        answers.release()
        runBlocking { delay(200) }
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(viewModel.state.value)
    }
}
