package org.coepoe.app.lembar.ui.sources

import android.net.Uri
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.data.SourceDao
import org.coepoe.app.lembar.data.SourceEntity
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.source.LocalFolders
import org.coepoe.app.lembar.source.scan.ScanScheduler
import timber.log.Timber
import javax.inject.Inject

private const val STOP_TIMEOUT_MS = 5_000L

@HiltViewModel
class SourcesViewModel
    @Inject
    constructor(
        private val sourceDao: SourceDao,
        private val folders: LocalFolders,
        private val scans: ScanScheduler,
    ) : ViewModel() {
        private val localSources =
            sourceDao.observeAll().map { all -> all.filter { it.kind == SourceKind.LOCAL_TREE } }

        /** Null until the first load, so the empty text does not flash. */
        val sources: StateFlow<List<SourceEntity>?> =
            localSources.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

        val scanning: StateFlow<Boolean> =
            scans.scanning.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

        private val _message = MutableStateFlow<Int?>(null)

        /** String resource of the error to show once. */
        val message: StateFlow<Int?> = _message.asStateFlow()

        // The picker's result and the resume refresh arrive together; interleaved, the refresh could
        // overwrite a fresh grant with the error it saw just before.
        private val mutex = Mutex()

        fun showMessage(
            @StringRes text: Int,
        ) {
            _message.value = text
        }

        fun messageShown() {
            _message.value = null
        }

        fun scan() = scans.scanNow()

        /** Rechecks every folder; a lost one is only marked, its books stay. */
        fun refresh() =
            launchLocked {
                localSources.first().forEach { source ->
                    val reachable = folders.findName(source.uriOrUrl.toUri()) != null
                    val state = if (reachable) SourceState.OK else SourceState.ERROR
                    if (state != source.state) sourceDao.setState(source.id, state)
                }
            }

        /** Adds the picked [tree]. When granting access again, [expectedUri] is the address of that source. */
        fun onFolderPicked(
            tree: Uri,
            expectedUri: String?,
        ) = launchLocked {
            val alreadyGranted = folders.hasPermission(tree)
            when {
                // Another folder is another source: its id comes from the address.
                expectedUri != null && expectedUri != tree.toString() -> {
                    showMessage(R.string.sources_error_other_folder)
                }

                !folders.takePermission(tree) -> {
                    showMessage(R.string.sources_error_grant)
                }

                else -> {
                    val name = folders.findName(tree)
                    val id =
                        runCatching {
                            sourceDao.findOrCreate(
                                kind = SourceKind.LOCAL_TREE,
                                name = name?.ifBlank { null } ?: tree.lastPathSegment.orEmpty(),
                                uriOrUrl = tree.toString(),
                            )
                        }.onFailure {
                            // An older grant belongs to a source that still needs it; after a cancel the row may exist.
                            if (!alreadyGranted && it !is CancellationException) folders.releasePermission(tree)
                        }.getOrThrow()
                    sourceDao.setState(id, if (name != null) SourceState.OK else SourceState.ERROR)
                    scans.scanNow()
                }
            }
        }

        /** Forgets the folder and gives its grant back; books and progress stay in the library. */
        fun remove(source: SourceEntity) =
            launchLocked {
                sourceDao.delete(source.id)
                folders.releasePermission(source.uriOrUrl.toUri())
            }

        // Whatever Room or a document provider throws must not crash the app.
        @Suppress("TooGenericExceptionCaught")
        private fun launchLocked(block: suspend () -> Unit) =
            viewModelScope.launch {
                try {
                    mutex.withLock { block() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Class name only: the message may hold a folder URI.
                    Timber.w("source operation failed: %s", e.javaClass.simpleName)
                    showMessage(R.string.sources_error_generic)
                }
            }
    }
