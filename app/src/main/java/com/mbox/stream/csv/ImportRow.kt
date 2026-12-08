package com.mbox.stream.csv

data class ImportRow(
    val position: Int = 0,
    val title: String = "",
    val artists: List<String> = emptyList(),
    val album: String = "",
    val durationMs: Long? = null,
    val isrc: String = "",
    val sourceUrl: String = "",
    val videoId: String = "",
    val matchScore: Float? = null,
    val matchStatus: String = "",
    val keep: Boolean = true,
    val versionTag: String = "",
    val spotifyTrackId: String = ""
) {
    val artistsString: String
        get() = artists.joinToString("; ")
}
