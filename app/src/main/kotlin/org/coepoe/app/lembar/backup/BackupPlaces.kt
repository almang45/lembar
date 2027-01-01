package org.coepoe.app.lembar.backup

import android.content.Context
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

private fun backupDirectory(context: Context) = File(context.filesDir, "backup")

/** Holds a complete and checked restore that waits for the next start; its mere existence decides that it happens. */
internal fun waitingRestore(context: Context) = File(backupDirectory(context), "restore")

/** A restore that failed while the old data is being put back. */
internal fun undoneRestore(context: Context) = File(backupDirectory(context), "undone")

/** Exists when a restore was undone and the user does not know yet. */
internal fun failureMark(context: Context) = File(backupDirectory(context), "failed")

/** Exists while a document is being overwritten. */
internal fun writingMark(context: Context) = File(backupDirectory(context), "writing")

/** As [writingMark], of a process that was killed meanwhile, and the user does not know yet. */
internal fun interruptedMark(context: Context) = File(backupDirectory(context), "interrupted")

internal fun workDirectory(context: Context) = File(backupDirectory(context), "work")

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

internal fun File.sync() = FileChannel.open(toPath(), StandardOpenOption.WRITE).use { it.force(true) }

internal fun moveTo(
    file: File,
    target: File,
) {
    Files.createDirectories(checkNotNull(target.parentFile).toPath())
    Files.move(file.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
}
