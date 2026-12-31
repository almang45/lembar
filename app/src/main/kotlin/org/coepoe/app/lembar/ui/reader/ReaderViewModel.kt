package org.coepoe.app.lembar.ui.reader

import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.data.BookDao
import org.coepoe.app.lembar.data.BookLocationDao
import org.coepoe.app.lembar.data.ReadingProgressDao
import org.coepoe.app.lembar.data.ReadingProgressEntity
import org.coepoe.app.lembar.epub.EpubOpener
import org.coepoe.app.lembar.epub.TocEntry
import org.coepoe.app.lembar.epub.tocEntries
import org.coepoe.app.lembar.source.FileStamp
import org.coepoe.app.lembar.source.LocalFolders
import org.coepoe.app.lembar.ui.ReaderRoute
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.locate
import org.readium.r2.shared.publication.services.locateProgression
import javax.inject.Inject

private const val SAVE_DELAY_MS = 2_000L
private const val STARTED = "started"

sealed interface ReaderState {
    data object Opening : ReaderState

    /** No location of the book can be opened. */
    data object Failed : ReaderState

    class Ready(
        val publication: Publication,
        val contents: List<TocEntry>,
    ) : ReaderState
}

private class OpenBook(
    val uri: Uri,
    val stamp: FileStamp?,
    val publication: Publication,
) {
    /** A missing stamp says nothing: the provider may only be busy, and the open book still works. */
    fun isReplaced(now: FileStamp?) = stamp != null && now != null && now != stamp
}

/** What is stored about a [TocPosition]; the number of entries is that of the book. */
private data class CurrentEntry(
    val number: Int,
    val title: String?,
)

/**
 * Holds the open book across a rotation and stores where the reader is. After process death, or when the file has
 * been replaced, the book is opened again at that place.
 */
