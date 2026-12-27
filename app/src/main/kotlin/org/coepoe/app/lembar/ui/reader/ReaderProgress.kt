package org.coepoe.app.lembar.ui.reader

import android.content.res.Resources
import org.coepoe.app.lembar.R
import kotlin.math.roundToInt

private const val PERCENT = 100

/** How far into the book, and in which file of its reading order; empty as long as neither is known. */
internal fun Resources.progressText(
    totalProgression: Double?,
    chapter: Int?,
    chapters: Int,
): String =
    listOfNotNull(
        totalProgression?.let { getString(R.string.reader_progress, (it * PERCENT).roundToInt()) },
        chapter?.let { getString(R.string.reader_chapter, it + 1, chapters) },
    ).joinToString(" · ")
