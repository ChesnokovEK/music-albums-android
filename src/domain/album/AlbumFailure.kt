package ru.ches.musicalbums.app.domain.album

sealed class AlbumFailure(cause: Throwable? = null) : Exception(cause) {
    class Network(cause: Throwable) : AlbumFailure(cause)
    class Http(val code: Int, cause: Throwable) : AlbumFailure(cause)
    class InvalidResponse(cause: Throwable) : AlbumFailure(cause)
    class AlbumUnavailable(val id: Long) : AlbumFailure()
}
