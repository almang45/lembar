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
        UPGRADE("upgrade-"),
    }
}

internal fun listCopies(context: Context): List<BackupCopy> =
    copyDirectory(context)
        .listFiles()
        .orEmpty()
        .mapNotNull { file ->
            BackupCopy.Reason.entries
                .find { file.name.startsWith(it.prefix) }
                ?.let { BackupCopy(file, it, file.lastModified(), file.length()) }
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
    // Not by time alone: the clock may have been set back.
    listCopies(context).filter { it.reason == reason && it.file != copy }.drop(KEPT_COPIES - 1).forEach {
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
