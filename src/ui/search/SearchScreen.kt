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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import ru.ches.musicalbums.app.ui.components.RemoteAlbumArtwork

@Composable
internal fun SearchRoute(
    isKeyboardVisible: Boolean,
    onAlbumClick: (Long) -> Unit,
    viewModel: SearchViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val query = rememberTextFieldState(initialText = state.query)
    LaunchedEffect(query, viewModel) {
        snapshotFlow { query.text.toString() }.collect(viewModel::onQueryChanged)
    }
    SearchScreen(state, query, isKeyboardVisible, viewModel::onRetry, onAlbumClick)
}

@Composable
private fun SearchScreen(
    state: SearchUiState,
    query: TextFieldState,
    isKeyboardVisible: Boolean,
    onRetry: () -> Unit,
    onAlbumClick: (Long) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    Column(
        modifier = Modifier.fillMaxSize().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().weight(1f)) {
            if (!isKeyboardVisible) {
                Text(
                    text = stringResource(R.string.search_title),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.padding(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 14.dp)
                        .semantics { heading() },
                )
            }
            OutlinedTextField(
                state = query,
                modifier = Modifier.fillMaxWidth().padding(
                    start = 20.dp,
                    top = if (isKeyboardVisible) 8.dp else 0.dp,
                    end = 20.dp,
                ),
                label = { Text(stringResource(R.string.search_query_label)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = MaterialTheme.shapes.large,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { focusManager.clearFocus() },
                trailingIcon = {
                    if (query.text.isNotEmpty()) {
                        IconButton(onClick = query::clearText) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = stringResource(R.string.search_clear_query),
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
        RemoteAlbumArtwork(album.artworkUrl)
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
