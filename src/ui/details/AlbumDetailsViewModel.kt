package ru.ches.musicalbums.app.ui.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ches.musicalbums.app.domain.album.AlbumDetails
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.AlbumRepository

internal sealed interface AlbumDetailsLoadState {
    data object Unavailable : AlbumDetailsLoadState
    data object Loading : AlbumDetailsLoadState
    data class Error(val failure: AlbumFailure) : AlbumDetailsLoadState
    data class Content(val details: AlbumDetails) : AlbumDetailsLoadState
}

internal enum class LibraryAction(val savedAfterCommit: Boolean) {
    Save(true),
    Delete(false),
}

internal enum class AlbumDetailsMessage { ArtworkDownloadFailed, SaveFailed, DeleteFailed }

internal data class AlbumDetailsUiState(
    val loadState: AlbumDetailsLoadState,
    val isSaved: Boolean? = null,
    val wasSaved: Boolean = false,
    val localArtwork: ByteArray? = null,
    val lastLocalArtwork: ByteArray? = null,
    val action: LibraryAction? = null,
    val savedStatusUnavailable: Boolean = false,
    val artworkUnavailable: Boolean = false,
)

internal class AlbumDetailsViewModel(
    private val repository: AlbumRepository,
    savedState: SavedStateHandle,
) : ViewModel() {
    private val albumId = (savedState.get<Any>("albumId") as? Long)?.takeIf { it > 0 }
    private val state = MutableStateFlow(
        AlbumDetailsUiState(
            if (albumId == null) AlbumDetailsLoadState.Unavailable else AlbumDetailsLoadState.Loading,
        ),
    )
    val uiState = state.asStateFlow()

    private val messageChannel = Channel<AlbumDetailsMessage>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()

    init {
        albumId?.let { id ->
            loadAlbum(id)
            observeSavedStatus(id)
            observeArtwork(id)
        }
    }

    fun retryLoad() {
        val id = albumId ?: return
        if (state.value.loadState is AlbumDetailsLoadState.Error) loadAlbum(id)
    }

    fun retryLibrary() {
        val id = albumId ?: return
        if (state.value.action != null) return
        if (state.value.savedStatusUnavailable) observeSavedStatus(id)
        if (state.value.artworkUnavailable) observeArtwork(id)
    }

    fun toggleSaved() {
        val current = state.value
        val details = (current.loadState as? AlbumDetailsLoadState.Content)?.details ?: return
        val isSaved = current.isSaved ?: return
        if (current.action != null) return

        val action = if (isSaved) LibraryAction.Delete else LibraryAction.Save
        state.update { it.copy(action = action) }
        viewModelScope.launch {
            try {
                when (action) {
                    LibraryAction.Save -> repository.save(details)
                    LibraryAction.Delete -> repository.delete(details.album.id)
                }
                uiState.first { it.savedStatusUnavailable || it.isSaved == action.savedAfterCommit }
            } catch (failure: AlbumFailure) {
                val message = when {
                    failure is AlbumFailure.ArtworkDownload -> AlbumDetailsMessage.ArtworkDownloadFailed
                    action == LibraryAction.Save -> AlbumDetailsMessage.SaveFailed
                    else -> AlbumDetailsMessage.DeleteFailed
                }
                messageChannel.trySend(message)
            } finally {
                state.update { it.copy(action = null) }
            }
        }
    }

    private fun loadAlbum(id: Long) {
        state.update { it.copy(loadState = AlbumDetailsLoadState.Loading) }
        viewModelScope.launch {
            val result = try {
                AlbumDetailsLoadState.Content(repository.getAlbum(id))
            } catch (failure: AlbumFailure) {
                AlbumDetailsLoadState.Error(failure)
            }
            state.update { it.copy(loadState = result) }
        }
    }

    private fun observeSavedStatus(id: Long) {
        state.update { it.copy(savedStatusUnavailable = false) }
        viewModelScope.launch {
            try {
                repository.observeSavedIds().collect { ids ->
                    val isSaved = id in ids
                    state.update { it.copy(isSaved = isSaved, wasSaved = it.wasSaved || isSaved) }
                }
            } catch (_: AlbumFailure.Storage) {
                state.update { it.copy(isSaved = null, savedStatusUnavailable = true) }
            }
        }
    }

    private fun observeArtwork(id: Long) {
        state.update { it.copy(artworkUnavailable = false) }
        viewModelScope.launch {
            try {
                repository.observeSavedArtwork(id).collect { artwork ->
                    state.update {
                        it.copy(localArtwork = artwork, lastLocalArtwork = artwork ?: it.lastLocalArtwork)
                    }
                }
            } catch (_: AlbumFailure.Storage) {
                state.update { it.copy(artworkUnavailable = true) }
            }
        }
    }
}
