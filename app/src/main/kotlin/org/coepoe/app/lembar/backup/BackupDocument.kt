package org.coepoe.app.lembar.backup

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.source.LocalFolders
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream

private const val READ_ATTEMPTS = 3
private const val READ_INTERVAL_MS = 500L

/** What a sync says when written data did not reach the storage, and not that the file has no sync. */
private val LOST_WRITE = setOf(OsConstants.EIO, OsConstants.ENOSPC, OsConstants.EDQUOT)

/**
 * Writes [backup] to the document [target]. Returns whether the document could be read back, and so surely holds the
 * backup. What a provider does later, such as an upload, cannot be known.
 */
@Suppress("TooGenericExceptionCaught")
internal suspend fun writeDocument(
    context: Context,
    folders: LocalFolders,
    backup: File,
    target: Uri,
): Boolean {
    val mark = writingMark(context)
    Files.createDirectories(checkNotNull(mark.parentFile).toPath())
    mark.createNewFile()
    val checked =
        try {
            write(context.contentResolver, folders, backup, target)
        } catch (e: Exception) {
            mark.delete()
            throw e
        }
    mark.delete()
    return checked
}

/** The picker has made the document [target] already: when [block] fails and it was empty all the time, it goes. */
@Suppress("TooGenericExceptionCaught")
internal suspend fun <T> deletingEmpty(
    resolver: ContentResolver,
    folders: LocalFolders,
    target: Uri,
    block: suspend () -> T,
): T {
    // Before, as opening it empties also a file that had content. An unknown size may be one.
    val isNew = folders.findStamp(target)?.size == 0L
    try {
        return block()
    } catch (e: Exception) {
        // Also when the user has left the screen.
        withContext(NonCancellable) {
            if (isNew && folders.findStamp(target)?.size == 0L) delete(resolver, target)
        }
        throw e
    }
}

/** At the start of the process: a backup that is being written now was cut off. */
internal fun noteInterruptedBackup(context: Context) {
    writingMark(context).renameTo(interruptedMark(context))
}

@Suppress("TooGenericExceptionCaught")
private suspend fun write(
    resolver: ContentResolver,
    folders: LocalFolders,
    backup: File,
    target: Uri,
): Boolean =
    // First, as opening the target empties it.
    CheckedInputStream(backup.inputStream(), CRC32()).use { source ->
        // The picker also offers existing files. An unknown size may be one.
        val isNew = folders.findStamp(target)?.size == 0L
        val descriptor =
            resolver.openFileDescriptor(target, "wt") ?: throw IOException("the provider gave no file")
        try {
            descriptor.use {
                source.copyTo(FileOutputStream(it.fileDescriptor))
                sync(it)
            }
            // What a provider at the other end of a pipe reported; else it does nothing.
            descriptor.checkError()
        } catch (e: Exception) {
            if (isNew && delete(resolver, target)) throw e
            throw IncompleteBackupException(e)
        }
        isReadBack(resolver, target, backup.length() to source.checksum.value)
    }

private fun sync(descriptor: ParcelFileDescriptor) {
    try {
        Os.fsync(descriptor.fileDescriptor)
    } catch (e: ErrnoException) {
        if (e.errno in LOST_WRITE) throw IOException(e)
        // A pipe, for one, cannot do it.
        Timber.i("the provider does not sync: %d", e.errno)
    }
}

/** Also false when [target] holds something else: a provider that reported no error may still be storing it. */
private suspend fun isReadBack(
    resolver: ContentResolver,
    target: Uri,
    expected: Pair<Long, Long>,
): Boolean {
    repeat(READ_ATTEMPTS) {
        val found = read(resolver, target)
        if (found == null || found == expected) return found != null
        delay(READ_INTERVAL_MS)
    }
    Timber.w("the document differs from the backup")
    return false
}

/** The length and checksum of [target], null when it cannot be read. */
@Suppress("TooGenericExceptionCaught")
private fun read(
    resolver: ContentResolver,
    target: Uri,
): Pair<Long, Long>? =
    try {
        resolver.openInputStream(target)?.let { CheckedInputStream(it, CRC32()) }?.use {
            it.skip(Long.MAX_VALUE) to it.checksum.value
        }
    } catch (e: Exception) {
        Timber.w("cannot read the backup back: %s", e.javaClass.simpleName)
        null
    }

private fun delete(
    resolver: ContentResolver,
    target: Uri,
): Boolean =
    // As in LocalFolders: any provider may be behind the URI.
    runCatching { DocumentsContract.deleteDocument(resolver, target) }
        .onFailure { Timber.w("cannot delete a failed backup: %s", it.javaClass.simpleName) }
        .getOrDefault(false)
