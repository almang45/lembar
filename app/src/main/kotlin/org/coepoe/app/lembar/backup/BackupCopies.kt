package org.coepoe.app.lembar.backup

import android.content.Context
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.AndroidSQLiteDriver
import org.coepoe.app.lembar.data.DATABASE_NAME
import org.coepoe.app.lembar.data.SCHEMA_VERSION
import timber.log.Timber
import java.io.File

/** Of each [BackupCopy.Reason]. A wrong backup and a second try still leave the data from before both. */
private const val KEPT_COPIES = 3

/** Inside a restore. */
private const val ADDED_COPY = "copy"

/** A backup that the app made by itself, in its own storage. */
data class BackupCopy(
    val file: File,
    val reason: Reason,
    val createdAt: Long,
    val size: Long,
) {
    enum class Reason(
        internal val prefix: String,
    ) {
        RESTORE("restore-"),

        /** As [RESTORE], of a damaged database: the app refuses to restore it. */
        DAMAGED("damaged-"),
        UPGRADE("upgrade-"),
    }
}

/** Null for a file that is no copy. */
internal fun reasonOf(copy: File) = BackupCopy.Reason.entries.find { copy.name.startsWith(it.prefix) }

internal fun listCopies(context: Context): List<BackupCopy> =
    copyDirectory(context)
        .listFiles()
        .orEmpty()
        .mapNotNull { file ->
            reasonOf(file)?.let { BackupCopy(file, it, file.lastModified(), file.length()) }
        }.sortedByDescending { it.createdAt }

/** Moves [backup] to the copies, under a [name] that replaces the same one, and deletes the oldest. */
internal fun keepCopy(
    context: Context,
    backup: File,
    reason: BackupCopy.Reason,
    name: String,
) {
    backup.sync()
    val copy = File(copyDirectory(context), "${reason.prefix}$name.zip")
    moveTo(backup, copy)
    deleteOldCopies(context, copy)
}

/**
 * Puts [backup], of the data that [restore] will replace, into it. It becomes one of the copies only when that has
 * happened, so that attempts that fail neither add copies nor push out older ones.
 */
internal fun addCopy(
    restore: File,
    backup: File,
    damaged: Boolean,
) {
    // One damaged copy is enough: the next one gets the same name.
    val (reason, name) =
        if (damaged) {
            BackupCopy.Reason.DAMAGED to "library"
        } else {
            BackupCopy.Reason.RESTORE to "${System.currentTimeMillis()}"
        }
    moveTo(backup, File(restore, "$ADDED_COPY/${reason.prefix}$name.zip"))
}

/** Moves the copy of [addCopy], if there is one and it is still there, to the others. */
internal fun keepAddedCopy(
    context: Context,
    restore: File,
    move: (File, File) -> Unit,
) = File(restore, ADDED_COPY).listFiles().orEmpty().forEach {
    val copy = File(copyDirectory(context), it.name)
    move(it, copy)
    deleteOldCopies(context, copy)
}

private fun deleteOldCopies(
    context: Context,
    newest: File,
) {
    // Not by time alone: the clock may have been set back.
    listCopies(context).filter { it.reason == reasonOf(newest) && it.file != newest }.drop(KEPT_COPIES - 1).forEach {
        if (!it.file.delete()) Timber.w("cannot delete an old copy")
    }
}

/** Room opens the database through this right before it upgrades it, when nothing else has it open. */
internal class CopyBeforeUpgradeDriver(
    private val context: Context,
    private val driver: SQLiteDriver = AndroidSQLiteDriver(),
) : SQLiteDriver by driver {
    override fun open(fileName: String): SQLiteConnection = driver.open(fileName).also(::copyIfOld)

    // Without a copy, e.g. on a full disk, the user must still get into the app.
    @Suppress("TooGenericExceptionCaught")
    private fun copyIfOld(connection: SQLiteConnection) {
        try {
            val version = connection.schemaVersion()
            // 0 is a new database.
            if (version !in 1 until SCHEMA_VERSION) return
            withWorkDirectory(context) { directory ->
                val database = File(directory, DATABASE_NAME)
                copyDatabaseFiles(context.getDatabasePath(DATABASE_NAME), database)
                val backup = File(directory, "backup.zip")
                writeBackup(context, database, mergeLog(database), backup)
                // One per version, so that an upgrade that fails at every start does not push out the older ones.
                keepCopy(context, backup, BackupCopy.Reason.UPGRADE, "$version")
            }
            Timber.i("copied the data of schema version %d before its upgrade", version)
        } catch (e: Exception) {
            Timber.e("no copy before the upgrade: %s", e.javaClass.simpleName)
        }
    }
}
