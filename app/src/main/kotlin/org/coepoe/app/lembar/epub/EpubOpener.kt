package org.coepoe.app.lembar.epub

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.font.fontDirectory
import org.coepoe.app.lembar.source.BoundedZipOpener
import org.coepoe.app.lembar.source.UncachedContent
import org.coepoe.app.lembar.source.classNames
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.publication.services.positionsByReadingOrder
import org.readium.r2.shared.util.Error
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.asset.DefaultFormatSniffer
import org.readium.r2.shared.util.asset.DefaultResourceFactory
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.epub.EpubParser
import timber.log.Timber
import javax.inject.Inject

// Chapters load whole. A novel in one file must open, a zip bomb must not exhaust the memory.
private const val MAX_CHAPTER_BYTES = 16L * 1024 * 1024

/** Opens EPUBs for reading. */
class EpubOpener
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val resolver = context.contentResolver
        private val retriever =
            AssetRetriever(
                DefaultResourceFactory(resolver, OfflineHttpClient),
                BoundedZipOpener(MAX_CHAPTER_BYTES),
                DefaultFormatSniffer(),
            )
        private val opener = PublicationOpener(EpubParser(OfflineHttpClient))
        private val fonts = fontDirectory(context)

        /**
         * Null when the navigator could not show the book: no access, missing, damaged or protected. The
         * caller closes it, and calls this on [Dispatchers.IO]: only without a switch back does a cancelled caller
         * still get the publication.
         */
        @Suppress("TooGenericExceptionCaught")
        suspend fun open(uri: Uri): Publication? =
            // IO: Readium reads the SAF stream on the calling thread.
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    openNow(uri)
                } catch (e: Exception) {
                    // Whatever the provider or the parser throws means the same here, and must not crash the reader.
                    failed(e.javaClass.simpleName)
                } catch (e: OutOfMemoryError) {
                    failed(e.javaClass.simpleName)
                } catch (e: StackOverflowError) {
                    // Readium recurses forever on a manifest fallback cycle.
                    failed(e.javaClass.simpleName)
                }
            }

        private suspend fun openNow(uri: Uri): Publication? {
            val content = UncachedContent(uri, resolver)
            var publication: Publication? = null
            try {
                val asset = retriever.retrieve(content).getOrElse { return failed(it) }
                val opened =
                    opener
                        .open(asset, allowUserInteraction = false, onCreatePublication = {
                            keepOffline()
                            searchPages()
                            serveFonts(fonts)
                        })
                        .getOrElse { failed(it) }
                        ?.ifShowable()
                // Cached by Readium: the navigator asks for them on the main thread.
                opened?.positionsByReadingOrder()
                publication = opened
            } finally {
                // Readium leaves it open when it cannot use it; a publication closes it itself.
                if (publication == null) content.close()
            }
            return publication
        }

        /** The navigator throws on a protected book and on one without a first page. */
        private fun Publication.ifShowable(): Publication? {
            val start = readingOrder.firstOrNull()?.let(::locatorFromLink)
            return if (isRestricted || start == null) failed("protected or empty") else this
        }

        private fun failed(error: Error): Nothing? = failed(error.classNames())

        // Class names only: messages may quote a URI.
        private fun failed(reason: String): Nothing? {
            Timber.w("cannot open EPUB: %s", reason)
            return null
        }
    }
