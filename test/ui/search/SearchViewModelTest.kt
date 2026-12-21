package ru.ches.musicalbums.app.ui.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.cash.turbine.turbineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import ru.ches.musicalbums.app.domain.album.AlbumDetails
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.AlbumRepository
import ru.ches.musicalbums.app.domain.album.AlbumSummary
import java.io.IOException
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val store = ViewModelStore()
    private val repository = SearchRepository()
    private val album = AlbumSummary(42, "Discovery", "Daft Punk", null)

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun debouncesFromLatestInputAndIgnoresEquivalentQueries() = runTest {
        repository.result = { listOf(album) }
        withViewModel { viewModel ->
            viewModel.onQueryChanged("daft")
            advanceTimeBy(100.milliseconds)
            viewModel.onQueryChanged("daft punk")
            advanceTimeBy(349.milliseconds)
            runCurrent()

            assertTrue(repository.calls.isEmpty())
            assertEquals(SearchLoadState.Waiting, viewModel.uiState.value.loadState)

            advanceTimeBy(1.milliseconds)
            runCurrent()
            assertEquals(listOf("daft punk"), repository.calls)
            assertEquals(SearchLoadState.Success(listOf(album)), viewModel.uiState.value.loadState)

            viewModel.onQueryChanged(" daft punk ")
            advanceTimeBy(350.milliseconds)
            runCurrent()
            assertEquals(listOf("daft punk"), repository.calls)
            assertEquals(" daft punk ", viewModel.uiState.value.query)
        }
    }

    @Test
    fun cancelsInFlightRequestsBeforeNextDebounceAndOnClear() = runTest {
        val cancellations = mutableListOf<String>()
        repository.result = { term ->
            try {
                awaitCancellation()
            } finally {
                cancellations += term
            }
        }
        withViewModel { viewModel ->
            viewModel.onQueryChanged("first")
            advanceTimeBy(350.milliseconds)
            runCurrent()
            assertEquals(SearchLoadState.Loading, viewModel.uiState.value.loadState)

            viewModel.onQueryChanged("second")
            runCurrent()
            assertEquals(listOf("first"), cancellations)
            assertEquals(listOf("first"), repository.calls)
            assertEquals(SearchLoadState.Waiting, viewModel.uiState.value.loadState)

            advanceTimeBy(350.milliseconds)
            runCurrent()
            viewModel.onQueryChanged(" ")
            runCurrent()
            assertEquals(listOf("first", "second"), cancellations)
            assertEquals(SearchLoadState.Initial, viewModel.uiState.value.loadState)
        }
    }

    @Test
    fun ignoresAResponseThatArrivesAfterItsReplacement() = runTest {
        val oldAlbum = album.copy(id = 1, title = "Old result")
        lateinit var pending: Continuation<List<AlbumSummary>>
        repository.result = { term ->
            if (term == "first") suspendCancellableCoroutine { pending = it } else listOf(album)
        }
        withViewModel { viewModel ->
            viewModel.onQueryChanged("first")
            advanceTimeBy(350.milliseconds)
            runCurrent()
            viewModel.onQueryChanged("second")
            advanceTimeBy(350.milliseconds)
            runCurrent()
            assertEquals(SearchLoadState.Success(listOf(album)), viewModel.uiState.value.loadState)

            pending.resume(listOf(oldAlbum))
            runCurrent()
            assertEquals(SearchLoadState.Success(listOf(album)), viewModel.uiState.value.loadState)
        }
    }

    @Test
    fun retriesNetworkAndParsingErrorsImmediatelyAndShowsEmptyResults() = runTest {
        val failure = AlbumFailure.Network(IOException("offline"))
        repository.result = { throw failure }
        withViewModel { viewModel ->
            viewModel.onQueryChanged("daft")
            advanceTimeBy(350.milliseconds)
            runCurrent()
            assertEquals(failure, assertIs<SearchLoadState.Error>(viewModel.uiState.value.loadState).failure)

            val invalidResponse = AlbumFailure.InvalidResponse(IllegalArgumentException("Invalid results"))
            repository.result = { throw invalidResponse }
            viewModel.onRetry()
            runCurrent()
            assertEquals(SearchLoadState.Error(invalidResponse), viewModel.uiState.value.loadState)

            repository.result = { emptyList() }
            viewModel.onRetry()
            viewModel.onRetry()
            runCurrent()
            assertEquals(listOf("daft", "daft", "daft"), repository.calls)
            assertEquals(SearchLoadState.Empty, viewModel.uiState.value.loadState)
        }
    }

    @Test
    fun updatesSavedIdsWithoutSearchingAgain() = runTest {
        repository.result = { listOf(album) }
        withViewModel { viewModel ->
            viewModel.onQueryChanged("daft")
            advanceTimeBy(350.milliseconds)
            runCurrent()
            assertTrue(viewModel.uiState.value.savedIds.isEmpty())

            repository.savedIds.value = setOf(album.id)
            runCurrent()
            assertEquals(setOf(album.id), viewModel.uiState.value.savedIds)
            assertEquals(SearchLoadState.Success(listOf(album)), viewModel.uiState.value.loadState)
            assertEquals(listOf("daft"), repository.calls)
        }
    }

    @Test
    fun restoresQueryAndSearchesEvenIfTheLibraryCannotBeRead() = runTest {
        repository.savedIdsSource = flow { throw AlbumFailure.Storage(IOException("database unavailable")) }
        repository.result = { listOf(album) }
        val handle = SavedStateHandle(mapOf("searchQuery" to " daft "))
        withViewModel(handle) { viewModel ->
            assertEquals(" daft ", viewModel.uiState.value.query)
            assertTrue(viewModel.uiState.value.libraryUnavailable)
            advanceTimeBy(350.milliseconds)
            runCurrent()

            assertEquals(listOf("daft"), repository.calls)
            assertEquals(SearchLoadState.Success(listOf(album)), viewModel.uiState.value.loadState)
        }
    }

    private suspend fun TestScope.withViewModel(
        handle: SavedStateHandle = SavedStateHandle(),
        checkState: suspend (SearchViewModel) -> Unit,
    ) = turbineScope {
        val viewModel = ViewModelProvider.create(
            store,
            viewModelFactory { initializer { SearchViewModel(repository, handle) } },
        )[SearchViewModel::class]
        val states = viewModel.uiState.testIn(backgroundScope)
        runCurrent()
        try {
            checkState(viewModel)
        } finally {
            states.cancelAndIgnoreRemainingEvents()
            store.clear()
        }
    }

    private class SearchRepository : AlbumRepository {
        val calls = mutableListOf<String>()
        val savedIds = MutableStateFlow(emptySet<Long>())
        var savedIdsSource: Flow<Set<Long>> = savedIds
        var result: suspend (String) -> List<AlbumSummary> = { emptyList() }

        override suspend fun search(term: String): List<AlbumSummary> {
            calls += term
            return result(term)
        }

        override fun observeSavedIds() = savedIdsSource
        override suspend fun getAlbum(id: Long): AlbumDetails = error("Unexpected album lookup")
        override fun observeLibrary(): Flow<List<AlbumSummary>> = error("Unexpected library read")
        override fun observeSavedArtwork(id: Long): Flow<ByteArray?> = error("Unexpected artwork read")
        override suspend fun save(album: AlbumDetails): Unit = error("Unexpected album save")
        override suspend fun delete(id: Long): Unit = error("Unexpected album deletion")
    }
}
