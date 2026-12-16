package com.beatvault.core.export

import com.beatvault.core.network.AppError
import com.beatvault.engine.export.KeptTrack
import com.beatvault.engine.export.UsbMerger

/** [kept]: the tracks another program put there, which playlists name by [KeptTrack.member]. */
data class UsbContents(val playlists: List<UsbPlaylistInfo>, val freeBytes: Long, val kept: List<KeptTrack> = emptyList())

/** A playlist on the stick. [sourceId] is the server's, if it is known. [members]: hashes or [KeptTrack.member]s, in order. */
data class UsbPlaylistInfo(
    val name: String,
    val trackCount: Int,
    val sourceId: String?,
    val onServer: ServerCopy,
    val members: List<String> = emptyList(),
)

/** How the server's playlist compares with the one on the stick. */
sealed interface ServerCopy {
    data object Same : ServerCopy

    /** [newName]: what it would be called, if that has changed. */
    data class Changed(val added: Int, val removed: Int, val newName: String? = null) : ServerCopy
    data object Gone : ServerCopy

    /** Another program made it: it never came from the server. */
    data object None : ServerCopy
}

/**
 * What to do with a stick. [add] holds ids of the server; [update] and [remove],
 * names on the stick. The playlists not mentioned stay as they are.
 */
data class ExportChoice(
    val add: Set<String> = emptySet(),
    val update: Set<String> = emptySet(),
    val remove: Set<String> = emptySet(),
    /** Playlists on the stick edited by hand, by name there: their new members. */
    val edits: Map<String, List<String>> = emptyMap(),
    /** New playlists made by hand: name to members. */
    val created: Map<String, List<String>> = emptyMap(),
) {
    val size get() = add.size + update.size + remove.size + edits.size + created.size
}

/** What the user sees before anything is written. */
data class ExportPreview(
    val job: ExportJob,
    /** Of every playlist, also those that stay. */
    val changes: List<UsbMerger.PlaylistChange>,
    val newTracks: Int,
    val knownTracks: Int,
    val bytesToWrite: Long,
    /** Above zero if it doesn't fit. */
    val bytesMissing: Long,
    /** Hashes, like the other lists here. */
    val notAnalyzed: List<String>,
    val notInLibrary: Int,
    /** In a format the players aimed at can't read. */
    val unplayable: List<String>,
    /** Tracks whose analysis was changed on a player, most likely a cue. */
    val changedOnPlayer: List<String>,
    /** Tracks on the stick that no playlist will use. They stay unless the job says otherwise. */
    val orphanTracks: Int,
    val orphanBytes: Long,
    /** By hash, of some of the tracks in the lists above. */
    val titles: Map<String, String>,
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
    data class Copying(val bytesDone: Long = 0, val bytesTotal: Long = 0, val secondsLeft: Long? = null) : ExportStatus

    /** It goes on by itself once [problem] is over. */
    data class Waiting(val problem: ExportProblem) : ExportStatus

    /** The user has to resume it. Null if it was cut short with the app. */
    data class Stopped(val problem: ExportProblem?) : ExportStatus

    /** What the stick holds now. */
    data class Done(val playlists: Int, val tracks: Int) : ExportStatus
}
