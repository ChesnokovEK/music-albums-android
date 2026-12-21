package ru.ches.musicalbums.app.ui.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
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
import ru.ches.musicalbums.app.domain.album.Track
import java.io.IOException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumDetailsViewModelTest {
    private val store = ViewModelStore()
    private val album = AlbumDetails(
        AlbumSummary(42, "Discovery", "Daft Punk", "https://example.com/100x100bb.jpg"),
        2001,
        listOf(Track(1, "One More Time", 320_000, 1, 1)),
    )
    private val repository = DetailsRepository(album)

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
    fun invalidIdDoesNotStartLookup() = runTest {
        val viewModel = createViewModel(-1)
        runCurrent()

        assertEquals(AlbumDetailsLoadState.Unavailable, viewModel.uiState.value.loadState)
        assertEquals(0, repository.lookups)
    }

    @Test
    fun retriesLookupAfterFailureAndBlocksParallelLoad() = runTest {
        val failure = AlbumFailure.Network(IOException("offline"))
        repository.load = { throw failure }
        val viewModel = createViewModel()
        runCurrent()
        assertEquals(AlbumDetailsLoadState.Error(failure), viewModel.uiState.value.loadState)

        val invalidResponse = AlbumFailure.InvalidResponse(IllegalArgumentException("Invalid results"))
        repository.load = { throw invalidResponse }
        viewModel.retryLoad()
        runCurrent()
        assertEquals(AlbumDetailsLoadState.Error(invalidResponse), viewModel.uiState.value.loadState)

        repository.load = { album }
        viewModel.retryLoad()
        viewModel.retryLoad()
        runCurrent()

        assertEquals(3, repository.lookups)
        assertEquals(AlbumDetailsLoadState.Content(album), viewModel.uiState.value.loadState)
    }

    @Test
    fun blocksSaveUntilStorageStatusAndWaitsForCommitNotification() = runTest {
        val initialStatus = CompletableDeferred<Unit>()
        repository.savedIdsFlow = flow {
            initialStatus.await()
            repository.savedIds.collect { emit(it) }
        }
        val pendingSave = CompletableDeferred<Unit>()
        repository.write = { pendingSave.await() }
        val viewModel = createViewModel()
        runCurrent()
        viewModel.toggleSaved()
        assertNull(viewModel.uiState.value.isSaved)
        assertEquals(0, repository.saves)

        initialStatus.complete(Unit)
        runCurrent()
        viewModel.toggleSaved()
        viewModel.toggleSaved()
        runCurrent()
        assertEquals(1, repository.saves)

        pendingSave.complete(Unit)
        runCurrent()
        assertEquals(LibraryAction.Save, viewModel.uiState.value.action)
        repository.savedIds.value = setOf(album.album.id)
        runCurrent()
        assertNull(viewModel.uiState.value.action)
        assertEquals(true, viewModel.uiState.value.isSaved)
    }

    @Test
    fun retainsCardAndLocalArtworkAfterDeletionWithoutLookingUpAgain() = runTest {
        val image = byteArrayOf(1, 2, 3)
        repository.savedIds.value = setOf(album.album.id)
        repository.artwork.value = image
        val viewModel = createViewModel()
        runCurrent()
        viewModel.toggleSaved()
        runCurrent()
        assertEquals(LibraryAction.Delete, viewModel.uiState.value.action)

        repository.artwork.value = null
        repository.savedIds.value = emptySet()
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(1, repository.deletes)
        assertEquals(1, repository.lookups)
        assertEquals(AlbumDetailsLoadState.Content(album), state.loadState)
        assertEquals(false, state.isSaved)
        assertTrue(state.wasSaved)
        assertNull(state.action)
        assertContentEquals(image, state.lastLocalArtwork)
    }

    @Test
    fun allowsAnotherSaveAfterArtworkFailureAndEmitsOneMessage() = runTest {
        repository.write = { throw AlbumFailure.ArtworkDownload(IOException("bad image")) }
        val viewModel = createViewModel()
        runCurrent()
        viewModel.toggleSaved()
        runCurrent()

        assertEquals(AlbumDetailsMessage.ArtworkDownloadFailed, viewModel.messages.first())
        assertNull(viewModel.uiState.value.action)
        assertEquals(AlbumDetailsLoadState.Content(album), viewModel.uiState.value.loadState)
        viewModel.toggleSaved()
        runCurrent()
        assertEquals(2, repository.saves)
    }

    @Test
    fun failedDeletionKeepsTheSavedActionAvailable() = runTest {
        repository.savedIds.value = setOf(album.album.id)
        repository.write = { throw AlbumFailure.Storage(IOException("delete failed")) }
        val viewModel = createViewModel()
        runCurrent()
        viewModel.toggleSaved()
        runCurrent()

        assertEquals(AlbumDetailsMessage.DeleteFailed, viewModel.messages.first())
        assertEquals(true, viewModel.uiState.value.isSaved)
        assertNull(viewModel.uiState.value.action)
        viewModel.toggleSaved()
        runCurrent()
        assertEquals(2, repository.deletes)
    }

    @Test
    fun releasesPendingActionIfStatusSubscriptionFailsAndCanSubscribeAgain() = runTest {
        val failSubscription = CompletableDeferred<Unit>()
        repository.savedIdsFlow = flow {
            emit(emptySet())
            failSubscription.await()
            throw AlbumFailure.Storage(IOException("database unavailable"))
        }
        val viewModel = createViewModel()
        runCurrent()
        viewModel.toggleSaved()
        runCurrent()
        assertEquals(LibraryAction.Save, viewModel.uiState.value.action)

        failSubscription.complete(Unit)
        runCurrent()
        assertTrue(viewModel.uiState.value.savedStatusUnavailable)
        assertNull(viewModel.uiState.value.action)

        repository.savedIds.value = setOf(album.album.id)
        repository.savedIdsFlow = repository.savedIds
        viewModel.retryLibrary()
        runCurrent()
        assertEquals(true, viewModel.uiState.value.isSaved)
        assertEquals(1, repository.lookups)
    }

    @Test
    fun formatsDurationsWithoutRoundingOrWrappingMinutes() {
        assertEquals("00:00", formatTrackDuration(0))
        assertEquals("01:05", formatTrackDuration(65_999))
        assertEquals("61:00", formatTrackDuration(3_660_000))
        assertEquals("—", formatTrackDuration(null))
    }

    private fun createViewModel(id: Long = album.album.id): AlbumDetailsViewModel = ViewModelProvider.create(
        store,
        viewModelFactory { initializer { AlbumDetailsViewModel(repository, SavedStateHandle(mapOf("albumId" to id))) } },
    )[AlbumDetailsViewModel::class]

    private class DetailsRepository(album: AlbumDetails) : AlbumRepository {
        val savedIds = MutableStateFlow(emptySet<Long>())
        var savedIdsFlow: Flow<Set<Long>> = savedIds
        val artwork = MutableStateFlow<ByteArray?>(null)
        var load: suspend () -> AlbumDetails = { album }
        var write: suspend () -> Unit = {}
        var lookups = 0
        var saves = 0
        var deletes = 0

        override suspend fun getAlbum(id: Long): AlbumDetails {
            lookups++
            return load()
        }

        override fun observeSavedIds() = savedIdsFlow
        override fun observeSavedArtwork(id: Long) = artwork
        override suspend fun save(album: AlbumDetails) {
            saves++
            write()
        }

        override suspend fun delete(id: Long) {
            deletes++
            write()
        }

        override suspend fun search(term: String): List<AlbumSummary> = error("Unexpected catalog search")
        override fun observeLibrary(): Flow<List<AlbumSummary>> = error("Unexpected library read")
    }
}
