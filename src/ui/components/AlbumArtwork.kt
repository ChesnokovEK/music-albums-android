package ru.ches.musicalbums.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import coil3.compose.AsyncImage
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import ru.ches.musicalbums.app.R
import ru.ches.musicalbums.app.core.artwork.enlargedArtwork

@Composable
internal fun AlbumArtwork(
    source: ArtworkSource,
    modifier: Modifier = Modifier,
    onError: () -> Unit = {},
) {
    val model = when (source) {
        is ArtworkSource.Remote -> source.url
        is ArtworkSource.Local -> source.bytes
        ArtworkSource.Placeholder -> null
    }

    Box(
        modifier = modifier.fillMaxWidth().aspectRatio(1f)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_music_note),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxSize(0.35f),
        )
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            onError = { onError() },
        )
    }
}

@Composable
internal fun RemoteAlbumArtwork(url: String?, modifier: Modifier = Modifier) {
    val enlarged = remember(url) {
        val original = url?.toHttpUrlOrNull()
        original?.enlargedArtwork()?.takeUnless { it == original }?.toString()
    }
    var useOriginal by rememberSaveable(url) { mutableStateOf(false) }
    val selectedUrl = if (useOriginal) url else enlarged ?: url
    AlbumArtwork(
        source = selectedUrl?.let { ArtworkSource.Remote(it) } ?: ArtworkSource.Placeholder,
        modifier = modifier,
        onError = { if (enlarged != null) useOriginal = true },
    )
}
