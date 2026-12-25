package org.coepoe.app.lembar.source

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.data.BookFormat
import org.coepoe.app.lembar.source.scan.ScannedFile
import timber.log.Timber
import javax.inject.Inject

private val CHILD_COLUMNS =
    arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE,
        Document.COLUMN_LAST_MODIFIED,
    )

private val FORMATS =
    mapOf("epub" to BookFormat.EPUB, "cbz" to BookFormat.CBZ, "cbr" to BookFormat.CBR, "cb7" to BookFormat.CB7)

/** Not [complete] when a folder was listed only in part or not at all: a file absent from [files] may still exist. */
class FolderListing(
    val files: List<ScannedFile>,
    val complete: Boolean,
)

/** Differs once the file has been replaced; a value the provider does not report is null. */
data class FileStamp(
    val size: Long?,
    val lastModified: Long?,
)

/**
 * SAF grants and content of the folders picked with `ACTION_OPEN_DOCUMENT_TREE`. Never logs a URI: it holds
 * folder names.
 */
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

        /**
         * Every book file below [tree], or null when the grant is revoked or the folder is gone.
         *
         * shortcut: image folders are not listed as comics, add them when F3 can read BookFormat.FOLDER.
         */
        suspend fun listBooks(tree: Uri): FolderListing? =
            withContext(Dispatchers.IO) {
                val rootId = DocumentsContract.getTreeDocumentId(tree)
                val root = if (hasPermission(tree)) queryChildren(tree, rootId) else null
                if (root == null) return@withContext null

                val files = mutableListOf<ScannedFile>()
                var complete = true
                // A cloud provider may link a folder into itself.
                val visited = mutableSetOf(rootId)
                val pending = ArrayDeque(listOf<Pair<String, Children?>>("" to root))
                while (pending.isNotEmpty()) {
                    ensureActive()
                    val (path, children) = pending.removeFirst()
                    complete = complete && children?.complete == true
                    // Dot names are hidden: Syncthing keeps old versions of books in .stversions.
                    children?.items.orEmpty().filterNot { it.name.startsWith('.') }.forEach { child ->
                        val childPath = path + child.name
                        if (!child.isFolder) {
                            child.toFile(tree, childPath)?.let(files::add)
                        } else if (visited.add(child.id)) {
                            pending += "$childPath/" to queryChildren(tree, child.id)
                        }
                    }
                }
                FolderListing(files, complete)
            }

        /** Null when the file is gone, or its provider does not answer. */
        suspend fun findStamp(file: Uri): FileStamp? =
            withContext(Dispatchers.IO) {
                // As in queryName: any exception means the file cannot be asked.
                runCatching {
                    resolver
                        .query(file, arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)
                        ?.use {
                            if (it.moveToFirst()) {
                                FileStamp(it.long(Document.COLUMN_SIZE), it.long(Document.COLUMN_LAST_MODIFIED))
                            } else {
                                null
                            }
                        }
                }.onFailure { Timber.w("cannot query file: %s", it.javaClass.simpleName) }
                    .getOrNull()
            }

        private fun queryChildren(
            tree: Uri,
            folderId: String,
        ): Children? =
            // As in queryName: any exception means the folder cannot be listed.
            runCatching {
                resolver
                    .query(
                        DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId),
                        CHILD_COLUMNS,
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        val items = generateSequence { if (cursor.moveToNext()) cursor.toChild() else null }.toList()
                        // Cloud providers answer with what they have while the rest is still loading.
                        val loading = cursor.extras?.getBoolean(DocumentsContract.EXTRA_LOADING) == true
                        val failed = cursor.extras?.containsKey(DocumentsContract.EXTRA_ERROR) == true
                        Children(items, complete = !loading && !failed)
                    }
            }.onFailure { Timber.w("cannot list folder: %s", it.javaClass.simpleName) }
                .getOrNull()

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

private class Children(
    val items: List<Child>,
    val complete: Boolean,
)

private class Child(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val size: Long?,
    val lastModified: Long?,
) {
    fun toFile(
        tree: Uri,
        path: String,
    ): ScannedFile? =
        FORMATS[name.substringAfterLast('.', "").lowercase()]?.let { format ->
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()
            ScannedFile(uri, path, format, size, lastModified)
        }
}

private fun Cursor.long(column: String) = getColumnIndex(column).let { if (it < 0 || isNull(it)) null else getLong(it) }

private fun Cursor.toChild() =
    Child(
        id = getString(getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)),
        name = getString(getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)).orEmpty(),
        isFolder = getString(getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)) == Document.MIME_TYPE_DIR,
        size = long(Document.COLUMN_SIZE),
        lastModified = long(Document.COLUMN_LAST_MODIFIED),
    )
