package org.coepoe.app.lembar.ui.reader

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val LOADED = "\"loaded\""

@OptIn(ExperimentalCoroutinesApi::class)
class KeepPlaceTest {
    /** Gives [places] one by one and then the last one again and again. */
    private fun page(
        vararg places: String,
        fonts: () -> String = { LOADED },
    ): suspend (String) -> String? {
        val left = ArrayDeque(places.toList())
        return { script ->
            when {
                script == FONT_STATUS -> fonts()
                left.size > 1 -> left.removeFirst()
                else -> left.first()
            }
        }
    }

    @Test
    fun `settles when the place is the same twice in a row`() =
        runTest { assertEquals(0.4, awaitSettled(page("null", "0.2", "0.3", "0.4", "0.4", "0.9"))) }

    @Test
    fun `a page without a letter settles too`() = runTest { assertEquals(-1.0, awaitSettled(page("null", "-1"))) }

    @Test
    fun `waits for a slow page`() =
        runTest {
            val slow: suspend (String) -> String? = {
                when {
                    it == FONT_STATUS -> LOADED
                    currentTime < 3_000 -> "null"
                    else -> "0.4"
                }
            }
            assertEquals(0.4, awaitSettled(slow))
        }

    @Test
    fun `waits for the fonts`() =
        runTest {
            assertEquals(0.4, awaitSettled(page("0.4") { if (currentTime < 1_000) "\"loading\"" else LOADED }))
            assertTrue(currentTime >= 1_000)
        }

    @Test
    fun `an earlier place does not count once the page has none, as after a change of chapter`() =
        runTest { assertNull(awaitSettled(page("0.4", "null"))) }

    @Test
    fun `gives up on a page that never answers`() = runTest { assertNull(awaitSettled { awaitCancellation() }) }

    @Test
    fun `one place just before the time is up is not enough`() =
        runTest {
            var answered = false
            val late: suspend (String) -> String? = {
                if (answered) awaitCancellation()
                answered = true
                "0.4"
            }
            assertNull(awaitSettled(late))
        }
}
