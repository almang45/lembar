package org.coepoe.app.lembar.backup

import android.content.Context
import androidx.core.net.toUri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.withWriteTransaction
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import org.coepoe.app.lembar.cover.coverDirectory
import org.coepoe.app.lembar.data.DATABASE_NAME
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.SCHEMA_VERSION
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.data.addLembarMigrations
import org.coepoe.app.lembar.source.LocalFolders
import java.io.File

private const val SQLITE_HEADER = "SQLite format 3\u0000"

internal fun SQLiteConnection.text(sql: String): String? =
    prepare(sql).use { if (it.step() && !it.isNull(0)) it.getText(0) else null }

internal fun SQLiteConnection.schemaVersion() = checkNotNull(text("PRAGMA user_version")).toInt()

/**
 * Copies the database with what is still in its write-ahead log. Nothing may write meanwhile. Not `VACUUM INTO`, which
 * needs Android 11.
 *
 * shortcut: closing a file drops the locks that this process holds on it, which only matters to other processes; use
 * `VACUUM INTO` if the app ever gets a second one.
 */
internal fun copyDatabaseFiles(
    database: File,
    target: File,
) {
    database.copyTo(target)
    val log = File("${database.path}-wal")
    if (log.exists()) log.copyTo(File("${target.path}-wal"))
}

/** Makes a copy of [copyDatabaseFiles] a single file; returns its schema version. */
internal fun mergeLog(copy: File): Int =
    AndroidSQLiteDriver().open(copy.path).use {
        check(it.text("PRAGMA journal_mode = DELETE") == "delete") { "the log cannot be merged" }
        it.schemaVersion()
    }

/** Checks what [unpackBackup] left in [directory] and makes it fit this install; throws when it cannot be used. */
internal suspend fun prepareData(
    context: Context,
    folders: LocalFolders,
    directory: File,
) {
    checkPreferences(File(directory, PREFERENCES))
    val file = File(directory, DATABASE_NAME)
    checkDatabase(file)
    val db =
        Room
            .databaseBuilder<LembarDatabase>(context, file.path)
            .setDriver(AndroidSQLiteDriver())
            // Leaves a single file behind.
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .addLembarMigrations()
            .build()
    try {
        adapt(db, folders, covers = File(directory, "thumbs"), coverDirectory(context))
    } finally {
        db.close()
    }
}

/** The app itself would replace damaged preferences by none. */
private suspend fun checkPreferences(file: File) {
    if (!file.exists()) return
    val job = Job()
    try {
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }.data.first()
    } finally {
        job.cancelAndJoin()
    }
}

private fun checkDatabase(file: File) {
    val header = ByteArray(SQLITE_HEADER.length)
    file.inputStream().use { it.read(header) }
    requireUsable(String(header, Charsets.ISO_8859_1) == SQLITE_HEADER)
    AndroidSQLiteDriver().open(file.path).use {
        val version = it.schemaVersion()
        requireUsable(version <= SCHEMA_VERSION, newer = true)
        requireUsable(version > 0)
        // The app makes neither, and they would run with its own statements.
        requireUsable(it.text("SELECT name FROM sqlite_master WHERE type IN ('trigger', 'view')") == null)
        requireUsable(it.text("PRAGMA integrity_check") == "ok")
        // Without it Room compares every table, and not only a checksum that came with the file.
        it.execSQL("DROP TABLE IF EXISTS room_master_table")
    }
}

private suspend fun adapt(
    db: LembarDatabase,
    folders: LocalFolders,
    covers: File,
    coverDirectory: File,
) {
    val sources = db.sourceDao().observeAll().first()
    val books = db.bookDao().observeAll().first()
    db.withWriteTransaction {
        sources.filter { it.kind == SourceKind.LOCAL_TREE }.forEach {
            // A backup holds no grants, and its files may be older than what the folder has now.
            val state = if (folders.hasPermission(it.uriOrUrl.toUri())) SourceState.OK else SourceState.ERROR
            db.sourceDao().update(it.copy(state = state, lastScanAt = null))
        }
        books.forEach { book ->
            // An absolute path, which differs per install and user.
            val name = book.coverPath?.let { File(it).name } ?: return@forEach
            val path = if (File(covers, name).exists()) File(coverDirectory, name).path else null
            db.bookDao().update(book.copy(coverPath = path))
        }
    }
}
