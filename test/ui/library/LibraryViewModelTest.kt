package ru.ches.musicalbums.app.ui.library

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
import java.io.IOException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    private val store = ViewModelStore()
    private val repository = LibraryRepository()
    private val firstAlbum = AlbumSummary(1, "Discovery", "Daft Punk", null)
    private val secondAlbum = AlbumSummary(2, "Homework", "Daft Punk", null)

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
    fun observesEmptyLibraryThenShowsSavedAlbumsInRepositoryOrder() = runTest {
        val viewModel = createViewModel()
        assertEquals(LibraryLoadState.Loading, viewModel.uiState.value.loadState)
        runCurrent()
        assertEquals(LibraryLoadState.Empty, viewModel.uiState.value.loadState)

        val albums = listOf(secondAlbum, firstAlbum)
        repository.albums.value = albums
        runCurrent()
        assertEquals(LibraryLoadState.Content(albums), viewModel.uiState.value.loadState)
    }

    @Test
    fun ignoresRepeatedSwipeUntilSqliteConfirmsDeletionAndAllowsDeletingAnotherRow() = runTest {
        repository.albums.value = listOf(firstAlbum, secondAlbum)
        val firstWrite = CompletableDeferred<Unit>()
        repository.deleteAction = { id -> if (id == firstAlbum.id) firstWrite.await() }
        val viewModel = createViewModel()
        runCurrent()

        val firstJob = assertNotNull(viewModel.delete(firstAlbum.id))
        assertNull(viewModel.delete(firstAlbum.id))
        val secondJob = assertNotNull(viewModel.delete(secondAlbum.id))
        runCurrent()
        assertEquals(listOf(firstAlbum.id, secondAlbum.id), repository.deleteCalls)
        assertEquals(setOf(firstAlbum.id, secondAlbum.id), viewModel.uiState.value.pendingDeletionIds)

        firstWrite.complete(Unit)
        runCurrent()
        assertFalse(firstJob.isCompleted)
        assertNull(viewModel.delete(firstAlbum.id))
        repository.albums.value = listOf(secondAlbum)
        runCurrent()
        assertTrue(firstJob.isCompleted)
        assertFalse(secondJob.isCompleted)
        assertEquals(LibraryLoadState.Content(listOf(secondAlbum)), viewModel.uiState.value.loadState)
        assertEquals(setOf(secondAlbum.id), viewModel.uiState.value.pendingDeletionIds)

        repository.albums.value = emptyList()
        runCurrent()
        assertTrue(secondJob.isCompleted)
        assertEquals(LibraryUiState(LibraryLoadState.Empty), viewModel.uiState.value)
    }

    @Test
    fun failedDeletionLeavesTheRowAndAllowsAnotherSwipe() = runTest {
        repository.albums.value = listOf(firstAlbum)
        repository.deleteAction = { throw AlbumFailure.Storage(IOException("write failed")) }
        val viewModel = createViewModel()
        runCurrent()
        val failedJob = assertNotNull(viewModel.delete(firstAlbum.id))
        runCurrent()

        assertTrue(failedJob.isCompleted)
        assertEquals(Unit, viewModel.deleteFailures.first())
        assertEquals(LibraryUiState(LibraryLoadState.Content(listOf(firstAlbum))), viewModel.uiState.value)

        repository.deleteAction = { repository.albums.value = emptyList() }
        assertNotNull(viewModel.delete(firstAlbum.id))
        runCurrent()
        assertEquals(listOf(firstAlbum.id, firstAlbum.id), repository.deleteCalls)
        assertEquals(LibraryUiState(LibraryLoadState.Empty), viewModel.uiState.value)
    }

    @Test
    fun retriesReadingTheLibraryAfterStorageFailure() = runTest {
        repository.library = flow { throw AlbumFailure.Storage(IOException("read failed")) }
        val viewModel = createViewModel()
        runCurrent()
        assertEquals(LibraryLoadState.Error, viewModel.uiState.value.loadState)

        repository.albums.value = listOf(firstAlbum)
        repository.library = repository.albums
        viewModel.retryLoad()
        runCurrent()
        assertEquals(LibraryLoadState.Content(listOf(firstAlbum)), viewModel.uiState.value.loadState)
    }

    @Test
    fun artworkReadFailureDoesNotHideTheLibrary() = runTest {
        repository.albums.value = listOf(firstAlbum)
        val viewModel = createViewModel()
        runCurrent()
        val bytes = byteArrayOf(1, 2, 3)
        assertContentEquals(bytes, viewModel.observeArtwork(firstAlbum.id).first())
        assertNull(viewModel.observeArtwork(secondAlbum.id).first())
        assertEquals(LibraryLoadState.Content(listOf(firstAlbum)), viewModel.uiState.value.loadState)
    }

    private fun createViewModel(): LibraryViewModel = ViewModelProvider.create(
        store,
        viewModelFactory { initializer { LibraryViewModel(repository) } },
    )[LibraryViewModel::class]

    private class LibraryRepository : AlbumRepository {
        val albums = MutableStateFlow(emptyList<AlbumSummary>())
        var library: Flow<List<AlbumSummary>> = albums
        val deleteCalls = mutableListOf<Long>()
        var deleteAction: suspend (Long) -> Unit = {}

        override fun observeLibrary() = library
        override fun observeSavedArtwork(id: Long): Flow<ByteArray?> = flow {
            if (id != 1L) throw AlbumFailure.Storage(IOException("artwork read failed"))
            emit(byteArrayOf(1, 2, 3))
        }

        override suspend fun delete(id: Long) {
            deleteCalls += id
            deleteAction(id)
        }

        override fun observeSavedIds(): Flow<Set<Long>> = error("Unexpected saved ID query")
        override suspend fun getAlbum(id: Long): AlbumDetails = error("Unexpected album lookup")
        override suspend fun save(album: AlbumDetails): Unit = error("Unexpected album save")
        override suspend fun search(term: String): List<AlbumSummary> = error("Unexpected search")
    }
}
