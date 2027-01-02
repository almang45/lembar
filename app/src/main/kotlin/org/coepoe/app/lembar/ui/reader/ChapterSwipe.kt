package org.coepoe.app.lembar.ui.reader

import android.graphics.PointF
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.DragEvent
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import kotlin.math.abs

private val MIN_SWIPE = 64.dp

/**
 * Watches the finger before the page gets it and consumes nothing. Not Readium's drag events: they come from a script
 * in the page, which a chapter that cannot be loaded does not have.
 */
@OptIn(ExperimentalReadiumApi::class)
internal fun Modifier.chapterSwipe(
    canPan: (direction: Int) -> Boolean,
    onSwipe: (direction: Int) -> Unit,
) = pointerInput(Unit) {
    val swipe = ChapterSwipe(MIN_SWIPE.toPx(), canPan, onSwipe)
    awaitEachGesture {
        val start = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position

        fun send(
            type: DragEvent.Type,
            position: Offset,
        ) {
            val offset = position - start
            swipe.onDrag(DragEvent(type, PointF(start.x, start.y), PointF(offset.x, offset.y)))
        }
        send(DragEvent.Type.Start, start)
        var change: PointerInputChange?
        do {
            // A second finger ends the swipe. So does a cancel, as from the back gesture: Compose sends a consumed up.
            change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull()?.takeUnless { it.isConsumed }
            if (change != null) send(if (change.pressed) DragEvent.Type.Move else DragEvent.Type.End, change.position)
        } while (change?.pressed == true)
    }
}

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
) {
    private var pans = emptySet<Int>()
    private var height = 0f

    fun onDrag(event: DragEvent) {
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
    }
}

/** Not while the page is still loading, which moves it as well. */
internal fun ShownPage.onTouched() {
    if (navigator?.shownPages()?.any() == true) touched = true
}

/** Only while scrolling: pages, also those of a fixed layout, are turned by Readium itself. */
@OptIn(ExperimentalReadiumApi::class)
internal fun EpubNavigatorFragment.swipeChapter(
    publication: Publication,
    steps: ChapterSteps,
    direction: Int,
) {
    if (!overflow.value.scroll) return
    lifecycleScope.launch { openChapter(publication, steps, inReadingOrder(direction)) }
}

/** 1 is to the right in [direction], and the next page or chapter in the result. */
@OptIn(ExperimentalReadiumApi::class)
internal fun EpubNavigatorFragment.inReadingOrder(direction: Int) =
    if (overflow.value.readingProgression == ReadingProgression.RTL) -direction else direction

/** [by] is 1 for the next chapter and -1 for the previous one, which opens at its last screen when [atEnd]. */
@OptIn(ExperimentalReadiumApi::class)
internal fun EpubNavigatorFragment.stepChapter(
    publication: Publication,
    steps: ChapterSteps,
    by: Int,
    atEnd: Boolean = false,
) {
    val chapters = publication.readingOrder
    val chapter = steps.step(by, chapters.size)?.let(chapters::get) ?: return
    val start = publication.locatorFromLink(chapter) ?: return
    // Readium keeps the place until the chapter has loaded, and reports none before.
    go(if (atEnd) start.copy(locations = Locator.Locations(progression = 1.0)) else start)
}

/** Counts from the chapter asked for last, as the navigator reports it late, or never when it cannot be loaded. */
internal class ChapterSteps {
    private var reported by mutableStateOf<Int?>(null)
    private var requested by mutableStateOf<Int?>(null)

    fun onReported(chapter: Int?) {
        // The same one again is a late report from before the request.
        if (chapter != reported) requested = null
        reported = chapter
    }

    /** The chapter reported last is laid out again, and one that was asked for but never came is not. */
    fun onLayoutChanged() {
        requested = null
    }

    /** By something else than a step, like the table of contents. */
    fun onJump(chapter: Int?) {
        requested = chapter
    }

    /** Where [step] would go; null when there is no such chapter. */
    fun target(
        by: Int,
        chapters: Int,
    ): Int? = (requested ?: reported)?.plus(by)?.takeIf { it in 0 until chapters }

    fun step(
        by: Int,
        chapters: Int,
    ): Int? {
        val target = target(by, chapters)
        if (target != null) requested = target
        return target
    }
}
