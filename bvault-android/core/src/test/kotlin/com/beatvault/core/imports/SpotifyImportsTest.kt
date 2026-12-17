package com.beatvault.core.imports

import com.beatvault.core.ServerTest
import com.beatvault.core.downloads.DownloadStage
import com.beatvault.core.downloads.ServerDownloads
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Milestone M18: a Spotify playlist, its tracks found on YouTube and Soulseek. */
class SpotifyImportsTest : ServerTest() {
    private val imports = ServerSpotifyImports(api)

    @Test
    fun eachTrackHasBothSourcesAndTheSuggestedOne() = runBlocking {
        answer(
            """{"id":"i1","title":"Perreo","playlist_id":null,"youtube":{"done":2,"good":1,"of":2},"soulseek":{"done":1,"good":1,"of":2},
               "tracks":[
                 {"position":0,"spotify_id":"a","title":"Uno","artists":["Dúo"],"duration_ms":200000,"preview_url":"https://p/1","owned":false,
                  "youtube":{"state":"found","video_id":"aaaaaaaaaaa","codec":"opus","kbps":160,"similarity":0.99},
                  "soulseek":{"state":"found","option":{"id":3,"file_name":"Uno.flac","format":"flac","kbps":null,"duration_secs":200,
                    "size_bytes":30000000,"sources":2,"available_now":false,"same_length":true,"lossless":true}},
                  "suggested":"soulseek","choice":null,"download":null},
                 {"position":1,"spotify_id":"b","title":"Dos","artists":[],"duration_ms":180000,"owned":true,
                  "youtube":{"state":"not_found","similarity":0.8},"soulseek":{"state":"searching"},
                  "choice":{"source":"youtube","video_id":"bbbbbbbbbbb"},"download":{"job_id":9,"status":"running"}}]}""",
        )
        val import = imports.get("i1").value()
        assertEquals("GET /imports/i1", nextRequest())
        val (uno, dos) = import.tracks
        assertEquals(Choice.Soulseek(0, 3), uno.byDefault)
        assertEquals(Lane.Found, uno.youTube.state)
        assertEquals(false, uno.soulseek.option?.availableNow)
        assertNull("nothing is suggested", dos.byDefault)
        assertEquals(true, dos.searching)
        assertEquals(Choice.YouTube(1, "bbbbbbbbbbb"), dos.chosen)
        assertEquals(ImportDownload.State.Downloading, dos.download?.state)
        assertEquals(false, dos.open)
    }

    @Test
    fun thePlanNamesEachSource() = runBlocking {
        answer("""{"id":"i1"}""")
        assertEquals("i1", imports.start("https://open.spotify.com/playlist/x").value())
        assertEquals("""POST /imports {"url":"https://open.spotify.com/playlist/x"}""", nextRequest())

        answer("""{"queued":2,"filed":1,"playlist_id":"p1"}""")
        val planned = imports.plan("i1", "Perreo", listOf(Choice.YouTube(1, "bbbbbbbbbbb"), Choice.Soulseek(0, 3))).value()
        assertEquals(PlanResult(2, 1, "p1"), planned)
        assertEquals(
            """POST /imports/i1/plan {"playlist_name":"Perreo","choices":[{"source":"youtube","position":1,"video_id":"bbbbbbbbbbb"},""" +
                """{"source":"soulseek","position":0,"option":3}]}""",
            nextRequest(),
        )
    }

    @Test
    fun aDownloadNobodySentWaitsAndSaysWhereItWasChosen() = runBlocking {
        answer(
            """[{"job_id":1,"source":"soulseek","title":"Dúo - Uno","status":"pending","created_at":"2026-12-12T10:00:00Z",
                "waiting_until":"2026-12-12T10:30:00Z","attempts":2,"import":{"id":"i1","position":0}},
               {"job_id":2,"source":"soulseek","title":"Dos","status":"dead","error":"cancelled","created_at":"2026-12-12T10:00:00Z"}]""",
        )
        val (waiting, cancelled) = ServerDownloads(api).recent().value()
        assertEquals(DownloadStage.Waiting, waiting.stage)
        assertEquals(2, waiting.attempts)
        assertEquals("i1", waiting.chosenIn?.id)
        assertEquals(com.beatvault.core.downloads.DownloadProblem.Cancelled, com.beatvault.core.downloads.DownloadProblem.of(cancelled.error))
    }
}
