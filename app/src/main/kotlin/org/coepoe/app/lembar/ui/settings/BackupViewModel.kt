package org.coepoe.app.lembar.ui.settings

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.backup.BackupCopy
import org.coepoe.app.lembar.backup.Backups
import org.coepoe.app.lembar.backup.DamagedDatabaseException
import org.coepoe.app.lembar.backup.IncompleteBackupException
import org.coepoe.app.lembar.backup.UnusableBackupException
import org.coepoe.app.lembar.backup.reasonOf
import timber.log.Timber
import java.io.File
import javax.inject.Inject

@HiltViewModel
class BackupViewModel
    @Inject
    constructor(
        private val backups: Backups,
    ) : ViewModel() {
        private val _copies = MutableStateFlow(emptyList<BackupCopy>())
        val copies: StateFlow<List<BackupCopy>> = _copies.asStateFlow()

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        private val _unsafeRestore = MutableStateFlow<Uri?>(null)

        /** The backup to ask about once more, as the data it replaces is damaged and would be lost for good. */
        val unsafeRestore: StateFlow<Uri?> = _unsafeRestore.asStateFlow()

        private val _message = MutableStateFlow<Int?>(null)

        /** String resource of the outcome to show once. */
        val message: StateFlow<Int?> = _message.asStateFlow()

        init {
            viewModelScope.launch { _copies.value = backups.copies() }
        }

        fun showMessage(
            @StringRes text: Int,
        ) {
            _message.value = text
        }

        fun messageShown() {
            _message.value = null
        }

        /** Saves [copy], or a new backup when it is null. */
        fun save(
            copy: File?,
            target: Uri,
        ) = run(R.string.backup_save_failed) {
            val checked = if (copy == null) backups.create(target) else backups.save(copy, target)
            showMessage(
                when {
                    copy != null && reasonOf(copy) == BackupCopy.Reason.DAMAGED -> R.string.backup_saved_damaged
                    checked -> R.string.backup_saved
                    else -> R.string.backup_saved_unchecked
                },
            )
        }

        /** Does not return when it works: the app starts again. */
        fun restore(
            source: Uri,
            evenIfDamaged: Boolean = false,
        ) = run(R.string.backup_restore_failed) {
            try {
                backups.restore(source, evenIfDamaged)
                backups.restart()
            } catch (_: DamagedDatabaseException) {
                _unsafeRestore.value = source
            }
        }

        fun cancelUnsafeRestore() {
            _unsafeRestore.value = null
        }

        // Whatever Room or a document provider throws must not crash the app.
        @Suppress("TooGenericExceptionCaught")
        private fun run(
            @StringRes failed: Int,
            block: suspend () -> Unit,
        ) {
            if (_running.value) return
            _running.value = true
            viewModelScope.launch {
                // Leaving the screen must not stop a restore between its last step and the restart.
                withContext(NonCancellable) {
                    try {
                        block()
                    } catch (e: UnusableBackupException) {
                        showMessage(if (e.newer) R.string.backup_newer else R.string.backup_unusable)
                    } catch (_: DamagedDatabaseException) {
                        showMessage(R.string.backup_database_damaged)
                    } catch (e: Exception) {
                        // Class name only: the message may hold a URI or path.
                        Timber.w("backup operation failed: %s", e.javaClass.simpleName)
                        showMessage(if (e is IncompleteBackupException) R.string.backup_incomplete else failed)
                    }
                    _copies.value = backups.copies()
                }
                _running.value = false
            }
        }
    }
