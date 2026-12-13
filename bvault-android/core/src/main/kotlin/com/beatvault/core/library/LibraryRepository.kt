package com.beatvault.core.library

import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Duration
import java.time.Instant

/**
 * The user's tracks, stale-while-revalidate (design §13.3): [tracks] emits the
 * cached copy at once and again whenever [refresh] changes it.
 */
interface LibraryRepository {
    fun tracks(filter: TrackFilter): Flow<List<Track>>

    /** Brings the cache up to date. On failure the cached tracks stay. */
    suspend fun refresh(): Outcome<Unit>
}

/**
 * Mirrors the whole library (hundreds to a few thousand rows) rather than only
 * the visible page. That is what lets search, sort by BPM and filtering work
 * instantly and offline; the server can't sort by BPM, which isn't in its database.
 */
class CachedLibraryRepository(
    private val api: SessionApi,
    private val dao: LibraryDao,
    private val pageSize: Int = 500,
    private val now: () -> Instant = Instant::now,
) : LibraryRepository {

    override fun tracks(filter: TrackFilter): Flow<List<Track>> =
        dao.observeTracks(likePattern(filter.query), filter.onlyUnanalyzed, filter.addedSince(), filter.sort)
            .map { rows -> rows.map(TrackEntity::toModel) }

    private fun TrackFilter.addedSince(): Long =
        if (onlyRecent) now().minus(Duration.ofDays(TrackFilter.RECENT_DAYS)).toEpochMilli() else Long.MIN_VALUE

    override suspend fun refresh(): Outcome<Unit> {
        val seen = HashSet<String>()
        var offset = 0
        while (true) {
            val page = when (val result = api.call { tracks(pageSize, offset) }) {
                // Nothing is dropped from the cache unless every page arrived.
                is Outcome.Failure -> return result
                is Outcome.Success -> result.value
            }
            dao.upsertTracks(page.map { it.toEntity() })
            page.mapTo(seen) { it.hash }
            if (page.size < pageSize) break
            offset += page.size
        }
        dao.retainTracks(seen)
        return Outcome.Success(Unit)
    }
}
