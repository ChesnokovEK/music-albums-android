package ru.ches.musicalbums.app.data.remote

import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

private const val ITUNES_COUNTRY = "RU"
private const val ALBUM_ENTITY = "album"
private const val SONG_ENTITY = "song"
private const val DEFAULT_SEARCH_LIMIT = 25

internal interface ItunesApi {
    @GET("search?country=$ITUNES_COUNTRY")
    suspend fun search(
        @Query("term") term: String,
        @Query("entity") entity: String = ALBUM_ENTITY,
        @Query("limit") limit: Int = DEFAULT_SEARCH_LIMIT,
    ): Response<ItunesResponseDto>

    @GET("lookup?country=$ITUNES_COUNTRY")
    suspend fun lookup(
        @Query("id") collectionId: Long,
        @Query("entity") entity: String = SONG_ENTITY,
    ): Response<ItunesResponseDto>
}
