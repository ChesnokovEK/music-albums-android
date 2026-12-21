package ru.ches.musicalbums.app.ui.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.AlbumRepository
import ru.ches.musicalbums.app.domain.album.AlbumSummary
import kotlin.time.Duration.Companion.milliseconds

internal sealed interface SearchLoadState {
    data object Initial : SearchLoadState
    data object Waiting : SearchLoadState
    data object Loading : SearchLoadState
    data object Empty : SearchLoadState
    data class Error(val failure: AlbumFailure) : SearchLoadState
    data class Success(val albums: List<AlbumSummary>) : SearchLoadState
}

internal data class SearchUiState(
    val query: String,
    val loadState: SearchLoadState,
    val savedIds: Set<Long> = emptySet(),
    val libraryUnavailable: Boolean = false,
)

internal class SearchViewModel(
    private val repository: AlbumRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private data class SavedAlbums(
        val ids: Set<Long> = emptySet(),
        val unavailable: Boolean = false,
    )

    private val query = savedState.getStateFlow("searchQuery", "")
    private var normalizedQuery = query.value.trim()
    private var activeSearch: Job? = null
    private var generation = 0L
    private val loadState = MutableStateFlow<SearchLoadState>(SearchLoadState.Initial)

    init {
        if (normalizedQuery.isNotEmpty()) startSearch(normalizedQuery, debounce = true)
    }

    val uiState = combine(
        query,
        loadState,
        repository.observeSavedIds()
            .map { SavedAlbums(it) }
            .onStart { emit(SavedAlbums()) }
            .catch { error ->
                if (error !is AlbumFailure.Storage) throw error
                emit(SavedAlbums(unavailable = true))
            },
    ) { text, load, saved ->
        SearchUiState(text, load, saved.ids, saved.unavailable)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SearchUiState(query.value, loadState.value),
    )

    fun onQueryChanged(text: String) {
        val term = text.trim()
        if (term != normalizedQuery) {
            normalizedQuery = term
            startSearch(term, debounce = true)
        }
        savedState["searchQuery"] = text
    }

    fun onRetry() {
        if (loadState.value is SearchLoadState.Error && normalizedQuery.isNotEmpty()) {
            startSearch(normalizedQuery, debounce = false)
        }
    }

    private fun startSearch(term: String, debounce: Boolean) {
        val requestGeneration = ++generation
        activeSearch?.cancel()
        if (term.isEmpty()) {
            loadState.value = SearchLoadState.Initial
            return
        }

        loadState.value = SearchLoadState.Waiting
        activeSearch = viewModelScope.launch {
            if (debounce) delay(350.milliseconds)
            loadState.value = SearchLoadState.Loading
            val result = try {
                val albums = repository.search(term)
                if (albums.isEmpty()) SearchLoadState.Empty else SearchLoadState.Success(albums)
            } catch (failure: AlbumFailure) {
                SearchLoadState.Error(failure)
            }
            ensureActive()
            if (requestGeneration == generation) loadState.value = result
        }
    }
}
