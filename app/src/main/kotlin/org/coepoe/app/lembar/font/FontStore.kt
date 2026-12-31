package org.coepoe.app.lembar.font

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.coepoe.app.lembar.source.comic.readCapped
import timber.log.Timber
import java.io.File
import java.nio.file.Files
import java.util.UUID
import javax.inject.Inject

/** Room for a font with all Chinese letters; bounds what a picked file can make the app load into memory. */
private const val MAX_FONT_BYTES = 32 * 1024 * 1024

private const val TAG_BYTES = 4
private const val MAX_NAME_LENGTH = 40

/** How a font file starts. A collection of fonts (ttcf) is left out, as a page cannot use one. */
private val EXTENSIONS = mapOf("\u0000\u0001\u0000\u0000" to "ttf", "true" to "ttf", "OTTO" to "otf")

/** [file] is its name in the [fontDirectory], [name] the one to show. */
@Serializable
data class ImportedFont(
    val file: String,
    val name: String,
)

internal fun fontDirectory(context: Context) = File(context.filesDir, "fonts")

/** Copies fonts into the app, as the access to a picked file ends with the process. */
class FontStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val resolver = context.contentResolver
        private val directory = fontDirectory(context)

        /** Null when [uri] cannot be read or stored, is too large or is no font that Android can use. */
        @Suppress("TooGenericExceptionCaught")
        suspend fun import(uri: Uri): ImportedFont? =
            withContext(Dispatchers.IO) {
                try {
                    read(uri)?.let { store(it, nameOf(uri)) }
                } catch (e: Exception) {
                    // Whatever the provider throws, or Android's parser on a font that is cut off.
                    failed(e)
                } catch (e: OutOfMemoryError) {
                    failed(e)
                }
            }

        /** Deletes the fonts imported before [font]. */
        suspend fun keepOnly(font: ImportedFont) {
            withContext(Dispatchers.IO) {
                directory.listFiles()?.filter { it.name != font.file }?.forEach {
                    if (!it.delete()) Timber.w("cannot delete the font %s", it.name)
                }
            }
        }

        private fun read(uri: Uri): ByteArray? =
            resolver
                .openInputStream(uri)
                ?.use { it.readCapped(MAX_FONT_BYTES) }
                ?.takeIf { it.size < MAX_FONT_BYTES }

        private fun store(
            font: ByteArray,
            name: String?,
        ): ImportedFont? {
            val tag = String(font, 0, minOf(font.size, TAG_BYTES), Charsets.ISO_8859_1)
            val extension = EXTENSIONS[tag] ?: return null
            Files.createDirectories(directory.toPath())
            // Another name each time, so that a page does not show the previous font from its cache.
            val file = File(directory, "${UUID.randomUUID()}.$extension")
            var usable = false
            try {
                file.writeBytes(font)
                usable = Typeface.Builder(file).build() != null
            } finally {
                if (!usable) Files.deleteIfExists(file.toPath())
            }
            return if (usable) ImportedFont(file.name, name ?: extension.uppercase()) else null
        }

        private fun nameOf(uri: Uri): String? =
            resolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?.substringBeforeLast('.')
                ?.trim()
                ?.take(MAX_NAME_LENGTH)
                ?.ifEmpty { null }

        private fun failed(error: Throwable): Nothing? {
            // Class name only: the message may hold the URI.
            Timber.w("cannot import a font: %s", error.javaClass.simpleName)
            return null
        }
    }
