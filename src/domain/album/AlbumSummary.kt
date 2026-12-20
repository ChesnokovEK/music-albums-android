package ru.ches.musicalbums.app.domain.album

data class AlbumSummary(
    val id: Long,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
)
