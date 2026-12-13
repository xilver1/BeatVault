package com.beatvault.core.downloads

import com.beatvault.core.ServerTest
import com.beatvault.core.network.Outcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class DownloadsTest : ServerTest() {
    private val downloads = ServerDownloads(api)

    @Test
    fun everyStageFromQueuedToReady() = runBlocking {
        fun job(id: Int, status: String, rest: String = "") =
            """{"job_id":$id,"source":"youtube","url":"https://www.youtube.com/watch?v=aaaaaaaaaa$id","title":"Asked","status":"$status",
                "created_at":"2026-12-12T10:00:00Z"$rest}"""
        fun track(analysis: String) =
            ""","track":{"hash":"h","title":"Real","added_at":"2026-12-12T10:00:00Z","analysis_status":"$analysis"}"""
        answer(
            listOf(
                job(1, "pending"),
                job(2, "running"),
                job(3, "succeeded", track("pending")),
                job(4, "succeeded", track("running")),
                job(5, "succeeded", track("analyzed")),
                job(6, "succeeded", track("failed")),
                job(7, "succeeded", ""","track":null"""),
                job(8, "dead", ""","error":"Private video","playlists":[{"id":"p1","name":"Techno"}]"""),
            ).joinToString(",", "[", "]"),
        )

        val found = downloads.recent().value()

        assertEquals(
            listOf(
                DownloadStage.Queued, DownloadStage.Downloading, DownloadStage.Analyzing, DownloadStage.Analyzing,
                DownloadStage.Ready, DownloadStage.AnalysisFailed, DownloadStage.Ready, DownloadStage.Failed,
            ),
            found.map { it.stage },
        )
        assertEquals("Asked", found[0].title)
        assertEquals("the track's title wins", "Real", found[4].title)
        assertEquals("aaaaaaaaaa1", found[0].videoId)
        assertEquals("Private video", found[7].error)
        assertEquals(listOf(Download.Target("p1", "Techno")), found[7].playlists)
    }

    @Test
    fun thoseFromSoulseekHaveNoLink() = runBlocking {
        answer("""[{"job_id":1,"source":"soulseek","url":null,"title":"Solar Drift","status":"running","error":null,"track":null,"playlists":[],
                "created_at":"2026-12-12T10:00:00Z","finished_at":null}]""")
        val found = downloads.recent().value().single()
        assertEquals(DownloadSource.Soulseek, found.source)
        assertNull(found.videoId)
        assertEquals("GET /downloads", nextRequest())
        assertEquals(Instant.parse("2026-12-12T10:00:00Z"), found.date)
    }

    @Test
    fun theDateIsThatOfTheEndOnceItComes() = runBlocking {
        answer("""[{"job_id":1,"source":"youtube","status":"succeeded","created_at":"2026-12-12T23:50:00Z","finished_at":"2026-12-13T00:20:00.123456Z"}]""")
        assertEquals(Instant.parse("2026-12-13T00:20:00.123Z"), downloads.recent().value().single().date)
    }

    @Test
    fun theServerKnowsHowToRepeatThem() = runBlocking {
        answer("""{"job_id":8,"status":"accepted"}""")
        assertEquals(Outcome.Success(Unit), downloads.retry(7))
        assertEquals("POST /downloads/7/retry", nextRequest())
    }

    @Test
    fun theReasonsOfAFailure() {
        val reasons = mapOf(
            "soulseek_offline" to DownloadProblem.SoulseekOffline,
            "no_source: 4 tried" to DownloadProblem.NoSource,
            "bad_quality: nothing above 16.0 kHz" to DownloadProblem.NotWhatItClaimed,
            "bad_length: it lasts 30 s, not 372 s" to DownloadProblem.NotWhatItClaimed,
            "ERROR: Private video" to DownloadProblem.Private,
            "uploading the track: 500" to DownloadProblem.Other,
            null to DownloadProblem.Other,
        )
        for ((error, problem) in reasons) assertEquals(problem, DownloadProblem.of(error))
    }
}
