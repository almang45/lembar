package org.coepoe.app.lembar.epub

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.source.BoundedZipOpener
import org.coepoe.app.lembar.source.UncachedContent
import org.coepoe.app.lembar.source.classNames
import org.coepoe.app.lembar.source.orNullIfDamaged
import org.coepoe.app.lembar.source.readAtMost
import org.readium.r2.shared.publication.Metadata
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Error
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.asset.Asset
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.asset.ContainerAsset
import org.readium.r2.shared.util.asset.DefaultFormatSniffer
import org.readium.r2.shared.util.asset.DefaultResourceFactory
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.HttpClient
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.http.HttpRequest
import org.readium.r2.shared.util.http.HttpStreamResponse
import org.readium.r2.shared.util.http.HttpTry
import org.readium.r2.shared.util.use
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.epub.EpubParser
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject

// Bounds what a broken or hostile file can make a scan load into memory.
private const val MAX_COVER_BYTES = 32L * 1024 * 1024

sealed interface EpubReadResult {
    /**
     * [cover] is the encoded image as stored in the EPUB, null when it has none or it is damaged. With [coverFailed]
     * it is null because it could not be read, which another try may solve.
     */
    class Success(
        val metadata: EpubMetadata,
        val cover: ByteArray?,
        val tocCount: Int,
        val coverFailed: Boolean = false,
    ) : EpubReadResult

    /** The SAF grant is gone: a problem of the whole source, not of this file. */
    data object AccessLost : EpubReadResult

    /** Missing, unreadable or not an EPUB. [reason] holds class names only: messages may quote a URI. */
    data class Failed(
        val reason: String,
    ) : EpubReadResult
}

class EpubMetadataReader
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val resolver = context.contentResolver
        private val retriever =
            AssetRetriever(
                DefaultResourceFactory(resolver, OfflineHttpClient),
                BoundedZipOpener(),
                DefaultFormatSniffer(),
            )
        private val opener = PublicationOpener(EpubParser(OfflineHttpClient))

        suspend fun read(uri: Uri): EpubReadResult =
            // IO: Readium reads the SAF stream on the calling thread.
            withContext(Dispatchers.IO) {
                try {
                    readNow(uri)
                } catch (e: SecurityException) {
                    // Readium lets everything the provider throws while opening the stream escape.
                    Timber.w("SAF grant lost: %s", e.javaClass.simpleName)
                    EpubReadResult.AccessLost
                } catch (e: IOException) {
                    failed(e.javaClass.simpleName)
                } catch (e: IllegalArgumentException) {
                    // DocumentsProvider's answer for a child that was deleted or renamed after the tree was listed.
                    failed(e.javaClass.simpleName)
                } catch (e: StackOverflowError) {
                    // Readium recurses forever on a manifest fallback cycle; the trace is thousands of equal frames.
                    failed(e.javaClass.simpleName)
                }
            }

        private suspend fun readNow(uri: Uri): EpubReadResult {
            val asset = retriever.retrieve(UncachedContent(uri, resolver)).getOrElse { return failure(it) }
            // Closing the asset also closes the publication's container.
            return asset.use {
                val opened = opener.open(it, allowUserInteraction = false)
                opened.fold({ book -> book.toResult(asset) }, { error -> failure(error) })
            }
        }

        private suspend fun Publication.toResult(asset: Asset): EpubReadResult {
            val epubMetadata = metadata.toEpubMetadata()
            val tocCount = tocCount()
            return try {
                EpubReadResult.Success(epubMetadata, coverBytes(asset), tocCount)
            } catch (e: IOException) {
                withoutCover(epubMetadata, tocCount, e)
            } catch (e: OutOfMemoryError) {
                // Loading one oversized image; its memory is free again here.
                withoutCover(epubMetadata, tocCount, e)
            }
        }

        private fun withoutCover(
            metadata: EpubMetadata,
            tocCount: Int,
            error: Throwable,
        ): EpubReadResult {
            Timber.w("cannot read cover: %s", error.javaClass.simpleName)
            return EpubReadResult.Success(metadata, cover = null, tocCount, coverFailed = true)
        }

        /** Not Readium's `cover()`: that decodes at full size, some 150 MB for a 5000x7500 cover. */
        private suspend fun Publication.coverBytes(asset: Asset): ByteArray? {
            // From the archive, not the publication: a cover marked as obfuscated would be inflated whole there.
            val archive = (asset as? ContainerAsset)?.container
            val resource = linkWithRel("cover")?.let { archive?.get(it.url()) } ?: return null
            return resource.use { it.readAtMost(MAX_COVER_BYTES) }.orNullIfDamaged("cover")
        }

        private fun failure(error: Error): EpubReadResult {
            val forbidden = generateSequence(error) { it.cause }.any { it is ContentResolverError.Forbidden }
            return if (forbidden) EpubReadResult.AccessLost else failed(error.classNames())
        }

        private fun failed(reason: String): EpubReadResult {
            Timber.w("cannot read EPUB: %s", reason)
            return EpubReadResult.Failed(reason)
        }
    }

private fun Metadata.toEpubMetadata() =
    EpubMetadata(
        identifier = identifier.trimToNull(),
        title = title.trimToNull(),
        authors = authors.mapNotNull { it.name.trimToNull() },
        description = description.trimToNull(),
        series = seriesOf(title, (belongsToSeries + belongsToCollections).map { EpubSeries(it.name, it.position) }),
    )

private fun String?.trimToNull(): String? = this?.trim()?.ifEmpty { null }

/** An EPUB may point at remote resources; scanning or reading a book must never touch the network. */
internal object OfflineHttpClient : HttpClient {
    override suspend fun stream(request: HttpRequest): HttpTry<HttpStreamResponse> =
        Try.failure(HttpError.IO(IOException("Network access is disabled for books")))
}
