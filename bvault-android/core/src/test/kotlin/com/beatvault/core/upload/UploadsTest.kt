package com.beatvault.core.upload

import com.beatvault.core.ServerTest
import com.beatvault.core.library.Playlist
import com.beatvault.core.library.PlaylistRepository
import com.beatvault.core.library.Track
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.testScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

/** M11, first version: files of the phone to the library. */
class UploadsTest : ServerTest() {
    private val added = mutableListOf<Pair<String, List<String>>>()
    private val playlists = object : PlaylistRepository {
        override fun playlists(): Flow<List<Playlist>> = emptyFlow()
        override fun playlist(id: String): Flow<Playlist?> = emptyFlow()
        override fun tracks(id: String): Flow<List<Track>> = emptyFlow()
        override suspend fun refresh() = Outcome.Success(Unit)
        override suspend fun refreshTracks(id: String) = Outcome.Success(Unit)
        override suspend fun createOrExtend(name: String, hashes: Collection<String>): Outcome<String> {
            added += name to hashes.toList()
            return Outcome.Success("p1")
        }
        override suspend fun rename(id: String, name: String) = Outcome.Success(Unit)
        override suspend fun delete(id: String) = Outcome.Success(Unit)
        override suspend fun removeTracks(id: String, hashes: Collection<String>) = Outcome.Success(Unit)
    }

    private fun song(name: String, size: Long? = 5) = PickedFile(name, size) { ByteArrayInputStream("music".toByteArray()) }

    /** Uploads [files], null being one that is gone, and returns how each ended. */
    private fun upload(playlist: String?, vararg files: PickedFile?): List<FileUpload.State> = runBlocking {
        val uploads = ServerUploads(api, playlists, { files[it.toInt()] }, testScope())
        uploads.start(files.indices.map(Int::toString), playlist)
        val ended = withTimeout(10_000) { uploads.uploads.first { all -> all.isNotEmpty() && all.none { it.isActive } } }
        uploads.clearEnded()
        assertTrue(uploads.uploads.value.isEmpty())
        ended.map { it.state }
    }

    private fun failed(why: FileUpload.Problem) = FileUpload.State.Failed(why)

    @Test
    fun filesKeepTheirNameAndJoinThePlaylist() {
        answer("""{"hash":"h1","raw_location":"x"}""")
        answer("""{"hash":"h2","raw_location":"x"}""")
        val ended = upload("Verano", song("Corazón - Neón.v2.MP3"), song("b.flac", size = null))
        assertEquals(listOf(FileUpload.State.Done, FileUpload.State.Done), ended)
        assertEquals(listOf("Verano" to listOf("h1"), "Verano" to listOf("h2")), added)

        val request = server.takeRequest()
        val body = request.body!!.utf8()
        assertEquals("/ingest/upload", request.url.encodedPath)
        assertTrue(body, "Corazón - Neón.v2\r\n" in body && "filename=\"track.mp3\"" in body && "music" in body)
        assertTrue("the title goes first", body.indexOf("\"title\"") < body.indexOf("\"file\""))
    }

    @Test
    fun whatTheServerWouldRefuseIsNotSent() {
        val ended = upload(null, song("a.ogg"), song("noextension"), song("set.wav", 201L * 1024 * 1024), null)
        val unsupported = failed(FileUpload.Problem.Unsupported)
        assertEquals(listOf(unsupported, unsupported, failed(FileUpload.Problem.TooLarge), failed(FileUpload.Problem.Unreadable)), ended)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun oneFailureDoesNotStopTheRest() {
        answer("""{"error":"internal error"}""", 500)
        answer("""{"hash":"h1","raw_location":"x"}""")
        val ended = upload(null, song("a.mp3"), song("b.mp3"))
        assertEquals(listOf(failed(FileUpload.Problem.Server(AppError.Server(500, "internal error"))), FileUpload.State.Done), ended)
        assertTrue(added.isEmpty())
    }

    @Test
    fun aFileThatCannotBeReadIsNotTheConnectionsFault() {
        val gone = PickedFile("a.mp3", 5) { throw IOException("Drive has no connection") }
        val forbidden = PickedFile("b.mp3", 5) { throw SecurityException("permission lost") }
        assertEquals(List(2) { failed(FileUpload.Problem.Unreadable) }, upload(null, gone, forbidden))
    }
}
