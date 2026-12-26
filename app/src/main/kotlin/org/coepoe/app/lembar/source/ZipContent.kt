package org.coepoe.app.lembar.source

import android.content.ContentResolver
import android.net.Uri
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.DebugError
import org.readium.r2.shared.util.Error
import org.readium.r2.shared.util.ThrowableError
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.archive.ArchiveOpener
import org.readium.r2.shared.util.asset.ContainerAsset
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.content.ContentResource
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.data.Readable
import org.readium.r2.shared.util.flatMap
import org.readium.r2.shared.util.format.Format
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.zip.ZipArchiveOpener
import timber.log.Timber
import java.io.FileNotFoundException
import java.io.IOException

// Some 10,000 chapters. Parsed, a file of many tiny elements takes far more memory than its size.
private const val MAX_WHOLE_ENTRY_BYTES = 2L * 1024 * 1024

/**
 * Hides the content:// address from Readium, which otherwise serves a range of a ZIP entry declared under 5 MiB by
 * inflating all of it, and fails when the range ends past the entry.
 */
internal class UncachedContent(
    private val uri: Uri,
    private val resolver: ContentResolver,
) : Resource {
    private var content = ContentResource(uri, resolver)

    override val sourceUrl: AbsoluteUrl? = null

    override suspend fun properties() = content.properties()

    override suspend fun length() = readAgainIfBroken { it.length() }

    override suspend fun read(range: LongRange?) = readAgainIfBroken { it.read(range) }

    override fun close() = content.close()

    private suspend fun <T> readAgainIfBroken(read: suspend (Resource) -> Try<T, ReadError>): Try<T, ReadError> {
        val first = readOrReset(read)
        // A missing file or grant does not come back that fast, a broken stream does.
        val broken = (first.failureOrNull() as? ReadError.Access)?.cause is ContentResolverError.IO
        return if (broken) readOrReset(read) else first
    }

    /** ContentResource keeps a stream that failed, which would then fail every later chapter too. */
    private suspend fun <T> readOrReset(read: suspend (Resource) -> Try<T, ReadError>): Try<T, ReadError> =
        catching { read(content) }.onFailure {
            val failed = content
            content = ContentResource(uri, resolver)
            catching { Try.success(failed.close()) }
        }

    // What the provider throws while opening escapes Readium, whose ZIP reader then calls the entry damaged.
    private inline fun <T> catching(read: () -> Try<T, ReadError>): Try<T, ReadError> =
        try {
            read()
        } catch (e: FileNotFoundException) {
            Try.failure(ReadError.Access(ContentResolverError.FileNotFound(e)))
        } catch (e: IllegalArgumentException) {
            // DocumentsProvider's answer for a document that was deleted or renamed.
            Try.failure(ReadError.Access(ContentResolverError.FileNotFound(e)))
        } catch (e: IOException) {
            Try.failure(ReadError.Access(ContentResolverError.IO(e)))
        } catch (e: SecurityException) {
            Try.failure(ReadError.Access(ContentResolverError.Forbidden(e)))
        }
}

/**
 * Opens ZIP files whose entries fail to load whole past [maxWholeEntryBytes]. Readium loads the files that
 * describe a book (container.xml, OPF, table of contents) that way, so a zip bomb there cannot exhaust the memory.
 */
internal class BoundedZipOpener(
    private val maxWholeEntryBytes: Long = MAX_WHOLE_ENTRY_BYTES,
) : ArchiveOpener {
    private val opener = ZipArchiveOpener()

    override suspend fun open(
        format: Format,
        source: Readable,
    ): Try<ContainerAsset, ArchiveOpener.OpenError> = opener.open(format, source).map(::bounded)

    override suspend fun sniffOpen(source: Readable): Try<ContainerAsset, ArchiveOpener.SniffOpenError> =
        opener.sniffOpen(source).map(::bounded)

    private fun bounded(asset: ContainerAsset) =
        ContainerAsset(asset.format, BoundedContainer(asset.container, maxWholeEntryBytes))
}

private class BoundedContainer(
    private val container: Container<Resource>,
    private val maxWholeEntryBytes: Long,
) : Container<Resource> by container {
    override fun get(url: Url): Resource? = container[url]?.let { BoundedResource(it, maxWholeEntryBytes) }
}

private class BoundedResource(
    private val resource: Resource,
    private val maxWholeEntryBytes: Long,
) : Resource by resource {
    override suspend fun read(range: LongRange?): Try<ByteArray, ReadError> =
        if (range == null) resource.readAtMost(maxWholeEntryBytes) else resource.read(range)
}

/** The whole content, or an error when it is larger than [maxBytes]. */
internal suspend fun Resource.readAtMost(maxBytes: Long): Try<ByteArray, ReadError> =
    length().flatMap { declared ->
        // The declared size may lie (zip bomb): ask for one byte more than allowed and see if it comes.
        val limit = minOf(declared, maxBytes)
        read(0..limit).flatMap { bytes ->
            if (bytes.size <= limit) {
                Try.success(bytes)
            } else {
                Try.failure(ReadError.UnsupportedOperation(DebugError("more than $limit bytes")))
            }
        }
    }

/**
 * The bytes, or null when the entry itself is damaged or too large.
 *
 * @throws IOException when the file could not be read, which another try may solve
 */
internal fun Try<ByteArray, ReadError>.orNullIfDamaged(entry: String): ByteArray? =
    getOrElse {
        if (it is ReadError.Access || it is ReadError.OutOfMemory) throw IOException(it.classNames())
        Timber.w("damaged %s: %s", entry, it.classNames())
        null
    }

/** What went wrong, without the messages: they may quote a URI. */
internal fun Error.classNames(): String =
    generateSequence(this) { it.cause }
        .joinToString(" < ") { ((it as? ThrowableError<*>)?.throwable ?: it).javaClass.simpleName }
