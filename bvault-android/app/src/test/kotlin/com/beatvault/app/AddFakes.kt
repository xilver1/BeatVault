package com.beatvault.app

import com.beatvault.core.downloads.CountedDownloads
import com.beatvault.core.downloads.Download
import com.beatvault.core.downloads.DownloadMonitor
import com.beatvault.core.downloads.Downloads
import com.beatvault.core.network.AppError
import com.beatvault.core.network.Outcome
import com.beatvault.core.soulseek.RecentSearch
import com.beatvault.core.soulseek.SearchMode
import com.beatvault.core.soulseek.Soulseek
import com.beatvault.core.soulseek.SoulseekSearch
import com.beatvault.core.upload.FileUpload
import com.beatvault.core.upload.Uploads
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow

class FakeDownloads : Downloads {
    var list = emptyList<Download>()
    val limits = mutableListOf<Int>()
    val looks get() = limits.size
    val retried = mutableListOf<Long>()

    /** Makes every call fail while set. */
    var failure: Outcome.Failure? = null

    override suspend fun recent(limit: Int): Outcome<List<Download>> {
        limits += limit
        return failure ?: Outcome.Success(list.take(limit))
    }

    override suspend fun retry(jobId: Long): Outcome<Unit> = failure ?: Outcome.Success(Unit).also { retried += jobId }

    val cancelled = mutableListOf<Long>()

    override suspend fun cancel(jobId: Long): Outcome<Unit> = failure ?: Outcome.Success(Unit).also { cancelled += jobId }
}

fun monitor(downloads: Downloads = FakeDownloads(), uploads: Uploads = FakeUploads(), time: TimeSource = TimeSource.Monotonic) =
    DownloadMonitor(
        downloads,
        uploads.uploads,
        object : CountedDownloads {
            var ids = emptySet<Long>()
            override fun load() = ids
            override fun save(jobIds: Set<Long>) { ids = jobIds }
        },
        time,
    )

class FakeUploads : Uploads {
    override val uploads = MutableStateFlow(emptyList<FileUpload>())
    val started = mutableListOf<Pair<List<String>, String?>>()

    override fun start(uris: List<String>, playlist: String?) {
        started += uris to playlist
    }

    override fun clearEnded() {
        uploads.value = emptyList()
    }
}

class FakeSoulseek : Soulseek {
    /** By id. One more is made for each that is started. */
    val searches = mutableMapOf<Long, SoulseekSearch>()
    val started = mutableListOf<Pair<String, SearchMode>>()
    val downloaded = mutableListOf<Pair<Set<Int>, List<String>>>()
    var looks = 0
    var failure: Outcome.Failure? = null

    /** When set, starting a search waits for it. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun start(prompt: String, mode: SearchMode): Outcome<Long> {
        gate?.await()
        failure?.let { return it }
        started += prompt to mode
        val id = started.size.toLong()
        searches[id] = SoulseekSearch(id, prompt, mode, running = true)
        return Outcome.Success(id)
    }

    override suspend fun search(id: Long): Outcome<SoulseekSearch> {
        looks++
        return failure ?: searches[id]?.let { Outcome.Success(it) } ?: Outcome.Failure(AppError.NotFound)
    }

    override suspend fun recent(): Outcome<List<RecentSearch>> {
        looks++
        return failure ?: Outcome.Success(searches.values.map { RecentSearch(it.id, it.prompt, it.running, false, it.tracks.size) })
    }

    override suspend fun download(searchId: Long, trackIds: Collection<Int>, playlistIds: List<String>): Outcome<Int> {
        failure?.let { return it }
        downloaded += trackIds.toSet() to playlistIds
        return Outcome.Success(trackIds.size)
    }
}
