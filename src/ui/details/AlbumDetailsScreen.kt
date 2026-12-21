package ru.ches.musicalbums.app.ui.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.koin.compose.viewmodel.koinViewModel
import ru.ches.musicalbums.app.R
import ru.ches.musicalbums.app.domain.album.AlbumDetails
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.Track
import ru.ches.musicalbums.app.ui.components.AlbumArtwork
import ru.ches.musicalbums.app.ui.components.ArtworkSource
import ru.ches.musicalbums.app.ui.components.RemoteAlbumArtwork
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlbumDetailsRoute(onBack: () -> Unit, viewModel: AlbumDetailsViewModel = koinViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources by rememberUpdatedState(LocalResources.current)
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.messages.collect { message ->
                val id = when (message) {
                    AlbumDetailsMessage.ArtworkDownloadFailed -> R.string.album_artwork_download_failed
                    AlbumDetailsMessage.SaveFailed -> R.string.album_save_failed
                    AlbumDetailsMessage.DeleteFailed -> R.string.album_delete_failed
                }
                snackbar.showSnackbar(resources.getString(id))
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.album_details_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back),
                            contentDescription = stringResource(R.string.album_back),
                        )
                    }
                },
                windowInsets = WindowInsets(0, 0, 0, 0),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            when (val load = state.loadState) {
                AlbumDetailsLoadState.Unavailable -> DetailsMessage(stringResource(R.string.album_unavailable))
                AlbumDetailsLoadState.Loading -> CircularProgressIndicator()
                is AlbumDetailsLoadState.Error -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    DetailsMessage(stringResource(detailsErrorMessage(load.failure)))
                    TextButton(onClick = viewModel::retryLoad) { Text(stringResource(R.string.search_retry)) }
                }
                is AlbumDetailsLoadState.Content -> AlbumDetailsContent(
                    details = load.details,
                    state = state,
                    onToggleSaved = viewModel::toggleSaved,
                    onRetryLibrary = viewModel::retryLibrary,
                )
            }
        }
    }
}

@Composable
private fun AlbumDetailsContent(
    details: AlbumDetails,
    state: AlbumDetailsUiState,
    onToggleSaved: () -> Unit,
    onRetryLibrary: () -> Unit,
) {
    val discs = remember(details.tracks) { details.tracks.groupBy(Track::discNumber) }
    val showDiscNumbers = discs.keys.count { it != null } > 1
    BoxWithConstraints(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
        val artworkMaxSize = minOf(400.dp, maxHeight * 0.5f)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                AlbumHeader(details, state, artworkMaxSize, onToggleSaved, onRetryLibrary)
            }
            item {
                Text(
                    text = stringResource(R.string.album_tracks_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 12.dp).semantics { heading() },
                )
            }
            if (details.tracks.isEmpty()) {
                item { Text(stringResource(R.string.album_tracks_empty)) }
            }
            for ((disc, tracks) in discs) {
                if (disc == null || showDiscNumbers) {
                    item(key = "disc-$disc") {
                        Text(
                            text = if (disc == null) stringResource(R.string.album_unknown_disc)
                            else stringResource(R.string.album_disc, disc),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                        )
                    }
                }
                items(tracks, key = { it.id }) { track -> TrackRow(track) }
            }
        }
    }
}

@Composable
private fun AlbumHeader(
    details: AlbumDetails,
    state: AlbumDetailsUiState,
    artworkMaxSize: Dp,
    onToggleSaved: () -> Unit,
    onRetryLibrary: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val artworkModifier = Modifier.widthIn(max = artworkMaxSize).align(Alignment.CenterHorizontally)
        if (state.isSaved == false && !state.wasSaved) {
            RemoteAlbumArtwork(details.album.artworkUrl, artworkModifier)
        } else {
            val artwork = when {
                state.isSaved == true -> state.localArtwork
                    ?: state.lastLocalArtwork.takeIf { state.action == LibraryAction.Delete }
                state.wasSaved -> state.lastLocalArtwork
                else -> null
            }
            AlbumArtwork(
                source = artwork?.let { ArtworkSource.Local(it) } ?: ArtworkSource.Placeholder,
                modifier = artworkModifier,
            )
        }
        Text(
            text = details.album.title,
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = details.album.artist.ifBlank { stringResource(R.string.album_unknown_artist) },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        details.year?.let { Text(it.toString(), style = MaterialTheme.typography.bodyMedium) }

        val actionEnabled = state.isSaved != null && state.action == null
        val actionModifier = Modifier.fillMaxWidth()
        val isDeleteAction = state.action?.let { it == LibraryAction.Delete } ?: (state.isSaved == true)
        if (isDeleteAction) {
            OutlinedButton(onClick = onToggleSaved, enabled = actionEnabled, modifier = actionModifier) {
                Text(stringResource(if (state.action == null) R.string.album_delete else R.string.album_deleting))
            }
        } else {
            Button(onClick = onToggleSaved, enabled = actionEnabled, modifier = actionModifier) {
                Text(stringResource(if (state.action == null) R.string.album_save else R.string.album_saving))
            }
        }
        if (state.savedStatusUnavailable || (state.isSaved == true && state.artworkUnavailable)) {
            Text(
                text = stringResource(R.string.search_library_unavailable),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onRetryLibrary, enabled = state.action == null) {
                Text(stringResource(R.string.search_retry))
            }
        }
    }
}

@Composable
private fun TrackRow(track: Track) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = track.trackNumber?.toString().orEmpty(),
            modifier = Modifier.widthIn(min = 26.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(track.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(
            text = formatTrackDuration(track.durationMillis),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun DetailsMessage(message: String) {
    Text(message, modifier = Modifier.padding(horizontal = 24.dp), textAlign = TextAlign.Center)
}

internal fun formatTrackDuration(durationMillis: Long?): String {
    val seconds = durationMillis?.div(1000) ?: return "—"
    return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}

private fun detailsErrorMessage(failure: AlbumFailure): Int = when (failure) {
    is AlbumFailure.AlbumUnavailable -> R.string.album_unavailable
    is AlbumFailure.Network -> R.string.search_network_error
    is AlbumFailure.Http -> if (failure.code == 429) R.string.search_rate_limited else R.string.album_load_failed
    else -> R.string.album_load_failed
}
