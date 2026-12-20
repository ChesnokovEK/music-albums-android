package ru.ches.musicalbums.app.ui.components

internal sealed interface ArtworkSource {
    data class Remote(val url: String) : ArtworkSource
    data class Local(val bytes: ByteArray) : ArtworkSource
    data object Placeholder : ArtworkSource
}
