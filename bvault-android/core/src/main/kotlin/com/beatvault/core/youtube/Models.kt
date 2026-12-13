package com.beatvault.core.youtube

/** A video that can be downloaded. Only [id] is known for a pasted link at first. */
data class Video(
    val id: String,
    val title: String? = null,
    val channel: String? = null,
    /** Null for live streams. */
    val durationSecs: Double? = null,
)

/** What a playlist link leads to. */
data class VideoList(val title: String, val videos: List<Video>)

/** One of the user's own playlists on YouTube. */
data class YouTubePlaylist(val title: String, val url: String, val videoCount: Int?)

/** What became of a set of videos asked for together. */
data class DownloadSummary(
    /** Being downloaded. */
    val started: Int,
    /** Already in the library, and now in the chosen playlists too. */
    val reused: Int = 0,
    /** Already in the library, but the server can't tell which tracks they are. */
    val notFiled: Int = 0,
)
