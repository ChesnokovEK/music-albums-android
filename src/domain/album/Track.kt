package ru.ches.musicalbums.app.domain.album

data class Track(
    val id: Long,
    val title: String,
    val durationMillis: Long?,
    val discNumber: Int?,
    val trackNumber: Int?,
)
