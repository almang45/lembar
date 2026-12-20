package org.coepoe.app.lembar.spike

import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable
import java.io.File
import coil3.size.Size as CoilSize

/** Spike C (issue #8): render modes compared in docs/spikes/C-webtoon.md. */
enum class WebtoonMode {
    /** LazyColumn of every image, each a telephoto ZoomableAsyncImage (subsampled). */
    LIST,

    /** The 800x30000 strip alone in one full-screen ZoomableAsyncImage. */
    TALL,

    /** LIST with Coil AsyncImage: no subsampling. */
    PLAIN_LIST,

    /** TALL as one LazyColumn item with Coil AsyncImage: no subsampling. */
    PLAIN_TALL,

    /** PLAIN_TALL at full resolution: Coil's 4096 px maxBitmapSize lifted, software bitmap, no subsampling. */
    PLAIN_TALL_FULL,

    /** Every image cut into <= SLICE_HEIGHT strips (BitmapRegionDecoder), one zoomable LazyColumn. */
    SLICED,
}

private data class Page(
    val file: File,
    val width: Int,
    val height: Int,
)

private const val TALL_PREFIX = "tall-"

@Composable
fun WebtoonSpikeScreen(mode: WebtoonMode) {
    val context = LocalContext.current
    val pages =
        remember(mode) {
            val dir = File(context.filesDir, "webtoon")
            val tallOnly = mode in setOf(WebtoonMode.TALL, WebtoonMode.PLAIN_TALL, WebtoonMode.PLAIN_TALL_FULL)
            dir
                .listFiles { f -> f.extension == "jpg" && (!tallOnly || f.name.startsWith(TALL_PREFIX)) }
                .orEmpty()
                .sortedBy { it.name }
                .map(::readPage)
        }
    check(pages.isNotEmpty()) { "No test images; run scripts/gen-webtoon-fixtures.py and adb push them" }
    when (mode) {
        WebtoonMode.TALL -> {
            ZoomableAsyncImage(
                model = pages.first().file,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillWidth,
                alignment = Alignment.TopCenter,
            )
        }

        WebtoonMode.LIST -> {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(pages, key = { it.file.name }) { page ->
                    ZoomableAsyncImage(
                        model = page.file,
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().aspectRatio(page.width.toFloat() / page.height),
                    )
                }
            }
        }

        WebtoonMode.SLICED -> {
            SlicedColumn(pages)
        }

        WebtoonMode.PLAIN_LIST, WebtoonMode.PLAIN_TALL, WebtoonMode.PLAIN_TALL_FULL -> {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(pages, key = { it.file.name }) { page ->
                    AsyncImage(
                        model =
                            ImageRequest
                                .Builder(context)
                                .data(page.file)
                                .apply {
                                    if (mode ==
                                        WebtoonMode.PLAIN_TALL_FULL
                                    ) {
                                        maxBitmapSize(CoilSize.ORIGINAL).allowHardware(false)
                                    }
                                }.build(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().aspectRatio(page.width.toFloat() / page.height),
                    )
                }
            }
        }
    }
}

// Bounds only: the real PageProvider needs page size before decoding to reserve list height.
private fun readPage(file: File): Page {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, opts)
    check(opts.outWidth > 0 && opts.outHeight > 0) { "Not a decodable image: ${file.name}" }
    return Page(file, opts.outWidth, opts.outHeight)
}

private const val SLICE_HEIGHT = 2_000

private data class Slice(
    val page: Page,
    val top: Int,
    val height: Int,
)

@Composable
private fun SlicedColumn(pages: List<Page>) {
    val slices =
        remember(pages) {
            pages.flatMap { p ->
                (0 until p.height step SLICE_HEIGHT).map {
                    Slice(
                        p,
                        it,
                        minOf(
                            SLICE_HEIGHT,
                            p.height - it,
                        ),
                    )
                }
            }
        }
    // One decoder per file: creating it indexes the whole JPEG, too slow to repeat per slice.
    val decoders = remember(pages) { mutableMapOf<File, BitmapRegionDecoder>() }
    DisposableEffect(decoders) { onDispose { decoders.values.forEach(BitmapRegionDecoder::recycle) } }
    LazyColumn(modifier = Modifier.fillMaxSize().zoomable(rememberZoomableState())) {
        items(slices, key = { "${it.page.file.name}@${it.top}" }) { slice ->
            val bitmap by produceState<ImageBitmap?>(null, slice) {
                value =
                    withContext(Dispatchers.IO) {
                        val decoder =
                            synchronized(
                                decoders,
                            ) { decoders.getOrPut(slice.page.file) { openDecoder(slice.page.file) } }
                        decoder
                            .decodeRegion(
                                Rect(0, slice.top, slice.page.width, slice.top + slice.height),
                                null,
                            ).asImageBitmap()
                    }
            }
            Box(Modifier.fillMaxWidth().aspectRatio(slice.page.width.toFloat() / slice.height)) {
                bitmap?.let {
                    Image(
                        it,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.FillWidth,
                    )
                }
            }
        }
    }
}

private fun openDecoder(file: File): BitmapRegionDecoder =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        BitmapRegionDecoder.newInstance(file.path)
    } else {
        @Suppress("DEPRECATION")
        BitmapRegionDecoder.newInstance(file.path, false)
    } ?: error("Cannot open region decoder for ${file.name}")
