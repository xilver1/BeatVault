package com.beatvault.core.export

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.beatvault.core.InMemoryDataStore
import com.beatvault.core.marks.FileMarksRepository
import com.beatvault.core.network.ApiProvider
import com.beatvault.core.network.AppError
import com.beatvault.core.network.AuthInterceptor
import com.beatvault.core.network.SessionApi
import com.beatvault.core.session.SessionManager
import com.beatvault.core.session.StoredSession
import com.beatvault.core.testScope
import com.beatvault.engine.export.UsbLayout
import com.beatvault.engine.export.UsbMerger.ChangeKind
import com.beatvault.engine.export.UsbMerger.PlaylistChange
import com.beatvault.engine.export.UsbStateCodec
import com.beatvault.engine.hash.ContentHash
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

/** Milestones M8 and M9: whole exports, from a server to a stick (Robolectric, MockWebServer). */
@RunWith(AndroidJUnit4::class)
class UsbExportsTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Enough of the export-builder: it renders something different for each request, as the real one does. */
    private class Server : Dispatcher() {
        val playlists = linkedMapOf("p1" to ("Warm up" to listOf(song(1), song(2))), "p2" to ("Peak" to listOf(song(2), song(3))))
        val unavailable = mutableSetOf<String>()
        val exports = LinkedHashMap<String, Map<String, ByteArray>>()
        private val answers = HashMap<String, String>()
        private val asked = HashMap<String, Int>()
        val requests = mutableListOf<JsonObject>()
        val flac = mutableSetOf<String>()
        var knowsTitles = true
        /** Null: it can't read the database. */
        var inspection: String? = """{"tracks": [], "playlists": []}"""
        var refuse: (String) -> Boolean = { false }
        private var created = 0

        fun forgetExports() = exports.clear()

        @Synchronized
        override fun dispatch(request: RecordedRequest): MockResponse {
            val parts = request.url.encodedPath.trim('/').split('/', limit = 4)
            val body = request.body?.utf8().orEmpty()
            if (request.headers["Authorization"] != "Bearer t") return MockResponse(401)
            if (refuse(request.url.encodedPath)) return MockResponse(500)
            return when {
                parts == listOf("playlists") -> json(playlists.entries.joinToString(",", "[", "]") { (id, p) ->
                    """{"id": "$id", "name": "${p.first}", "created_at": "2026-01-01T00:00:00Z", "track_count": ${p.second.size}}"""
                })
                parts[0] == "playlists" -> json(playlists.getValue(parts[1]).second.joinToString(",", "[", "]") { "\"$it\"" })
                parts == listOf("tracks", "lookup") -> if (knowsTitles) lookup(body) else MockResponse(404)
                parts == listOf("exports") -> create(body)
                parts == listOf("exports", "inspect") -> inspection?.let(::json) ?: MockResponse(400, body = """{"error": "not a database"}""")
                parts[0] != "exports" || parts[1] !in exports -> MockResponse(404)
                parts.size == 2 && request.method == "DELETE" -> MockResponse(204).also { exports.remove(parts[1]) }
                parts.size == 2 -> {
                    val nth = asked.merge(parts[1], 1, Int::plus)
                    json(if (nth == 1) """{"state": "building", "done": 1, "total": 3}""" else answers.getValue(parts[1]))
                }
                else -> json(exports.getValue(parts[1]).getValue(parts[3]).decodeToString()) // all of them are text
            }
        }

        private fun lookup(body: String) = json(
            ApiProvider.defaultJson.parseToJsonElement(body).jsonObject.getValue("hashes").jsonArray.joinToString(",", "[", "]") {
                """{"hash": ${it}, "title": "Song ${songs[it.jsonPrimitive.content]}", "added_at": "2026-01-01T00:00:00Z"}"""
            },
        )

        private fun create(body: String): MockResponse {
            val request = ApiProvider.defaultJson.parseToJsonElement(body).jsonObject
            requests += request
            check(request.getValue("background").jsonPrimitive.boolean)
            val ids = request.getValue("track_ids").jsonObject.mapValues { it.value.jsonPrimitive.int }
            val wanted = request.getValue("playlists").jsonArray.flatMap { p ->
                p.jsonObject.getValue("hashes").jsonArray.map { it.jsonPrimitive.content }
            }.filterNot { it.startsWith("kept:") }.toSet()
            val tracks = (wanted - unavailable).associateWith(ids::getValue)
            if (tracks.isEmpty()) return MockResponse(400, body = """{"error": "no analyzed tracks to export"}""")
            val id = "e${++created}"
            val files = buildMap {
                for ((hash, n) in tracks) {
                    put("Contents/$hash.${if (hash in flac) "flac" else "mp3"}", audio(hash))
                    put("PIONEER/USBANLZ/P000/%08X/ANLZ0000.DAT".format(n), "analysis of $hash".encodeToByteArray())
                }
                put("PIONEER/rekordbox/exportLibrary.db", "library $id".encodeToByteArray())
                put(UsbLayout.EXPORT_PDB, "database $id".encodeToByteArray())
            }
            exports[id] = files
            val entries = files.entries.joinToString(",") { (path, bytes) ->
                val source = if (path.startsWith("Contents/")) """{"kind": "raw", "hash": "${path.substring(9, 25)}"}"""
                else """{"kind": "staging", "hash": "${ContentHash.fullHash(bytes)}"}"""
                """{"usb_path": "$path", "size": ${bytes.size}, "source": $source}"""
            }
            val skipped = (wanted intersect unavailable).joinToString(",") { """{"hash": "$it", "reason": "not_analyzed"}""" }
            answers[id] = """{"state": "ready", "export_id": "$id", "manifest": {"entries": [$entries]},
                "track_ids": {${tracks.entries.joinToString(",") { "\"${it.key}\": ${it.value}" }}}, "skipped": [$skipped]}"""
            return json("""{"export_id": "$id"}""").newBuilder().code(202).build()
        }

        private fun json(body: String) = MockResponse(200, body = body)
    }

    private val web = MockWebServer()
    private val server = Server()
    private lateinit var stick: FakeStick
    private lateinit var jobs: FileExportJobStore
    private lateinit var exports: UsbExports
    private var session = StoredSession("https://bv.example", "ana", "t", userId = "u1")

    @Before
    fun start() {
        web.dispatcher = server
        web.start()
        stick = FakeStick.plugIn(tmp.newFolder())
        jobs = FileExportJobStore(File(tmp.root, "job.json"))
        exports = newApp()
    }

    @After fun stop() = web.close()

    /** As after closing the app and opening it again. */
    private fun newApp(): UsbExports {
        val sessions = SessionManager(InMemoryDataStore(session), testScope())
        val client = OkHttpClient.Builder().addInterceptor(AuthInterceptor(sessions)).build()
        val api = SessionApi(ApiProvider(client, ApiProvider.defaultJson, baseUrlFor = { web.url("/") }), sessions)
        val marks = FileMarksRepository(api, tmp.root.resolve("marks"))
        return UsbExports(api, marks, sessions, jobs, "0.1.0", usbAt = {
            SafUsbFileSystem(stick.resolver, stick.tree, freeBytesAt = { free })
        })
    }

    private var free = 1_000_000_000L
    private val usb = "the stick"

    private suspend fun export(vararg ids: String) = export(ExportChoice(add = ids.toSet()))

    private suspend fun export(choice: ExportChoice, change: (ExportJob) -> ExportJob = { it }): ExportPreview {
        val preview = exports.prepare(usb, choice)
        exports.confirm(change(preview.job))
        exports.runPending()
        return preview
    }

    private fun state() = UsbStateCodec.decode(stick.files.getValue(UsbLayout.STATE).decodeToString())
        .let { (it as UsbStateCodec.Decoded.Ok).state }

    private suspend fun problemOf(block: suspend () -> Unit): ExportProblem? = try {
        block()
        null
    } catch (e: ExportStopped) {
        e.problem
    }

    private fun assertHolds(files: Map<String, ByteArray>) {
        for ((path, bytes) in files) assertArrayEquals(path, bytes, stick.files[path])
        assertEquals(files.keys + UsbLayout.STATE, stick.files.keys)
    }

    // Real time, but short: runTest only to skip the waits between questions.
    private fun test(block: suspend () -> Unit) = runTest { block() }

    @Test
    fun aPlaylistReachesAnEmptyStick() = test {
        server.unavailable += song(2)
        val heard = mutableListOf<Pair<Int, Int>>()
        val preview = exports.prepare(usb, ExportChoice(add = setOf("p1"))) { done, total -> heard += done to total }
        assertEquals(listOf(1 to 3), heard)
        assertEquals(1, preview.newTracks)
        assertEquals(listOf(song(2)), preview.notAnalyzed)
        assertEquals(0, preview.bytesMissing)
        assertTrue("nothing is written before confirming", stick.files.isEmpty())

        val files = server.exports.getValue("e1")
        exports.confirm(preview.job)
        exports.runPending()
        assertTrue("${exports.status.value}", exports.status.value is ExportStatus.Done)
        assertHolds(files)
        assertEquals(listOf(UsbPlaylistInfo("Warm up", 1, "p1", ServerCopy.Changed(added = 1, removed = 0), listOf(song(1)))), exports.contentsOf(usb).playlists)
        assertTrue("the server is told it is over", server.exports.isEmpty())
        assertNull(jobs.load())
    }

    @Test
    fun addingAnotherKeepsWhatWasThereAndItsIds() = test {
        export("p1")
        val ids = state().tracks.mapValues { it.value.id }
        // The first one has since changed on the server: it stays as it is on the stick.
        server.playlists["p1"] = "Warm up" to listOf(song(1), song(2), song(4))
        val preview = export("p2")
        assertEquals(1, preview.newTracks)
        assertEquals(2, preview.knownTracks)
        assertEquals(ids + (song(3) to 3), state().tracks.mapValues { it.value.id })
        assertEquals(listOf("Warm up" to 2, "Peak" to 2), exports.contentsOf(usb).playlists.map { it.name to it.trackCount })

        // Picking it again brings it up to date.
        export("p1")
        assertEquals(listOf("Warm up" to 3, "Peak" to 2), exports.contentsOf(usb).playlists.map { it.name to it.trackCount })
    }

    @Test
    fun eachPlaylistIsComparedWithTheServers() = test {
        export("p1", "p2")
        assertEquals(listOf(ServerCopy.Same, ServerCopy.Same), exports.contentsOf(usb).playlists.map { it.onServer })

        server.playlists["p1"] = "Warm up 2" to listOf(song(2), song(3), song(4))
        server.playlists.remove("p2")
        val contents = exports.contentsOf(usb)
        assertEquals(listOf(ServerCopy.Changed(added = 2, removed = 1, newName = "Warm up 2"), ServerCopy.Gone), contents.playlists.map { it.onServer })
        assertEquals(free, contents.freeBytes)
    }

    @Test
    fun updatingOneLeavesTheOthersAlone() = test {
        export("p1", "p2")
        val before = state()
        server.playlists["p1"] = "Warmer" to listOf(song(2), song(4))
        server.playlists["p2"] = "Peak" to listOf(song(4))

        val preview = export(ExportChoice(update = setOf("Warm up")))
        assertEquals(
            listOf(
                PlaylistChange("Warmer", ChangeKind.Updated, added = 1, removed = 1, renamedFrom = "Warm up"),
                PlaylistChange("Peak", ChangeKind.Kept),
            ),
            preview.changes,
        )
        val after = state()
        assertEquals(listOf("Warmer" to listOf(song(2), song(4)), "Peak" to listOf(song(2), song(3))), after.playlists.map { it.name to it.hashes })
        assertEquals("only what was brought up to date says so", before.playlists[1].syncedAt, after.playlists[1].syncedAt)
        assertEquals(ServerCopy.Same, exports.contentsOf(usb).playlists[0].onServer)
        assertEquals(ExportStatus.Done(playlists = 2, tracks = 3), exports.status.value)
    }

    @Test
    fun removingAPlaylistKeepsItsTracksUnlessAskedTo() = test {
        export("p1", "p2")
        stick.folder.resolve("Contents/Artist").mkdirs()
        stick.folder.resolve("Contents/Artist/mine.mp3").writeText("put here by the user")
        val ids = state().tracks.mapValues { it.value.id }
        val choice = ExportChoice(remove = setOf("Warm up"))

        val preview = exports.prepare(usb, choice)
        assertEquals(1, preview.orphanTracks)
        assertEquals(ids - song(1), preview.job.trackIds)

        export(choice)
        assertEquals(listOf("Peak"), state().playlists.map { it.name })
        assertTrue("Contents/${song(1)}.mp3" in stick.files)

        // Bringing it back costs nothing but its analysis.
        assertEquals(0, export("p1").newTracks)
        export(choice) { it.copy(removeOrphans = true) }
        assertEquals(setOf(song(2), song(3)), stick.files.keys.filter { it.startsWith("Contents/") && it.count { c -> c == '/' } == 1 }.map { it.substring(9, 25) }.toSet())
        assertEquals("analyses go with their tracks", 2, stick.files.keys.count { it.startsWith(UsbLayout.ANLZ) })
        assertTrue("what BeatVault did not put there is never deleted", "Contents/Artist/mine.mp3" in stick.files)
    }

    @Test
    fun cleaningThatIsCutShortIsFinishedLater() = test {
        export("p1", "p2")
        exports.confirm(exports.prepare(usb, ExportChoice(remove = setOf("Warm up"))).job.copy(removeOrphans = true))
        val orphan = "Contents/${song(1)}.mp3"
        // Pulled out further on each time, so also between the new library and the cleaning.
        for (writes in 0..60) {
            stick.writesLeft = writes
            exports = newApp()
            exports.runPending()
            stick.unplugged = false
            stick.writesLeft = Int.MAX_VALUE
            if (exports.status.value is ExportStatus.Done) break
            assertTrue("every track of the library is there", state().tracks.values.all { it.path in stick.files })
        }
        assertTrue("${exports.status.value}", exports.status.value is ExportStatus.Done)
        assertEquals(setOf(song(2), song(3)), state().tracks.keys)
        assertTrue(orphan !in stick.files)
    }

    @Test
    fun warnsOfWhatPlayersCannotRead() = test {
        server.flac += song(2)
        server.unavailable += song(1)
        val preview = exports.prepare(usb, ExportChoice(add = setOf("p1", "p2")))
        assertEquals(listOf(song(2)), preview.unplayable)
        assertEquals(listOf(song(1)), preview.notAnalyzed)
        assertEquals(mapOf(song(1) to "Song 1", song(2) to "Song 2"), preview.titles)

        // A server that doesn't know the question yet.
        server.knowsTitles = false
        assertEquals(emptyMap<String, String>(), exports.prepare(usb, ExportChoice(add = setOf("p1"))).titles)
    }

    @Test
    fun withNothingAnalyzedThereIsNothingToExport() = test {
        server.unavailable += listOf(song(1), song(2))
        assertEquals(ExportProblem.NothingToExport, problemOf { exports.prepare(usb, ExportChoice(add = setOf("p1"))) })
    }

    @Test
    fun aStickCannotBeLeftWithoutPlaylists() = test {
        export("p1")
        assertEquals(ExportProblem.NothingToExport, problemOf { exports.prepare(usb, ExportChoice(remove = setOf("Warm up"))) })
    }

    @Test
    fun theTimeLeftComesFromHowItIsGoing() {
        var now = 0L
        val pace = Pace { now }
        assertNull(pace.secondsLeft(0, 100_000))
        now = 4_000
        assertNull("too soon to say", pace.secondsLeft(10_000, 100_000))
        now = 10_000
        assertEquals(30L, pace.secondsLeft(25_000, 100_000))
        assertEquals(0L, pace.secondsLeft(100_000, 100_000))
        assertNull("started over", pace.secondsLeft(0, 100_000))
    }

    @Test
    fun itGoesOnByItselfWhenTheStickIsBack() = test {
        val preview = exports.prepare(usb, ExportChoice(add = setOf("p1")))
        val files = server.exports.getValue("e1")
        exports.confirm(preview.job)
        stick.writesLeft = 12
        kotlinx.coroutines.coroutineScope {
            launch(start = CoroutineStart.UNDISPATCHED) {
                exports.status.first { it == ExportStatus.Waiting(ExportProblem.UsbGone) }
                stick.writesLeft = Int.MAX_VALUE
                stick.unplugged = false
            }
            exports.runPending()
        }
        assertTrue("${exports.status.value}", exports.status.value is ExportStatus.Done)
        assertHolds(files)
    }

    @Test
    fun itWaitsForSomeTimeAndThenLeavesItToTheUser() = test {
        exports.confirm(exports.prepare(usb, ExportChoice(add = setOf("p1"))).job)
        stick.unplugged = true
        exports.runPending()
        assertEquals(ExportStatus.Stopped(ExportProblem.UsbGone), exports.status.value)

        // The next day, with the app closed in between and the export gone from the server.
        server.forgetExports()
        stick.unplugged = false
        exports = newApp()
        assertEquals(ExportStatus.Stopped(null), exports.status.value)
        exports.runPending()
        assertTrue("${exports.status.value}", exports.status.value is ExportStatus.Done)
        assertEquals("with the same ids", server.requests[0], server.requests[1])
        assertEquals(setOf(song(1), song(2)), state().tracks.keys)
    }

    @Test
    fun aFileTheServerWontGiveStopsItWithoutBreakingTheStick() = test {
        export("p1")
        val before = stick.files
        exports.confirm(exports.prepare(usb, ExportChoice(add = setOf("p2"))).job)
        server.refuse = { "/files/Contents/${song(3)}" in it }
        exports.runPending()
        assertEquals(ExportStatus.Stopped(ExportProblem.FilesFailed(1)), exports.status.value)
        assertArrayEquals(before[UsbLayout.EXPORT_PDB], stick.files[UsbLayout.EXPORT_PDB])
        assertEquals(listOf("Warm up"), exports.contentsOf(usb).playlists.map { it.name })

        server.refuse = { false }
        exports.runPending()
        assertTrue("${exports.status.value}", exports.status.value is ExportStatus.Done)
    }

    /** Milestone M24: what rekordbox put there stays, and its playlists take ours. */
    @Test
    fun aLibraryOfRekordboxIsKeptAsItIs() = test {
        // Its analysis happens to be where ours of track 2 would go.
        val theirs = mapOf(
            UsbLayout.EXPORT_PDB to "from rekordbox",
            "Contents/Artist/Album/a.mp3" to "their audio",
            "PIONEER/USBANLZ/P000/00000002/ANLZ0000.DAT" to "their analysis",
            "PIONEER/USBANLZ/P000/00000002/ANLZ0000.EXT" to "their extended analysis",
        )
        for ((path, text) in theirs) stick.folder.resolve(path).apply { parentFile.mkdirs() }.writeText(text)
        server.inspection = """{"tracks": [{"id": 1, "path": "/Contents/Artist/Album/a.mp3", "title": "A", "hash": null,
            "analyze_path": "/PIONEER/USBANLZ/P000/00000002/ANLZ0000.DAT"}],
            "playlists": [{"id": 1, "name": "Rekordbox", "track_ids": [1]}]}"""

        assertEquals(listOf(UsbPlaylistInfo("Rekordbox", 1, null, ServerCopy.None, listOf("kept:1"))), exports.contentsOf(usb).playlists)
        val preview = exports.prepare(usb, ExportChoice(add = setOf("p1")))
        exports.confirm(preview.job.copy(removeOrphans = true))
        exports.runPending()
        assertEquals(ExportStatus.Done(2, 2), exports.status.value)

        val request = server.requests.last()
        assertEquals("[1]", request.getValue("keep").toString())
        assertEquals("from rekordbox", java.util.Base64.getDecoder().decode(request.getValue("stick_pdb").jsonPrimitive.content).decodeToString())
        val playlists = request.getValue("playlists").jsonArray.associate {
            it.jsonObject.getValue("name").jsonPrimitive.content to it.jsonObject.getValue("hashes").jsonArray.map { h -> h.jsonPrimitive.content }
        }
        assertEquals(mapOf("Rekordbox" to listOf("kept:1"), "Warm up" to listOf(song(1), song(2))), playlists)
        // Neither its id nor the folder of its analysis go to one of ours.
        val ids = request.getValue("track_ids").jsonObject.mapValues { it.value.jsonPrimitive.int }
        assertEquals(1, ids["kept:1"])
        assertEquals(setOf(3, 4), setOf(ids[song(1)], ids[song(2)]))

        for ((path, text) in theirs - UsbLayout.EXPORT_PDB) assertEquals(path, text, stick.files[path]?.decodeToString())
        val state = (UsbStateCodec.decode(stick.files.getValue(UsbLayout.STATE).decodeToString()) as UsbStateCodec.Decoded.Ok).state
        assertEquals(listOf(1), state.kept.map { it.id })
        assertEquals(listOf("kept:1"), state.playlists.first { it.name == "Rekordbox" }.hashes)
        assertEquals(listOf("Rekordbox", "Warm up"), exports.contentsOf(usb).playlists.map { it.name })
    }

    @Test
    fun aDatabaseNoOneCanReadIsNeverTouched() = test {
        stick.folder.resolve("PIONEER/rekordbox").mkdirs()
        stick.folder.resolve(UsbLayout.EXPORT_PDB).writeText("not a database")
        server.inspection = null
        val before = stick.files.keys
        assertEquals(ExportProblem.ForeignLibrary, problemOf { exports.prepare(usb, ExportChoice(add = setOf("p1"))) })
        assertEquals(before, stick.files.keys)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun norIsTheOneOfAnotherAccountEvenIfItAppearsHalfway() = test {
        exports.confirm(exports.prepare(usb, ExportChoice(add = setOf("p1"))).job)
        val mine = session
        session = session.copy(userId = "u2")
        val others = jobs
        jobs = FileExportJobStore(File(tmp.root, "other.json"))
        newApp().run {
            confirm(prepare(usb, ExportChoice(add = setOf("p1"))).job)
            runPending()
        }
        session = mine
        jobs = others
        val before = stick.files
        exports.runPending()
        assertEquals(ExportStatus.Stopped(ExportProblem.OtherAccount), exports.status.value)
        for ((path, bytes) in before) assertArrayEquals(bytes, stick.files[path])
    }

    @Test
    fun aStickWrittenByTheCommandLineIsAdopted() = test {
        stick.folder.resolve("PIONEER/rekordbox").mkdirs()
        stick.folder.resolve(UsbLayout.EXPORT_PDB).writeText("from the cli")
        server.inspection = """{"tracks": [{"id": 7, "path": "/Contents/${song(1)}.mp3", "title": "A", "hash": "${song(1)}"}],
            "playlists": [{"id": 1, "name": "Warm up", "track_ids": [7]}]}"""
        assertEquals(listOf(UsbPlaylistInfo("Warm up", 1, "p1", ServerCopy.Changed(added = 1, removed = 0), listOf(song(1)))), exports.contentsOf(usb).playlists)
        export("p2")
        assertEquals(7, state().tracks.getValue(song(1)).id)
        assertEquals(listOf("Warm up", "Peak"), state().playlists.map { it.name })
    }

    @Test
    fun havingBeenPlayedDoesNotMakeItForeign() = test {
        export("p1")
        val id = state().tracks.getValue(song(1)).id
        stick.folder.resolve(UsbLayout.EXPORT_PDB).appendText(" and its history")
        server.inspection = """{"tracks": [{"id": $id, "path": "/Contents/${song(1)}.mp3", "title": "A", "hash": null}], "playlists": []}"""
        assertEquals(listOf("Warm up"), exports.contentsOf(usb).playlists.map { it.name })
    }

    @Test
    fun aChangedAnalysisIsToldAndKept() = test {
        export("p1")
        val path = "PIONEER/USBANLZ/P000/%08X/ANLZ0000.DAT".format(state().tracks.getValue(song(1)).id)
        stick.folder.resolve(path).appendText(" with a cue")
        val preview = export("p2")
        assertEquals(listOf(song(1)), preview.changedOnPlayer)
        assertEquals("Song 1", preview.titles[song(1)])
        assertTrue(stick.files.getValue(path).decodeToString().endsWith("with a cue"))

        val again = exports.prepare(usb, ExportChoice(add = setOf("p2")))
        exports.confirm(again.job.copy(overwriteChangedOutside = true))
        exports.runPending()
        assertEquals("analysis of ${song(1)}", stick.files.getValue(path).decodeToString())
    }

    @Test
    fun saysHowMuchSpaceIsMissing() = test {
        free = 100
        val preview = exports.prepare(usb, ExportChoice(add = setOf("p1")))
        assertEquals(preview.bytesToWrite - 100, preview.bytesMissing)
        exports.confirm(preview.job)
        exports.runPending()
        assertEquals(ExportStatus.Stopped(ExportProblem.UsbFull), exports.status.value)
        assertTrue(stick.files.isEmpty())
    }

    @Test
    fun cancellingForgetsIt() = runBlocking {
        exports.confirm(exports.prepare(usb, ExportChoice(add = setOf("p1"))).job)
        stick.unplugged = true
        val running = launch(Dispatchers.Default) { exports.runPending() }
        exports.status.first { it is ExportStatus.Waiting }
        running.cancelAndJoin()
        assertEquals(ExportStatus.Stopped(null), exports.status.value)
        exports.discard()
        assertEquals(ExportStatus.Idle, exports.status.value)
        exports.runPending()
        assertEquals(ExportStatus.Idle, exports.status.value)
    }

    @Test
    fun anExpiredSessionIsTheServersProblem() = test {
        session = session.copy(token = "old")
        exports = newApp()
        assertEquals(ExportProblem.Server(AppError.Unauthorized), problemOf { exports.prepare(usb, ExportChoice(add = setOf("p1"))) })
    }

    private companion object {
        fun content(n: Int) = "audio of song $n, ".repeat(5_000).encodeToByteArray()
        private val songs = (1..4).associateBy { ContentHash.ofBytes(content(it)) }
        fun song(n: Int) = songs.entries.first { it.value == n }.key
        fun audio(hash: String) = content(songs.getValue(hash))
    }
}
