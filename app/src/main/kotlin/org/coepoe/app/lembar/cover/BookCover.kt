package org.coepoe.app.lembar.cover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import coil3.compose.AsyncImage
import org.coepoe.app.lembar.R

private const val COVER_RATIO = 2f / 3f
private const val MARK_WIDTH = 0.5f

/** A tile with the app mark stands in while [coverPath] loads, and stays when it is null or its file is gone. */
@Composable
fun BookCover(
    coverPath: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.aspectRatio(COVER_RATIO).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_mark),
            contentDescription = null,
            modifier = Modifier.fillMaxWidth(MARK_WIDTH).aspectRatio(1f),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AsyncImage(
            // No modification time in the cache key: CoverStore gives a changed cover a new path.
            model = coverPath,
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}
