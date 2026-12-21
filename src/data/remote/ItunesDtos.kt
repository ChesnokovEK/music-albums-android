package ru.ches.musicalbums.app.data.remote

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
internal data class ItunesResponseDto(val results: List<ItunesItemDto?>)

@JsonClass(generateAdapter = true)
internal data class ItunesItemDto(
    val wrapperType: String? = null,
    val collectionType: String? = null,
    val kind: String? = null,
    val collectionId: Long? = null,
    val trackId: Long? = null,
    val collectionName: String? = null,
    val artistName: String? = null,
    val releaseDate: String? = null,
    val artworkUrl100: String? = null,
    val trackName: String? = null,
    val trackTimeMillis: Long? = null,
    val discNumber: Int? = null,
    val trackNumber: Int? = null,
)
