package ru.ches.musicalbums.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import ru.ches.musicalbums.app.R
import ru.ches.musicalbums.app.domain.album.AlbumSummary
import ru.ches.musicalbums.app.ui.components.AlbumArtwork
import ru.ches.musicalbums.app.ui.components.ArtworkSource

@Composable
internal fun LibraryRoute(
    onAlbumClick: (Long) -> Unit,
    onSearch: () -> Unit,
    viewModel: LibraryViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val resources by rememberUpdatedState(LocalResources.current)
    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.deleteFailures.collect {
                snackbar.showSnackbar(resources.getString(R.string.album_delete_failed))
            }
        }
    }

    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            Text(
                text = stringResource(R.string.nav_library),
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.padding(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 14.dp)
                    .semantics { heading() },
            )
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                when (val load = state.loadState) {
                    LibraryLoadState.Loading -> CircularProgressIndicator()
                    LibraryLoadState.Empty -> Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(R.string.library_empty), textAlign = TextAlign.Center)
                        Button(onClick = onSearch) { Text(stringResource(R.string.library_go_to_search)) }
                    }
                    LibraryLoadState.Error -> Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.search_library_unavailable), textAlign = TextAlign.Center)
                        TextButton(onClick = viewModel::retryLoad) { Text(stringResource(R.string.search_retry)) }
                    }
                    is LibraryLoadState.Content -> LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(load.albums, key = { it.id }) { album ->
                            val artworkFlow = remember(viewModel, album.id) { viewModel.observeArtwork(album.id) }
                            val artwork by artworkFlow.collectAsStateWithLifecycle(initialValue = null)
                            LibraryRow(
                                album = album,
                                artwork = artwork,
                                isDeleting = album.id in state.pendingDeletionIds,
                                onClick = { onAlbumClick(album.id) },
                                onDelete = viewModel::delete,
                            )
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun LibraryRow(
    album: AlbumSummary,
    artwork: ByteArray?,
    isDeleting: Boolean,
    onClick: () -> Unit,
    onDelete: (Long) -> Job?,
) {
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    val swipeState = remember(threshold) {
        SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled) { threshold }
    }
    val scope = rememberCoroutineScope()
    val delete by rememberUpdatedState(onDelete)
    val dismiss: (SwipeToDismissBoxValue) -> Unit = remember(album.id, swipeState, scope) {
        { direction ->
            if (direction == SwipeToDismissBoxValue.EndToStart) {
                val deletion = delete(album.id)
                scope.launch {
                    deletion?.join()
                    swipeState.reset()
                }
            }
        }
    }
    val deleteLabel = stringResource(R.string.library_delete)
    SwipeToDismissBox(
        state = swipeState,
        modifier = Modifier.clip(MaterialTheme.shapes.large),
        enableDismissFromStartToEnd = false,
        gesturesEnabled = !isDeleting,
        onDismiss = dismiss,
        backgroundContent = {
            if (swipeState.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                Row(
                    modifier = Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_delete),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(deleteLabel, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        },
    ) {
        Surface(
            onClick = onClick,
            enabled = !isDeleting,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth().semantics {
                if (!isDeleting) {
                    customActions = listOf(CustomAccessibilityAction(deleteLabel) { delete(album.id) != null })
                }
            },
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlbumArtwork(
                    source = artwork?.let { ArtworkSource.Local(it) } ?: ArtworkSource.Placeholder,
                    modifier = Modifier.size(56.dp),
                )
                Column {
                    Text(
                        text = album.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = album.artist.ifBlank { stringResource(R.string.album_unknown_artist) },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
