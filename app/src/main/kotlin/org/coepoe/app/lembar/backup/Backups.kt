package org.coepoe.app.lembar.backup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.net.Uri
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
 * secrets. Every function throws when it fails, and then has not changed the data of the app.
 */
class Backups
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val db: LembarDatabase,
        private val folders: LocalFolders,
    ) {
        private val resolver = context.contentResolver

        /** Writes a new backup to the document [target]; returns whether it could be read back. */
        suspend fun create(target: Uri) =
            withContext(Dispatchers.IO) {
                withWorkDirectory(context) { directory ->
                    val backup = File(directory, "backup.zip")
                    if (pack(directory, backup) != Packed.SOUND) throw DamagedDatabaseException()
                    writeDocument(context, folders, backup, target)
                }
            }

        /** The copies that the app made by itself, the newest first. */
        suspend fun copies(): List<BackupCopy> = withContext(Dispatchers.IO) { listCopies(context) }

        /** As [create], with a [copy] that is there already. */
        suspend fun save(
            copy: File,
            target: Uri,
        ) = withContext(Dispatchers.IO) { writeDocument(context, folders, copy, target) }

        /**
         * Checks the backup at [source], copies the current data, and has the next start of the process replace it. So
         * the caller must [restart] right away: what is written until then is lost.
         *
         * @throws DamagedDatabaseException when no copy can be made that the app could restore, unless [evenIfDamaged]
         */
        suspend fun restore(
            source: Uri,
            evenIfDamaged: Boolean = false,
        ) = withContext(Dispatchers.IO) {
            withWorkDirectory(context) { directory ->
                val data = File(directory, "data").apply { mkdir() }
                val backup = resolver.openInputStream(source) ?: throw IOException("the provider gave no file")
                backup.use { unpack(it, data) }
                val current = File(directory, "current.zip")
                val packed = pack(directory, current)
                if (packed != Packed.SOUND && !evenIfDamaged) throw DamagedDatabaseException()
                if (packed != Packed.NOTHING) {
                    keepCopy(context, current, BackupCopy.Reason.RESTORE, "${System.currentTimeMillis()}")
                }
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

        /** What [pack] made; the app refuses to restore a [DAMAGED] one. */
        private enum class Packed { SOUND, DAMAGED, NOTHING }

        private suspend fun pack(
            directory: File,
            target: File,
        ): Packed {
            val copy = File(directory, DATABASE_NAME)
            return try {
                // The transaction keeps every writer out, and only a commit moves the log into the database.
                db.withWriteTransaction { copyDatabaseFiles(context.getDatabasePath(DATABASE_NAME), copy) }
                val schema = mergeLog(copy)
                // Android puts an empty database, of version 0, in place of a file it cannot read.
                if (schema == 0) {
                    Packed.NOTHING
                } else {
                    // Before the check, in which Android may delete a damaged file.
                    writeBackup(context, copy, schema, target)
                    if (isSound(copy)) Packed.SOUND else Packed.DAMAGED
                }
            } catch (e: SQLiteDatabaseCorruptException) {
                Timber.e("unreadable database: %s", e.javaClass.simpleName)
                Packed.NOTHING
            }
        }

        @Suppress("TooGenericExceptionCaught")
        private suspend fun unpack(
            backup: InputStream,
            data: File,
        ) {
            try {
                unpackBackup(backup, data)
                prepareData(context, folders, data)
            } catch (e: Throwable) {
                if (!isDamage(e)) throw e
                Timber.w("unusable backup: %s", e.javaClass.simpleName)
                throw UnusableBackupException()
            }
        }

        /** Tells a file that is no good from a disk or provider that failed. */
        private fun isDamage(error: Throwable) =
            when (error) {
                is CancellationException, is SQLiteFullException, is SQLiteDiskIOException -> false

                // No room for the journal, for one.
                is SQLiteCantOpenDatabaseException -> false

                is ZipException, is EOFException, is CorruptionException, is SQLiteException -> true

                // Of a size that no library has; its memory is free again here.
                is OutOfMemoryError -> true

                // A manifest that is not JSON, a value that no version stores, or other tables than Room expects.
                is IllegalArgumentException, is IllegalStateException -> true

                else -> false
            }
    }
