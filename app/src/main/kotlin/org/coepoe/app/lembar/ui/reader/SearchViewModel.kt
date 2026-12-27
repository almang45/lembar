package org.coepoe.app.lembar.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import org.coepoe.app.lembar.epub.MAX_SEARCH_HITS
import org.coepoe.app.lembar.epub.tidy
import org.coepoe.app.lembar.epub.withoutBreaks
import org.coepoe.app.lembar.source.classNames
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.search.search
import timber.log.Timber
import javax.inject.Inject

/** Of the text around a hit, which in Readium's locator is much longer than a line. */
private const val MAX_BEFORE = 40
private const val MAX_AFTER = 80

enum class SearchStatus { RUNNING, DONE, LIMITED, FAILED }

data class SearchHit(
    val locator: Locator,
    val before: String,
    val match: String,
    val after: String,
)

data class SearchState(
    val query: String,
    val hits: List<SearchHit> = emptyList(),
    val status: SearchStatus = SearchStatus.RUNNING,
)

@HiltViewModel
class SearchViewModel
    @Inject
    constructor() : ViewModel() {
        private val _state = MutableStateFlow<SearchState?>(null)
        private val _shown = MutableStateFlow<Locator?>(null)
        private var job: Job? = null

        /** Null while nothing is searched. */
        val state: StateFlow<SearchState?> = _state.asStateFlow()

        /** The hit that was opened last, unless the reader went somewhere else after it. */
        val shown: StateFlow<Locator?> = _shown.asStateFlow()

        /** A blank [query] clears the results. */
        fun search(
            publication: Publication,
            query: String,
        ) {
            job?.cancel()
            _shown.value = null
            val text = query.trim()
            _state.value = if (text.isEmpty()) null else SearchState(text)
            if (text.isEmpty()) return
            job = viewModelScope.launch { publication.searchStates(text).collect { _state.value = it } }
        }

        fun onJump(target: Locator) {
            val hits = _state.value?.hits.orEmpty()
            _shown.value = target.takeIf { hits.any { hit -> hit.locator == it } }
        }
    }

/** The hits so far, each time a chapter has some. */
@OptIn(ExperimentalReadiumApi::class)
internal fun Publication.searchStates(query: String): Flow<SearchState> =
    flow {
        var state = SearchState(query)
        val results = search(query)
        while (state.status == SearchStatus.RUNNING) {
            val next = results?.next()
            next?.onFailure { Timber.w("searching the book failed: %s", it.classNames()) }
            state =
                if (next == null || next.isFailure) {
                    state.copy(status = SearchStatus.FAILED)
                } else {
                    state + next.getOrNull()?.locators
                }
            emit(state)
        }
        // Not IO: Readium calls itself for every chapter without a hit, and only a change of threads ends that stack.
    }.flowOn(Dispatchers.Default)

/** Null [locators] are the end of the book. */
private operator fun SearchState.plus(locators: List<Locator>?): SearchState {
    if (locators == null) return copy(status = SearchStatus.DONE)
    val all = hits + locators.map { it.toHit() }
    val status = if (all.size < MAX_SEARCH_HITS) SearchStatus.RUNNING else SearchStatus.LIMITED
    return copy(hits = all.take(MAX_SEARCH_HITS), status = status)
}

internal fun Locator.toHit(): SearchHit {
    val before = text.before.orEmpty().tidy().trimStart()
    val after = text.after.orEmpty().tidy().trimEnd()
    return SearchHit(
        locator = copy(text = text.withoutBreaks()),
        before = if (before.length > MAX_BEFORE) "…" + before.takeLast(MAX_BEFORE) else before,
        match = text.highlight.orEmpty().tidy(),
        after = if (after.length > MAX_AFTER) after.take(MAX_AFTER) + "…" else after,
    )
}
