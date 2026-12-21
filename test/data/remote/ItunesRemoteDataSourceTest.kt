package ru.ches.musicalbums.app.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.dsl.koinApplication
import retrofit2.Retrofit
import ru.ches.musicalbums.app.core.di.appModule
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.AlbumSummary
import ru.ches.musicalbums.app.domain.album.Track
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ItunesRemoteDataSourceTest {
    @get:Rule
    val server = MockWebServer()

    private val app = koinApplication { modules(appModule) }

    @After
    fun closeKoin() {
        app.close()
    }

    @Test
    fun searchEncodesQueryAndMapsValidUniqueAlbums() {
        server.enqueue(fixture("search"))

        val albums = runBlocking { source().search("дафт & punk") }

        val url = checkNotNull(recordedRequest().requestUrl)
        assertEquals("/search", url.encodedPath)
        assertEquals("дафт & punk", url.queryParameter("term"))
        assertEquals("album", url.queryParameter("entity"))
        assertEquals("25", url.queryParameter("limit"))
        assertEquals("RU", url.queryParameter("country"))
        assertEquals(
            listOf(
                AlbumSummary(5_000_000_001, "Discovery", "Daft Punk", "https://example.com/100x100bb.jpg"),
                AlbumSummary(5_000_000_002, "Another Album", "", null),
            ),
            albums,
        )
    }

    @Test
    fun lookupUsesSameStorefrontAndSortsOnlySongsOfRequestedAlbum() {
        server.enqueue(fixture("lookup"))

        (val album, val year, val tracks) = runBlocking { source().getAlbum(5_000_000_001) }

        val url = checkNotNull(recordedRequest().requestUrl)
        assertEquals("/lookup", url.encodedPath)
        assertEquals("5000000001", url.queryParameter("id"))
        assertEquals("song", url.queryParameter("entity"))
        assertEquals("RU", url.queryParameter("country"))
        assertEquals(AlbumSummary(5_000_000_001, "Discovery", "Daft Punk", null), album)
        assertEquals(2001, year)
        assertEquals(
            listOf(
                Track(10, "Disc 1", null, 1, 1),
                Track(20, "Unknown position", null, 1, null),
                Track(30, "Disc 2", 120_000, 2, 1),
            ),
            tracks,
        )
    }

    @Test
    fun emptySearchSucceedsButMissingAlbumIsUnavailable() {
        server.enqueue(fixture("empty"))
        server.enqueue(fixture("lookup"))
        val source = source()

        assertTrue(runBlocking { source.search("unknown") }.isEmpty())
        val failure = assertThrows(AlbumFailure.AlbumUnavailable::class.java) {
            runBlocking { source.getAlbum(500) }
        }
        assertEquals(500L, failure.id)
    }

    @Test
    fun albumWithoutSongsOrValidReleaseDateStillSucceeds() {
        server.enqueue(MockResponse().setBody(
            """{"results":[{"wrapperType":"collection","collectionId":1,"collectionName":"Album","releaseDate":"2023-02-29"}]}""",
        ))

        (val year, val tracks) = runBlocking { source().getAlbum(1) }

        assertEquals(null, year)
        assertTrue(tracks.isEmpty())
    }

    @Test
    fun preservesHttpStatus() {
        val source = source()
        listOf(429, 500).forEach { code ->
            server.enqueue(MockResponse().setResponseCode(code).setBody("Unavailable"))

            val failure = assertThrows(AlbumFailure.Http::class.java) {
                runBlocking { source.search("album") }
            }
            assertEquals(code, failure.code)
        }
    }

    @Test
    fun malformedJsonInvalidResultsAndNoContentAreInvalidResponses() {
        val source = source()
        listOf(
            fixture("malformed"),
            MockResponse().setBody("{}"),
            MockResponse().setBody("""{"results":[null]}"""),
            MockResponse().setResponseCode(204),
        ).forEach { response ->
            server.enqueue(response)
            assertThrows(AlbumFailure.InvalidResponse::class.java) {
                runBlocking { source.search("album") }
            }
        }
    }

    @Test
    fun incompleteJsonInCompleteHttpResponseIsInvalidResponse() {
        server.enqueue(MockResponse().setBody("""{"results":["""))

        assertThrows(AlbumFailure.InvalidResponse::class.java) {
            runBlocking { source().search("album") }
        }
    }

    @Test
    fun interruptedResponseIsNetworkFailure() {
        server.enqueue(MockResponse()
            .setBody("""{"results":[],"padding":"${"a".repeat(32_768)}"}""")
            .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))

        assertThrows(AlbumFailure.Network::class.java) {
            runBlocking { source().search("album") }
        }
    }

    @Test
    fun cancellationReachesOkHttpAndRemainsCancellation() {
        val canceled = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .eventListener(object : EventListener() {
                override fun canceled(call: Call) {
                    canceled.countDown()
                }
            })
            .build()
        val source = source(client)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val failure = runBlocking {
            var observedFailure: Throwable? = null
            val search = launch(start = CoroutineStart.UNDISPATCHED) {
                observedFailure = runCatching { source.search("pending") }.exceptionOrNull()
            }
            recordedRequest()
            search.cancelAndJoin()
            observedFailure
        }
        assertTrue("Expected CancellationException from search, got $failure", failure is CancellationException)
        assertTrue("Expected OkHttp to cancel the call", canceled.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun koinCreatesCatalogWithConfiguredTimeouts() {
        val client = app.koin.get<OkHttpClient>()
        assertEquals(10_000, client.connectTimeoutMillis)
        assertEquals(15_000, client.readTimeoutMillis)
        assertEquals(20_000, client.callTimeoutMillis)
        assertEquals("https://itunes.apple.com/", app.koin.get<Retrofit>().baseUrl().toString())
        app.koin.get<ItunesRemoteDataSource>()
    }

    private fun source(client: OkHttpClient? = null): ItunesRemoteDataSource {
        val retrofit = app.koin.get<Retrofit>().newBuilder().baseUrl(server.url("/"))
        client?.let { retrofit.client(it) }
        return ItunesRemoteDataSource(retrofit.build().create(ItunesApi::class.java))
    }

    private fun fixture(name: String): MockResponse {
        val body = checkNotNull(javaClass.getResource("/itunes/$name.json")).readText()
        return MockResponse().setHeader("Content-Type", "text/javascript; charset=utf-8").setBody(body)
    }

    private fun recordedRequest(): RecordedRequest =
        checkNotNull(server.takeRequest(5, TimeUnit.SECONDS))
}
