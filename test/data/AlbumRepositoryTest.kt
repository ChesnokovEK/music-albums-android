package ru.ches.musicalbums.app.data

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import retrofit2.Retrofit
import ru.ches.musicalbums.app.core.di.appModule
import ru.ches.musicalbums.app.data.local.db.MusicAlbumsDatabase
import ru.ches.musicalbums.app.data.remote.ArtworkDownloader
import ru.ches.musicalbums.app.data.remote.ItunesApi
import ru.ches.musicalbums.app.domain.album.AlbumDetails
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.AlbumRepository
import ru.ches.musicalbums.app.domain.album.AlbumSummary
import ru.ches.musicalbums.app.domain.album.Track
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds

class AlbumRepositoryTest {
    @get:Rule
    val server = MockWebServer()

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    private val cancellation = CompletableDeferred<Unit>()
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNgYGAAAAAEAAH2FzhVAAAAAElFTkSuQmCC",
    )
    private val client = OkHttpClient.Builder()
        .callTimeout(5, TimeUnit.SECONDS)
        .eventListener(object : EventListener() {
            override fun canceled(call: Call) {
                cancellation.complete(Unit)
            }
        })
        .build()
    private val app = koinApplication {
        modules(appModule, module {
            single<SqlDriver> { driver }
            single {
                get<Retrofit>().newBuilder()
                    .baseUrl(server.url("/"))
                    .build()
                    .create(ItunesApi::class.java)
            }
            single { ArtworkDownloader(client, Dispatchers.IO) { it.contentEquals(png) } }
        })
    }
    private val repository by lazy {
        MusicAlbumsDatabase.Schema.create(driver)
        app.koin.get<AlbumRepository>()
    }
    private val album = AlbumDetails(
        AlbumSummary(5_000_000_001, "Discovery", "Daft Punk", null),
        2001,
        listOf(Track(10, "Disc 1", null, 1, 1)),
    )

    @After
    fun closeResources() {
        app.close()
        driver.close()
    }

    @Test
    fun savesWithoutArtworkAndReadsSavedAlbumWithoutNetwork() = runBlocking {
        repository.save(album)

        assertEquals(album, repository.getAlbum(album.album.id))
        assertEquals(listOf(album.album), repository.observeLibrary().first())
        assertEquals(setOf(album.album.id), repository.observeSavedIds().first())
        assertNull(repository.observeSavedArtwork(album.album.id).first())

        repository.delete(album.album.id)
        assertEquals(emptySet(), repository.observeSavedIds().first())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun forwardsSearchAndLooksUpAnUnsavedAlbum() = runBlocking {
        enqueueFixture("search")
        enqueueFixture("lookup")

        assertEquals(album.album.id, repository.search("дафт & punk").first().id)
        assertEquals(album.album.id, repository.getAlbum(album.album.id).album.id)

        val search = checkNotNull(server.takeRequest(5, TimeUnit.SECONDS)?.requestUrl)
        assertEquals("/search", search.encodedPath)
        assertEquals("дафт & punk", search.queryParameter("term"))
        val lookup = checkNotNull(server.takeRequest(5, TimeUnit.SECONDS)?.requestUrl)
        assertEquals("/lookup", lookup.encodedPath)
        assertEquals(album.album.id.toString(), lookup.queryParameter("id"))
    }

    @Test
    fun fallsBackToOriginalArtworkAndReadsExactBytesFromStorage() = runBlocking {
        val details = withArtwork("/cover/100x100bb.jpg?token=abc")
        server.enqueue(MockResponse().setBody("not an image"))
        server.enqueue(MockResponse().setBody(Buffer().write(png)))

        repository.save(details)

        assertEquals("/cover/400x400bb.jpg?token=abc", requestPath())
        assertEquals("/cover/100x100bb.jpg?token=abc", requestPath())
        assertContentEquals(png, repository.observeSavedArtwork(details.album.id).first())
        assertEquals(details, repository.getAlbum(details.album.id))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun failedArtworkDownloadLeavesNewAlbumUnsaved() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(404))
        val details = withArtwork("/cover/100x100bb.jpg")

        assertFailsWith<AlbumFailure.ArtworkDownload> { repository.save(details) }

        assertEquals(emptyList(), repository.observeLibrary().first())
        assertNull(repository.observeSavedArtwork(details.album.id).first())
    }

    @Test
    fun rejectsOversizedArtworkWithOrWithoutContentLengthAndPreservesExistingAlbum() = runBlocking {
        val oversized = ByteArray(128 * 1024 + 1)
        repository.save(album)
        server.enqueue(MockResponse().setBody(Buffer().write(oversized)))
        server.enqueue(MockResponse().setChunkedBody(Buffer().write(oversized), 8192))
        val changed = withArtwork("/cover.jpg").let { it.copy(album = it.album.copy(title = "Changed")) }

        repeat(2) {
            assertFailsWith<AlbumFailure.ArtworkDownload> { repository.save(changed) }
            assertEquals(album, repository.getAlbum(album.album.id))
        }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun cancellationCancelsTheArtworkCallWithoutFallbackOrWrite() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val details = withArtwork("/cover/100x100bb.jpg")

        var failure: Throwable? = null
        val save = launch(start = CoroutineStart.UNDISPATCHED) {
            failure = runCatching { repository.save(details) }.exceptionOrNull()
        }
        assertEquals("/cover/400x400bb.jpg", requestPath())
        save.cancelAndJoin()

        assertIs<CancellationException>(failure)
        withTimeout(5_000.milliseconds) { cancellation.await() }
        assertEquals(1, server.requestCount)
        assertEquals(emptySet(), repository.observeSavedIds().first())
    }

    @Test
    fun exposesStorageErrorsWithoutFallingBackToLookup() = runBlocking {
        val source = repository
        driver.execute(null, "DROP TABLE albums", 0)

        assertFailsWith<AlbumFailure.Storage> { source.getAlbum(album.album.id) }
        assertFailsWith<AlbumFailure.Storage> { source.observeLibrary().first() }
        assertFailsWith<AlbumFailure.Storage> { source.save(album) }
        assertEquals(0, server.requestCount)
    }

    private fun withArtwork(path: String): AlbumDetails =
        album.copy(album = album.album.copy(artworkUrl = server.url(path).toString()))

    private fun enqueueFixture(name: String) {
        val body = checkNotNull(javaClass.getResource("/itunes/$name.json")).readText()
        server.enqueue(MockResponse().setBody(body))
    }

    private fun requestPath(): String? = checkNotNull(server.takeRequest(5, TimeUnit.SECONDS)).path
}
