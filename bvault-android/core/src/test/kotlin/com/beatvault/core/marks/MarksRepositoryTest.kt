package com.beatvault.core.marks

import com.beatvault.core.ServerTest
import com.beatvault.core.network.Outcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Milestones M19 and M20: marks survive without a connection, and don't overwrite anyone's. */
class MarksRepositoryTest : ServerTest() {
    @get:Rule val tmp = TemporaryFolder()

    private val tempos = mutableListOf<Pair<String, Double>>()
    private val drop = Cue(1, 600.0, color = 0x2A, name = "Drop")
    private val ok: Outcome<Unit> = Outcome.Success(Unit)

    /** As after closing the app and opening it again. */
    private fun app() = FileMarksRepository(api, tmp.root.resolve("marks"), onTempo = { hash, bpm -> tempos += hash to bpm })

    private suspend fun MarksRepository.set(hash: String, marks: Marks) = edit(hash) { marks }
    private suspend fun MarksRepository.now(hash: String = "aa") = marks(hash).first()

    @Test
    fun comeWithTheAnalysisGridAndStayOnThePhone() = runBlocking {
        val app = app()
        assertNull(app.now())
        answer("""{"version":3,"grid":null,"cues":[{"slot":1,"time_ms":600.0,"color":42,"name":"Drop"}],"analyzed":{"bpm":128.0,"downbeat_ms":25.5},"player_lag_ms":18.5}""")
        assertEquals(ok, app.refresh("aa"))
        assertEquals("GET /tracks/aa/marks", nextRequest())
        val expected = TrackMarks(Marks(cues = listOf(drop)), Grid(128.0, 25.5), 18.5)
        assertEquals(expected, app.now())
        assertEquals(Grid(128.0, 25.5), expected.grid)
        assertEquals(expected, app().now())
    }

    @Test
    fun aChangeWaitsForTheServerAndIsSentOnce() = runBlocking {
        app().set("aa", Marks(Grid(124.0, 10.0), listOf(drop)))
        assertEquals(listOf("aa" to 124.0), tempos)

        answer("busy", 502)
        val app = app()
        assertTrue(app.sync() is Outcome.Failure)
        nextRequest()
        assertEquals(124.0, app.now()!!.grid!!.bpm, 0.0)

        answer("""{"version":1}""")
        assertEquals(ok, app.sync())
        assertEquals(
            """PUT /tracks/aa/marks {"version":0,"grid":{"bpm":124.0,"downbeat_ms":10.0},"cues":[{"slot":1,"time_ms":600.0,"color":42,"name":"Drop"}]}""",
            nextRequest(),
        )
        assertEquals(ok, app.sync())
        assertEquals(2, server.requestCount)

        // Going back to what the server has leaves nothing to send.
        app.set("aa", Marks())
        app.set("aa", Marks(Grid(124.0, 10.0), listOf(drop)))
        assertEquals(ok, app.sync())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun changesFromAnotherPhoneAreKeptToo() = runBlocking {
        val app = app()
        app.set("aa", Marks(cues = listOf(drop)))
        answer("""{"error":"changed meanwhile somewhere else"}""", 409)
        answer("""{"version":7,"grid":{"bpm":120.0,"downbeat_ms":0.0},"cues":[{"slot":2,"time_ms":5.0}]}""")
        answer("""{"version":8}""")
        assertEquals(ok, app.sync())
        repeat(2) { nextRequest() }
        assertEquals(
            """PUT /tracks/aa/marks {"version":7,"grid":{"bpm":120.0,"downbeat_ms":0.0},"cues":[{"slot":1,"time_ms":600.0,"color":42,"name":"Drop"},{"slot":2,"time_ms":5.0}]}""",
            nextRequest(),
        )
        assertEquals(Marks(Grid(120.0, 0.0), listOf(drop, Cue(2, 5.0))), app.now()!!.marks)
    }

    @Test
    fun aRefreshDoesNotUndoWhatIsWaiting() = runBlocking {
        val app = app()
        app.set("aa", Marks(cues = listOf(drop)))
        answer("""{"version":0,"cues":[],"analyzed":{"bpm":128.0,"downbeat_ms":0.0}}""")
        app.refresh("aa")
        assertEquals(TrackMarks(Marks(cues = listOf(drop)), Grid(128.0, 0.0)), app.now())
    }

    @Test
    fun aTrackThatIsGoneDoesNotHoldTheOthersBack() = runBlocking {
        val app = app()
        app.set("aa", Marks(cues = listOf(drop)))
        answer("""{"error":"not found"}""", 404)
        assertEquals(ok, app.sync())
        assertNull(app.now())
        app.set("bb", Marks(cues = listOf(drop)))
        app.clear()
        assertNull(app().now("bb"))
        assertEquals(ok, app().sync())
        assertEquals(1, server.requestCount)
    }
}
