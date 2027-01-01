package org.coepoe.app.lembar.backup

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.coepoe.app.lembar.BuildConfig
import org.coepoe.app.lembar.data.DATABASE_NAME
import org.coepoe.app.lembar.source.comic.readCapped
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val FORMAT = 1
private const val MANIFEST = "manifest.json"
internal const val PREFERENCES = "datastore/settings.preferences_pb"

private const val MAX_MANIFEST_BYTES = 64 * 1024
private const val MIB = 1L shl 20
private const val MAX_PREFERENCES_BYTES = 16 * MIB
private const val MAX_FONT_BYTES = 32 * MIB
private const val MAX_COVER_BYTES = 2 * MIB
private const val MAX_DATABASE_BYTES = 1024 * MIB
private const val MAX_TOTAL_BYTES = 4096 * MIB
private const val MAX_ENTRIES = 100_000

/** The names that FontStore and CoverStore give their files. */
private val FONT = Regex("""fonts/[0-9a-f-]{1,80}\.(ttf|otf)""")
private val COVER = Regex("""thumbs/[0-9a-f-]{1,80}\.webp""")

internal fun isFontName(name: String) = FONT.matches("fonts/$name")

/** What a backup holds beside the database: directories of filesDir, which have the same names in the ZIP file. */
internal val BACKED_UP_DIRECTORIES = listOf("datastore", "fonts", "thumbs")

/** [schema] and [app] only inform: what counts is the version inside the database. */
@Serializable
private class Manifest(
    val format: Int,
    val schema: Int,
    val app: String,
    val createdAt: Long,
)

internal val JSON = Json { ignoreUnknownKeys = true }

/** The file is no backup of this app, is damaged, or comes from a [newer] version. */
internal class UnusableBackupException(
    val newer: Boolean = false,
) : IOException()

/** The database of the app itself is damaged, so that the app would refuse a backup of it. */
internal class DamagedDatabaseException : IOException()

/** The document that was to hold a backup is there, but not usable. */
internal class IncompleteBackupException(
    cause: Exception,
) : IOException(cause)

internal fun requireUsable(
    usable: Boolean,
    newer: Boolean = false,
) {
    if (!usable) throw UnusableBackupException(newer)
}

/** Null for a name that does not belong in a backup. Both ways, so that no backup is made that is refused later. */
private fun maxBytes(entry: String): Long? =
    when {
        entry == PREFERENCES -> MAX_PREFERENCES_BYTES
        entry == DATABASE_NAME -> MAX_DATABASE_BYTES
        FONT.matches(entry) -> MAX_FONT_BYTES
        COVER.matches(entry) -> MAX_COVER_BYTES
        else -> null
    }

/** [database] is a copy that nothing writes to, of version [schema]. [target] is in a work directory. */
internal fun writeBackup(
    context: Context,
    database: File,
    schema: Int,
    target: File,
) {
    // A copy, as what is checked must be what is written.
    val preferences = File(target.parentFile, "checked.preferences_pb")
    openUnlessGone(File(context.filesDir, PREFERENCES))?.use { Files.copy(it, preferences.toPath()) }
    ZipOutputStream(target.outputStream().buffered()).use { zip ->
        zip.putNextEntry(ZipEntry(MANIFEST))
        val manifest = Manifest(FORMAT, schema, BuildConfig.VERSION_NAME, System.currentTimeMillis())
        zip.write(JSON.encodeToString(manifest).toByteArray())
        // Without damaged ones: a restore would refuse the whole backup, and the app itself replaces them by none.
        if (preferences.exists() && areSound(preferences)) preferences.inputStream().use { zip.write(PREFERENCES, it) }
        BACKED_UP_DIRECTORIES.flatMap { namesIn(context.filesDir, it) }.filter { it != PREFERENCES }.forEach { name ->
            openUnlessGone(File(context.filesDir, name))?.use { zip.write(name, it) }
        }
        // Last, so that it is missing from a backup that was cut off.
        database.inputStream().use { zip.write(DATABASE_NAME, it) }
    }
}

private fun namesIn(
    parent: File,
    directory: String,
): List<String> {
    val files = File(parent, directory)
    if (!files.exists()) return emptyList()
    val names = files.list() ?: throw IOException("cannot list $directory")
    // Without the files that are still being written.
    return names.map { "$directory/$it" }.filter { maxBytes(it) != null }
}

/** Null when a scan has replaced the cover since the files were listed. */
private fun openUnlessGone(file: File): InputStream? =
    try {
        file.inputStream()
    } catch (e: FileNotFoundException) {
        if (file.exists()) throw e
        null
    }

private fun ZipOutputStream.write(
    name: String,
    content: InputStream,
) {
    putNextEntry(ZipEntry(name))
    content.copyAtMost(checkNotNull(maxBytes(name)), this)
}

/**
 * Unpacks [backup], which may come from anywhere, into [target].
 *
 * @throws UnusableBackupException also for a name, size or number of entries that no backup has
 */
internal fun unpackBackup(
    backup: InputStream,
    target: File,
) {
    // Also the empty ones: a directory that is missing later has been moved into place.
    BACKED_UP_DIRECTORIES.forEach { Files.createDirectories(File(target, it).toPath()) }
    val zip = ZipInputStream(backup.buffered())
    requireUsable(zip.nextEntry?.name == MANIFEST)
    val format = JSON.decodeFromString<Manifest>(String(zip.readCapped(MAX_MANIFEST_BYTES))).format
    requireUsable(format == FORMAT, newer = format > FORMAT)

    val seen = mutableSetOf<String>()
    var left = MAX_TOTAL_BYTES
    generateSequence { zip.nextEntry?.name }.forEach { name ->
        requireUsable(seen.add(name) && seen.size <= MAX_ENTRIES)
        val limit = maxBytes(name) ?: throw UnusableBackupException()
        left -= File(target, name).outputStream().use { zip.copyAtMost(minOf(limit, left), it) }
    }
    requireUsable(DATABASE_NAME in seen)
}

/** Counts what really comes: the size that a ZIP file declares may lie. */
private fun InputStream.copyAtMost(
    limit: Long,
    target: OutputStream,
): Long {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var copied = 0L
    while (true) {
        val count = read(buffer)
        if (count < 0) return copied
        copied += count
        requireUsable(copied <= limit)
        target.write(buffer, 0, count)
    }
}
