package org.coepoe.app.lembar.ui.reader

import kotlinx.coroutines.CancellationException
import timber.log.Timber

/** Any database failure, e.g. a full disk, must not crash the reader. */
@Suppress("TooGenericExceptionCaught")
internal suspend fun <T> orNull(
    action: String,
    block: suspend () -> T,
): T? =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w("%s failed: %s", action, e.javaClass.simpleName)
        null
    }
