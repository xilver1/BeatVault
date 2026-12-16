package com.beatvault.core.export

import com.beatvault.core.marks.MarksRepository
import com.beatvault.core.network.AppError
import com.beatvault.core.network.BeatVaultApi
import com.beatvault.core.network.CreateExportDto
import com.beatvault.core.network.ExportPlaylistDto
import com.beatvault.core.network.ExportStatusDto
import com.beatvault.core.network.InspectionDto
import com.beatvault.core.network.LookupDto
import com.beatvault.core.network.Outcome
import com.beatvault.core.network.SessionApi
import com.beatvault.core.session.SessionManager
import com.beatvault.engine.export.ExportPlanner
import com.beatvault.engine.export.ExportPlanner.Kind
import com.beatvault.engine.export.ExportSource
import com.beatvault.engine.export.FileRecord
import com.beatvault.engine.export.FileRefusedException
import com.beatvault.engine.export.KeptTrack
import com.beatvault.engine.export.Manifest
import com.beatvault.engine.export.Source
import com.beatvault.engine.export.UsbContent
import com.beatvault.engine.export.UsbException
import com.beatvault.engine.export.UsbFileSystem
import com.beatvault.engine.export.UsbFullException
import com.beatvault.engine.export.UsbLayout
import com.beatvault.engine.export.UsbMerger
import com.beatvault.engine.export.UsbMerger.Action
import com.beatvault.engine.export.UsbPlaylist
import com.beatvault.engine.export.UsbReader
import com.beatvault.engine.export.UsbState
import com.beatvault.engine.export.UsbTrack
import com.beatvault.engine.export.UsbTransfer
import com.beatvault.engine.export.read
import com.beatvault.engine.hash.ContentHash
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.util.Base64

/** Exporting to a stick, for the screens. Everything here that fails throws [ExportStopped]. */
interface Exports {
    val status: StateFlow<ExportStatus>

    /** The BeatVault playlists on the stick, compared with the server's. None if there is no library on it. */
    suspend fun contentsOf(usb: String): UsbContents

    /** Works out what [choice] takes. Writes nothing. */
    suspend fun prepare(usb: String, choice: ExportChoice, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): ExportPreview

    /** From here on it can be resumed. The copy itself is [UsbExports.runPending]. */
    fun confirm(job: ExportJob)

    /**
     * Forgets the export in progress, once whoever is copying it has been told to
     * stop. What was copied stays, and is reused by the next one.
     */
    suspend fun discard()
}