@HiltViewModel
class ReaderViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        private val books: BookDao,
        private val locations: BookLocationDao,
        private val progress: ReadingProgressDao,
        private val folders: LocalFolders,
        private val opener: EpubOpener,
    ) : ViewModel() {
        private val route = savedState.toRoute<ReaderRoute>()

        val title: String = route.title

        // Only once: after process death the reader is somewhere else, and has been stored.
        private var start = route.locatorJson.takeIf { savedState.get<Boolean>(STARTED) == null }?.let(::parseLocator)

        private val _state = MutableStateFlow<ReaderState>(ReaderState.Opening)
        val state: StateFlow<ReaderState> = _state.asStateFlow()

        private val _locator = MutableStateFlow<Locator?>(null)

        /** Where the reader is; null at the beginning of a book that was never read. */
        val locator: StateFlow<Locator?> = _locator.asStateFlow()

        /** Where the reader got to, which is what is stored; [locator] differs while [isFallback]. */
        private val place = MutableStateFlow<Locator?>(null)

        /** The book has no chapter of [place] for now, and shows another one until the reader moves. */
        @Volatile
        private var isFallback = false

        /** Not when reading it failed: the reader is then not where they were, and must not lose that place. */
        @Volatile
        private var canSave = false

        private val _jumps = MutableSharedFlow<Locator>(extraBufferCapacity = 1)

        /** Where the pages have to go. Not replayed, as new pages start at [locator], which is there already. */
        val jumps: SharedFlow<Locator> = _jumps.asSharedFlow()

        private val currentEntry = MutableStateFlow<CurrentEntry?>(null)

        @Volatile
        private var saved: Pair<Locator?, CurrentEntry?> = null to null

        private val resumes = Channel<Unit>(Channel.CONFLATED)

        init {
            savedState[STARTED] = true
            // EpubOpener asks for IO.
            viewModelScope.launch(Dispatchers.IO) { hold() }
            viewModelScope.launch {
                combine(place, currentEntry, ::Pair).collectLatest {
                    delay(SAVE_DELAY_MS)
                    save()
                }
            }
        }

        /** Pages also report a new [locator] when they load or are laid out again; the reader has not [moved] then. */
        fun onLocatorChanged(
            locator: Locator,
            moved: Boolean,
        ) {
            // A late report from a navigator whose file was replaced must not undo the restored position.
            if (_state.value !is ReaderState.Ready) return
            if (moved) isFallback = false
            _locator.value = locator
            if (!isFallback) place.value = locator
        }

        /** Null before the first entry. */
        internal fun onEntryChanged(entry: TocPosition?) {
            if (!isFallback) currentEntry.value = entry?.let { CurrentEntry(it.number, it.title) }
        }

        /** Goes to a place in the book, or about as far into it when its chapter is gone. */
        fun jumpTo(target: Locator) {
            val publication = (_state.value as? ReaderState.Ready)?.publication ?: return
            viewModelScope.launch {
                val closest = publication.closestTo(target) ?: return@launch
                // Not only when the page reports it: the reader may close, or rotate, before that has loaded.
                isFallback = closest != target
                // That of the place before, and the pages only tell the one of the nearest place.
                if (isFallback) currentEntry.value = null
                _locator.value = closest
                place.value = target
                _jumps.emit(closest)
            }
        }

        /** Opens the book again if its file changed in the meantime, or if it failed before. */
        fun onResume() {
            resumes.trySend(Unit)
        }

        fun onPause() {
            // The screen may be closing: the write starts at once and outlives this scope.
            viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { withContext(NonCancellable) { save() } }
        }

        /** The pages can no longer be read, e.g. because the folder's grant was revoked. */
        fun onAccessLost() {
            _state.value = ReaderState.Failed
        }

        private suspend fun hold() {
            val stored = orNull("restoring the position") { progress.get(route.id).also { canSave = true } }
            val storedLocator = stored?.locatorJson?.let(::parseLocator)
            currentEntry.value = stored?.tocNumber?.let { CurrentEntry(it, stored.tocTitle) }
            saved = storedLocator to currentEntry.value
            _locator.value = storedLocator
            place.value = storedLocator
            while (true) {
                val book = open()
                if (book == null) {
                    // The screen resumes while the book opens; only a later resume is worth another try.
                    resumes.tryReceive()
                    _state.value = ReaderState.Failed
                    resumes.receive()
                    _state.value = ReaderState.Opening
                } else {
                    show(book)
                }
            }
        }

        /** Returns when the book has to be opened again. */
        private suspend fun show(book: OpenBook) {
            try {
                val contents = book.publication.tocEntries()
                // Without it the book is only missing under Continue reading.
                orNull("marking the book as opened") {
                    books.setOpened(route.id, System.currentTimeMillis(), contents.count { it.locator != null })
                }
                // Not before the book is open: a place it never showed must not replace the stored one.
                val asked = start?.takeIf { book.publication.closestTo(it) != null }
                start = null
                if (asked != null) place.value = asked
                val closest = place.value?.let { book.publication.closestTo(it) }
                isFallback = closest != place.value
                if (isFallback && asked != null) currentEntry.value = null
                _locator.value = closest
                _state.value = ReaderState.Ready(book.publication, contents)
                do {
                    resumes.receive()
                } while (_state.value is ReaderState.Ready && !book.isReplaced(folders.findStamp(book.uri)))
                _state.value = ReaderState.Opening
            } finally {
                book.publication.close()
            }
        }

        private suspend fun open(): OpenBook? =
            orNull("finding the book") { locations.urisOf(route.id) }.orEmpty().firstNotNullOfOrNull {
                val uri = it.toUri()
                // Before opening: a file replaced in between is then opened once more, not missed.
                val stamp = folders.findStamp(uri)
                opener.open(uri)?.let { publication -> OpenBook(uri, stamp, publication) }
            }

        /** The same place while its chapter still exists, else about as far into the book; null is the beginning. */
        private suspend fun Publication.closestTo(locator: Locator): Locator? =
            locate(locator) ?: locator.locations.totalProgression?.let { locateProgression(it) }

        private suspend fun save() {
            val locator = place.value
            val current = locator to currentEntry.value
            if (locator == null || !canSave || current == saved) return
            orNull("saving the position") {
                progress.upsert(
                    ReadingProgressEntity(
                        bookId = route.id,
                        locatorJson = locator.toJSON().toString(),
                        percent = locator.locations.totalProgression ?: 0.0,
                        updatedAt = System.currentTimeMillis(),
                        tocNumber = current.second?.number,
                        tocTitle = current.second?.title,
                    ),
                )
                saved = current
            }
        }
    }
