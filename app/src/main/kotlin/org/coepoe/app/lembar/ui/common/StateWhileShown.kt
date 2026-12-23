package org.coepoe.app.lembar.ui.common

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

private const val STOP_TIMEOUT_MS = 5_000L

/** Collects only while a screen shows it; the timeout spans a rotation. */
fun <T> Flow<T>.stateWhileShown(
    scope: CoroutineScope,
    initial: T,
): StateFlow<T> = stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), initial)
