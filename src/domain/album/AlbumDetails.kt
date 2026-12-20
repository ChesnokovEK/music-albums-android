package ru.ches.musicalbums.app.domain.album

data class AlbumDetails(
    val album: AlbumSummary,
    val year: Int?,
    val tracks: List<Track>,
)
