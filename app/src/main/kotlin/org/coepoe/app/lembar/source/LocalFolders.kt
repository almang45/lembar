package org.coepoe.app.lembar.source

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/** SAF grants of the folders picked with `ACTION_OPEN_DOCUMENT_TREE`. Never logs a URI: it holds folder names. */
class LocalFolders
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val resolver = context.contentResolver

        /** Makes the picker's grant survive a restart; false when the provider does not allow that. */
        fun takePermission(tree: Uri): Boolean =
            try {
                resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            } catch (e: SecurityException) {
                Timber.w("cannot persist folder grant: %s", e.javaClass.simpleName)
                false
            }

        fun releasePermission(tree: Uri) {
            if (!hasPermission(tree)) return
            try {
                resolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: SecurityException) {
                // Revoked between the check and the call: nothing left to release.
                Timber.w("cannot release folder grant: %s", e.javaClass.simpleName)
            }
        }

        /** The folder's display name, or null when the grant is revoked or the folder is gone. */
        suspend fun findName(tree: Uri): String? =
            withContext(Dispatchers.IO) { if (hasPermission(tree)) queryName(tree) else null }

        fun hasPermission(tree: Uri): Boolean =
            resolver.persistedUriPermissions.any { it.isReadPermission && it.uri == tree }

        private fun queryName(tree: Uri): String? =
            // Any provider may be behind the URI, and whatever it throws means the folder cannot be opened.
            runCatching {
                resolver
                    .query(documentUri(tree), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0).orEmpty() else null }
            }.onFailure { Timber.w("cannot query folder: %s", it.javaClass.simpleName) }
                .getOrNull()

        companion object {
            /** The folder itself as a document: what queries and `EXTRA_INITIAL_URI` need instead of the bare tree. */
            fun documentUri(tree: Uri): Uri =
                DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        }
    }
