package com.beatvault.core.library

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Local copy of the library and playlists. The server is the source of truth. */
@Database(
    entities = [TrackEntity::class, PlaylistEntity::class, PlaylistTrackEntity::class],
    version = 3, // 3: the sound quality as one JSON column
    exportSchema = false, // rebuilt from the server on schema changes, never migrated
)
abstract class LibraryCache : RoomDatabase() {
    abstract fun dao(): LibraryDao
}

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val hash: String,
    val title: String?,
    /** [title] as compared by search and sort, see the `searchKey` function. */
    val searchKey: String,
    val addedAt: Long,
    val durationSecs: Double?,
    val bpm: Double?,
    val bitrate: Int?,
    val sizeBytes: Long?,
    val format: String?,
    val status: AnalysisStatus,
    /** The server's quality object as JSON, read back by [toModel]. */
    val quality: String? = null,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val trackCount: Int,
    val createdAt: Long,
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "hash"],
    indices = [Index("hash")],
    foreignKeys = [
        ForeignKey(PlaylistEntity::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TrackEntity::class, ["hash"], ["hash"], onDelete = ForeignKey.CASCADE),
    ],
)
data class PlaylistTrackEntity(val playlistId: String, val hash: String, val position: Int)

@Dao
abstract class LibraryDao {

    // ---- tracks

    /** [pattern] is a LIKE pattern over the search key, with `\` as the escape character. */
    @Query(
        """
        SELECT * FROM tracks
        WHERE searchKey LIKE :pattern ESCAPE '\'
          AND (NOT :onlyUnanalyzed OR status != 'Analyzed')
          AND addedAt >= :addedSince
        ORDER BY
          CASE WHEN :sort = 'Title' THEN searchKey = '' END,
          CASE WHEN :sort = 'Title' THEN searchKey END,
          CASE WHEN :sort = 'Bpm' THEN bpm IS NULL END,
          CASE WHEN :sort = 'Bpm' THEN bpm END,
          addedAt DESC, hash
        """,
    )
    abstract fun observeTracks(pattern: String, onlyUnanalyzed: Boolean, addedSince: Long, sort: TrackSort): Flow<List<TrackEntity>>

    @Upsert
    abstract suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Query("UPDATE tracks SET bpm = :bpm WHERE hash = :hash")
    abstract suspend fun setTempo(hash: String, bpm: Double)

    @Query("SELECT hash FROM tracks")
    protected abstract suspend fun trackHashes(): List<String>

    @Query("DELETE FROM tracks WHERE hash IN (:hashes)")
    protected abstract suspend fun deleteTracks(hashes: List<String>)

    /** Drops every track the server no longer lists. */
    @Transaction
    open suspend fun retainTracks(hashes: Set<String>) {
        // In chunks: SQLite caps the variables of one statement (999 on old devices).
        trackHashes().filterNot { it in hashes }.chunked(500).forEach { deleteTracks(it) }
    }

    // ---- playlists

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC, id")
    abstract fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    abstract fun observePlaylist(id: String): Flow<PlaylistEntity?>

    @Query(
        """
        SELECT tracks.* FROM tracks JOIN playlist_tracks ON playlist_tracks.hash = tracks.hash
        WHERE playlistId = :id ORDER BY position
        """,
    )
    abstract fun observePlaylistTracks(id: String): Flow<List<TrackEntity>>

    @Upsert
    abstract suspend fun upsertPlaylists(playlists: List<PlaylistEntity>)

    @Query("SELECT id FROM playlists")
    protected abstract suspend fun playlistIds(): List<String>

    @Query("DELETE FROM playlists WHERE id = :id")
    abstract suspend fun deletePlaylist(id: String)

    @Transaction
    open suspend fun replacePlaylists(playlists: List<PlaylistEntity>) {
        val kept = playlists.mapTo(HashSet()) { it.id }
        playlistIds().filterNot { it in kept }.forEach { deletePlaylist(it) }
        upsertPlaylists(playlists)
    }

    @Query("UPDATE playlists SET trackCount = :count WHERE id = :id")
    protected abstract suspend fun setTrackCount(id: String, count: Int): Int

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id")
    protected abstract suspend fun deleteMembers(id: String)

    @Upsert
    protected abstract suspend fun upsertMembers(members: List<PlaylistTrackEntity>)

    /** No-op if the playlist is not cached (deleted while its tracks were loading). */
    @Transaction
    open suspend fun replacePlaylistTracks(id: String, tracks: List<TrackEntity>) {
        if (setTrackCount(id, tracks.size) == 0) return
        upsertTracks(tracks)
        deleteMembers(id)
        upsertMembers(tracks.mapIndexed { i, track -> PlaylistTrackEntity(id, track.hash, i) })
    }

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id AND hash = :hash")
    protected abstract suspend fun deleteMember(id: String, hash: String)

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :id")
    protected abstract suspend fun memberCount(id: String): Int

    @Transaction
    open suspend fun removePlaylistTracks(id: String, hashes: Set<String>) {
        hashes.forEach { deleteMember(id, it) }
        setTrackCount(id, memberCount(id))
    }

    // ---- account

    @Query("DELETE FROM tracks")
    protected abstract suspend fun deleteAllTracks()

    @Query("DELETE FROM playlists")
    protected abstract suspend fun deleteAllPlaylists()

    @Transaction
    open suspend fun clear() {
        deleteAllPlaylists()
        deleteAllTracks()
    }
}
