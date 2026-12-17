package com.beatvault.app

import com.beatvault.core.imports.Choice
import com.beatvault.core.imports.ImportSummary
import com.beatvault.core.imports.ImportTrack
import com.beatvault.core.imports.Lane
import com.beatvault.core.imports.PlanResult
import com.beatvault.core.imports.Progress
import com.beatvault.core.imports.SoulseekLane
import com.beatvault.core.imports.SoulseekOption
import com.beatvault.core.imports.Source
import com.beatvault.core.imports.SpotifyImport
import com.beatvault.core.imports.SpotifyImports
import com.beatvault.core.imports.TrackOptions
import com.beatvault.core.imports.YouTubeLane
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome

class FakeSpotifyImports : SpotifyImports {
    var import = SpotifyImport("i1", "Perreo", null, Progress(0, 0, 0), Progress(0, 0, 0), emptyList())
    val started = mutableListOf<String>()
    val plans = mutableListOf<Triple<String, String?, List<Choice>>>()
    var failure: Outcome.Failure? = null

    override suspend fun start(url: String): Outcome<String> = failure ?: Outcome.Success(import.id).also { started += url }

    override suspend fun get(id: String): Outcome<SpotifyImport> = failure ?: Outcome.Success(import)

    var recent = emptyList<ImportSummary>()

    override suspend fun recent(): Outcome<List<ImportSummary>> = failure ?: Outcome.Success(recent)

    override suspend fun options(id: String, position: Int): Outcome<TrackOptions> = Outcome.Success(TrackOptions(emptyList(), emptyList()))

    override suspend fun plan(id: String, playlistName: String?, choices: Collection<Choice>): Outcome<PlanResult> {
        failure?.let { return it }
        plans += Triple(id, playlistName, choices.toList())
        return Outcome.Success(PlanResult(choices.size, 0, "p1"))
    }

    companion object {
        val offline = Outcome.Failure(AppError.Network)
    }
}

/** A track at [position]: what YouTube and Soulseek found, and what the rule suggests. */
fun importTrack(
    position: Int,
    youTube: Lane = Lane.Found,
    soulseek: Lane = Lane.Found,
    availableNow: Boolean = true,
    owned: Boolean = false,
) = ImportTrack(
    position = position,
    spotifyId = "s$position",
    title = "Tema $position",
    artists = listOf("Dúo"),
    durationMs = 200_000,
    previewUrl = null,
    owned = owned,
    youTube = if (youTube == Lane.Found) YouTubeLane(youTube, "video$position".padEnd(11, 'x'), "opus", 160, 0.99) else YouTubeLane(youTube),
    soulseek = SoulseekLane(
        soulseek,
        SoulseekOption(position, "Tema $position.flac", "flac", null, 200, 1, 1, availableNow, true, true)
            .takeIf { soulseek == Lane.Found || soulseek == Lane.Weak },
    ),
    suggested = when {
        soulseek == Lane.Found -> Source.Soulseek
        youTube == Lane.Found -> Source.YouTube
        else -> null
    },
    chosen = null,
    download = null,
)
