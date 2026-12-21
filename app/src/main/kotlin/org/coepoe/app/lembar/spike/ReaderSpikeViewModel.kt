package org.coepoe.app.lembar.spike

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import timber.log.Timber

data class SpikeState(
    val publication: Publication? = null,
    val opening: Boolean = false,
    val openMillis: Long? = null,
    val error: String? = null,
)

// Holds the Publication so it survives rotation; process death reopens it from the stored URI.
class ReaderSpikeViewModel(
    application: Application,
) : AndroidViewModel(application) {
    val store = SpikeStore(application)

    private val httpClient = DefaultHttpClient()
    private val assetRetriever = AssetRetriever(application.contentResolver, httpClient)
    private val opener =
        PublicationOpener(DefaultPublicationParser(application, httpClient, assetRetriever, pdfFactory = null))

    private val _state = MutableStateFlow(SpikeState())
    val state: StateFlow<SpikeState> = _state.asStateFlow()

    fun open(uri: Uri) {
        if (_state.value.opening) return
        _state.value.publication?.close()
        _state.value = SpikeState(opening = true)
        // IO: Readium's ContentResource reads the SAF stream on the calling thread.
        viewModelScope.launch(Dispatchers.IO) {
            try {
                openNow(uri)
            } catch (e: SecurityException) {
                // Readium does not map a revoked SAF grant to ReadError; uncaught it crashes every launch.
                Timber.e(e, "SAF grant lost for %s", uri)
                store.uri = null
                fail("Access to the file was lost, pick it again")
            }
        }
    }

    private suspend fun openNow(uri: Uri) {
        val start = SystemClock.elapsedRealtime()
        // SAF content:// URIs are always absolute.
        val url = checkNotNull(uri.toAbsoluteUrl()) { "Not an absolute URL: $uri" }
        val asset = assetRetriever.retrieve(url).getOrElse { return fail("Retrieve: ${it.message}") }
        val publication =
            opener.open(asset, allowUserInteraction = false).getOrElse {
                asset.close()
                return fail("Open: ${it.message}")
            }
        val millis = SystemClock.elapsedRealtime() - start
        val positionsStart = SystemClock.elapsedRealtime()
        val positions = publication.positions().size
        // Only the identifier's shape is logged: the value would identify the book.
        val idShape = publication.metadata.identifier?.replace(Regex("[0-9a-fA-F]"), "x")
        Timber.i(
            "opened readingOrder=${publication.readingOrder.size} in ${millis}ms; " +
                "toc=${publication.tableOfContents.size} positions=$positions " +
                "in ${SystemClock.elapsedRealtime() - positionsStart}ms; identifier=$idShape",
        )
        _state.value = SpikeState(publication = publication, openMillis = millis)
    }

    private fun fail(message: String) {
        Timber.e(message)
        _state.value = SpikeState(error = message)
    }

    override fun onCleared() {
        _state.value.publication?.close()
    }
}
