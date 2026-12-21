package ru.ches.musicalbums.app.data.remote

import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import retrofit2.HttpException
import retrofit2.Response
import ru.ches.musicalbums.app.domain.album.AlbumDetails
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.AlbumSummary
import java.io.IOException

internal class ItunesRemoteDataSource(private val api: ItunesApi) {
    suspend fun search(term: String): List<AlbumSummary> =
        request { api.search(term) }.toAlbumSummaries()

    suspend fun getAlbum(id: Long): AlbumDetails =
        request { api.lookup(id) }.toAlbumDetails(id)

    private suspend fun request(call: suspend () -> Response<ItunesResponseDto>): List<ItunesItemDto> =
        try {
            val response = call()
            if (!response.isSuccessful) {
                throw AlbumFailure.Http(response.code(), HttpException(response))
            }
            val body = response.body() ?: throw JsonDataException("Missing response body")
            body.results.map { it ?: throw JsonDataException("Null item in iTunes results") }
        } catch (error: JsonDataException) {
            throw AlbumFailure.InvalidResponse(error)
        } catch (error: JsonEncodingException) {
            throw AlbumFailure.InvalidResponse(error)
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            throw AlbumFailure.Network(error)
        }
}
