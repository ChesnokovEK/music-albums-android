package ru.ches.musicalbums.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.viewmodel.koinViewModel
import ru.ches.musicalbums.app.R
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.AlbumSummary
import ru.ches.musicalbums.app.ui.components.AlbumArtwork
import ru.ches.musicalbums.app.ui.components.ArtworkSource

@Composable
internal fun SearchRoute(onAlbumClick: (Long) -> Unit, viewModel: SearchViewModel = koinViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SearchScreen(state, viewModel::onQueryChanged, viewModel::onRetry, onAlbumClick)
}

@Composable
private fun SearchScreen(
    state: SearchUiState,
    onQueryChanged: (String) -> Unit,
    onRetry: () -> Unit,
    onAlbumClick: (Long) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    Column(
        modifier = Modifier.fillMaxSize().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().weight(1f)) {
            Text(
                text = stringResource(R.string.search_title),
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.padding(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 14.dp)
                    .semantics { heading() },
            )
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChanged,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
                label = { Text(stringResource(R.string.search_query_label)) },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        val clearLabel = stringResource(R.string.search_clear_query)
                        IconButton(
                            onClick = { onQueryChanged("") },
                            modifier = Modifier.semantics { contentDescription = clearLabel },
                        ) {
                            Text(
                                text = "x",
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.clearAndSetSemantics {},
                            )
                        }
                    }
                },
            )
            if (state.libraryUnavailable) {
                Text(
                    text = stringResource(R.string.search_library_unavailable),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                )
            }
            key(state.query.trim()) {
                SearchResults(state, onRetry, onAlbumClick)
            }
        }
    }
}

@Composable
private fun SearchResults(state: SearchUiState, onRetry: () -> Unit, onAlbumClick: (Long) -> Unit) {
    val gridState = rememberLazyGridState()

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (val loadState = state.loadState) {
            SearchLoadState.Initial -> SearchMessage(stringResource(R.string.search_initial))
            SearchLoadState.Waiting -> Unit
            SearchLoadState.Loading -> CircularProgressIndicator()
            SearchLoadState.Empty -> SearchMessage(stringResource(R.string.search_empty))
            is SearchLoadState.Error -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SearchMessage(stringResource(searchErrorMessage(loadState.failure)))
                TextButton(onClick = onRetry) { Text(stringResource(R.string.search_retry)) }
            }
            is SearchLoadState.Success -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                state = gridState,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                items(loadState.albums, key = { it.id }) { album ->
                    AlbumTile(album, isSaved = album.id in state.savedIds, onClick = { onAlbumClick(album.id) })
                }
            }
        }
    }
}

@Composable
private fun SearchMessage(message: String) {
    Text(
        text = message,
        modifier = Modifier.padding(horizontal = 24.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun AlbumTile(album: AlbumSummary, isSaved: Boolean, onClick: () -> Unit) {
    Column(modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick)) {
        AlbumArtwork(source = album.artworkUrl?.let { ArtworkSource.Remote(it) } ?: ArtworkSource.Placeholder)
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (album.artist.isNotBlank()) {
            Text(
                text = album.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isSaved) {
            Surface(
                modifier = Modifier.padding(top = 6.dp),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = stringResource(R.string.search_album_saved),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

private fun searchErrorMessage(failure: AlbumFailure): Int = when (failure) {
    is AlbumFailure.Network -> R.string.search_network_error
    is AlbumFailure.Http -> if (failure.code == 429) R.string.search_rate_limited else R.string.search_error
    else -> R.string.search_error
}
