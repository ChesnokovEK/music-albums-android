package ru.ches.musicalbums.app.data.remote

import android.graphics.BitmapFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val MAX_ARTWORK_BYTES = 128L * 1024
private val SMALL_ARTWORK_PATH = Regex("""(?<=/)100x100bb(?=\.|/|$)""")

internal class ArtworkDownloader(
    private val client: OkHttpClient,
    private val io: CoroutineDispatcher,
    private val isDecodable: (ByteArray) -> Boolean = ::isDecodableArtwork,
) {
    suspend fun download(url: String): ByteArray {
        val original = url.toHttpUrlOrNull()
            ?: throw AlbumFailure.ArtworkDownload(IOException("Invalid artwork URL"))
        val enlarged = original.newBuilder()
            .encodedPath(original.encodedPath.replaceFirst(SMALL_ARTWORK_PATH, "400x400bb"))
            .build()

        var lastFailure: IOException? = null
        for (candidate in listOf(enlarged, original).distinct()) {
            try {
                return downloadCandidate(candidate)
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                lastFailure = error
            }
        }
        throw AlbumFailure.ArtworkDownload(checkNotNull(lastFailure))
    }

    private suspend fun downloadCandidate(url: HttpUrl): ByteArray = coroutineScope {
        val call = client.newCall(Request.Builder().url(url).build())
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            launch(io) {
                try {
                    ensureActive()
                    val bytes = call.execute().use { response ->
                        if (!response.isSuccessful) throw IOException("Artwork HTTP ${response.code}")
                        val body = response.body ?: throw IOException("Missing artwork body")
                        if (body.contentLength() > MAX_ARTWORK_BYTES) {
                            throw IOException("Artwork exceeds $MAX_ARTWORK_BYTES bytes")
                        }

                        val source = body.source()
                        val buffer = Buffer()
                        while (true) {
                            ensureActive()
                            val read = source.read(buffer, minOf(8192L, MAX_ARTWORK_BYTES - buffer.size + 1))
                            if (read == -1L) break
                            if (buffer.size > MAX_ARTWORK_BYTES) {
                                throw IOException("Artwork exceeds $MAX_ARTWORK_BYTES bytes")
                            }
                        }
                        buffer.readByteArray()
                    }
                    ensureActive()
                    if (!isDecodable(bytes)) throw IOException("Artwork is not a decodable image")
                    continuation.resume(bytes)
                } catch (error: Exception) {
                    continuation.resumeWithException(error)
                }
            }
        }
    }
}

private fun isDecodableArtwork(bytes: ByteArray): Boolean {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return false

    options.inJustDecodeBounds = false
    options.inSampleSize = Integer.highestOneBit(maxOf(options.outWidth, options.outHeight) / 64)
        .coerceAtLeast(1)
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return false
    bitmap.recycle()
    return true
}
