package com.beatvault.core.files

import com.beatvault.core.library.AnalysisStatus
import com.beatvault.core.library.Track
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant

/** Exporting the tracks' own files: copied to a folder, or brought to the phone to share. */
@OptIn(ExperimentalCoroutinesApi::class)
class FileCopiesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun track(hash: String, title: String?, format: String? = "mp3", size: Long? = null) = Track(
        hash = hash,
        title = title,
        addedAt = Instant.EPOCH,
        durationSecs = null,
        bpm = null,
        bitrate = null,
        sizeBytes = size,
        format = format,
        // Not analyzed: its file is exported all the same.
        status = AnalysisStatus.Pending,
    )

    /** The server: each track's bytes; [down] makes it fail that many times first. */
    private class Server(val bytes: MutableMap<String, ByteArray>, var down: Int = 0) : TrackFiles {
        var asked = 0
        override suspend fun open(hash: String): TrackFiles.Opened? {
            asked++
            if (down > 0) {
                down--
                throw IOException("no network")
            }
            val data = bytes[hash] ?: return null
            return TrackFiles.Opened(data.size.toLong(), ByteArrayInputStream(data))
        }
    }

    private class Folder(val files: MutableMap<String, ByteArray> = mutableMapOf(), var gone: Boolean = false) : CopyFolder {
        val folders = mutableMapOf<String, Folder>()
        var breakReadingOnce = false

        override fun folder(name: String): CopyFolder = folders.getOrPut(name) { Folder() }
        override fun sizeOf(name: String): Long? = files[name]?.size?.toLong()
        override fun write(name: String, from: InputStream) {
            if (gone) throw FolderGoneException("full")
            files[name] = ByteArray(0)
            if (breakReadingOnce) {
                breakReadingOnce = false
                throw IOException("the server stopped")
            }
            files[name] = from.readBytes()
        }

        override fun delete(name: String) {
            files.remove(name)
        }
    }

    private class Jobs(var saved: List<FileCopyJob> = emptyList()) : FileCopyJobs {
        override fun load() = saved
        override fun save(jobs: List<FileCopyJob>) {
            saved = jobs
        }
    }

    @Test
    fun `files are named by their title and extension, and the same name twice takes a number`() {
        val names = FileCopies.namesFor(
            listOf(
                track("a", "Artist - Track (Original Mix)", "flac"),
                track("b", "Artist - Track (Original Mix)", "flac"),
                track("c", "AC/DC: «Back»?", "MP3"),
                track("d", null, "wav"),
                track("a", "Artist - Track (Original Mix)", "flac"),
            ),
        ).map { it.name }
        assertEquals(
            listOf("Artist - Track (Original Mix).flac", "Artist - Track (Original Mix) (2).flac", "AC_DC_ «Back»_.mp3", "d.wav"),
            names,
        )
    }

    @Test
    fun `the files are copied as they are, a playlist's in a folder with its name`() = runTest {
        val folder = Folder()
        val jobs = Jobs()
        val server = Server(mutableMapOf("a" to byteArrayOf(1, 2, 3), "b" to byteArrayOf(4)))
        val copies = FileCopies(jobs, server, { folder }, StandardTestDispatcher(testScheduler))
        copies.add("tree", "Mi playlist", listOf(track("a", "Uno"), track("b", "Dos", "flac")))
        assertEquals(FileCopyStatus.Copying(0, 2), copies.status.value)
        copies.runPending()
        val playlist = folder.folders.getValue("Mi playlist")
        assertEquals(listOf(1, 2, 3), playlist.files.getValue("Uno.mp3").map { it.toInt() })
        assertEquals(listOf(4), playlist.files.getValue("Dos.flac").map { it.toInt() })
        assertEquals(FileCopyStatus.Done(2, emptyList()), copies.status.value)
        assertTrue(jobs.saved.isEmpty())
        copies.dismiss()
        assertEquals(FileCopyStatus.Idle, copies.status.value)
    }

    @Test
    fun `what is there already is left, and another file with the name is never written over`() = runTest {
        val folder = Folder(mutableMapOf("Uno.mp3" to byteArrayOf(1, 2, 3), "Dos.mp3" to byteArrayOf(9, 9)))
        val server = Server(mutableMapOf("a" to byteArrayOf(1, 2, 3), "b" to byteArrayOf(4)))
        val copies = FileCopies(Jobs(), server, { folder }, StandardTestDispatcher(testScheduler))
        copies.add("tree", null, listOf(track("a", "Uno"), track("b", "Dos")))
        copies.runPending()
        assertEquals(setOf("Uno.mp3", "Dos.mp3", "Dos (2).mp3"), folder.files.keys)
        assertEquals(listOf(9, 9), folder.files.getValue("Dos.mp3").map { it.toInt() })
        assertEquals(FileCopyStatus.Done(2, emptyList()), copies.status.value)
    }

    @Test
    fun `without the server it waits and goes on, and half a file is not left`() = runTest {
        val folder = Folder().apply { breakReadingOnce = true }
        val server = Server(mutableMapOf("a" to byteArrayOf(1, 2)), down = 2)
        val copies = FileCopies(Jobs(), server, { folder }, StandardTestDispatcher(testScheduler), retryMillis = 1_000)
        copies.add("tree", null, listOf(track("a", "Uno")))
        copies.runPending()
        assertEquals(4, server.asked)
        assertEquals(listOf(1, 2), folder.files.getValue("Uno.mp3").map { it.toInt() })
        assertEquals(setOf("Uno.mp3"), folder.files.keys)
    }

    @Test
    fun `a track gone from the server is told, and the rest is copied`() = runTest {
        val folder = Folder()
        val copies = FileCopies(Jobs(), Server(mutableMapOf("b" to byteArrayOf(4))), { folder }, StandardTestDispatcher(testScheduler))
        copies.add("tree", null, listOf(track("a", "Uno"), track("b", "Dos")))
        copies.runPending()
        assertEquals(FileCopyStatus.Done(1, listOf("Uno.mp3")), copies.status.value)
        assertEquals(setOf("Dos.mp3"), folder.files.keys)
    }

    @Test
    fun `a folder that is gone or full stops it, and says what was left`() = runTest {
        val copies = FileCopies(
            Jobs(),
            Server(mutableMapOf("a" to byteArrayOf(1), "b" to byteArrayOf(2))),
            { Folder(gone = true) },
            StandardTestDispatcher(testScheduler),
        )
        copies.add("tree", null, listOf(track("a", "Uno"), track("b", "Dos")))
        copies.runPending()
        assertEquals(FileCopyStatus.Done(0, listOf("Uno.mp3", "Dos.mp3"), folderGone = true), copies.status.value)
        val missing = FileCopies(Jobs(), Server(mutableMapOf()), { throw FolderGoneException("unplugged") }, StandardTestDispatcher(testScheduler))
        missing.add("tree", null, listOf(track("a", "Uno")))
        missing.runPending()
        assertTrue((missing.status.value as FileCopyStatus.Done).folderGone)
    }

    @Test
    fun `after the app was closed it goes on where it was, without the half file`() = runTest {
        val folder = Folder(mutableMapOf("Uno.mp3" to byteArrayOf(1, 2, 3), "Dos.mp3" to byteArrayOf(4)))
        val left = FileCopyJob(
            folder = "tree",
            subfolder = null,
            files = listOf(FileToCopy("a", "Uno.mp3"), FileToCopy("b", "Dos.mp3")),
            done = 1,
            copied = 1,
            writing = "Dos.mp3",
        )
        val jobs = Jobs(listOf(left))
        val server = Server(mutableMapOf("a" to byteArrayOf(1, 2, 3), "b" to byteArrayOf(5, 6)))
        val copies = FileCopies(jobs, server, { folder }, StandardTestDispatcher(testScheduler))
        assertEquals(FileCopyStatus.Copying(1, 2), copies.status.value)
        copies.runPending()
        assertEquals(1, server.asked)
        assertEquals(listOf(5, 6), folder.files.getValue("Dos.mp3").map { it.toInt() })
        assertEquals(setOf("Uno.mp3", "Dos.mp3"), folder.files.keys)
        assertEquals(FileCopyStatus.Done(2, emptyList()), copies.status.value)
    }

    @Test
    fun `the queue outlives the app`() {
        val store = StoredFileCopyJobs(temp.root.resolve("file_copies.json"))
        assertTrue(store.load().isEmpty())
        val job = FileCopyJob("tree", "Mi playlist", listOf(FileToCopy("a", "Uno.mp3")), writing = "Uno.mp3")
        store.save(listOf(job))
        assertEquals(listOf(job), StoredFileCopyJobs(temp.root.resolve("file_copies.json")).load())
        store.save(emptyList())
        assertFalse(temp.root.resolve("file_copies.json").exists())
        temp.root.resolve("file_copies.json").writeText("{ not json")
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun `to share, the files come to the phone with their names, and only the last ones stay`() = runTest {
        val dir = temp.root.resolve("shared")
        val shares = TrackShares(Server(mutableMapOf("a" to byteArrayOf(1, 2), "b" to byteArrayOf(3))), dir, StandardTestDispatcher(testScheduler), spareBytes = 0)
        val first = shares.prepare(listOf(track("a", "Uno", "flac")))
        assertEquals(listOf("Uno.flac"), first.map { it.name })
        val progress = mutableListOf<Pair<Int, Int>>()
        val second = shares.prepare(listOf(track("b", "Dos"), track("gone", "Tres"))) { done, total -> progress += done to total }
        assertEquals(listOf("Dos.mp3"), second.map { it.name })
        assertEquals(listOf(3), second.single().readBytes().map { it.toInt() })
        assertEquals(setOf("Dos.mp3"), dir.list()!!.toSet())
        assertEquals(listOf(0 to 2, 1 to 2, 2 to 2), progress)
    }

    @Test
    fun `what wouldn't fit on the phone isn't brought`() = runTest {
        val dir = temp.root.resolve("shared")
        val shares = TrackShares(Server(mutableMapOf("a" to byteArrayOf(1))), dir, StandardTestDispatcher(testScheduler))
        val tooBig = track("a", "Uno", size = Long.MAX_VALUE / 2)
        val failed = runCatching { shares.prepare(listOf(tooBig)) }.exceptionOrNull()
        assertTrue(failed is TrackShares.NoRoomException)
        assertNull(dir.list()?.firstOrNull())
    }
}
