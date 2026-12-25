package org.coepoe.app.lembar.ui.reader

import org.readium.r2.navigator.input.DragEvent
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.shared.ExperimentalReadiumApi
import kotlin.math.abs

/**
 * Tells a clearly horizontal swipe from a slanted scroll, which Readium's own page turns while scrolling do not.
 * [onSwipe] gets the direction in which the content moves on, as in `View.canScrollHorizontally`: 1 is a swipe to the
 * left. When the page itself [canPan] that way, the finger moves the page and not the chapter.
 */
@OptIn(ExperimentalReadiumApi::class)
internal class ChapterSwipe(
    private val minDistance: Float,
    private val canPan: (direction: Int) -> Boolean,
    private val onSwipe: (direction: Int) -> Unit,
) : InputListener {
    private var pans = emptySet<Int>()
    private var height = 0f

    override fun onDrag(event: DragEvent): Boolean {
        if (event.type == DragEvent.Type.Start) {
            // Asked now, as the page may have reached its edge by the end of this drag.
            pans = setOf(-1, 1).filterTo(mutableSetOf(), canPan)
            height = 0f
        }
        // The largest, as a scroll down and up again ends where it began.
        height = maxOf(height, abs(event.offset.y))
        val width = abs(event.offset.x)
        val direction = if (event.offset.x < 0) 1 else -1
        val horizontal = width >= minDistance && width > 2 * height
        if (event.type == DragEvent.Type.End && horizontal && direction !in pans) onSwipe(direction)
        return false
    }
}
