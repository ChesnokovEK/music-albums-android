package ru.ches.musicalbums.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import ru.ches.musicalbums.app.data.local.AlbumLocalDataSource
import ru.ches.musicalbums.app.data.remote.ArtworkDownloader
import ru.ches.musicalbums.app.data.remote.ItunesRemoteDataSource
import ru.ches.musicalbums.app.domain.album.AlbumDetails
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.AlbumRepository

internal class AlbumRepositoryImpl(
    private val remote: ItunesRemoteDataSource,
    private val local: AlbumLocalDataSource,
    private val artworkDownloader: ArtworkDownloader,
) : AlbumRepository {
    override suspend fun search(term: String) = remote.search(term)

    override suspend fun getAlbum(id: Long): AlbumDetails =
        readOrWriteStorage { local.getAlbum(id) } ?: remote.getAlbum(id)

    override fun observeLibrary() = local.observeLibrary().withStorageFailure()

    override fun observeSavedIds() = local.observeSavedIds().withStorageFailure()

    override fun observeSavedArtwork(id: Long) = local.observeSavedArtwork(id).withStorageFailure()

    override suspend fun save(album: AlbumDetails) {
        val artwork = album.album.artworkUrl?.let { artworkDownloader.download(it) }
        readOrWriteStorage { local.save(album, artwork) }
    }

    override suspend fun delete(id: Long) = readOrWriteStorage { local.delete(id) }

    private inline fun <T> readOrWriteStorage(operation: () -> T): T =
        try {
            operation()
        } catch (error: Exception) {
            throw error.asStorageFailure()
        }

    private fun <T> Flow<T>.withStorageFailure(): Flow<T> =
        catch { throw it.asStorageFailure() }

    private fun Throwable.asStorageFailure(): Throwable =
        when (this) {
            is CancellationException -> this
            is Exception -> AlbumFailure.Storage(this)
            else -> this
        }
}