class UsbExports(
    private val api: SessionApi,
    private val marks: MarksRepository,
    private val sessions: SessionManager,
    private val jobs: ExportJobStore,
    private val appVersion: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val usbAt: (String) -> UsbFileSystem,
) : Exports {

    private val _status = MutableStateFlow(if (jobs.load() != null) ExportStatus.Stopped(null) else ExportStatus.Idle)
    override val status: StateFlow<ExportStatus> = _status.asStateFlow()

    /** Two copies at once on the same stick would ruin it. */
    private val copying = Mutex()

    override suspend fun contentsOf(usb: String): UsbContents = onUsb(usb) { stick ->
        val library = libraryOn(stick)
        val playlists = library?.playlists.orEmpty()
        val onServer = serverPlaylists(playlists.mapNotNull { it.sourceId })
        UsbContents(
            playlists = playlists.map { playlist ->
                val names = playlists.mapNotNullTo(HashSet()) { other -> other.name.takeIf { other !== playlist } }
                UsbPlaylistInfo(
                    playlist.name, playlist.hashes.size, playlist.sourceId, compare(playlist, onServer[playlist.sourceId], names),
                    members = playlist.hashes,
                )
            },
            freeBytes = stick.freeBytes(),
            kept = library?.kept.orEmpty(),
        )
    }

    private fun compare(playlist: UsbPlaylist, server: UsbMerger.ServerPlaylist?, otherNames: Set<String>): ServerCopy {
        if (playlist.sourceId == null) return ServerCopy.None
        if (server == null) return ServerCopy.Gone
        val delta = UsbMerger.delta(playlist.hashes, server.hashes)
        val newName = UsbMerger.uniqueName(server.name, otherNames).takeIf { it != playlist.name }
        return if (delta.added + delta.removed == 0 && newName == null) ServerCopy.Same
        else ServerCopy.Changed(delta.added, delta.removed, newName)
    }

    /** By id. Those the server no longer has are left out. */
    private suspend fun serverPlaylists(ids: Collection<String>): Map<String, UsbMerger.ServerPlaylist> {
        if (ids.isEmpty()) return emptyMap()
        val names = call { playlists() }.associate { it.id to it.name }
        return ids.filter { it in names }.associateWith { id ->
            UsbMerger.ServerPlaylist(id, names.getValue(id), call { playlistHashes(id) })
        }
    }

    override suspend fun prepare(
        usb: String,
        choice: ExportChoice,
        onProgress: (Int, Int) -> Unit,
    ): ExportPreview = onUsb(usb) { stick ->
        val owner = owner()
        val current = libraryOn(stick)
        val toUpdate = current?.playlists.orEmpty().filter { it.name in choice.update }.mapNotNull { it.sourceId }
        val fromServer = serverPlaylists(choice.add + toUpdate)
        val input = UsbMerger.Input(
            owner, current,
            actions = choice.update.associateWith { Action.Update } + choice.remove.associateWith { Action.Remove },
            additions = choice.add.mapNotNull(fromServer::get),
            serverPlaylists = fromServer,
            edits = choice.edits,
            created = choice.created,
        )
        val merged = when (val outcome = UsbMerger.merge(input)) {
            is UsbMerger.Outcome.Ok -> outcome.result
            is UsbMerger.Outcome.Failed -> stop(
                if (outcome.error is UsbMerger.Error.ForeignOwner) ExportProblem.OtherAccount else ExportProblem.NothingToExport,
            )
        }
        val playlists = merged.playlists.map { playlist ->
            val known = current?.playlists.orEmpty().find { it.name == playlist.name }
            JobPlaylist(playlist.name, playlist.hashes, playlist.sourceId, known?.syncedAt.takeIf { playlist.sourceId !in fromServer })
        }
        val (id, export) = build(stick, playlists, merged.trackIds, merged.keep, onProgress)
        val job = ExportJob(owner.server, owner.userId, usb, id, playlists, export.trackIds, kept = merged.keep)

        val plan = plan(stick, checkNotNull(export.manifest), stick.list(), current, job)
        val audio = plan.steps.filter { it.entry?.source is Source.Raw }
        val hashes = export.trackIds.entries.associate { it.value to it.key }
        val changed = plan.changedOutside.mapNotNull { hashes[UsbLayout.trackIdOf(it)] }.distinct()
        val notAnalyzed = export.skipped.filter { it.reason == "not_analyzed" }.map { it.hash }
        val unplayable = audio.filterNot { UsbLayout.isPlayable(it.path) }.map { (it.entry?.source as Source.Raw).hash }
        ExportPreview(
            job = job,
            changes = merged.changes,
            newTracks = audio.count { it.kind != Kind.Skip },
            knownTracks = audio.count { it.kind == Kind.Skip },
            bytesToWrite = plan.bytesToWrite,
            bytesMissing = maxOf(0, plan.bytesRequired - plan.freeBytes),
            notAnalyzed = notAnalyzed,
            notInLibrary = export.skipped.size - notAnalyzed.size,
            unplayable = unplayable,
            changedOnPlayer = changed,
            orphanTracks = plan.orphans.count { it.startsWith(UsbLayout.CONTENTS) },
            orphanBytes = plan.orphanBytes,
            titles = titles(listOf(notAnalyzed, unplayable, changed).flatMap { it.take(MAX_TITLES) }),
        )
    }

    /** Only to be clearer, so doing without them is not a problem. */
    private suspend fun titles(hashes: List<String>): Map<String, String> {
        if (hashes.isEmpty()) return emptyMap()
        val found = api.call { lookupTracks(LookupDto(hashes.distinct())) } as? Outcome.Success ?: return emptyMap()
        return found.value.mapNotNull { track -> track.title?.let { track.hash to it } }.toMap()
    }

    override fun confirm(job: ExportJob) {
        jobs.save(job)
        _status.value = ExportStatus.Copying()
    }

    override suspend fun discard() = copying.withLock {
        jobs.clear()
        _status.value = ExportStatus.Idle
    }

    /** Copies the confirmed export, if there is one, waiting for a while if the stick or the network go away. */
    suspend fun runPending() = copying.withLock {
        try {
            copyUntilDone()
        } catch (e: CancellationException) {
            _status.value = ExportStatus.Stopped(null)
            throw e
        }
    }

    private suspend fun copyUntilDone() {
        var stumbles = 0
        while (true) {
            val job = jobs.load() ?: return
            _status.value = ExportStatus.Copying()
            val problem = try {
                val done = copy(job)
                jobs.clear()
                _status.value = done
                return
            } catch (e: ExportStopped) {
                e.problem
            }
            if (++stumbles > MAX_STUMBLES || !waitFor(problem)) {
                _status.value = ExportStatus.Stopped(problem)
                return
            }
        }
    }

    /** False if it isn't worth waiting, or it has been long enough. */
    private suspend fun waitFor(problem: ExportProblem): Boolean {
        val isOver: suspend () -> Boolean = when (problem) {
            ExportProblem.UsbGone -> suspend {
                runCatching { onUsb(checkNotNull(jobs.load()).usb) { UsbReader.read(it) } }
                    .onFailure { if (it is CancellationException) throw it }.isSuccess
            }
            ExportProblem.Server(AppError.Network) -> suspend { api.call { health().close() } is Outcome.Success }
            else -> return false
        }
        _status.value = ExportStatus.Waiting(problem)
        repeat((WAIT_MILLIS / CHECK_MILLIS).toInt()) {
            delay(CHECK_MILLIS)
            if (isOver()) return true
        }
        return false
    }

    private suspend fun copy(start: ExportJob): ExportStatus.Done = onUsb(start.usb) { stick ->
        var job = start
        val owner = owner()
        if (owner.server != job.server || owner.userId != job.userId) stop(ExportProblem.OtherAccount)
        // Looked at again: since it was confirmed, the stick may have been anywhere.
        val previous = libraryOn(stick)

        val (id, export) = ready(job.exportId) ?: build(stick, job.playlists, job.trackIds, job.kept)
        if (id != job.exportId) {
            job = job.copy(exportId = id)
            jobs.save(job)
        }
        val manifest = checkNotNull(export.manifest)
        val listing = stick.list()
        val plan = plan(stick, manifest, listing, previous, job)
        if (!plan.fits) stop(ExportProblem.UsbFull)

        val pace = Pace(nowMillis)
        val result = UsbTransfer(stick, source(id)).run(
            plan = plan,
            listing = listing,
            previous = previous,
            describe = { files -> describe(job, manifest, export.trackIds, files) },
            onProgress = {
                _status.value = ExportStatus.Copying(it.bytesDone, it.bytesTotal, pace.secondsLeft(it.bytesDone, it.bytesTotal))
            },
        )
        if (result.failed.isNotEmpty()) stop(ExportProblem.FilesFailed(result.failed.size))
        // The server would drop it on its own tomorrow, so a failure here is nobody's problem.
        api.call { deleteExport(id) }
        ExportStatus.Done(job.playlists.size, export.trackIds.size)
    }

    private fun plan(stick: UsbFileSystem, manifest: Manifest, listing: Map<String, ExportPlanner.UsbFile>, state: UsbState?, job: ExportJob) =
        ExportPlanner.plan(
            manifest, listing, state, stick.freeBytes(), Verifier(stick),
            ExportPlanner.Options(removeOrphans = job.removeOrphans, overwriteChangedOutside = job.overwriteChangedOutside),
        )

    private fun describe(job: ExportJob, manifest: Manifest, trackIds: Map<String, Int>, files: Map<String, FileRecord>): UsbState {
        val now = Instant.now().toString()
        val kept = job.kept.mapTo(HashSet()) { it.member }
        return UsbState(
            server = job.server,
            userId = job.userId,
            exportedAt = now,
            appVersion = appVersion,
            tracks = manifest.entries.mapNotNull { entry ->
                val hash = (entry.source as? Source.Raw)?.hash ?: return@mapNotNull null
                trackIds[hash]?.let { hash to UsbTrack(it, entry.usbPath) }
            }.toMap(),
            playlists = job.playlists.map { playlist ->
                UsbPlaylist(playlist.sourceId, playlist.name, playlist.hashes.filter { it in trackIds || it in kept }, playlist.syncedAt ?: now)
            },
            files = files,
            kept = job.kept,
        )
    }

    // ---- what is on the stick

    /** Null if there is nothing. Stops if there is something that isn't the user's BeatVault library. */
    private suspend fun libraryOn(stick: UsbFileSystem): UsbState? {
        val owner = owner()
        fun UsbState.ifMine() = if (server == owner.server && userId == owner.userId) this else stop(ExportProblem.OtherAccount)
        return when (val content = UsbReader.read(stick)) {
            UsbContent.Empty -> null
            UsbContent.Foreign -> stop(ExportProblem.ForeignLibrary)
            UsbContent.NewerApp -> stop(ExportProblem.NewerApp)
            is UsbContent.Known -> content.state.ifMine()
            is UsbContent.Unsure -> {
                val state = content.state?.ifMine()
                val found = inspect(content.pdb)
                when {
                    // Not a readable database. With a state next to it, it is ours and got damaged.
                    found == null -> state ?: stop(ExportProblem.ForeignLibrary)
                    state != null && state.mentionsAll(found) -> state
                    // Ours without a state, rekordbox's, or both: what isn't ours is kept.
                    else -> adopt(found, owner)
                }
            }
        }
    }

    private suspend fun inspect(pdb: ByteArray): InspectionDto? {
        val body = pdb.toRequestBody("application/octet-stream".toMediaType())
        return when (val answer = api.call { inspectUsb(body) }) {
            is Outcome.Success -> answer.value
            is Outcome.Failure -> if (answer.error is AppError.BadRequest) null else stop(ExportProblem.Server(answer.error))
        }
    }

    private fun UsbState.mentionsAll(found: InspectionDto): Boolean {
        val known = tracks.values.mapTo(HashSet()) { it.id to it.path } + kept.map { it.id to it.path }
        return found.tracks.all { (it.id to it.path.removePrefix("/")) in known }
    }

    /**
     * A stick with no state of ours: an export of the command line, one of rekordbox,
     * or rekordbox's with ours added. Tracks that aren't the user's are kept as they are.
     */
    private suspend fun adopt(found: InspectionDto, owner: UsbMerger.Owner): UsbState {
        val onServer = call { playlists() }.associate { it.name to it.id }
        val (ours, theirs) = found.tracks.partition { it.hash != null }
        val kept = theirs.map {
            KeptTrack(it.id, it.path.removePrefix("/"), it.title, it.artist, it.analyzePath.removePrefix("/"), it.artwork.removePrefix("/"))
        }
        val members = ours.associate { it.id to checkNotNull(it.hash) } + kept.associate { it.id to it.member }
        // rekordbox lets two playlists in different folders share a name; here they can't.
        val names = HashSet<String>()
        return UsbState(
            server = owner.server,
            userId = owner.userId,
            exportedAt = Instant.EPOCH.toString(),
            appVersion = appVersion,
            tracks = ours.associate { checkNotNull(it.hash) to UsbTrack(it.id, it.path.removePrefix("/")) },
            playlists = found.playlists.map { playlist ->
                val name = UsbMerger.uniqueName(playlist.name, names).also { names += it }
                // Only those of ours keep track of the server's.
                val sourceId = onServer[playlist.name]?.takeIf { playlist.trackIds.all { members[it]?.let(KeptTrack::idOf) == null } }
                UsbPlaylist(sourceId, name, playlist.trackIds.mapNotNull(members::get).distinct())
            },
            kept = kept,
        )
    }

    private class Verifier(private val stick: UsbFileSystem) : ExportPlanner.FileVerifier {
        override fun sampleHash(path: String) = hash(path, ContentHash::ofBytes)
        override fun fullHash(path: String) = hash(path) { ContentHash.fullHash(it) }

        private fun hash(path: String, of: (ByteArray) -> String): String? = try {
            stick.read(path)?.let(of)
        } catch (_: UsbException) {
            null
        }
    }

    // ---- the server

    private suspend fun build(
        stick: UsbFileSystem,
        playlists: List<JobPlaylist>,
        trackIds: Map<String, Int>,
        kept: List<KeptTrack>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Pair<String, ExportStatusDto> {
        // It is the server that puts them on the stick.
        (marks.sync() as? Outcome.Failure)?.let { stop(ExportProblem.Server(it.error)) }
        // Their rows come from the stick as it is: one of ours keeps them too.
        val pdb = kept.takeIf { it.isNotEmpty() }?.let {
            Base64.getEncoder().encodeToString(stick.read(UsbLayout.EXPORT_PDB) ?: stop(ExportProblem.ForeignLibrary))
        }
        val request = CreateExportDto(
            playlists.map { ExportPlaylistDto(it.name, it.hashes) }, trackIds, background = true,
            keep = kept.map { it.id }, stickPdb = pdb,
        )
        // Twice: if the server restarts, it forgets what it was preparing.
        repeat(2) {
            val id = when (val answer = api.call { createExport(request) }) {
                is Outcome.Success -> answer.value.id
                // None of these tracks is analyzed. The server says it in English.
                is Outcome.Failure -> stop(
                    if (answer.error is AppError.BadRequest) ExportProblem.NothingToExport else ExportProblem.Server(answer.error),
                )
            }
            ready(id, onProgress)?.let { return it }
        }
        stop(ExportProblem.BuildFailed)
    }

    /** Waits for it to be ready. Null if the server doesn't know it any more. */
    private suspend fun ready(id: String, onProgress: (Int, Int) -> Unit = { _, _ -> }): Pair<String, ExportStatusDto>? {
        var failures = 0
        while (true) {
            when (val answer = api.call { exportStatus(id) }) {
                is Outcome.Success -> {
                    failures = 0
                    when (answer.value.state) {
                        "ready" -> return id to answer.value
                        "failed" -> stop(ExportProblem.BuildFailed)
                        else -> onProgress(answer.value.done, answer.value.total)
                    }
                }
                is Outcome.Failure -> when {
                    answer.error == AppError.NotFound -> return null
                    answer.error != AppError.Network || ++failures > MAX_POLL_FAILURES -> stop(ExportProblem.Server(answer.error))
                }
            }
            delay(POLL_MILLIS)
        }
    }

    private fun source(id: String) = ExportSource { path ->
        when (val answer = api.call { exportFile(id, path) }) {
            is Outcome.Success -> answer.value.byteStream()
            is Outcome.Failure -> when (val error = answer.error) {
                AppError.Network, AppError.Tls, AppError.Unauthorized -> throw ServerException(error)
                else -> throw FileRefusedException("$path: $error")
            }
        }
    }

    private class ServerException(val error: AppError) : IOException(error.toString())

    private suspend fun <T> call(block: suspend BeatVaultApi.() -> T): T = when (val result = api.call(block)) {
        is Outcome.Success -> result.value
        is Outcome.Failure -> stop(ExportProblem.Server(result.error))
    }

    private suspend fun owner(): UsbMerger.Owner {
        val session = sessions.load()
        val user = session?.userId ?: stop(ExportProblem.Server(AppError.Unauthorized))
        return UsbMerger.Owner(session.server, user)
    }

    private suspend fun <T> onUsb(usb: String, block: suspend (UsbFileSystem) -> T): T = withContext(io) {
        try {
            block(usbAt(usb))
        } catch (_: UsbFullException) {
            stop(ExportProblem.UsbFull)
        } catch (_: UsbException) {
            stop(ExportProblem.UsbGone)
        } catch (e: ServerException) {
            stop(ExportProblem.Server(e.error))
        } catch (_: IOException) {
            stop(ExportProblem.Server(AppError.Network))
        }
    }

    private fun stop(problem: ExportProblem): Nothing = throw ExportStopped(problem)

    private companion object {
        const val POLL_MILLIS = 1_000L
        const val MAX_POLL_FAILURES = 10
        const val CHECK_MILLIS = 3_000L
        const val WAIT_MILLIS = 10 * 60_000L

        /** Of the same copy. A stick that fails this often is broken, not unplugged. */
        const val MAX_STUMBLES = 5

        /** Of each kind. There is no room on the screen for more. */
        const val MAX_TITLES = 3
    }
}
