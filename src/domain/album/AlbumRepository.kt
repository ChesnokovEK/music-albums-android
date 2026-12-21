package ru.ches.musicalbums.app.domain.album

import kotlinx.coroutines.flow.Flow

interface AlbumRepository {
    suspend fun search(term: String): List<AlbumSummary>
    suspend fun getAlbum(id: Long): AlbumDetails
    fun observeLibrary(): Flow<List<AlbumSummary>>
    fun observeSavedIds(): Flow<Set<Long>>
    fun observeSavedArtwork(id: Long): Flow<ByteArray?>
    suspend fun save(album: AlbumDetails)
    suspend fun delete(id: Long)
}
