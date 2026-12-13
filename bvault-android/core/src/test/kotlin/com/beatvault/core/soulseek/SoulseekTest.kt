package com.beatvault.core.soulseek

import com.beatvault.core.ServerTest
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Milestones M15 and M16: the app's half of the Soulseek contract with the gateway. */
class SoulseekTest : ServerTest() {
    private val soulseek = ServerSoulseek(api)

    private fun search(status: String, rest: String = "") =
        """{"id":7,"prompt":"un tema","mode":"ai","status":"$status","error":null,"steps":[{"query":"colombo","files":12},
            {"query":"colombo remix","files":null}],"reply":null,"tracks":[]$rest}"""

    @Test
    fun aSearchIsStartedAndFollowed() = runBlocking {
        answer("""{"id":7}""")
        assertEquals(7L, soulseek.start(" un tema ", SearchMode.Described).value())
        assertEquals("""POST /soulseek/searches {"prompt":"un tema","mode":"ai"}""", nextRequest())
        answer("""{"id":8}""")
        soulseek.start("solar", SearchMode.Words)
        assertEquals("""POST /soulseek/searches {"prompt":"solar","mode":"words"}""", nextRequest())

        answer(search("running"))
        val running = soulseek.search(7).value()
        assertEquals("GET /soulseek/searches/7", nextRequest())
        assertTrue(running.running)
        assertEquals(listOf(SearchStep("colombo", 12), SearchStep("colombo remix", null)), running.steps)
    }

    @Test
    fun whatWasFound() = runBlocking {
        fun track(id: Int, rest: String) =
            """{"id":$id,"title":"Vertigo","file_name":"x.mp3","format":"mp3","size_bytes":5,"sources":3,"available_now":true$rest}"""
        val full = track(
            1,
            ""","artist":"Colombo","version":"Yellowstone Remix","note":null,"confidence":"high","meets_request":true,
                "kbps":320,"duration_secs":372,"download":null""",
        )
        val bare = track(2, ""","confidence":null,"meets_request":false,"download":"dead"""")
        val here = track(3, ""","meets_request":true,"download":"succeeded"""")
        answer("""{"id":7,"prompt":"p","mode":"ai","status":"succeeded","reply":"Es este.","tracks":[$full,$bare,$here]}""")

        val found = soulseek.search(7).value()
        assertFalse(found.running)
        assertEquals("Es este.", found.reply)
        val (first, second, third) = found.tracks
        assertEquals("Colombo - Vertigo (Yellowstone Remix)", first.name)
        assertEquals(Confidence.High to 372.0, first.confidence to first.durationSecs)
        assertTrue(first.canBeChosen)
        assertEquals("Vertigo", second.name)
        assertNull(second.confidence)
        assertTrue("it failed before", second.canBeChosen && !second.meetsRequest)
        assertEquals(DownloadStage.Ready, third.download)
        assertFalse(third.canBeChosen)
    }

    @Test
    fun whyASearchFailed() = runBlocking {
        for ((error, problem) in mapOf(
            "soulseek_offline" to SearchProblem.SoulseekOffline,
            "ai_budget" to SearchProblem.BudgetSpent,
            "ai_unavailable: the model answered 500" to SearchProblem.ModelUnavailable,
            "lease expired" to SearchProblem.Other,
        )) {
            answer("""{"id":7,"prompt":"p","mode":"ai","status":"dead","error":"$error"}""")
            assertEquals(problem, soulseek.search(7).value().problem)
        }
    }

    @Test
    fun theChosenOnesAreAskedFor() = runBlocking {
        answer("""{"queued":2}""")
        assertEquals(2, soulseek.download(7, listOf(1, 3), listOf("p1")).value())
        assertEquals("""POST /soulseek/searches/7/downloads {"track_ids":[1,3],"playlist_ids":["p1"]}""", nextRequest())
    }

    @Test
    fun aServerWithoutAccountIsNotABrokenOne() = runBlocking {
        answer("""{"error":"this server has no Soulseek"}""", 503)
        assertEquals(Outcome.Failure(AppError.NotSetUp), soulseek.recent())
        answer("no available server", 503)
        assertEquals(Outcome.Failure(AppError.Server(503, null)), soulseek.recent())
    }
}
