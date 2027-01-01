package org.coepoe.app.lembar.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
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
import kotlinx.coroutines.runBlocking
import org.coepoe.app.lembar.cover.coverDirectory
import org.coepoe.app.lembar.data.DATABASE_NAME
import org.coepoe.app.lembar.data.LembarDatabase
import org.coepoe.app.lembar.data.SCHEMA_VERSION
import org.coepoe.app.lembar.data.SourceKind
import org.coepoe.app.lembar.data.SourceState
import org.coepoe.app.lembar.data.addLembarMigrations
import org.coepoe.app.lembar.font.ImportedFont
import org.coepoe.app.lembar.source.LocalFolders
import timber.log.Timber
import java.io.File

private const val IMPORTED_FONT = "reader_imported_font"

/**
 * The preferences of ReaderSettingsViewModel and LibraryViewModel; one that is not here is not checked.
 * Never change the type of a key, which older backups hold: use a new name.
 */
private val SWITCHES = setOf("reader_scroll", "reader_tap_zones", "reader_volume_keys")
private val TEXTS = Regex("reader_typography(_.*)?|$IMPORTED_FONT|library_sort")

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

/** Whether a restore would accept [copy], a copy of the app's own database. */
internal fun isSound(copy: File): Boolean =
    try {
        AndroidSQLiteDriver().open(copy.path).use { it.schemaVersion() == SCHEMA_VERSION && it.passesIntegrityCheck() }
    } catch (_: SQLiteDatabaseCorruptException) {
        false
    }

private fun SQLiteConnection.passesIntegrityCheck() = text("PRAGMA integrity_check") == "ok"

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

/** Whether a restore would accept the [preferences]. */
@Suppress("TooGenericExceptionCaught")
internal fun areSound(preferences: File): Boolean =
    try {
        runBlocking { checkPreferences(preferences) }
        true
    } catch (e: Exception) {
        if (e !is UnusableBackupException && !isDamage(e)) throw e
        Timber.w("damaged preferences: %s", e.javaClass.simpleName)
        false
    }

/** The app itself would replace damaged preferences by none. */
private suspend fun checkPreferences(file: File) {
    if (!file.exists()) return
    val job = Job()
    try {
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        store.data.first().asMap().forEach { (key, value) ->
            // Reading a value of another type throws, in the reader at every start of a book.
            requireUsable(key.name !in SWITCHES || value is Boolean)
            requireUsable(!TEXTS.matches(key.name) || value is String)
            // The reader opens the file of this name.
            if (key.name == IMPORTED_FONT) {
                requireUsable(isFontName(JSON.decodeFromString<ImportedFont>(value as String).file))
            }
        }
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
        // The app makes no triggers or views, which would run with its own statements. SQLite takes any spelling.
        val others = "SELECT COUNT(*) FROM sqlite_master WHERE type IS NOT 'table' AND type IS NOT 'index'"
        requireUsable(it.text(others) == "0")
        requireUsable(it.passesIntegrityCheck())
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
            val saved = File(covers, name).isFile
            db.bookDao().update(book.copy(coverPath = if (saved) File(coverDirectory, name).path else null))
            // Else no scan would read the unchanged file again, and make the cover.
            if (!saved) db.bookLocationDao().forgetStamps(book.id)
        }
    }
}
