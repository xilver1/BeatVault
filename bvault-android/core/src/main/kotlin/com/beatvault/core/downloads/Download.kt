package com.beatvault.core.downloads

import com.beatvault.core.library.Track
import java.time.Instant

/** Where a download is on its way to being a track with a BPM. */
enum class DownloadStage {
    Queued, Downloading, Analyzing, Ready,

    /** Nothing was downloaded. */
    Failed,

    /** The track is in the library, but could not be analyzed. */
    AnalysisFailed,

    /** A Soulseek file nobody has sent yet; it is asked for again now and then. */
    Waiting;

    val isActive get() = this == Queued || this == Downloading || this == Analyzing
}

enum class DownloadSource { YouTube, Soulseek, SoundCloud }

data class Download(
    val jobId: Long,
    val source: DownloadSource,
    /** Null if it isn't from YouTube: the CLI takes links from other sites. */
    val videoId: String?,
    val title: String?,
    val stage: DownloadStage,
    /** When it ended or, until then, when it was asked for. */
    val date: Instant,
    /** Why it [DownloadStage.Failed], as the server put it. */
    val error: String? = null,
    val track: Track? = null,
    val playlists: List<Target> = emptyList(),
    /** While [DownloadStage.Waiting]: when it is asked for again. */
    val waitingUntil: Instant? = null,
    /** Times it has been tried. */
    val attempts: Int = 0,
    /** The Spotify import it was chosen in, where another source can be chosen. */
    val chosenIn: ImportRef? = null,
    /** The page it was downloaded from, for the sources that have one. */
    val url: String? = null,
) {
    /** A playlist the track goes to. */
    data class Target(val id: String, val name: String)

    data class ImportRef(val id: String, val position: Int)
}

/** The reasons a download fails that the user can understand or act on. */
enum class DownloadProblem {
    /** YouTube wants a signed-in session: the cookies are missing or expired. */
    SignInRequired,

    /** SoundCloud no longer accepts the user's session. */
    SoundCloudSignIn,

    /** Encrypted (DRM): no one can download it. */
    Protected,

    /** For Go+ subscribers only: without it, a 30-second preview. */
    PreviewOnly,
    Private,
    Unavailable,

    /** The server has no session with Soulseek. */
    SoulseekOffline,

    /** Nobody on Soulseek sent it. */
    NoSource,

    /** What was sent wasn't what it claimed: worse quality, another length or broken. */
    NotWhatItClaimed,

    /** A Spotify track none of whose candidates on YouTube is the same recording. */
    NotOnYouTube,

    /** The user stopped it. */
    Cancelled,
    Other,
    ;

    companion object {
        fun of(error: String?): DownloadProblem = when {
            error == null -> Other
            error == "cancelled" -> Cancelled
            error.startsWith("soulseek_offline") -> SoulseekOffline
            error.startsWith("no_source") -> NoSource
            error.startsWith("bad_") -> NotWhatItClaimed
            error.startsWith("Not on YouTube") -> NotOnYouTube
            error.startsWith("SoundCloud: sign in") -> SoundCloudSignIn
            error.contains("DRM protected") -> Protected
            error.contains("30-second preview") -> PreviewOnly
            error.contains("Private video", ignoreCase = true) -> Private
            error.contains("Sign in", ignoreCase = true) || error.contains("cookies", ignoreCase = true) -> SignInRequired
            error.contains("unavailable", ignoreCase = true) || error.contains("not available", ignoreCase = true) -> Unavailable
            else -> Other
        }
    }
}
