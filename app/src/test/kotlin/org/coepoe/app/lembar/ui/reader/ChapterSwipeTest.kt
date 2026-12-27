package org.coepoe.app.lembar.ui.reader

import android.graphics.PointF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.input.DragEvent
import org.readium.r2.shared.ExperimentalReadiumApi
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalReadiumApi::class)
@RunWith(RobolectricTestRunner::class)
class ChapterSwipeTest {
    private val pans = mutableSetOf<Int>()
    private val swipes = mutableListOf<Int>()
    private val listener = ChapterSwipe(minDistance = 100f, canPan = { it in pans }, onSwipe = { swipes += it })

    private fun drag(vararg offsets: Pair<Float, Float>): List<Int> {
        swipes.clear()

        fun send(
            type: DragEvent.Type,
            offset: Pair<Float, Float>,
        ) = listener.onDrag(DragEvent(type, PointF(500f, 500f), PointF(offset.first, offset.second)))
        send(DragEvent.Type.Start, 0f to 0f)
        offsets.forEach { send(DragEvent.Type.Move, it) }
        send(DragEvent.Type.End, offsets.last())
        return swipes.toList()
    }

    @Test
    fun `clearly horizontal swipe turns the chapter`() {
        assertEquals(listOf(1), drag(-100f to 49f))
        assertEquals(listOf(-1), drag(100f to -49f))
    }

    @Test
    fun `short or slanted drag does not`() {
        assertEquals(emptyList<Int>(), drag(-99f to 0f))
        assertEquals(emptyList<Int>(), drag(-150f to 75f))
        assertEquals(emptyList<Int>(), drag(60f to 190f))
    }

    @Test
    fun `scroll that returns to its height does not`() {
        assertEquals(emptyList<Int>(), drag(-50f to 400f, -150f to 0f))
        assertEquals("the next swipe starts anew", listOf(1), drag(-150f to 0f))
    }

    @Test
    fun `wide page moves before the chapter turns`() {
        pans += 1
        assertEquals(emptyList<Int>(), drag(-150f to 0f))
        assertEquals(listOf(-1), drag(150f to 0f))
        pans.clear()
        assertEquals(listOf(1), drag(-150f to 0f))
    }

    @Test
    fun `quick swipes count from the chapter asked for`() {
        val steps = ChapterSteps()
        assertNull(steps.step(1, chapters = 10))
        steps.onReported(5)
        assertEquals(6, steps.step(1, chapters = 10))
        steps.onReported(5)
        assertEquals(5, steps.step(-1, chapters = 10))
        assertEquals(6, steps.step(1, chapters = 10))
        steps.onReported(6)
        // A link in the text.
        steps.onReported(9)
        assertNull(steps.step(1, chapters = 10))
        assertEquals(8, steps.step(-1, chapters = 10))
    }

    @Test
    fun `swipe after a jump counts from there`() {
        val steps = ChapterSteps()
        steps.onReported(5)
        steps.onJump(2)
        assertEquals(3, steps.step(1, chapters = 10))
    }

    @Test
    fun `chapter that never came is forgotten when the mode changes`() {
        val steps = ChapterSteps()
        steps.onReported(5)
        assertEquals(6, steps.step(1, chapters = 10))
        steps.onLayoutChanged()
        assertEquals(6, steps.step(1, chapters = 10))
    }
}
