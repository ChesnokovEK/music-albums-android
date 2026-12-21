package ru.ches.musicalbums.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.AlbumRepository
import ru.ches.musicalbums.app.domain.album.AlbumSummary

internal sealed interface LibraryLoadState {
    data object Loading : LibraryLoadState
    data object Empty : LibraryLoadState
    data object Error : LibraryLoadState
    data class Content(val albums: List<AlbumSummary>) : LibraryLoadState
}

internal data class LibraryUiState(
    val loadState: LibraryLoadState = LibraryLoadState.Loading,
    val pendingDeletionIds: Set<Long> = emptySet(),
)

@OptIn(ExperimentalCoroutinesApi::class)
internal class LibraryViewModel(private val repository: AlbumRepository) : ViewModel() {
    private val readAttempt = MutableStateFlow(0L)
    private val pendingDeletionIds = MutableStateFlow(emptySet<Long>())
    private val deleteFailureChannel = Channel<Unit>(Channel.BUFFERED)
    val deleteFailures = deleteFailureChannel.receiveAsFlow()

    private val loadState = readAttempt.flatMapLatest {
        repository.observeLibrary()
            .map<List<AlbumSummary>, LibraryLoadState> { albums ->
                if (albums.isEmpty()) LibraryLoadState.Empty else LibraryLoadState.Content(albums)
            }
            .onStart { emit(LibraryLoadState.Loading) }
            .catch { error ->
                if (error !is AlbumFailure.Storage) throw error
                emit(LibraryLoadState.Error)
            }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LibraryLoadState.Loading)

    val uiState = combine(loadState, pendingDeletionIds, ::LibraryUiState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, LibraryUiState())

    fun retryLoad() {
        if (loadState.value == LibraryLoadState.Error) readAttempt.update { it + 1 }
    }

    fun observeArtwork(id: Long) = repository.observeSavedArtwork(id).catch { error ->
        if (error !is AlbumFailure.Storage) throw error
        emit(null)
    }

    fun delete(id: Long): Job? {
        val content = loadState.value as? LibraryLoadState.Content ?: return null
        if (id in pendingDeletionIds.value || content.albums.none { it.id == id }) return null

        pendingDeletionIds.update { it + id }
        return viewModelScope.launch {
            try {
                repository.delete(id)
                loadState.first { it !is LibraryLoadState.Content || it.albums.none { album -> album.id == id } }
            } catch (_: AlbumFailure.Storage) {
                deleteFailureChannel.trySend(Unit)
            } finally {
                pendingDeletionIds.update { it - id }
            }
        }
    }
}
