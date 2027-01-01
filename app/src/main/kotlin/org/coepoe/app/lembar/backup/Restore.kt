package org.coepoe.app.lembar.backup

import android.content.Context
import org.coepoe.app.lembar.data.DATABASE_NAME
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

private fun backupDirectory(context: Context) = File(context.filesDir, "backup")

/** Holds a complete and checked restore that waits for the next start; its mere existence decides that it happens. */
private fun waitingRestore(context: Context) = File(backupDirectory(context), "restore")

private fun workDirectory(context: Context) = File(backupDirectory(context), "work")

internal fun copyDirectory(context: Context) = File(backupDirectory(context), "copies")

/** Gives [block] an empty directory on the same file system as the data, so that files can be renamed out of it. */
internal inline fun <T> withWorkDirectory(
    context: Context,
    block: (File) -> T,
): T {
    val parent = workDirectory(context).toPath()
    Files.createDirectories(parent)
    val directory = Files.createTempDirectory(parent, null).toFile()
    try {
        return block(directory)
    } finally {
        directory.deleteRecursively()
    }
}

/** From here on, [data] replaces the current data at the next start: [finishRestore]. */
internal fun commitRestore(
    context: Context,
    data: File,
) {
    data.walk().filter { it.isFile }.forEach { it.sync() }
    moveTo(data, waitingRestore(context))
}

/**
 * Puts the data of [commitRestore] in place; returns whether there was any. Must run before anything opens the
 * database, the preferences, the fonts or the covers.
 *
 * It only deletes and renames, so a full disk does not matter, and what has been moved is gone from the waiting
 * restore: after a kill at any point, the next start goes on with the rest. An error is thrown on purpose, as the app
 * must not run with a mix of old and new data.
 */
internal fun finishRestore(context: Context): Boolean {
    // What a killed process left behind.
    workDirectory(context).deleteRecursively()
    val waiting = waitingRestore(context)
    if (!waiting.exists()) return false
    BACKED_UP_DIRECTORIES.map { File(waiting, it) }.filter { it.exists() }.forEach {
        val current = File(context.filesDir, it.name)
        if (!current.deleteRecursively()) throw IOException("cannot delete ${it.name}")
        moveTo(it, current)
    }
    val database = File(waiting, DATABASE_NAME)
    if (database.exists()) {
        val current = context.getDatabasePath(DATABASE_NAME)
        // First: SQLite would apply the log of the old database to the new one.
        listOf("-wal", "-shm", "-journal").forEach { Files.deleteIfExists(File(current.path + it).toPath()) }
        moveTo(database, current)
    }
    waiting.deleteRecursively()
    return true
}

internal fun File.sync() = FileChannel.open(toPath(), StandardOpenOption.WRITE).use { it.force(true) }

internal fun moveTo(
    file: File,
    target: File,
) {
    Files.createDirectories(checkNotNull(target.parentFile).toPath())
    Files.move(file.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
}
