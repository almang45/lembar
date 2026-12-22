package org.coepoe.app.lembar.epub

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Metadata
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.cover
import org.readium.r2.shared.util.Error
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.content.ContentResolverError
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.HttpClient
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.http.HttpRequest
import org.readium.r2.shared.util.http.HttpStreamResponse
import org.readium.r2.shared.util.http.HttpTry
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.shared.util.toDebugDescription
import org.readium.r2.shared.util.use
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.epub.EpubParser
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject

sealed interface EpubReadResult {
    /** [cover] is full size, null when the EPUB has none or it cannot be decoded. */
    data class Success(
        val metadata: EpubMetadata,
        val cover: Bitmap?,
    ) : EpubReadResult

    /** The SAF grant is gone: a problem of the whole source, not of this file. */
    data object AccessLost : EpubReadResult

    /** Missing, unreadable or not an EPUB. */
    data class Failed(
        val reason: String,
    ) : EpubReadResult
}

class EpubMetadataReader
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val retriever = AssetRetriever(context.contentResolver, OfflineHttpClient)
        private val opener = PublicationOpener(EpubParser(OfflineHttpClient))

        suspend fun read(uri: Uri): EpubReadResult =
            // IO: Readium reads the SAF stream on the calling thread.
            withContext(Dispatchers.IO) {
                try {
                    readNow(uri)
                } catch (e: SecurityException) {
                    // Readium lets everything the provider throws while opening the stream escape.
                    Timber.w(e, "SAF grant lost for %s", uri)
                    EpubReadResult.AccessLost
                } catch (e: IOException) {
                    Timber.w(e, "cannot read %s", uri)
                    EpubReadResult.Failed(e.toString())
                } catch (e: IllegalArgumentException) {
                    // DocumentsProvider's answer for a child that was deleted or renamed after the tree was listed.
                    Timber.w(e, "cannot read %s", uri)
                    EpubReadResult.Failed(e.toString())
                } catch (e: StackOverflowError) {
                    // Readium recurses forever on a manifest fallback cycle; the trace is thousands of equal frames.
                    Timber.w("cyclic EPUB structure in %s", uri)
                    EpubReadResult.Failed(e.toString())
                }
            }

        private suspend fun readNow(uri: Uri): EpubReadResult {
            val url = requireNotNull(uri.toAbsoluteUrl()) { "Not an absolute URI: $uri" }
            val asset = retriever.retrieve(url).getOrElse { return failure(uri, it) }
            // Closing the asset also closes the publication's container.
            return asset.use {
                val opened = opener.open(it, allowUserInteraction = false)
                opened.fold({ book -> book.toResult(uri) }, { error -> failure(uri, error) })
            }
        }

        private suspend fun Publication.toResult(uri: Uri): EpubReadResult {
            val cover = cover()
            if (cover == null && linkWithRel("cover") != null) Timber.w("undecodable cover in %s", uri)
            return EpubReadResult.Success(metadata.toEpubMetadata(), cover)
        }

        private fun failure(
            uri: Uri,
            error: Error,
        ): EpubReadResult {
            val reason = error.toDebugDescription()
            Timber.w("cannot read %s: %s", uri, reason)
            val forbidden = generateSequence(error) { it.cause }.any { it is ContentResolverError.Forbidden }
            return if (forbidden) EpubReadResult.AccessLost else EpubReadResult.Failed(reason)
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

/** An EPUB may point at remote resources; scanning a book must never touch the network. */
private object OfflineHttpClient : HttpClient {
    override suspend fun stream(request: HttpRequest): HttpTry<HttpStreamResponse> =
        Try.failure(HttpError.IO(IOException("Network access is disabled while scanning")))
}
