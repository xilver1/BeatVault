package com.beatvault.core.export

import com.beatvault.core.network.AppError

/** A playlist on the stick. [sourceId] is the server's, if it is known. */
data class UsbPlaylistInfo(val name: String, val trackCount: Int, val sourceId: String?)

/** What the user sees before anything is written. */
data class ExportPreview(
    val job: ExportJob,
    val newTracks: Int,
    val knownTracks: Int,
    val bytesToWrite: Long,
    /** Above zero if it doesn't fit. */
    val bytesMissing: Long,
    val notAnalyzed: Int,
    val notInLibrary: Int,
    /** Tracks whose analysis was changed on a player, most likely a cue. */
    val changedOnPlayer: Int,
)

/** Why an export can't go on. */
sealed interface ExportProblem {
    data class Server(val error: AppError) : ExportProblem
    data object UsbGone : ExportProblem
    data object UsbFull : ExportProblem

    /** A library that isn't BeatVault's, which exporting would erase. */
    data object ForeignLibrary : ExportProblem
    data object OtherAccount : ExportProblem
    data object NewerApp : ExportProblem
    data object NothingToExport : ExportProblem
    data object BuildFailed : ExportProblem
    data class FilesFailed(val count: Int) : ExportProblem
}

class ExportStopped(val problem: ExportProblem) : Exception(problem.toString())

sealed interface ExportStatus {
    data object Idle : ExportStatus

    /** [bytesTotal] is zero until it is known. */
    data class Copying(val bytesDone: Long = 0, val bytesTotal: Long = 0) : ExportStatus

    /** It goes on by itself once [problem] is over. */
    data class Waiting(val problem: ExportProblem) : ExportStatus

    /** The user has to resume it. Null if it was cut short with the app. */
    data class Stopped(val problem: ExportProblem?) : ExportStatus
    data object Done : ExportStatus
}
