package org.coepoe.app.lembar.ui.reader

import android.content.res.Resources
import org.coepoe.app.lembar.R
import kotlin.math.roundToInt

private const val PERCENT = 100

/** How far into the book, and the [title] of the entry being read; empty as long as neither is known. */
internal fun Resources.progressText(
    totalProgression: Double?,
    title: String? = null,
): String =
    listOfNotNull(
        totalProgression?.let { getString(R.string.reader_progress, (it * PERCENT).roundToInt()) },
        title,
    ).joinToString(" · ")
