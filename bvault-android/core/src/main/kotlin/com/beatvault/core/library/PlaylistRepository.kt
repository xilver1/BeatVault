package com.beatvault.core.library

import com.beatvault.core.network.CreatePlaylistDto
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.RemoveTracksDto
import com.beatvault.core.network.RenamePlaylistDto
import com.beatvault.core.network.SessionApi
import com.beatvault.core.network.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Playlists, stale-while-revalidate like [LibraryRepository]. Changes go to the
 * server first and reach the cache only once it accepted them.
 */
interface PlaylistRepository {
    fun playlists(): Flow<List<Playlist>>

    /** Null when there is no such playlist (any more). */
    fun playlist(id: String): Flow<Playlist?>

    fun tracks(id: String): Flow<List<Track>>

    suspend fun refresh(): Outcome<Unit>

    suspend fun refreshTracks(id: String): Outcome<Unit>

    /**
     * Adds tracks to the playlist called [name], creating it if needed; ones
     * already in it are ignored. This is how the API works: by name, not id.
     * Returns the playlist's id.
     */
    suspend fun createOrExtend(name: String, hashes: Collection<String> = emptyList()): Outcome<String>

    suspend fun rename(id: String, name: String): Outcome<Unit>

    suspend fun delete(id: String): Outcome<Unit>

    suspend fun removeTracks(id: String, hashes: Collection<String>): Outcome<Unit>
}

class CachedPlaylistRepository(
    private val api: SessionApi,
    private val dao: LibraryDao,
) : PlaylistRepository {

    override fun playlists(): Flow<List<Playlist>> =
        dao.observePlaylists().map { rows -> rows.map(PlaylistEntity::toModel) }

    override fun playlist(id: String): Flow<Playlist?> = dao.observePlaylist(id).map { it?.toModel() }

    override fun tracks(id: String): Flow<List<Track>> =
        dao.observePlaylistTracks(id).map { rows -> rows.map(TrackEntity::toModel) }

    override suspend fun refresh(): Outcome<Unit> =
        api.call { playlists() }.map { found -> dao.replacePlaylists(found.map { it.toEntity() }) }

    override suspend fun refreshTracks(id: String): Outcome<Unit> =
        api.call { playlistTracks(id) }.map { found -> dao.replacePlaylistTracks(id, found.map { it.toEntity() }) }

    override suspend fun createOrExtend(name: String, hashes: Collection<String>): Outcome<String> =
        api.call { createOrExtendPlaylist(CreatePlaylistDto(name.trim(), hashes.toList())) }.map {
            // The change is saved by now. If re-reading fails the screen is just
            // behind until the next refresh, which is not worth reporting.
            refresh()
            it.id
        }

    override suspend fun rename(id: String, name: String): Outcome<Unit> =
        api.call { renamePlaylist(id, RenamePlaylistDto(name.trim())) }
            .map { dao.upsertPlaylists(listOf(it.toEntity())) }

    override suspend fun delete(id: String): Outcome<Unit> =
        api.call { deletePlaylist(id) }.map { dao.deletePlaylist(id) }

    override suspend fun removeTracks(id: String, hashes: Collection<String>): Outcome<Unit> =
        api.call { removePlaylistTracks(id, RemoveTracksDto(hashes.toList())) }
            .map { dao.removePlaylistTracks(id, hashes.toSet()) }
}
