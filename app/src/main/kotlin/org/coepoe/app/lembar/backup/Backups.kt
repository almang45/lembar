package org.coepoe.app.lembar.backup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.core.CorruptionException
import androidx.room3.withWriteTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.MainActivity
import org.coepoe.app.lembar.data.DATABASE_NAME
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.source.LocalFolders
import timber.log.Timber
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import javax.inject.Inject

/**
 * Backups as one ZIP file each: the database, the preferences, the imported font and the covers; no books, grants or
 * secrets. Every function throws when it fails, and then has changed nothing.
 */
class Backups
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val db: LembarDatabase,
        private val folders: LocalFolders,
    ) {
        private val resolver = context.contentResolver

        /** Writes a new backup to the document [target]. */
        suspend fun create(target: Uri) =
            withContext(Dispatchers.IO) {
                withWorkDirectory(context) { directory ->
                    val backup = File(directory, "backup.zip")
                    pack(directory, backup)
                    write(backup, target)
                }
            }

        /** The copies that the app made by itself, the newest first. */
        suspend fun copies(): List<BackupCopy> = withContext(Dispatchers.IO) { listCopies(context) }

        suspend fun save(
            copy: File,
            target: Uri,
        ) = withContext(Dispatchers.IO) { write(copy, target) }

        /**
         * Checks the backup at [source], copies the current data, and has the next start of the process replace it. So
         * the caller must [restart] right away: what is written until then is lost.
         */
        suspend fun restore(source: Uri) =
            withContext(Dispatchers.IO) {
                withWorkDirectory(context) { directory ->
                    val data = File(directory, "data").apply { mkdir() }
                    val backup = resolver.openInputStream(source) ?: throw IOException("the provider gave no file")
                    backup.use { unpack(it, data) }
                    val current = File(directory, "current.zip")
                    pack(directory, current)
                    keepCopy(context, current, BackupCopy.Reason.RESTORE, "${System.currentTimeMillis()}")
                    commitRestore(context, data)
                }
            }

        /** Ends the process, whose database and preferences are open, and starts the app again. */
        fun restart() {
            try {
                context.startActivity(
                    Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)),
                )
            } finally {
                Runtime.getRuntime().exit(0)
            }
        }

        private suspend fun pack(
            directory: File,
            target: File,
        ) {
            val copy = File(directory, DATABASE_NAME)
            // The transaction keeps every writer out, and only a commit moves the log into the database.
            db.withWriteTransaction { copyDatabaseFiles(context.getDatabasePath(DATABASE_NAME), copy) }
            writeBackup(context, copy, schema = mergeLog(copy), target)
        }

        @Suppress("TooGenericExceptionCaught")
        private suspend fun unpack(
            backup: InputStream,
            data: File,
        ) {
            try {
                unpackBackup(backup, data)
                prepareData(context, folders, data)
            } catch (e: Exception) {
                if (!isDamage(e)) throw e
                Timber.w("unusable backup: %s", e.javaClass.simpleName)
                throw UnusableBackupException()
            }
        }

        /** Tells a file that is no good from a disk or provider that failed. */
        private fun isDamage(error: Exception) =
            when (error) {
                is CancellationException, is SQLiteFullException, is SQLiteDiskIOException -> false

                is ZipException, is EOFException, is CorruptionException, is SQLiteException -> true

                // A manifest that is not JSON, a value that no version stores, or other tables than Room expects.
                is IllegalArgumentException, is IllegalStateException -> true

                else -> false
            }

        // Whatever the provider throws, half a backup must not stay behind.
        @Suppress("TooGenericExceptionCaught")
        private fun write(
            backup: File,
            target: Uri,
        ) {
            try {
                // Truncated: the picker also offers existing files.
                val output = resolver.openOutputStream(target, "wt") ?: throw IOException("the provider gave no file")
                output.use { out -> backup.inputStream().use { it.copyTo(out) } }
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, target) }
                    .onFailure { Timber.w("cannot delete a failed backup: %s", it.javaClass.simpleName) }
                throw e
            }
        }
    }
