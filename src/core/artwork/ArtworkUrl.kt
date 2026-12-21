package ru.ches.musicalbums.app.core.artwork

import okhttp3.HttpUrl

private val SMALL_ARTWORK_PATH = Regex("""(?<=/)100x100bb(?=\.|/|$)""")

internal fun HttpUrl.enlargedArtwork(): HttpUrl =
    newBuilder()
        .encodedPath(encodedPath.replaceFirst(SMALL_ARTWORK_PATH, "400x400bb"))
        .build()
