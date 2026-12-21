package ru.ches.musicalbums.app.domain.album

sealed class AlbumFailure(cause: Throwable? = null) : Exception(cause) {
    class Network(cause: Throwable) : AlbumFailure(cause)
    class Http(val code: Int, cause: Throwable) : AlbumFailure(cause)
    class InvalidResponse(cause: Throwable) : AlbumFailure(cause)
    class AlbumUnavailable(val id: Long) : AlbumFailure()
    class Storage(cause: Throwable) : AlbumFailure(cause)
    class ArtworkDownload(cause: Throwable) : AlbumFailure(cause)
}
