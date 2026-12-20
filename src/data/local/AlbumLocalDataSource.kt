package ru.ches.musicalbums.app.data.local

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import ru.ches.musicalbums.app.data.local.db.MusicAlbumsDatabase
import ru.ches.musicalbums.app.domain.album.AlbumDetails
import ru.ches.musicalbums.app.domain.album.AlbumSummary
import ru.ches.musicalbums.app.domain.album.Track

internal class AlbumLocalDataSource(
    private val database: MusicAlbumsDatabase,
    private val io: CoroutineDispatcher,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
) {
    private val queries = database.libraryQueries

    fun observeLibrary(): Flow<List<AlbumSummary>> =
        queries.selectAlbums(::AlbumSummary).asFlow().mapToList(io).distinctUntilChanged()

    fun observeSavedIds(): Flow<Set<Long>> =
        queries.selectSavedIds().asFlow().mapToList(io).map { it.toSet() }.distinctUntilChanged()

    fun observeSavedArtwork(id: Long): Flow<ByteArray?> =
        queries.selectArtworkByAlbum(id).asFlow().mapToOneOrNull(io)
            .distinctUntilChanged { previous, current -> previous.contentEquals(current) }

    suspend fun getAlbum(id: Long): AlbumDetails? = withContext(io) {
        database.transactionWithResult {
            val album = queries.selectAlbumById(id).executeAsOneOrNull()
                ?: return@transactionWithResult null
            val tracks = queries.selectTracksByAlbum(id) { trackId, title, disc, number, duration ->
                Track(trackId, title, duration, disc?.toInt(), number?.toInt())
            }.executeAsList()
            AlbumDetails(
                album = AlbumSummary(album.collection_id, album.title, album.artist, album.artwork_url),
                year = album.release_year?.toInt(),
                tracks = tracks,
            )
        }
    }

    suspend fun save(details: AlbumDetails, artwork: ByteArray?) = withContext(io) {
        val (album, year, tracks) = details
        database.transaction {
            val savedAt = currentTimeMillis()
            queries.updateAlbum(
                title = album.title,
                artist = album.artist,
                releaseYear = year?.toLong(),
                artworkUrl = album.artworkUrl,
                savedAtMs = savedAt,
                albumId = album.id,
            )
            queries.insertAlbumIfAbsent(
                albumId = album.id,
                title = album.title,
                artist = album.artist,
                releaseYear = year?.toLong(),
                artworkUrl = album.artworkUrl,
                savedAtMs = savedAt,
            )
            queries.deleteTracksByAlbum(album.id)
            for (track in tracks) {
                queries.insertTrack(
                    albumId = album.id,
                    trackId = track.id,
                    title = track.title,
                    discNumber = track.discNumber?.toLong(),
                    trackNumber = track.trackNumber?.toLong(),
                    durationMs = track.durationMillis,
                )
            }
            queries.deleteArtworkByAlbum(album.id)
            artwork?.let { queries.insertArtwork(album.id, it) }
        }
    }

    suspend fun delete(id: Long) {
        withContext(io) { queries.deleteAlbum(id) }
    }
}
