package org.coepoe.app.lembar.cover

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

private const val MAX_WIDTH = 480
private const val MAX_HEIGHT = 960
private const val WEBP_QUALITY = 80
private const val QUARTER_TURN = 90f

internal fun coverDirectory(context: Context) = File(context.filesDir, "thumbs")

/**
 * Cover thumbnails as WebP files. They live in filesDir, not cacheDir: an incremental scan skips unchanged
 * files, so a thumbnail evicted by the system would never be made again.
 */
@Singleton
class CoverStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val directory = coverDirectory(context)

        // One cover at a time keeps the peak memory of a scan at a single decoded image.
        private val serial = Dispatchers.IO.limitedParallelism(1)

        /**
         * Stores the thumbnail of [image], an encoded picture, and returns its path for `book.coverPath`. Null when
         * there is no usable cover. Another image gets another path, so screens and Coil's cache notice the change;
         * the caller deletes the previous file once the new path is in the database.
         *
         * @throws IOException when the thumbnail cannot be written, e.g. on a full disk
         *
         * shortcut: comics have no cover yet, pass the first page in NaturalOrder once F3 can read archives.
         */
        suspend fun save(
            identity: String,
            image: ByteArray?,
        ): String? {
            if (image == null) return null
            return withContext(serial) {
                val name = nameOf(identity, image)
                val thumbnail = decodeThumbnail(image)
                if (thumbnail == null) Timber.w("undecodable cover for %s", name)
                thumbnail?.let { write(it, name).path }
            }
        }

        /** Removes a thumbnail that [save] returned and no book uses any more. */
        suspend fun delete(coverPath: String) {
            withContext(serial) {
                val name = File(coverPath).name
                try {
                    Files.deleteIfExists(File(directory, name).toPath())
                } catch (e: IOException) {
                    // Class name only: the message holds the file's path.
                    Timber.w("cannot delete cover %s: %s", name, e.javaClass.simpleName)
                }
            }
        }

        // The identity may hold a path: hashed, it is a safe file name and stays out of the logs.
        private fun nameOf(
            identity: String,
            image: ByteArray,
        ) = "${UUID.nameUUIDFromBytes(identity.toByteArray())}-${UUID.nameUUIDFromBytes(image)}"

        /** Written aside and renamed, so a reader never sees half a file. */
        private fun write(
            thumbnail: Bitmap,
            name: String,
        ): File {
            Files.createDirectories(directory.toPath())
            val target = File(directory, "$name.webp")
            val temporary = File(directory, "$name.tmp")
            try {
                temporary.outputStream().use {
                    // The WEBP_LOSSY constant needs API 30; below quality 100 this one is lossy too.
                    @Suppress("DEPRECATION")
                    val encoded = thumbnail.compress(Bitmap.CompressFormat.WEBP, WEBP_QUALITY, it)
                    if (!encoded) throw IOException("WebP encoding failed")
                }
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally {
                Files.deleteIfExists(temporary.toPath())
            }
            return target
        }
    }

/**
 * Decodes [image] to fit [MAX_WIDTH] x [MAX_HEIGHT] without ever holding it at full size; null when it is not an image.
 *
 * shortcut: a webtoon strip shrinks to a sliver, crop its top with BitmapRegionDecoder when F3 adds comic covers.
 */
internal fun decodeThumbnail(
    image: ByteArray,
    options: BitmapFactory.Options = BitmapFactory.Options(),
): Bitmap? {
    options.inJustDecodeBounds = true
    BitmapFactory.decodeByteArray(image, 0, image.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null

    val orientation = orientationOf(image)
    // From here on the orientations lay the image on its side.
    val onSide = orientation >= ExifInterface.ORIENTATION_TRANSPOSE
    val maxWidth = if (onSide) MAX_HEIGHT else MAX_WIDTH
    val maxHeight = if (onSide) MAX_WIDTH else MAX_HEIGHT
    val scale = minOf(1.0, maxWidth.toDouble() / options.outWidth, maxHeight.toDouble() / options.outHeight)
    val width = (options.outWidth * scale).roundToInt().coerceAtLeast(1)
    val height = (options.outHeight * scale).roundToInt().coerceAtLeast(1)
    options.inJustDecodeBounds = false
    options.inSampleSize = (1 / scale).toInt().takeHighestOneBit()
    return BitmapFactory
        .decodeByteArray(image, 0, image.size, options)
        ?.let { decoded -> decoded.scale(width, height).also { if (it !== decoded) decoded.recycle() } }
        ?.let { scaled -> upright(scaled, orientation).also { if (it !== scaled) scaled.recycle() } }
}

// Damaged EXIF data must not cost the book its cover, whatever the parser throws.
@Suppress("TooGenericExceptionCaught")
private fun orientationOf(image: ByteArray): Int =
    try {
        ExifInterface(image.inputStream())
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (e: Exception) {
        withoutExif(e)
    } catch (e: OutOfMemoryError) {
        // The parser allocates whatever length a damaged PNG claims.
        withoutExif(e)
    } catch (e: StackOverflowError) {
        // The parser recurses once per chained directory.
        withoutExif(e)
    }

private fun withoutExif(error: Throwable): Int {
    Timber.w("unreadable EXIF data: %s", error.javaClass.simpleName)
    return ExifInterface.ORIENTATION_NORMAL
}

/** BitmapFactory ignores the EXIF orientation, and the WebP file does not carry it. */
private fun upright(
    bitmap: Bitmap,
    orientation: Int,
): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
            matrix.setScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_ROTATE_180 -> {
            matrix.setRotate(2 * QUARTER_TURN)
        }

        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.setScale(1f, -1f)
        }

        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(QUARTER_TURN)
            matrix.postScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_ROTATE_90 -> {
            matrix.setRotate(QUARTER_TURN)
        }

        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-QUARTER_TURN)
            matrix.postScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_ROTATE_270 -> {
            matrix.setRotate(-QUARTER_TURN)
        }

        else -> {
            return bitmap
        }
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}
