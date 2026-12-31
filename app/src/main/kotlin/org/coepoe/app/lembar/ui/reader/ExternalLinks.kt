package org.coepoe.app.lembar.ui.reader

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.coepoe.app.lembar.R
import timber.log.Timber

/** From which Readium serves the book and its own files. */
private val READIUM_HOSTS = setOf("readium_package", "readium_assets")

/** The browser gets the link in one transaction, and too large a one crashes. A link that is cut leads elsewhere. */
private const val MAX_LINK = 100_000

/** Not one into the book that leads nowhere, and not one that another app than a browser would take, like "intent". */
internal fun Uri.isWebLink() =
    (scheme == "http" || scheme == "https") &&
        !host.isNullOrEmpty() &&
        host !in READIUM_HOSTS &&
        toString().length <= MAX_LINK

/**
 * Drops the links out of the book that the reader did not tap, as Readium does not tell them apart. The rest goes to
 * [readium]: all that its own clients change, to be compared on an update.
 * Lint takes the call of the super constructor for a client without onRenderProcessGone.
 */
@SuppressLint("MissingOnRenderProcessGone")
internal class TappedLinksClient(
    private val readium: WebViewClient,
) : WebViewClient() {
    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest,
    ): Boolean {
        if (!request.hasGesture() && request.url.host !in READIUM_HOSTS) return true
        return readium.shouldOverrideUrlLoading(view, request)
    }

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest,
    ) = readium.shouldInterceptRequest(view, request)

    override fun onPageFinished(
        view: WebView,
        url: String?,
    ) = readium.onPageFinished(view, url)

    override fun onRenderProcessGone(
        view: WebView,
        detail: RenderProcessGoneDetail,
    ) = readium.onRenderProcessGone(view, detail)
}

/** Asks before [link] opens, as its server then sees the IP address of the reader. */
@Composable
internal fun ExternalLinkDialog(
    link: Uri,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    context.browse(link)
                },
            ) { Text(stringResource(R.string.link_open)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.link_title, link.host.orEmpty())) },
        text = { Text(stringResource(R.string.link_text)) },
    )
}

private fun Context.browse(link: Uri) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, link).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (e: ActivityNotFoundException) {
        Timber.w("cannot open a link: %s", e.javaClass.simpleName)
    }
}
