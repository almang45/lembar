package org.coepoe.app.lembar.backup

import android.content.Context
import org.coepoe.app.lembar.data.DATABASE_NAME
import java.io.File
import java.io.IOException

/** From here on, [data], in a work directory, replaces the current data at the next start: [finishRestore]. */
internal fun commitRestore(
    context: Context,
    data: File,
) {
    data.walk().filter { it.isFile }.forEach { it.sync() }
    // Settled at the last start, but not deleted, see [discard]; the next start would take them for this one. Renamed
    // into the work directory, as a start that finds only half of one would move current data away.
    listOf(undoneRestore(context), waitingRestore(context)).filter { it.exists() }.forEach {
        moveTo(it, File(data.parentFile, "settled-${it.name}"))
    }
    moveTo(data, waitingRestore(context))
}

/**
 * Puts the data of [commitRestore] in place: true when it did, false when none was waiting, and a failure when a step
 * did not work and the old data is back. Must run before anything opens the database, the preferences, the fonts or
 * the covers.
 *
 * It only renames, so a full disk does not matter. Where each part is tells how far it got, so after a kill at any
 * point the next start goes on, forwards or backwards. The old data is deleted last, when nothing depends on it.
 *
 * shortcut: throws when putting the old data back fails as well, as the app must not run with a mix, and tries again
 * at the next start; add a rescue screen if that ever happens to somebody.
 *
 * @param move replaced by tests only
 */
@Suppress("TooGenericExceptionCaught")
internal fun finishRestore(
    context: Context,
    move: (file: File, target: File) -> Unit = ::moveTo,
): Result<Boolean> {
    // What a killed process left behind.
    workDirectory(context).deleteRecursively()
    val undone = undoneRestore(context)
    val waiting = waitingRestore(context)
    return when {
        undone.exists() -> {
            undo(context, IOException("killed while undoing"), move)
        }

        !waiting.exists() -> {
            Result.success(false)
        }

        else -> {
            try {
                currentData(context).forEach { replace(it, waiting, move) }
                keepAddedCopy(context, waiting, move)
                failureMark(context).delete()
                discard(context, waiting, move)
                Result.success(true)
            } catch (e: Exception) {
                // From here on, also the next start goes backwards.
                move(waiting, undone)
                undo(context, e, move)
            }
        }
    }
}

/** Each part of the data: a file or directory, followed by the files that SQLite keeps beside it. */
private fun currentData(context: Context): List<List<File>> {
    val database = context.getDatabasePath(DATABASE_NAME).path
    return BACKED_UP_DIRECTORIES.map { listOf(File(context.filesDir, it)) } +
        listOf(listOf("", "-wal", "-shm", "-journal").map { File(database + it) })
}

private fun previous(
    restore: File,
    file: File,
) = File(restore, "previous/${file.name}")

/** A part that is no longer in [waiting] is in place. */
private fun replace(
    part: List<File>,
    waiting: File,
    move: (File, File) -> Unit,
) {
    val new = File(waiting, part.first().name)
    if (!new.exists()) return
    part.filter { it.exists() }.forEach { move(it, previous(waiting, it)) }
    move(new, part.first())
}

/** The reverse of [replace], whether that did all, some or nothing for this part. */
private fun putBack(
    part: List<File>,
    undone: File,
    move: (File, File) -> Unit,
) {
    val new = File(undone, part.first().name)
    if (!new.exists()) move(part.first(), new)
    part.filter { previous(undone, it).exists() }.forEach { move(previous(undone, it), it) }
}

private fun undo(
    context: Context,
    cause: Exception,
    move: (File, File) -> Unit,
): Result<Boolean> {
    val undone = undoneRestore(context)
    currentData(context).forEach { putBack(it, undone, move) }
    try {
        failureMark(context).createNewFile()
    } catch (_: IOException) {
        // The data is back; only the notice is lost.
    }
    discard(context, undone, move)
    return Result.failure(cause)
}

/** Deletes [restore], which is done with. What cannot be deleted stays in the work directory until a later start. */
@Suppress("TooGenericExceptionCaught")
private fun discard(
    context: Context,
    restore: File,
    move: (File, File) -> Unit,
) {
    try {
        withWorkDirectory(context) { move(restore, File(it, "done")) }
    } catch (_: Exception) {
        // All of its parts are settled, so the next start finds nothing to do and comes here again.
    }
}
