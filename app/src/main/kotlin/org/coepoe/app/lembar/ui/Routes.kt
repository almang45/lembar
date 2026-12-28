package org.coepoe.app.lembar.ui

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object LibraryRoute

@Serializable
data object SettingsRoute

@Serializable
data object SourcesRoute

@Serializable
data class BookRoute(
    val id: String,
)

/**
 * [title] is the one to show: a book is not renamed while it is open. [locatorJson] is where to start instead of at the
 * stored position.
 */
@Serializable
data class ReaderRoute(
    val id: String,
    val title: String,
    val locatorJson: String? = null,
)

@Serializable
data class EditBookRoute(
    val id: String,
)

/** [name] is the title to show: a series is not renamed while its screen is open. */
@Serializable
data class SeriesRoute(
    val id: String,
    val name: String,
)
