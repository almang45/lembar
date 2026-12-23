package org.coepoe.app.lembar.cover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.addLastModifiedToFileCacheKey

private const val COVER_RATIO = 2f / 3f

/** A plain tile stands in while [coverPath] loads, and stays when it is null or its file is gone. */
@Composable
fun BookCover(
    coverPath: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    AsyncImage(
        model =
            ImageRequest
                .Builder(LocalContext.current)
                .data(coverPath)
                // A rescan replaces the file under the same path.
                .addLastModifiedToFileCacheKey(true)
                .build(),
        contentDescription = contentDescription,
        modifier = modifier.aspectRatio(COVER_RATIO).background(MaterialTheme.colorScheme.surfaceVariant),
        contentScale = ContentScale.Crop,
    )
}
