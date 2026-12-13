package com.beatvault.core.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Milestone M4: the cache's queries against a real SQLite (Robolectric). */
@RunWith(AndroidJUnit4::class)
class LibraryDaoTest {

    private val cache = Room
        .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), LibraryCache::class.java)
        .build()
    private val dao = cache.dao()

    @After
    fun tearDown() = cache.close()

    private fun track(
        hash: String,
        title: String? = hash,
        addedAt: Long = 0,
        bpm: Double? = null,
        status: AnalysisStatus = AnalysisStatus.Analyzed,
    ) = TrackEntity(hash, title, searchKey(title.orEmpty()), addedAt, null, bpm, null, null, "mp3", status)

    private suspend fun find(filter: TrackFilter) =
        dao.observeTracks(likePattern(filter.query), filter.onlyUnanalyzed, Long.MIN_VALUE, filter.sort).first().map { it.hash }

    private suspend fun search(query: String) = find(TrackFilter(query)).toSet()

    @Test
    fun searchIgnoresCaseAndAccents() = runBlocking {
        dao.upsertTracks(listOf(track("a", "Canción del Mariachi"), track("b", "ÜBER Techno"), track("c", null)))
        assertEquals(setOf("a"), search("CANCION"))
        assertEquals(setOf("a"), search("canción"))
        assertEquals(setOf("b"), search(" über "))
        assertEquals("no query lists everything, untitled included", setOf("a", "b", "c"), search(""))
        assertEquals(emptySet<String>(), search("house"))
    }

    @Test
    fun searchTakesWildcardsLiterally() = runBlocking {
        dao.upsertTracks(
            listOf(
                track("a", "100% Pure Love"),
                track("b", "100 Days"),
                track("c", "snake_case"),
                track("d", """back\slash"""),
            ),
        )
        assertEquals(setOf("a"), search("100%"))
        assertEquals(setOf("c"), search("_"))
        assertEquals(setOf("d"), search("""\"""))
    }

    @Test
    fun sortsAndFilters() = runBlocking {
        dao.upsertTracks(
            listOf(
                track("old", "Beta", addedAt = 1, bpm = 128.0),
                track("mid", "álamo", addedAt = 2, bpm = 90.5),
                track("new", null, addedAt = 3, status = AnalysisStatus.Failed),
            ),
        )
        assertEquals(listOf("new", "mid", "old"), find(TrackFilter(sort = TrackSort.Newest)))
        assertEquals("untitled last", listOf("mid", "old", "new"), find(TrackFilter(sort = TrackSort.Title)))
        assertEquals("unknown BPM last", listOf("mid", "old", "new"), find(TrackFilter(sort = TrackSort.Bpm)))
        assertEquals(listOf("new"), find(TrackFilter(onlyUnanalyzed = true)))
    }

    @Test
    fun updatingATrackKeepsItInItsPlaylists() = runBlocking {
        dao.upsertPlaylists(listOf(PlaylistEntity("p", "Set", 0, 0)))
        dao.replacePlaylistTracks("p", listOf(track("b"), track("a")))

        dao.upsertTracks(listOf(track("a", "Renamed")))

        val members = dao.observePlaylistTracks("p").first()
        assertEquals("server order is kept", listOf("b", "a"), members.map { it.hash })
        assertEquals("Renamed", members.last().title)
        assertEquals(2, dao.observePlaylist("p").first()?.trackCount)
    }

    @Test
    fun retainDropsMoreTracksThanFitInOneStatement() = runBlocking {
        dao.upsertTracks((1..2500).map { track("t$it") })
        dao.retainTracks(setOf("t7", "unknown"))
        assertEquals(listOf("t7"), find(TrackFilter()))
    }

    @Test
    fun tracksOfAPlaylistDeletedMeanwhileAreIgnored() = runBlocking {
        dao.replacePlaylistTracks("gone", listOf(track("a")))
        assertTrue(dao.observePlaylistTracks("gone").first().isEmpty())
    }
}
