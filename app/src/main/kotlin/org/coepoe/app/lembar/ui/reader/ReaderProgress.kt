package org.coepoe.app.lembar.ui.reader

import android.content.res.Resources
import org.coepoe.app.lembar.R
import kotlin.math.roundToInt

private const val PERCENT = 100

/** How far into the book, and the number of the entry being read; empty as long as neither is known. */
internal fun Resources.progressText(
    totalProgression: Double?,
    entry: TocPosition? = null,
): String =
    listOfNotNull(
        totalProgression?.let { getString(R.string.reader_progress, it.toPercent()) },
        entry?.let { getString(R.string.reader_progress_entry, it.number, it.count) },
    ).joinToString(" · ")

/** The same in words for a screen reader, with the title that the bar has no room for. */
internal fun Resources.progressDescription(
    totalProgression: Double?,
    entry: TocPosition?,
): String =
    listOfNotNull(
        totalProgression?.let { getString(R.string.reader_progress_spoken, it.toPercent()) },
        entry?.let { getString(R.string.reader_progress_entry_spoken, it.number, it.count, it.title) },
    ).joinToString(", ")

private fun Double.toPercent() = (this * PERCENT).roundToInt()
