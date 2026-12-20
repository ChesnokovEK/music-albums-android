package ru.ches.musicalbums.app.data.remote

import ru.ches.musicalbums.app.domain.album.AlbumDetails
import ru.ches.musicalbums.app.domain.album.AlbumFailure
import ru.ches.musicalbums.app.domain.album.AlbumSummary
import ru.ches.musicalbums.app.domain.album.Track
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale

internal fun ItunesResponseDto.toAlbumSummaries(): List<AlbumSummary> =
    results.asSequence()
        .filter { it.isAlbum() }
        .mapNotNull { it.toAlbumSummary() }
        .distinctBy { it.id }
        .toList()

internal fun ItunesResponseDto.toAlbumDetails(requestedId: Long): AlbumDetails {
    val [album, releaseDate] = results.firstNotNullOfOrNull { item ->
        if (item.collectionId == requestedId && item.isAlbum()) {
            item.toAlbumSummary()?.let { it to item.releaseDate }
        } else {
            null
        }
    } ?: throw AlbumFailure.AlbumUnavailable(requestedId)

    val tracks = results.asSequence()
        .filter { (val wrapperType, val kind, val collectionId) ->
            collectionId == requestedId && wrapperType == "track" && kind == "song"
        }
        .mapNotNull { it.toTrack() }
        .distinctBy { it.id }
        .sortedWith(
            compareBy<Track, Int?>(nullsLast()) { it.discNumber }
                .thenBy(nullsLast()) { it.trackNumber }
                .thenBy { it.id },
        )
        .toList()

    return AlbumDetails(album, releaseDate?.releaseYearOrNull(), tracks)
}

private fun ItunesItemDto.isAlbum(): Boolean =
    wrapperType == "collection" && (collectionType == null || collectionType == "Album")

private fun ItunesItemDto.toAlbumSummary(): AlbumSummary? {
    val id = collectionId?.takeIf { it > 0 } ?: return null
    val title = collectionName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return AlbumSummary(id, title, artistName.orEmpty().trim(), artworkUrl100?.takeIf { it.isNotBlank() })
}

private fun ItunesItemDto.toTrack(): Track? {
    val id = trackId?.takeIf { it > 0 } ?: return null
    val title = trackName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return Track(
        id = id,
        title = title,
        durationMillis = trackTimeMillis?.takeIf { it >= 0 },
        discNumber = discNumber?.takeIf { it > 0 },
        trackNumber = trackNumber?.takeIf { it > 0 },
    )
}

private val releaseDateFormats = mapOf(
    Regex("""\d{4}-\d{2}-\d{2}""") to "yyyy-MM-dd",
    Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(Z|[+-]\d{2}:\d{2})""") to "yyyy-MM-dd'T'HH:mm:ssXXX",
)

private fun String.releaseYearOrNull(): Int? {
    val pattern = releaseDateFormats.entries.firstOrNull { [shape, _] -> shape.matches(this) }?.value
        ?: return null
    val parser = SimpleDateFormat(pattern, Locale.ROOT).apply { isLenient = false }
    val position = ParsePosition(0)
    if (parser.parse(this, position) == null || position.index != length) return null
    return take(4).toInt()
}
