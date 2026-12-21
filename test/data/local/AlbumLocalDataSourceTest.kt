package ru.ches.musicalbums.app.data.local

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.cash.turbine.test
import app.cash.turbine.turbineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import ru.ches.musicalbums.app.data.local.db.MusicAlbumsDatabase
import ru.ches.musicalbums.app.domain.album.AlbumDetails
import ru.ches.musicalbums.app.domain.album.AlbumSummary
import ru.ches.musicalbums.app.domain.album.Track
import java.sql.SQLException
import java.util.Properties
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumLocalDataSourceTest {
    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { setProperty("foreign_keys", "true") },
    )
    private val database = MusicAlbumsDatabase(driver)
    private val album = AlbumSummary(42, "Album", "Artist", "https://example.com/cover")
    private val artwork = byteArrayOf(1, 2)

    @After
    fun closeDriver() = driver.close()

    @Test
    fun upgradesV1ToTheFreshSchemaAndPreservesTheLibrary() = runTest {
        val schema = MusicAlbumsDatabase.Schema
        assertEquals(2L, schema.version)
        val v1 = checkNotNull(javaClass.getResource("/sqldelight/library-v1.sql")).readText()
        for (statement in v1.split(';').filter { it.isNotBlank() }) {
            driver.execute(null, statement, 0)
        }

        schema.migrate(driver, 1, schema.version)

        val indexes = indexDefinitions(driver)
        assertEquals(setOf("albums_saved_order", "tracks_album_order"), indexes.keys)
        JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).use { fresh ->
            schema.create(fresh)
            assertEquals(indexDefinitions(fresh), indexes)
        }
        val local = AlbumLocalDataSource(database, StandardTestDispatcher(testScheduler))
        val original = AlbumSummary(42, "Original album", "Artist", null)
        val tracks = listOf(
            Track(1, "First track", 1000, 1, 1),
            Track(2, "Second track", null, 1, 2),
        )
        assertEquals(listOf(original), local.observeLibrary().first())
        assertEquals(AlbumDetails(original, 2004, tracks), local.getAlbum(42))
        assertContentEquals(artwork, local.observeSavedArtwork(42).first())
    }

    @Test
    fun ordersAlbumsAndTracksAndReplacesTheExistingAlbum() = runTest {
        MusicAlbumsDatabase.Schema.create(driver)
        var savedAt = 100L
        val local = AlbumLocalDataSource(database, StandardTestDispatcher(testScheduler)) { savedAt }
        val tracks = listOf(
            Track(5, "Unknown disc", 500L, null, 1),
            Track(4, "Disc two", 400L, 2, 1),
            Track(3, "Unknown position", null, 1, null),
            Track(2, "Second", 200L, 1, 2),
            Track(1, "First", 100L, 1, 1),
        )
        val details = AlbumDetails(album, 2004, tracks)
        val other = AlbumDetails(album.copy(id = 43), null, emptyList())

        local.save(details, artwork)
        local.save(other, null)
        assertEquals(listOf(other.album, album), local.observeLibrary().first())
        assertEquals(details.copy(tracks = tracks.reversed()), local.getAlbum(album.id))
        assertContentEquals(artwork, local.observeSavedArtwork(album.id).first())
        assertNull(local.getAlbum(999))

        savedAt++
        val updated = details.copy(album = album.copy(title = "Updated"), tracks = listOf(tracks.first()))
        local.save(updated, null)
        assertEquals(listOf(updated.album, other.album), local.observeLibrary().first())
        assertEquals(updated, local.getAlbum(album.id))
        assertEquals(1L, rowCount("tracks"))
        assertEquals(0L, rowCount("album_artwork"))
    }

    @Test
    fun invalidatesObserversAfterCommitAndCascadesOnDelete() = runTest {
        MusicAlbumsDatabase.Schema.create(driver)
        val local = AlbumLocalDataSource(database, StandardTestDispatcher(testScheduler))
        val details = AlbumDetails(album, null, listOf(Track(1, "Track", null, null, null)))
        assertFailsWith<SQLException> {
            database.libraryQueries.insertTrack(album.id, 1, "Orphan", null, null, null)
        }

        turbineScope {
            val library = local.observeLibrary().testIn(backgroundScope)
            val ids = local.observeSavedIds().testIn(backgroundScope)
            val cover = local.observeSavedArtwork(album.id).testIn(backgroundScope)
            assertEquals(emptyList(), library.awaitItem())
            assertEquals(emptySet(), ids.awaitItem())
            assertNull(cover.awaitItem())

            local.save(details, artwork)
            assertEquals(listOf(album), library.awaitItem())
            assertEquals(setOf(album.id), ids.awaitItem())
            assertContentEquals(artwork, cover.awaitItem())
            assertEquals(details, local.getAlbum(album.id))

            local.delete(album.id)
            assertEquals(emptyList(), library.awaitItem())
            assertEquals(emptySet(), ids.awaitItem())
            assertNull(cover.awaitItem())
            assertEquals(0L, rowCount("tracks"))
            assertEquals(0L, rowCount("album_artwork"))
            local.delete(album.id)
            assertNull(local.getAlbum(album.id))
        }
    }

    @Test
    fun rollsBackFailedReplacementWithoutPublishingPartialState() = runTest {
        MusicAlbumsDatabase.Schema.create(driver)
        val local = AlbumLocalDataSource(database, StandardTestDispatcher(testScheduler))
        val details = AlbumDetails(album, null, listOf(Track(1, "Original", null, null, null)))
        local.save(details, artwork)

        local.observeLibrary().test {
            assertEquals(listOf(album), awaitItem())
            val duplicate = Track(2, "Duplicate", null, null, null)
            assertFailsWith<SQLException> {
                local.save(
                    details.copy(album = album.copy(title = "Failed"), tracks = listOf(duplicate, duplicate)),
                    byteArrayOf(3),
                )
            }
            runCurrent()
            expectNoEvents()
            assertEquals(details, local.getAlbum(album.id))
            assertContentEquals(artwork, local.observeSavedArtwork(album.id).first())
        }
    }

    private fun indexDefinitions(db: JdbcSqliteDriver): Map<String, String> =
        db.executeQuery(null, "SELECT name, sql FROM sqlite_master WHERE type = 'index' AND sql IS NOT NULL", { cursor ->
            QueryResult.Value(buildMap {
                while (cursor.next().value) {
                    put(checkNotNull(cursor.getString(0)), checkNotNull(cursor.getString(1)))
                }
            })
        }, 0).value

    private fun rowCount(table: String): Long =
        driver.executeQuery(null, "SELECT count(*) FROM $table", { cursor ->
            check(cursor.next().value)
            QueryResult.Value(checkNotNull(cursor.getLong(0)))
        }, 0).value
}
