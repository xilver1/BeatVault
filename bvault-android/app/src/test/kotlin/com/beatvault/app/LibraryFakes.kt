package com.beatvault.app

import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.LibraryRepository
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.library.Track
import com.beatvault.core.library.TrackFilter
import com.beatvault.core.network.Outcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.Instant

fun track(
    hash: String,
    title: String? = "Track $hash",
    bpm: Double? = 128.0,
    durationSecs: Double? = 360.0,
    status: AnalysisStatus = AnalysisStatus.Analyzed,
) = Track(hash, title, Instant.EPOCH, durationSecs, bpm, 320, 14_900_000, "mp3", status)

class FakeLibraryRepository(vararg tracks: Track) : LibraryRepository {
    val cached = MutableStateFlow(tracks.toList())
    var refreshResult: Outcome<Unit> = Outcome.Success(Unit)
    var refreshes = 0

    /** When set, refreshes wait for it. */
    var gate: CompletableDeferred<Unit>? = null

    override fun tracks(filter: TrackFilter): Flow<List<Track>> = cached.map { tracks ->
        tracks.filter {
            it.title.orEmpty().contains(filter.query, ignoreCase = true) &&
                (!filter.onlyUnanalyzed || it.status != AnalysisStatus.Analyzed) &&
                (!filter.onlyRecent || it.addedAt > Instant.EPOCH)
        }
    }

    override suspend fun refresh(): Outcome<Unit> {
        refreshes++
        gate?.await()
        return refreshResult
    }
}

class FakePlaylistRepository(
    initial: Map<Playlist, List<Track>> = emptyMap(),
) : PlaylistRepository {
    private val content = MutableStateFlow(initial.entries.associate { it.key.id to (it.key to it.value) })

    /** Makes every call fail while set. */
    var failure: Outcome.Failure? = null
    val added = mutableListOf<Pair<String, Set<String>>>()
    var listRefreshes = 0

    override fun playlists() = content.map { all -> all.values.map { it.first } }
    override fun playlist(id: String) = content.map { it[id]?.first }
    override fun tracks(id: String) = content.map { it[id]?.second.orEmpty() }

    override suspend fun refresh(): Outcome<Unit> {
        listRefreshes++
        return failure ?: Outcome.Success(Unit)
    }

    override suspend fun refreshTracks(id: String) = failure ?: Outcome.Success(Unit)

    override suspend fun createOrExtend(name: String, hashes: Collection<String>) = orFail {
        added += name to hashes.toSet()
        content.update { it + (name to (Playlist(name, name, hashes.size) to emptyList())) }
        name
    }

    override suspend fun rename(id: String, name: String) = orFail {
        content.update { all -> all + (id to all.getValue(id).let { it.first.copy(name = name) to it.second }) }
    }

    override suspend fun delete(id: String) = orFail { content.update { it - id } }

    override suspend fun removeTracks(id: String, hashes: Collection<String>) = orFail {
        content.update { all ->
            val (playlist, tracks) = all.getValue(id)
            val left = tracks.filterNot { it.hash in hashes }
            all + (id to (playlist.copy(trackCount = left.size) to left))
        }
    }

    private fun <T> orFail(action: () -> T): Outcome<T> = failure ?: Outcome.Success(action())
}
