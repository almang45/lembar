package org.coepoe.app.lembar.cover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage

private const val COVER_RATIO = 2f / 3f

/** A plain tile stands in while [coverPath] loads, and stays when it is null or its file is gone. */
@Composable
fun BookCover(
    coverPath: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    AsyncImage(
        // No modification time in the cache key: CoverStore gives a changed cover a new path.
        model = coverPath,
        contentDescription = contentDescription,
        modifier = modifier.aspectRatio(COVER_RATIO).background(MaterialTheme.colorScheme.surfaceVariant),
        contentScale = ContentScale.Crop,
    )
}
