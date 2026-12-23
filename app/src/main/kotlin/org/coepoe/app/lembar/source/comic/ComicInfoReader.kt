package org.coepoe.app.lembar.source.comic

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.coepoe.app.lembar.source.BoundedZipOpener
import org.coepoe.app.lembar.source.UncachedContent
import org.coepoe.app.lembar.source.classNames
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.use
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject

/** Fetches `ComicInfo.xml` out of a CBZ with Readium's ZIP reader, which can seek in a SAF document. */
class ComicInfoReader
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val resolver = context.contentResolver

        /**
         * The content of `ComicInfo.xml`, null when the comic has none or it is damaged.
         *
         * @throws IOException when the file cannot be read or is not a ZIP archive
         */
        suspend fun read(uri: Uri): ByteArray? =
            withContext(Dispatchers.IO) {
                UncachedContent(uri, resolver).use { content ->
                    val archive =
                        BoundedZipOpener.sniffOpen(content).getOrElse { throw IOException(it.classNames()) }.container
                    val url = archive.entries.firstOrNull { it.path.equals("ComicInfo.xml", ignoreCase = true) }
                    url?.let { archive[it] }?.read()?.getOrElse {
                        if (it is ReadError.Access) throw IOException(it.classNames())
                        Timber.w("unreadable ComicInfo.xml: %s", it.classNames())
                        null
                    }
                }
            }
    }
