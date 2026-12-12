package com.beatvault.core.youtube

import com.beatvault.core.library.Track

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

/** Where a download is on its way to being a track with a BPM. */
enum class DownloadStage {
    Queued, Downloading, Analyzing, Ready,

    /** Nothing was downloaded. */
    Failed,

    /** The track is in the library, but could not be analyzed. */
    AnalysisFailed;

    val isActive get() = this == Queued || this == Downloading || this == Analyzing
}

data class Download(
    val jobId: Long,
    val url: String,
    /** Null if it isn't from YouTube: the CLI takes links from other sites. */
    val videoId: String?,
    val title: String?,
    val stage: DownloadStage,
    /** Why it [DownloadStage.Failed], as yt-dlp put it. */
    val error: String? = null,
    val track: Track? = null,
    val playlists: List<Target> = emptyList(),
) {
    /** A playlist the track goes to. */
    data class Target(val id: String, val name: String)
}

/** The reasons a download fails that the user can understand or act on. */
enum class DownloadProblem {
    /** YouTube wants a signed-in session: the cookies are missing or expired. */
    SignInRequired,
    Private,
    Unavailable,
    Other,
    ;

    companion object {
        fun of(error: String?): DownloadProblem = when {
            error == null -> Other
            error.contains("Private video", ignoreCase = true) -> Private
            error.contains("Sign in", ignoreCase = true) || error.contains("cookies", ignoreCase = true) -> SignInRequired
            error.contains("unavailable", ignoreCase = true) || error.contains("not available", ignoreCase = true) -> Unavailable
            else -> Other
        }
    }
}
